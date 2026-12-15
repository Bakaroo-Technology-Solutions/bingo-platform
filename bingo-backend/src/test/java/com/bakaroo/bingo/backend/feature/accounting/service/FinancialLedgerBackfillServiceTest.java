package com.bakaroo.bingo.backend.feature.accounting.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.bakaroo.bingo.backend.common.exception.ConflictException;
import com.bakaroo.bingo.backend.feature.game.repository.PrizeEntitlementRepository;
import com.bakaroo.bingo.backend.feature.game.repository.WinClaimRepository;
import com.bakaroo.bingo.backend.feature.game.service.GameWinnerService;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;

class FinancialLedgerBackfillServiceTest {
    private final JdbcTemplate jdbc = org.mockito.Mockito.mock(JdbcTemplate.class);
    private final FinancialLedgerService ledger = org.mockito.Mockito.mock(FinancialLedgerService.class);
    private final PrizeEntitlementRepository entitlements = org.mockito.Mockito.mock(PrizeEntitlementRepository.class);
    private final WinClaimRepository claims = org.mockito.Mockito.mock(WinClaimRepository.class);
    private final GameWinnerService winners = org.mockito.Mockito.mock(GameWinnerService.class);

    @Test
    @SuppressWarnings({ "rawtypes", "unchecked" })
    void dryRunReportsEmptySourceWithoutPosting() {
        when(jdbc.query(anyString(), any(RowMapper.class))).thenReturn(List.of());
        when(jdbc.queryForObject(anyString(), eq(Long.class))).thenReturn(0L);
        when(entitlements.findAll()).thenReturn(List.of());
        when(claims.findAll()).thenReturn(List.of());

        var report = service(false).dryRun();

        assertEquals(true, report.dryRun());
        assertEquals(0, report.walletTransactionsScanned());
        assertEquals(0, report.journalsPlanned());
        assertEquals(0, report.journalsPosted());
        assertEquals(0, report.walletsOutOfBalance());
        assertEquals(List.of(), report.exceptions());
        verifyNoInteractions(ledger);
    }

    @Test
    void applyFailsClosedBeforeDatabaseAccessWhenFeatureGateIsDisabled() {
        ConflictException failure = assertThrows(ConflictException.class, () -> service(false).apply());

        assertEquals("LEDGER_BACKFILL_DISABLED", failure.getCode());
        verifyNoInteractions(jdbc, ledger, entitlements, claims, winners);
    }

    private FinancialLedgerBackfillService service(boolean enabled) {
        return new FinancialLedgerBackfillService(jdbc, ledger, entitlements, claims, winners, enabled);
    }
}
