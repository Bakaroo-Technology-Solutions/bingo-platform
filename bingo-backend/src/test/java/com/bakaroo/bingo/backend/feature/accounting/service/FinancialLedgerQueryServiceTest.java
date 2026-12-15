package com.bakaroo.bingo.backend.feature.accounting.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.bakaroo.bingo.backend.feature.accounting.dto.FinancialLedgerTrialBalanceItem;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.core.namedparam.SqlParameterSource;

class FinancialLedgerQueryServiceTest {
    private final NamedParameterJdbcTemplate jdbc = mock(NamedParameterJdbcTemplate.class);
    private final FinancialLedgerQueryService service = new FinancialLedgerQueryService(jdbc);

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
