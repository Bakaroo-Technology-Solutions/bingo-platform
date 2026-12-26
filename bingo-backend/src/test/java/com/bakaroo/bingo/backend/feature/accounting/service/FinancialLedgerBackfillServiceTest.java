package com.bakaroo.bingo.backend.feature.accounting.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.mockito.Mockito.mock;

import com.bakaroo.bingo.backend.common.exception.ConflictException;
import com.bakaroo.bingo.backend.feature.game.repository.PrizeEntitlementRepository;
import com.bakaroo.bingo.backend.feature.game.repository.WinClaimRepository;
import com.bakaroo.bingo.backend.feature.game.service.GameWinnerService;
import com.bakaroo.bingo.backend.feature.accounting.service.FinancialLedgerBackfillService.LegacyWalletTransaction;
import com.bakaroo.bingo.backend.feature.audit.service.AuditLogService;
import com.bakaroo.bingo.backend.feature.auth.permission.StaffPermission;
import com.bakaroo.bingo.backend.feature.auth.service.TransactionalStaffAuthorizationService;
import com.bakaroo.bingo.backend.feature.game.entity.PrizeEntitlement;
import com.bakaroo.bingo.backend.feature.game.entity.PrizeEntitlementStatus;
import com.bakaroo.bingo.backend.feature.user.entity.User;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import com.fasterxml.jackson.databind.ObjectMapper;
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
        when(jdbc.query(anyString(), any(RowMapper.class), any(Object[].class))).thenReturn(List.of());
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
        ConflictException failure = assertThrows(ConflictException.class,
                () -> service(false).applyApprovedPlan("00000000-0000-0000-0000-000000000000", null));

        assertEquals("LEDGER_BACKFILL_DISABLED", failure.getCode());
        verifyNoInteractions(jdbc, ledger, entitlements, claims, winners);
    }

    @Test
    void preparingAPlanRequiresBothPreviewAndPreparePermissions() {
        User previewOnly = userWithPermissions(StaffPermission.FINANCE_LEDGER_BACKFILL_PREVIEW);

        ConflictException failure = assertThrows(ConflictException.class,
                () -> service(false).createPlan(previewOnly));

        assertEquals("FINANCE_LEDGER_BACKFILL_PERMISSION_REQUIRED", failure.getCode());
        verifyNoInteractions(jdbc, ledger, entitlements, claims, winners);
    }

    @Test
    void approvalCannotUseExecutionPermissionAndExecutionCannotUseApprovalPermission() {
        User executorOnly = userWithPermissions(StaffPermission.FINANCE_LEDGER_BACKFILL_EXECUTE);
        ConflictException approvalFailure = assertThrows(ConflictException.class,
                () -> service(true).approvePlan("plan", executorOnly, "evidence"));
        assertEquals("FINANCE_LEDGER_BACKFILL_PERMISSION_REQUIRED", approvalFailure.getCode());

        User approverOnly = userWithPermissions(StaffPermission.FINANCE_LEDGER_BACKFILL_APPROVE);
        ConflictException executionFailure = assertThrows(ConflictException.class,
                () -> service(true).applyApprovedPlan("plan", approverOnly));
        assertEquals("FINANCE_LEDGER_BACKFILL_PERMISSION_REQUIRED", executionFailure.getCode());
        verifyNoInteractions(jdbc, ledger, entitlements, claims, winners);
    }

    @Test
    void transferEvidenceRequiresOneMatchingCompletedDebitAndCredit() {
        var service = service(false);
        LegacyWalletTransaction debit = tx(1, 10, "WALLET_TRANSFER_DEBIT", "5.00", "ETB", "WALLET_TRANSFER", 9L);
        LegacyWalletTransaction credit = tx(2, 20, "WALLET_TRANSFER_CREDIT", "5.00", "ETB", "WALLET_TRANSFER", 9L);
        var related = List.of(debit, credit);
        assertDoesNotThrow(() -> service.validateTransfer(debit, related));
        assertThrows(RuntimeException.class, () -> service.validateTransfer(debit, List.of(debit)));
        assertThrows(RuntimeException.class, () -> service.validateTransfer(debit, List.of(debit, credit, credit)));
        assertThrows(RuntimeException.class, () -> service.validateTransfer(debit,
                List.of(debit, tx(3, 30, "WALLET_TRANSFER_CREDIT", "5.00", "ETB", "WALLET_TRANSFER", 9L))));
        assertThrows(RuntimeException.class, () -> service.validateTransfer(debit,
                List.of(debit, tx(3, 20, "WALLET_TRANSFER_CREDIT", "6.00", "ETB", "WALLET_TRANSFER", 9L))));
        assertThrows(RuntimeException.class, () -> service.validateTransfer(debit,
                List.of(debit, tx(3, 20, "WALLET_TRANSFER_CREDIT", "5.00", "USD", "WALLET_TRANSFER", 9L))));
    }

    @Test
    void prizeEvidenceRequiresExactlyOneCreditWithClaimantAmountAndCurrency() {
        var service = service(false);
        User claimant = mock(User.class);
        when(claimant.getId()).thenReturn(20L);
        PrizeEntitlement entitlement = new PrizeEntitlement();
        entitlement.setStatus(PrizeEntitlementStatus.SETTLED);
        entitlement.setClaimant(claimant);
        entitlement.setPrizeAmount(new BigDecimal("12.00"));
        entitlement.setCurrency("ETB");
        LegacyWalletTransaction credit = tx(4, 20, "PRIZE_CREDIT", "12.00", "ETB", "BINGO_PRIZE", 40L);
        assertDoesNotThrow(() -> service.validatePrizeCredit(credit, entitlement, List.of(credit)));
        assertThrows(RuntimeException.class, () -> service.validatePrizeCredit(credit, entitlement, List.of()));
        assertThrows(RuntimeException.class, () -> service.validatePrizeCredit(credit, entitlement, List.of(credit, credit)));
        assertThrows(RuntimeException.class, () -> service.validatePrizeCredit(
                tx(5, 99, "PRIZE_CREDIT", "12.00", "ETB", "BINGO_PRIZE", 40L), entitlement, List.of(credit)));
        assertThrows(RuntimeException.class, () -> service.validatePrizeCredit(
                tx(5, 20, "PRIZE_CREDIT", "13.00", "ETB", "BINGO_PRIZE", 40L), entitlement, List.of(credit)));
        assertThrows(RuntimeException.class, () -> service.validatePrizeCredit(
                tx(5, 20, "PRIZE_CREDIT", "12.00", "USD", "BINGO_PRIZE", 40L), entitlement, List.of(credit)));
    }

    @Test
    void mixedFundingTicketRefundMustMatchOriginalPurchaseAndSaleJournal() {
        var service = service(false);
        LegacyWalletTransaction purchase = ticketTx(10, "TICKET_PURCHASE_DEBIT", "10.00", "BINGO_TICKET",
                100L, "70.00", "63.00", "5.00", "2.00");
        LegacyWalletTransaction refund = ticketTx(11, "TICKET_REFUND_CREDIT", "10.00", "CANCELLED_TICKET",
                100L, "63.00", "70.00", "2.00", "5.00");
        when(ledger.assess(any(FinancialLedgerPosting.class))).thenReturn(
                new JournalAssessment(JournalAssessment.Status.MATCHED, 123L, List.of()));
        assertDoesNotThrow(() -> service.validateTicketRefund(refund, List.of(purchase, refund)));
        assertThrows(RuntimeException.class, () -> service.validateTicketRefund(refund, List.of(refund)));
        assertThrows(RuntimeException.class, () -> service.validateTicketRefund(refund, List.of(purchase, refund, refund)));
        assertThrows(RuntimeException.class, () -> service.validateTicketRefund(
                ticketTx(11, "TICKET_REFUND_CREDIT", "10.00", "CANCELLED_TICKET", 100L,
                        "63.00", "70.00", "2.00", "5.00", 99L, "ETB"), List.of(purchase, refund)));
        assertThrows(RuntimeException.class, () -> service.validateTicketRefund(
                ticketTx(11, "TICKET_REFUND_CREDIT", "9.00", "CANCELLED_TICKET", 100L,
                        "63.00", "70.00", "2.00", "5.00"), List.of(purchase, refund)));
        assertThrows(RuntimeException.class, () -> service.validateTicketRefund(
                ticketTx(11, "TICKET_REFUND_CREDIT", "10.00", "CANCELLED_TICKET", 100L,
                        "63.00", "70.00", "2.00", "5.00", 20L, "USD"), List.of(purchase, refund)));
    }

    @Test
    void refundValidationAcceptsSalePlannedEarlierInTheBackfill() {
        var service = service(false);
        LegacyWalletTransaction purchase = ticketTx(10, "TICKET_PURCHASE_DEBIT", "10.00", "BINGO_TICKET",
                100L, "70.00", "63.00", "5.00", "2.00");
        LegacyWalletTransaction refund = ticketTx(11, "TICKET_REFUND_CREDIT", "10.00", "CANCELLED_TICKET",
                100L, "63.00", "70.00", "2.00", "5.00");
        var lines = List.of(FinancialLedgerLine.debit("PLAYER_WALLET_LIABILITY", 10L, new BigDecimal("7.00")),
                FinancialLedgerLine.debit("PLAYER_PROMOTIONAL_WALLET_LIABILITY", 10L, new BigDecimal("3.00")),
                FinancialLedgerLine.credit("TICKET_SALES_REVENUE", null, new BigDecimal("10.00")));
        var plannedSale = new FinancialLedgerPosting("BINGO_TICKET", "100", "TICKET_SALE", "ticket-op",
                "TICKET-SALE-100", "ETB", "Ticket sale for session #200 ticket #100", false, 10L, null,
                Instant.EPOCH, lines);
        when(ledger.assess(any(FinancialLedgerPosting.class))).thenReturn(
                new JournalAssessment(JournalAssessment.Status.MISSING, null, List.of()));
        assertDoesNotThrow(() -> service.validateTicketRefundWithPlannedSale(refund,
                List.of(purchase, refund), plannedSale));
    }

    @Test
    void refundCanUseValidatedSalePlannedInSameBackfillRun() {
        var service = service(false);
        LegacyWalletTransaction purchase = ticketTx(10, "TICKET_PURCHASE_DEBIT", "10.00", "BINGO_TICKET",
                100L, "70.00", "63.00", "5.00", "2.00");
        LegacyWalletTransaction refund = ticketTx(11, "TICKET_REFUND_CREDIT", "10.00", "CANCELLED_TICKET",
                100L, "63.00", "70.00", "2.00", "5.00");
        var lines = List.of(FinancialLedgerLine.debit("PLAYER_WALLET_LIABILITY", 10L, new BigDecimal("7.00")),
                FinancialLedgerLine.debit("PLAYER_PROMOTIONAL_WALLET_LIABILITY", 10L, new BigDecimal("3.00")),
                FinancialLedgerLine.credit("TICKET_SALES_REVENUE", null, new BigDecimal("10.00")));
        var plannedSale = new FinancialLedgerPosting("BINGO_TICKET", "100", "TICKET_SALE", "ticket-op",
                "TICKET-SALE-100", "ETB", "Ticket sale for session #200 ticket #100", false, 10L, null,
                Instant.EPOCH, lines);
        when(ledger.assess(any(FinancialLedgerPosting.class))).thenReturn(
                new JournalAssessment(JournalAssessment.Status.MISSING, null, List.of()));
        assertDoesNotThrow(() -> service.validateTicketRefundWithPlannedSale(refund,
                List.of(purchase, refund), plannedSale));
    }

    private LegacyWalletTransaction tx(long id, long owner, String type, String amount, String currency,
            String referenceType, long referenceId) {
        return new LegacyWalletTransaction(id, owner, "transfer-op", type, new BigDecimal(amount), null, null,
                null, null, currency, referenceType, referenceId, "evidence", Instant.EPOCH, null,
                10L, 20L, "COMPLETED", referenceId, new BigDecimal("5.00"), "ETB", "transfer-op", null, null);
    }

    private LegacyWalletTransaction ticketTx(long id, String type, String amount, String referenceType,
            long referenceId, String cashBefore, String cashAfter, String promoBefore, String promoAfter) {
        return ticketTx(id, type, amount, referenceType, referenceId, cashBefore, cashAfter, promoBefore,
                promoAfter, 10L, "ETB");
    }

    private LegacyWalletTransaction ticketTx(long id, String type, String amount, String referenceType,
            long referenceId, String cashBefore, String cashAfter, String promoBefore, String promoAfter,
            long owner, String currency) {
        return new LegacyWalletTransaction(id, owner, "ticket-op", type, new BigDecimal(amount),
                new BigDecimal(cashBefore), new BigDecimal(cashAfter), new BigDecimal(promoBefore),
                new BigDecimal(promoAfter), currency, referenceType, referenceId, "evidence", Instant.EPOCH,
                200L, null, null, null, null, null, null, null, new BigDecimal("10.00"), "ETB");
    }

    private FinancialLedgerBackfillService service(boolean enabled) {
        return new FinancialLedgerBackfillService(jdbc, ledger, entitlements, claims, winners,
                mock(AuditLogService.class), new ObjectMapper(),
                mock(TransactionalStaffAuthorizationService.class), enabled);
    }

    private User userWithPermissions(StaffPermission... permissions) {
        Set<StaffPermission> effectivePermissions = Set.of(permissions);
        User user = mock(User.class);
        when(user.isActive()).thenReturn(true);
        when(user.hasStaffPermission(any(StaffPermission.class)))
                .thenAnswer(invocation -> effectivePermissions.contains(invocation.getArgument(0)));
        return user;
    }
}
