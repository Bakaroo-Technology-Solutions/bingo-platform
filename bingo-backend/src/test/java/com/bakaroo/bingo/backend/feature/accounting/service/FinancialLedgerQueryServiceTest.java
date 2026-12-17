package com.bakaroo.bingo.backend.feature.accounting.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.when;

import com.bakaroo.bingo.backend.feature.accounting.dto.FinancialLedgerTrialBalanceItem;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.sql.Date;
import java.sql.ResultSet;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.RowCallbackHandler;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.core.namedparam.SqlParameterSource;

class FinancialLedgerQueryServiceTest {
    private final NamedParameterJdbcTemplate jdbc = mock(NamedParameterJdbcTemplate.class);
    private final FinancialLedgerQueryService service = new FinancialLedgerQueryService(jdbc);

    @Test
    void dailyFinancialTrendsUsePostedLedgerEventsAndAddisBoundaries() {
        ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<SqlParameterSource> parameters = ArgumentCaptor.forClass(SqlParameterSource.class);
        var response = service.dashboardTrendsAt(7, Instant.parse("2026-12-15T21:30:00Z"));
        org.mockito.Mockito.verify(jdbc).query(sql.capture(), parameters.capture(),
                any(org.springframework.jdbc.core.RowCallbackHandler.class));
        assertEquals(7, response.daily().size());
        assertEquals("2026-12-16", response.daily().getLast().date().toString());
        assertEquals("0.00", response.daily().getLast().verifiedDeposits());
        assertEquals(Timestamp.from(Instant.parse("2026-12-09T21:00:00Z")), parameters.getValue().getValue("from"));
        assertEquals(Timestamp.from(Instant.parse("2026-12-16T21:00:00Z")), parameters.getValue().getValue("to"));
        assertTrue(sql.getValue().contains("j.synthetic=false"));
        assertTrue(sql.getValue().contains("reversal.id is null"));
        assertTrue(sql.getValue().contains("WITHDRAWAL_PAYMENT_COMPLETED"));
        assertTrue(sql.getValue().contains("TICKET_SALES_REVENUE"));
        assertTrue(sql.getValue().contains("PRIZE_WALLET_CREDIT"));
        assertTrue(sql.getValue().contains("group by business_date"));
        assertEquals(30, service.dashboardTrendsAt(30, Instant.parse("2026-12-15T21:30:00Z")).daily().size());
        assertEquals(90, service.dashboardTrendsAt(90, Instant.parse("2026-12-15T21:30:00Z")).daily().size());
        assertThrows(RuntimeException.class, () -> service.dashboardTrendsAt(14, Instant.now()));
    }

    @Test
    void financialTrendRetainsExactPostedAmountsAndObservedEmptyDays() throws Exception {
        doAnswer(invocation -> {
            RowCallbackHandler callback = invocation.getArgument(2);
            ResultSet row = mock(ResultSet.class);
            when(row.getDate("business_date")).thenReturn(Date.valueOf("2026-12-16"));
            when(row.getBigDecimal("deposit_amount")).thenReturn(new BigDecimal("123456789012345.67"));
            when(row.getBigDecimal("withdrawal_amount")).thenReturn(new BigDecimal("25.00"));
            when(row.getBigDecimal("sale_amount")).thenReturn(new BigDecimal("50.00"));
            when(row.getBigDecimal("prize_amount")).thenReturn(new BigDecimal("10.00"));
            callback.processRow(row);
            return null;
        }).when(jdbc).query(anyString(), any(SqlParameterSource.class), any(RowCallbackHandler.class));

        var result = service.dashboardTrendsAt(7, Instant.parse("2026-12-15T21:30:00Z"));
        assertEquals("123456789012345.67", result.daily().getLast().verifiedDeposits());
        assertEquals("25.00", result.daily().getLast().completedWithdrawals());
        assertEquals("50.00", result.daily().getLast().ticketSales());
        assertEquals("10.00", result.daily().getLast().prizesPaid());
        assertEquals("0.00", result.daily().getFirst().verifiedDeposits());
    }

    @Test
    @SuppressWarnings({ "unchecked", "rawtypes" })
    void defaultsToRealJournalsAndRetainsInactiveAccountsWithScopedActivity() {
        ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<SqlParameterSource> parameters = ArgumentCaptor.forClass(SqlParameterSource.class);
        when(jdbc.query(sql.capture(), parameters.capture(), any(RowMapper.class))).thenReturn(List.of());

        var result = service.trialBalance("ETB");

        assertEquals(false, result.syntheticOnly());
        assertEquals(null, result.asOf());
        assertEquals("UTC", result.timezone());
        assertEquals(false, parameters.getValue().getValue("syntheticOnly"));
        assertEquals(null, parameters.getValue().getValue("asOf"));
        assertTrue(sql.getValue().contains("where a.active=true or j.id is not null"));
        assertTrue(sql.getValue().contains("j.synthetic=:syntheticOnly"));
    }

    @Test
    @SuppressWarnings({ "unchecked", "rawtypes" })
    void syntheticOnlyUsesInclusiveZonedCutoffAndExactUnbalancedTotals() {
        ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<SqlParameterSource> parameters = ArgumentCaptor.forClass(SqlParameterSource.class);
        List<FinancialLedgerTrialBalanceItem> rows = List.of(
                item("INACTIVE_ACTIVITY", "1.10", "1.00"));
        when(jdbc.query(sql.capture(), parameters.capture(), any(RowMapper.class))).thenReturn(rows);

        var result = service.trialBalance("ETB", true, "2026-10-20T12:00:00", "America/New_York");

        assertEquals(true, parameters.getValue().getValue("syntheticOnly"));
        assertEquals(Timestamp.from(Instant.parse("2026-10-20T16:00:00Z")), parameters.getValue().getValue("asOf"));
        assertTrue(sql.getValue().contains("j.posted_at<=:asOf"));
        assertEquals("INACTIVE_ACTIVITY", result.accounts().getFirst().accountCode());
        assertEquals(new BigDecimal("1.10"), result.totalDebits());
        assertEquals(new BigDecimal("1.00"), result.totalCredits());
        assertEquals(new BigDecimal("0.10"), result.difference());
        assertEquals("America/New_York", result.timezone());
    }

    private FinancialLedgerTrialBalanceItem item(String code, String debits, String credits) {
        return new FinancialLedgerTrialBalanceItem(code, code, "ASSET", "DEBIT", "ETB",
                new BigDecimal(debits), new BigDecimal(credits), new BigDecimal(debits).subtract(new BigDecimal(credits)));
    }
}
