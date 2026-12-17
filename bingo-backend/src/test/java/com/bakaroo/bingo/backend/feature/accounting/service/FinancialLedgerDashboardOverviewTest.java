package com.bakaroo.bingo.backend.feature.accounting.service;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.core.namedparam.SqlParameterSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class FinancialLedgerDashboardOverviewTest {
    @Mock NamedParameterJdbcTemplate jdbc;

    @Test
    @SuppressWarnings({"unchecked", "rawtypes"})
    void aggregatesOnlyEligibleJournalEventsAndKeepsExactAmounts() throws Exception {
        ResultSet flows = mock(ResultSet.class);
        for (var entry : Map.of(
                "deposit_count", 2L, "withdrawal_count", 1L, "sale_count", 4L,
                "prize_count", 1L, "refund_count", 1L).entrySet()) {
            when(flows.getLong(entry.getKey())).thenReturn(entry.getValue());
        }
        for (var entry : Map.of(
                "deposit_amount", "100.00", "withdrawal_amount", "25.00",
                "sale_amount", "40.00", "prize_amount", "15.00",
                "refund_amount", "10.00", "gross_gaming_revenue", "15.00").entrySet()) {
            when(flows.getBigDecimal(entry.getKey())).thenReturn(new BigDecimal(entry.getValue()));
        }
        ResultSet pending = mock(ResultSet.class);
        when(pending.getLong("pending_count")).thenReturn(3L);
        when(pending.getBigDecimal("pending_amount")).thenReturn(new BigDecimal("75.00"));
        ResultSet wallets = mock(ResultSet.class);
        when(wallets.getBigDecimal("transferable")).thenReturn(new BigDecimal("9007199254740993.00"));
        when(wallets.getBigDecimal("promotional")).thenReturn(new BigDecimal("12.34"));
        when(jdbc.queryForObject(anyString(), any(SqlParameterSource.class), any(RowMapper.class)))
                .thenAnswer(invocation -> {
                    String sql = invocation.getArgument(0);
                    RowMapper mapper = invocation.getArgument(2);
                    return mapper.mapRow(sql.contains("from financial_ledger_journals") ? flows
                            : sql.contains("from wallet_withdrawal_requests") ? pending : wallets, 0);
                });

        var overview = new FinancialLedgerQueryService(jdbc)
                .dashboardOverviewAt(Instant.parse("2026-12-15T21:30:00Z"));

        assertThat(overview.businessTimezone()).isEqualTo("Africa/Addis_Ababa");
        assertThat(overview.verifiedDepositsToday().amount()).isEqualTo("100.00");
        assertThat(overview.completedWithdrawalsToday().count()).isEqualTo(1);
        assertThat(overview.pendingWithdrawals().count()).isEqualTo(3);
        assertThat(overview.pendingWithdrawals().amount()).isEqualTo("75.00");
        assertThat(overview.playerWalletBalance()).isEqualTo("9007199254741005.34");
        assertThat(overview.promotionalWalletBalance()).isEqualTo("12.34");
        assertThat(overview.grossGamingRevenue()).isEqualTo("15.00");
        assertThat(overview.grossGamingRevenueBasis()).isEqualTo("NET_TICKET_SALES_LESS_ACCRUED_PRIZE_EXPENSE");

        ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<SqlParameterSource> params = ArgumentCaptor.forClass(SqlParameterSource.class);
        verify(jdbc, org.mockito.Mockito.times(3)).queryForObject(sql.capture(), params.capture(), any(RowMapper.class));
        String journalQuery = sql.getAllValues().getFirst();
        assertThat(journalQuery).contains("j.synthetic=false", "DEPOSIT_CREDIT", "WITHDRAWAL_PAYMENT_COMPLETED",
                "PRIZE_WALLET_CREDIT", "TICKET_SALE", "FULL_REVERSAL", "PRIZE_EXPENSE",
                "reversal.id is null", "count(distinct", "l.credit_amount-l.debit_amount");
        assertThat(journalQuery).doesNotContain("WITHDRAWAL_PAYMENT_SUBMITTED' and reversal.id is null then");
        assertThat(sql.getAllValues().get(1)).contains("status in ('PENDING', 'COMPLETION_PENDING')");
        assertThat(sql.getAllValues().get(2)).contains("sum(available_balance)", "sum(promotional_balance)");
        assertThat(params.getAllValues().getFirst().getValue("from"))
                .isEqualTo(Timestamp.from(Instant.parse("2026-12-15T21:00:00Z")));
        assertThat(params.getAllValues().getFirst().getValue("to"))
                .isEqualTo(Timestamp.from(Instant.parse("2026-12-16T21:00:00Z")));
    }
}
