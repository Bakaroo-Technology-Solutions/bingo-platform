package com.bakaroo.bingo.backend.feature.accounting.service;

import com.bakaroo.bingo.backend.common.exception.ConflictException;
import com.bakaroo.bingo.backend.feature.accounting.dto.FinancialLedgerBackfillReport;
import com.bakaroo.bingo.backend.feature.game.entity.PrizeEntitlement;
import com.bakaroo.bingo.backend.feature.game.entity.PrizeEntitlementStatus;
import com.bakaroo.bingo.backend.feature.game.entity.WinClaim;
import com.bakaroo.bingo.backend.feature.game.entity.WinClaimStatus;
import com.bakaroo.bingo.backend.feature.game.repository.PrizeEntitlementRepository;
import com.bakaroo.bingo.backend.feature.game.repository.WinClaimRepository;
import com.bakaroo.bingo.backend.feature.game.service.GameWinnerService;
import com.bakaroo.bingo.backend.feature.wallet.entity.WalletTransactionType;
import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class FinancialLedgerBackfillService {
    private static final int MAX_REPORTED_EXCEPTIONS = 100;

    private final JdbcTemplate jdbc;
    private final FinancialLedgerService ledger;
    private final PrizeEntitlementRepository entitlements;
    private final WinClaimRepository claims;
    private final GameWinnerService winners;
    private final boolean backfillEnabled;

    public FinancialLedgerBackfillService(JdbcTemplate jdbc, FinancialLedgerService ledger,
            PrizeEntitlementRepository entitlements, WinClaimRepository claims, GameWinnerService winners,
            @Value("${app.accounting.backfill-enabled:false}") boolean backfillEnabled) {
        this.jdbc = jdbc;
        this.ledger = ledger;
        this.entitlements = entitlements;
        this.claims = claims;
        this.winners = winners;
        this.backfillEnabled = backfillEnabled;
    }

    @Transactional(readOnly = true)
    public FinancialLedgerBackfillReport dryRun() {
        return run(true);
    }

    @Transactional
    public FinancialLedgerBackfillReport apply() {
        if (!backfillEnabled) {
            throw new ConflictException("LEDGER_BACKFILL_DISABLED",
                    "Ledger backfill requires the explicit accounting backfill feature gate");
        }
        return run(false);
    }

    private FinancialLedgerBackfillReport run(boolean dryRun) {
        Counters counters = new Counters();
        Set<String> plannedSources = new HashSet<>();
        List<LegacyWalletTransaction> transactions = readWalletTransactions();
        counters.scanned = transactions.size();

        for (LegacyWalletTransaction transaction : transactions) {
            try {
                processWalletTransaction(transaction, dryRun, plannedSources, counters);
            } catch (MappingException exception) {
                counters.recordException("wallet transaction #" + transaction.id() + ": " + exception.getMessage());
            }
        }

        for (WithdrawalStage withdrawal : readWithdrawalStages()) {
            if (withdrawal.completionSubmittedAt() == null) {
                if ("COMPLETED".equals(withdrawal.status()) || "COMPLETION_PENDING".equals(withdrawal.status())
                        || ("REJECTED".equals(withdrawal.status()) && withdrawal.completionMakerUserId() != null)) {
                    counters.recordException("withdrawal #" + withdrawal.id()
                            + " has a completion state without payment-submission evidence");
                }
                continue;
            }
            post(new FinancialLedgerPosting(
                    "WALLET_WITHDRAWAL",
                    withdrawal.id().toString(),
                    "WITHDRAWAL_PAYMENT_SUBMITTED",
                    "WITHDRAWAL-" + withdrawal.id() + "-PAYMENT",
                    "WITHDRAWAL-" + withdrawal.id() + "-WITHDRAWAL_PAYMENT_SUBMITTED",
                    withdrawal.currency(),
                    "External withdrawal payment submitted for independent review",
                    false,
                    withdrawal.completionMakerUserId(),
                    null,
                    withdrawal.completionSubmittedAt(),
                    List.of(
                            FinancialLedgerLine.debit("WITHDRAWAL_PAYABLE", null, withdrawal.amount()),
                            FinancialLedgerLine.credit("WITHDRAWAL_SUSPENSE", null, withdrawal.amount()))),
                    dryRun, plannedSources, counters);
            if ("COMPLETED".equals(withdrawal.status())) {
                post(new FinancialLedgerPosting(
                        "WALLET_WITHDRAWAL",
                        withdrawal.id().toString(),
                        "WITHDRAWAL_PAYMENT_COMPLETED",
                        "WITHDRAWAL-" + withdrawal.id() + "-COMPLETION",
                        "WITHDRAWAL-" + withdrawal.id() + "-WITHDRAWAL_PAYMENT_COMPLETED",
                        withdrawal.currency(),
                        "Verified external withdrawal payment",
                        false,
                        withdrawal.reviewedByUserId(),
                        null,
                        withdrawal.reviewedAt() == null ? withdrawal.completionSubmittedAt() : withdrawal.reviewedAt(),
                        List.of(
                                FinancialLedgerLine.debit("WITHDRAWAL_SUSPENSE", null, withdrawal.amount()),
                                FinancialLedgerLine.credit("BANK_CASH_ASSET", null, withdrawal.amount()))),
                        dryRun, plannedSources, counters);
            }
        }

        for (PrizeEntitlement entitlement : entitlements.findAll()) {
            postPrizeEntitlement(entitlement, dryRun, plannedSources, counters);
        }

        for (WinClaim claim : claims.findAll()) {
            if (claim.getStatus() != WinClaimStatus.REJECTED || !claim.isServerValidationPassed()
                    || claim.getEntitlement() != null) {
                continue;
            }
            BigDecimal amount = winners.share(claim);
            if (amount.signum() <= 0) {
                counters.recordException("valid rejected claim #" + claim.getId()
                        + " has no positive authoritative prize amount");
                continue;
            }
            post(new FinancialLedgerPosting(
                    "WIN_CLAIM",
                    claim.getId().toString(),
                    "VALID_CLAIM_REJECTED",
                    claim.getOperationId(),
                    "PRIZE-SUSPENSE-CLAIM-" + claim.getId(),
                    claim.getSession().getCurrencySnapshot(),
                    "Valid prize claim rejected; amount held in suspense",
                    false,
                    claim.getReviewedBy() == null ? null : claim.getReviewedBy().getId(),
                    null,
                    claim.getReviewedAt() == null ? claim.getCreatedAt() : claim.getReviewedAt(),
                    List.of(
                            FinancialLedgerLine.debit("PRIZE_EXPENSE", null, amount),
                            FinancialLedgerLine.credit("PRIZE_SUSPENSE", null, amount))),
                    dryRun, plannedSources, counters);
        }

        return new FinancialLedgerBackfillReport(
                dryRun,
                counters.scanned,
                counters.planned,
                counters.posted,
                counters.alreadyPosted,
                countWalletMismatches(),
                List.copyOf(counters.exceptions),
                counters.exceptionCount > counters.exceptions.size());
    }

    private void processWalletTransaction(LegacyWalletTransaction transaction, boolean dryRun,
            Set<String> plannedSources, Counters counters) {
        WalletTransactionType type;
        try {
            type = WalletTransactionType.valueOf(transaction.type());
        } catch (IllegalArgumentException exception) {
            throw new MappingException("unknown transaction type " + transaction.type());
        }
        String referenceType = transaction.referenceType();
        Long referenceId = transaction.referenceId();
        switch (type) {
            case DEPOSIT_CREDIT -> {
                requireReference(referenceType, "DEPOSIT_CLAIM", referenceId);
                post(posting("DEPOSIT_CLAIM", referenceId, "DEPOSIT_CREDIT", transaction.operationId(),
                        "PLAYER-DEPOSIT-" + referenceId, transaction.currency(), "Verified player deposit", false,
                        transaction.createdAt(), List.of(
                                FinancialLedgerLine.debit("BANK_CASH_ASSET", null, transaction.amount()),
                                FinancialLedgerLine.credit("PLAYER_WALLET_LIABILITY", transaction.ownerId(),
                                        transaction.amount()))),
                        dryRun, plannedSources, counters);
            }
            case WALLET_WITHDRAWAL_DEBIT -> {
                requireReference(referenceType, "WALLET_WITHDRAWAL", referenceId);
                post(posting("WALLET_WITHDRAWAL", referenceId, "WITHDRAWAL_REQUEST", transaction.operationId(),
                        "WITHDRAWAL-" + referenceId + "-WITHDRAWAL_REQUEST", transaction.currency(),
                        "Withdrawal request submitted", false, transaction.createdAt(), List.of(
                                FinancialLedgerLine.debit("PLAYER_WALLET_LIABILITY", transaction.ownerId(),
                                        transaction.amount()),
                                FinancialLedgerLine.credit("WITHDRAWAL_PAYABLE", null, transaction.amount()))),
                        dryRun, plannedSources, counters);
            }
            case WALLET_WITHDRAWAL_REFUND -> {
                requireReference(referenceType, "WALLET_WITHDRAWAL", referenceId);
                boolean paymentSubmitted = withdrawalPaymentWasSubmitted(referenceId);
                post(posting("WALLET_WITHDRAWAL", referenceId, "WITHDRAWAL_REFUND", transaction.operationId(),
                        "WITHDRAWAL-" + referenceId + "-WITHDRAWAL_REFUND", transaction.currency(),
                        "Rejected withdrawal request refund: " + transaction.note(), false, transaction.createdAt(),
                        List.of(
                                FinancialLedgerLine.debit(
                                        paymentSubmitted ? "WITHDRAWAL_SUSPENSE" : "WITHDRAWAL_PAYABLE",
                                        null, transaction.amount()),
                                FinancialLedgerLine.credit("PLAYER_WALLET_LIABILITY", transaction.ownerId(),
                                        transaction.amount()))),
                        dryRun, plannedSources, counters);
            }
            case TICKET_PURCHASE_DEBIT -> postTicketSale(transaction, referenceType, referenceId,
                    dryRun, plannedSources, counters);
            case TICKET_REFUND_CREDIT -> {
                requireReference(referenceType, "CANCELLED_TICKET", referenceId);
                reverse("BINGO_TICKET", referenceId.toString(), "TICKET_SALE",
                        "Cancelled session #" + ticketSessionId(referenceId) + " ticket #" + referenceId + " refund",
                        transaction.createdAt(), dryRun, plannedSources, counters);
            }
            case WALLET_TRANSFER_DEBIT -> postTransfer(transaction, referenceType, referenceId,
                    dryRun, plannedSources, counters);
            case WALLET_TRANSFER_CREDIT -> {
                requireReference(referenceType, "WALLET_TRANSFER", referenceId);
                if (!"COMPLETED".equals(transaction.transferStatus())
                        || transaction.transferSenderId() == null || transaction.transferRecipientId() == null
                        || !transaction.ownerId().equals(transaction.transferRecipientId())) {
                    throw new MappingException("transfer #" + referenceId + " has no matching recipient evidence");
                }
            }
            case SIGNUP_REWARD_CREDIT, PROMOTIONAL_REWARD_CREDIT -> postPromotionalReward(transaction, type,
                    referenceType, referenceId, dryRun, plannedSources, counters);
            case WALLET_ADJUSTMENT -> postWalletAdjustment(transaction, referenceType, referenceId,
                    dryRun, plannedSources, counters);
            case PRIZE_CREDIT -> {
                requireReference(referenceType, "BINGO_PRIZE", referenceId);
                if (transaction.prizeEntitlementId() == null) {
                    throw new MappingException("prize credit #" + transaction.id()
                            + " has no matching prize entitlement");
                }
            }
        }
    }

    private void postTicketSale(LegacyWalletTransaction transaction, String referenceType, Long ticketId,
            boolean dryRun, Set<String> plannedSources, Counters counters) {
        requireReference(referenceType, "BINGO_TICKET", ticketId);
        if (transaction.cashBefore() == null || transaction.cashAfter() == null
                || transaction.promotionalBefore() == null || transaction.promotionalAfter() == null
                || transaction.sessionId() == null) {
            throw new MappingException("ticket #" + ticketId + " has incomplete funding snapshot evidence");
        }
        BigDecimal cashUsed = transaction.cashBefore().subtract(transaction.cashAfter());
        BigDecimal promotionalUsed = transaction.promotionalBefore().subtract(transaction.promotionalAfter());
        if (cashUsed.signum() < 0 || promotionalUsed.signum() < 0
                || cashUsed.add(promotionalUsed).compareTo(transaction.amount()) != 0) {
            throw new MappingException("ticket #" + ticketId + " funding snapshot does not match the ticket price");
        }
        List<FinancialLedgerLine> lines = new ArrayList<>();
        if (cashUsed.signum() > 0) {
            lines.add(FinancialLedgerLine.debit("PLAYER_WALLET_LIABILITY", transaction.ownerId(), cashUsed));
        }
        if (promotionalUsed.signum() > 0) {
            lines.add(FinancialLedgerLine.debit("PLAYER_PROMOTIONAL_WALLET_LIABILITY", transaction.ownerId(),
                    promotionalUsed));
        }
        lines.add(FinancialLedgerLine.credit("TICKET_SALES_REVENUE", null, transaction.amount()));
        post(posting("BINGO_TICKET", ticketId, "TICKET_SALE", transaction.operationId(),
                "TICKET-SALE-" + ticketId, transaction.currency(),
                "Ticket sale for session #" + transaction.sessionId() + " ticket #" + ticketId,
                false, transaction.createdAt(), lines), dryRun, plannedSources, counters);
    }

    private void postTransfer(LegacyWalletTransaction transaction, String referenceType, Long transferId,
            boolean dryRun, Set<String> plannedSources, Counters counters) {
        requireReference(referenceType, "WALLET_TRANSFER", transferId);
        if (!"COMPLETED".equals(transaction.transferStatus())
                || transaction.transferSenderId() == null || transaction.transferRecipientId() == null
                || !transaction.ownerId().equals(transaction.transferSenderId())) {
            throw new MappingException("transfer #" + transferId + " has no matching sender/recipient evidence");
        }
        post(posting("WALLET_TRANSFER", transferId, "TRANSFER_COMPLETED", transaction.operationId(),
                "WALLET-TRANSFER-" + transferId, transaction.currency(), "Player wallet transfer", false,
                transaction.createdAt(), List.of(
                        FinancialLedgerLine.debit("PLAYER_WALLET_LIABILITY", transaction.transferSenderId(),
                                transaction.amount()),
                        FinancialLedgerLine.credit("PLAYER_WALLET_LIABILITY", transaction.transferRecipientId(),
                                transaction.amount()))),
                dryRun, plannedSources, counters);
    }

    private void postPromotionalReward(LegacyWalletTransaction transaction, WalletTransactionType type,
            String referenceType, Long grantId, boolean dryRun, Set<String> plannedSources, Counters counters) {
        String expectedReferenceType = type == WalletTransactionType.SIGNUP_REWARD_CREDIT
                ? "SIGNUP_REWARD" : "PROMOTIONAL_REWARD";
        requireReference(referenceType, expectedReferenceType, grantId);
        Long actor = rewardAwardedBy(grantId);
        String description = type == WalletTransactionType.SIGNUP_REWARD_CREDIT
                ? "Player signup promotional reward"
                : actor == null ? "Automatic promotional reward" : "Admin-awarded promotional reward";
        post(posting("SIGNUP_REWARD_GRANT", grantId, "PROMOTIONAL_REWARD_GRANTED", transaction.operationId(),
                "PROMOTIONAL-REWARD-" + grantId, transaction.currency(), description, false,
                transaction.createdAt(), List.of(
                        FinancialLedgerLine.debit("PROMOTIONAL_REWARD_EXPENSE", null, transaction.amount()),
                        FinancialLedgerLine.credit("PLAYER_PROMOTIONAL_WALLET_LIABILITY", transaction.ownerId(),
                                transaction.amount()))),
                dryRun, plannedSources, counters);
    }

    private void postWalletAdjustment(LegacyWalletTransaction transaction, String referenceType, Long requestId,
            boolean dryRun, Set<String> plannedSources, Counters counters) {
        requireReference(referenceType, "WALLET_ADJUSTMENT_REQUEST", requestId);
        if (transaction.amount().signum() == 0 || transaction.note() == null || transaction.note().isBlank()) {
            throw new MappingException("adjustment #" + requestId + " lacks amount or review evidence");
        }
        boolean credit = transaction.amount().signum() > 0;
        BigDecimal magnitude = transaction.amount().abs();
        String debitAccount = credit ? "WALLET_ADJUSTMENT_CLEARING" : "PLAYER_WALLET_LIABILITY";
        String creditAccount = credit ? "PLAYER_WALLET_LIABILITY" : "WALLET_ADJUSTMENT_CLEARING";
        post(posting("WALLET_ADJUSTMENT_REQUEST", requestId, "ADJUSTMENT_APPROVED", transaction.operationId(),
                "QA-WALLET-ADJUSTMENT-" + requestId, transaction.currency(),
                "Simulated wallet adjustment: " + transaction.note(), true, transaction.createdAt(), List.of(
                        FinancialLedgerLine.debit(debitAccount, credit ? null : transaction.ownerId(), magnitude),
                        FinancialLedgerLine.credit(creditAccount, credit ? transaction.ownerId() : null, magnitude))),
                dryRun, plannedSources, counters);
    }

    private void postPrizeEntitlement(PrizeEntitlement entitlement, boolean dryRun, Set<String> plannedSources,
            Counters counters) {
        Long actorUserId = entitlement.getSettledBy() == null ? null : entitlement.getSettledBy().getId();
        post(posting("PRIZE_ENTITLEMENT", entitlement.getId(), "PRIZE_ENTITLEMENT_CREATED",
                entitlement.getOperationId(), "PRIZE-ENTITLEMENT-" + entitlement.getId(),
                entitlement.getCurrency(), "Eligible bingo prize entitlement created", false,
                entitlement.getCreatedAt(), List.of(
                        FinancialLedgerLine.debit("PRIZE_EXPENSE", null, entitlement.getPrizeAmount()),
                        FinancialLedgerLine.credit("PRIZE_PAYABLE", null, entitlement.getPrizeAmount()))),
                dryRun, plannedSources, counters);
        if (entitlement.getStatus() == PrizeEntitlementStatus.VOID) {
            post(posting("PRIZE_ENTITLEMENT", entitlement.getId(), "PRIZE_ENTITLEMENT_SUSPENSE",
                    entitlement.getOperationId(), "PRIZE-SUSPENSE-" + entitlement.getId(),
                    entitlement.getCurrency(), "Expired prize entitlement held in suspense", false,
                    entitlement.getSettledAt() == null ? entitlement.getCreatedAt() : entitlement.getSettledAt(),
                    List.of(
                            FinancialLedgerLine.debit("PRIZE_PAYABLE", null, entitlement.getPrizeAmount()),
                            FinancialLedgerLine.credit("PRIZE_SUSPENSE", null, entitlement.getPrizeAmount()))),
                    dryRun, plannedSources, counters);
        } else if (entitlement.getStatus() == PrizeEntitlementStatus.SETTLED) {
            if (!hasPrizeWalletTransaction(entitlement.getId())) {
                counters.recordException(
                        "settled prize entitlement #" + entitlement.getId() + " has no wallet-credit transaction");
                return;
            }
            post(posting("PRIZE_ENTITLEMENT", entitlement.getId(), "PRIZE_WALLET_CREDIT",
                    entitlement.getOperationId(), "PRIZE-SETTLEMENT-" + entitlement.getId(),
                    entitlement.getCurrency(), "Approved bingo prize credited to player wallet", false,
                    entitlement.getSettledAt() == null ? entitlement.getCreatedAt() : entitlement.getSettledAt(),
                    List.of(
                            FinancialLedgerLine.debit("PRIZE_PAYABLE", null, entitlement.getPrizeAmount()),
                            FinancialLedgerLine.credit("PLAYER_WALLET_LIABILITY", entitlement.getClaimant().getId(),
                                    entitlement.getPrizeAmount()))),
                    dryRun, plannedSources, counters);
        }
    }

    private List<LegacyWalletTransaction> readWalletTransactions() {
        return jdbc.query("""
                select wt.id, wt.operation_id, wt.transaction_type, wt.amount, wt.transferable_balance_before,
                       wt.transferable_balance_after, wt.promotional_balance_before, wt.promotional_balance_after,
                       wt.currency, wt.reference_type, wt.reference_id, wt.note, wt.created_at,
                       w.owner_id, ticket.session_id, transfer.sender_id as transfer_sender_id,
                       transfer.recipient_id as transfer_recipient_id, transfer.status as transfer_status,
                       prize.id as prize_entitlement_id
                from wallet_transactions wt
                join wallets w on w.id=wt.wallet_id
                left join bingo_tickets ticket
                  on wt.reference_type='BINGO_TICKET' and wt.reference_id=ticket.id
                left join wallet_transfers transfer
                  on wt.reference_type='WALLET_TRANSFER' and wt.reference_id=transfer.id
                left join bingo_prize_entitlements prize
                  on wt.reference_type='BINGO_PRIZE' and wt.reference_id=prize.id
                order by wt.created_at, wt.id
                """, this::mapWalletTransaction);
    }

    private List<WithdrawalStage> readWithdrawalStages() {
        return jdbc.query("""
                select id, amount, currency, status, completion_submitted_at, completion_maker_user_id,
                       reviewed_by, reviewed_at
                from wallet_withdrawal_requests
                order by id
                """, (result, rowNumber) -> new WithdrawalStage(
                result.getLong("id"), result.getBigDecimal("amount"), result.getString("currency"),
                result.getString("status"), instant(result, "completion_submitted_at"),
                nullableLong(result, "completion_maker_user_id"), nullableLong(result, "reviewed_by"),
                instant(result, "reviewed_at")));
    }

    private void post(FinancialLedgerPosting posting, boolean dryRun, Set<String> plannedSources,
            Counters counters) {
        String key = sourceKey(posting.sourceType(), posting.sourceId(), posting.eventType());
        boolean exists = ledger.hasSourceEvent(posting.sourceType(), posting.sourceId(), posting.eventType());
        if (dryRun) {
            if (exists || plannedSources.contains(key)) counters.alreadyPosted++;
            else counters.planned++;
            plannedSources.add(key);
            return;
        }
        if (exists) counters.alreadyPosted++;
        else counters.posted++;
        ledger.post(posting);
        plannedSources.add(key);
    }

    private void reverse(String sourceType, String sourceId, String eventType, String reason, Instant reversedAt,
            boolean dryRun, Set<String> plannedSources, Counters counters) {
        String key = sourceKey(sourceType, sourceId, eventType);
        boolean sourceExists = ledger.hasSourceEvent(sourceType, sourceId, eventType) || plannedSources.contains(key);
        if (!sourceExists) {
            throw new MappingException(sourceType + " #" + sourceId + " is missing its original " + eventType + " journal");
        }
        if (dryRun) {
            if (ledger.hasReversalSource(sourceType, sourceId, eventType)) counters.alreadyPosted++;
            else counters.planned++;
            return;
        }
        boolean alreadyReversed = ledger.hasReversalSource(sourceType, sourceId, eventType);
        ledger.reverseSource(sourceType, sourceId, eventType, reason, null, reversedAt);
        if (alreadyReversed) counters.alreadyPosted++;
        else counters.posted++;
    }

    private FinancialLedgerPosting posting(String sourceType, Long sourceId, String eventType, String operationId,
            String postingReference, String currency, String description, boolean synthetic, Instant postedAt,
            List<FinancialLedgerLine> lines) {
        return new FinancialLedgerPosting(sourceType, sourceId.toString(), eventType, operationId,
                postingReference, currency, description, synthetic, null, null, postedAt, lines);
    }

    private boolean withdrawalPaymentWasSubmitted(Long requestId) {
        return jdbc.queryForObject("""
                select count(*) from wallet_withdrawal_requests
                where id=? and completion_submitted_at is not null
                """, Long.class, requestId) > 0;
    }

    private Long ticketSessionId(Long ticketId) {
        List<Long> sessionIds = jdbc.query("select session_id from bingo_tickets where id=?",
                (result, rowNumber) -> result.getLong(1), ticketId);
        if (sessionIds.isEmpty()) throw new MappingException("ticket #" + ticketId + " has no session evidence");
        return sessionIds.getFirst();
    }

    private Long rewardAwardedBy(Long grantId) {
        List<Long> actorIds = jdbc.query("select awarded_by_user_id from signup_reward_grants where id=?",
                (result, rowNumber) -> nullableLong(result, "awarded_by_user_id"), grantId);
        if (actorIds.isEmpty()) throw new MappingException("reward grant #" + grantId + " is missing");
        return actorIds.getFirst();
    }

    private boolean hasPrizeWalletTransaction(Long entitlementId) {
        return jdbc.queryForObject("""
                select count(*) from wallet_transactions
                where reference_type='BINGO_PRIZE' and reference_id=? and transaction_type='PRIZE_CREDIT'
                """, Long.class, entitlementId) > 0;
    }

    private long countWalletMismatches() {
        Long count = jdbc.queryForObject("""
                select count(*) from wallets w
                left join (
                    select wallet_owner_id, currency,
                           sum(case when account_code='PLAYER_WALLET_LIABILITY'
                               then credit_amount-debit_amount else 0 end) as transferable,
                           sum(case when account_code='PLAYER_PROMOTIONAL_WALLET_LIABILITY'
                               then credit_amount-debit_amount else 0 end) as promotional
                    from financial_ledger_journal_lines
                    where wallet_owner_id is not null
                    group by wallet_owner_id, currency
                ) ledger_balance on ledger_balance.wallet_owner_id=w.owner_id
                    and ledger_balance.currency=w.currency
                where w.available_balance<>coalesce(ledger_balance.transferable, 0.00)
                   or w.promotional_balance<>coalesce(ledger_balance.promotional, 0.00)
                """, Long.class);
        return count == null ? 0 : count;
    }

    private void requireReference(String actualType, String expectedType, Long referenceId) {
        if (!expectedType.equals(actualType) || referenceId == null) {
            throw new MappingException("expected reference " + expectedType + " with an ID");
        }
    }

    private String sourceKey(String sourceType, String sourceId, String eventType) {
        return sourceType + "|" + sourceId + "|" + eventType;
    }

    private LegacyWalletTransaction mapWalletTransaction(ResultSet result, int rowNumber) throws SQLException {
        return new LegacyWalletTransaction(
                result.getLong("id"), result.getLong("owner_id"), result.getString("operation_id"),
                result.getString("transaction_type"), result.getBigDecimal("amount"),
                result.getBigDecimal("transferable_balance_before"), result.getBigDecimal("transferable_balance_after"),
                result.getBigDecimal("promotional_balance_before"), result.getBigDecimal("promotional_balance_after"),
                result.getString("currency"), result.getString("reference_type"),
                nullableLong(result, "reference_id"), result.getString("note"),
                result.getTimestamp("created_at").toInstant(), nullableLong(result, "session_id"),
                nullableLong(result, "transfer_sender_id"), nullableLong(result, "transfer_recipient_id"),
                result.getString("transfer_status"), nullableLong(result, "prize_entitlement_id"));
    }

    private static Long nullableLong(ResultSet result, String column) throws SQLException {
        long value = result.getLong(column);
        return result.wasNull() ? null : value;
    }

    private static Instant instant(ResultSet result, String column) throws SQLException {
        Timestamp value = result.getTimestamp(column);
        return value == null ? null : value.toInstant();
    }

    private static final class Counters {
        private int scanned;
        private int planned;
        private int posted;
        private int alreadyPosted;
        private int exceptionCount;
        private final List<String> exceptions = new ArrayList<>();

        private void recordException(String message) {
            exceptionCount++;
            if (exceptions.size() < MAX_REPORTED_EXCEPTIONS) exceptions.add(message);
        }
    }

    private record LegacyWalletTransaction(
            Long id,
            Long ownerId,
            String operationId,
            String type,
            BigDecimal amount,
            BigDecimal cashBefore,
            BigDecimal cashAfter,
            BigDecimal promotionalBefore,
            BigDecimal promotionalAfter,
            String currency,
            String referenceType,
            Long referenceId,
            String note,
            Instant createdAt,
            Long sessionId,
            Long transferSenderId,
            Long transferRecipientId,
            String transferStatus,
            Long prizeEntitlementId) {
    }

    private record WithdrawalStage(
            Long id,
            BigDecimal amount,
            String currency,
            String status,
            Instant completionSubmittedAt,
            Long completionMakerUserId,
            Long reviewedByUserId,
            Instant reviewedAt) {
    }

    private static final class MappingException extends RuntimeException {
        private MappingException(String message) {
            super(message);
        }
    }
}
