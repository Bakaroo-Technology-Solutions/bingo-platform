package com.bakaroo.bingo.backend.feature.accounting.service;

import com.bakaroo.bingo.backend.common.exception.BadRequestException;
import com.bakaroo.bingo.backend.common.exception.ConflictException;
import com.bakaroo.bingo.backend.feature.accounting.dto.FinancialLedgerBackfillReport;
import com.bakaroo.bingo.backend.feature.accounting.dto.FinancialLedgerBackfillAssessment;
import com.bakaroo.bingo.backend.feature.accounting.dto.FinancialLedgerBackfillPlanResponse;
import com.bakaroo.bingo.backend.feature.game.entity.PrizeEntitlement;
import com.bakaroo.bingo.backend.feature.game.entity.PrizeEntitlementStatus;
import com.bakaroo.bingo.backend.feature.game.entity.WinClaim;
import com.bakaroo.bingo.backend.feature.game.entity.WinClaimStatus;
import com.bakaroo.bingo.backend.feature.game.repository.PrizeEntitlementRepository;
import com.bakaroo.bingo.backend.feature.game.repository.WinClaimRepository;
import com.bakaroo.bingo.backend.feature.game.service.GameWinnerService;
import com.bakaroo.bingo.backend.feature.audit.service.AuditLogService;
import com.bakaroo.bingo.backend.feature.user.entity.User;
import com.bakaroo.bingo.backend.feature.auth.permission.StaffPermission;
import com.bakaroo.bingo.backend.feature.auth.service.BingoUserPrincipal;
import com.bakaroo.bingo.backend.feature.auth.service.TransactionalStaffAuthorizationService;
import com.bakaroo.bingo.backend.feature.wallet.entity.WalletTransactionType;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.HashMap;
import java.util.Map;
import java.util.List;
import java.util.Set;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.security.access.prepost.PreAuthorize;

@Service
public class FinancialLedgerBackfillService {
    private static final int MAX_REPORTED_EXCEPTIONS = 100;

    private final JdbcTemplate jdbc;
    private final FinancialLedgerService ledger;
    private final PrizeEntitlementRepository entitlements;
    private final WinClaimRepository claims;
    private final GameWinnerService winners;
    private final boolean backfillEnabled;
    private final AuditLogService audit;
    private final ObjectMapper objectMapper;
    private final TransactionalStaffAuthorizationService staffAuthorization;

    public FinancialLedgerBackfillService(JdbcTemplate jdbc, FinancialLedgerService ledger,
            PrizeEntitlementRepository entitlements, WinClaimRepository claims, GameWinnerService winners,
            AuditLogService audit, ObjectMapper objectMapper,
            TransactionalStaffAuthorizationService staffAuthorization,
            @Value("${app.accounting.backfill-enabled:false}") boolean backfillEnabled) {
        this.jdbc = jdbc;
        this.ledger = ledger;
        this.entitlements = entitlements;
        this.claims = claims;
        this.winners = winners;
        this.backfillEnabled = backfillEnabled;
        this.audit = audit;
        this.objectMapper = objectMapper;
        this.staffAuthorization = staffAuthorization;
    }

    @Transactional(readOnly = true)
    @PreAuthorize("hasAuthority('FINANCE_LEDGER_BACKFILL_PREVIEW')")
    public FinancialLedgerBackfillReport dryRun() {
        return run(true);
    }

    @Transactional
    @PreAuthorize("hasAuthority('FINANCE_LEDGER_BACKFILL_PREPARE')")
    public FinancialLedgerBackfillPlanResponse createPlan(User previewer) {
        requireAuthorizedFinanceUser(previewer, StaffPermission.FINANCE_LEDGER_BACKFILL_PREPARE);
        requireAuthorizedFinanceUser(previewer, StaffPermission.FINANCE_LEDGER_BACKFILL_PREVIEW);
        Instant cutoff = Instant.now().truncatedTo(java.time.temporal.ChronoUnit.MICROS);
        FinancialLedgerBackfillReport report = run(true, cutoff);
        String id = java.util.UUID.randomUUID().toString();
        List<String> candidates = report.journalAssessments().stream()
                .map(a -> a.sourceType() + "|" + a.sourceId() + "|" + a.eventType()).toList();
        String candidateJson = writeJson(candidates);
        String validationJson = writeJson(report);
        jdbc.update("""
                insert into financial_ledger_backfill_plans
                    (id, plan_version, selected_scope, source_cutoff, candidate_identities_json,
                     validation_results_json, source_fingerprint, status, previewed_by_user_id, created_at)
                values (?, 1, 'ALL_SOURCES_CREATED_ON_OR_BEFORE_CUTOFF', ?, ?, ?, ?, 'PREVIEWED', ?, ?)
                """, id, Timestamp.from(cutoff), candidateJson, validationJson, evidenceFingerprint(cutoff),
                previewer.getId(), Timestamp.from(Instant.now()));
        return new FinancialLedgerBackfillPlanResponse(id, 1, "ALL_SOURCES_CREATED_ON_OR_BEFORE_CUTOFF",
                cutoff, "PREVIEWED", candidates, report, previewer.getId(), null, null, null,
                null, null, null, List.of());
    }

    @Transactional
    @PreAuthorize("hasAuthority('FINANCE_LEDGER_BACKFILL_APPROVE')")
    public FinancialLedgerBackfillPlanResponse approvePlan(String planId, User approver, String evidenceReference) {
        requireAuthorizedFinanceUser(approver, StaffPermission.FINANCE_LEDGER_BACKFILL_APPROVE);
        BackfillPlan plan = readPlanForUpdate(planId);
        if (plan.status().equals("APPROVED") || plan.status().equals("APPLIED")) {
            if (evidenceReference == null
                    || !plan.evidenceReference().equals(evidenceReference.trim())) {
                throw new ConflictException("LEDGER_BACKFILL_APPROVAL_CONFLICT",
                        "This backfill plan was already approved with different reconciliation evidence");
            }
            return toResponse(plan);
        }
        if (!"PREVIEWED".equals(plan.status())) {
            throw new ConflictException("LEDGER_BACKFILL_PLAN_NOT_APPROVABLE", "Only a previewed backfill plan can be approved");
        }
        if (plan.previewerId().equals(approver.getId())) {
            throw new ConflictException("LEDGER_BACKFILL_SEPARATION_OF_DUTIES_REQUIRED",
                    "The preview maker and finance approver must be different users");
        }
        if (evidenceReference == null || evidenceReference.isBlank()) {
            throw new BadRequestException("LEDGER_BACKFILL_EVIDENCE_REQUIRED",
                    "A reconciliation evidence reference is required for approval");
        }
        Instant now = Instant.now();
        jdbc.update("""
                update financial_ledger_backfill_plans set status='APPROVED', approver_user_id=?,
                    approved_at=?, reconciliation_evidence_reference=? where id=? and status='PREVIEWED'
                """, approver.getId(), Timestamp.from(now), evidenceReference.trim(), plan.id());
        return toResponse(readPlan(plan.id()));
    }

    @Transactional
    @PreAuthorize("hasAuthority('FINANCE_LEDGER_BACKFILL_EXECUTE')")
    public FinancialLedgerBackfillPlanResponse applyApprovedPlan(String planId, User executor) {
        if (!backfillEnabled) {
            throw new ConflictException("LEDGER_BACKFILL_DISABLED",
                    "Ledger backfill requires the explicit accounting backfill feature gate");
        }
        requireAuthorizedFinanceUser(executor, StaffPermission.FINANCE_LEDGER_BACKFILL_EXECUTE);
        jdbc.queryForObject("select id from financial_ledger_backfill_mutex where id=1 for update", Integer.class);
        BackfillPlan plan = readPlanForUpdate(planId);
        if ("APPLIED".equals(plan.status())) return toResponse(plan);
        if (!"APPROVED".equals(plan.status()) || plan.approverId() == null || plan.approvedAt() == null
                || plan.evidenceReference() == null) {
            throw new ConflictException("LEDGER_BACKFILL_APPROVAL_REQUIRED",
                    "An approved immutable preview plan and reconciliation evidence are required");
        }
        if (plan.approverId().equals(executor.getId())) {
            throw new ConflictException("LEDGER_BACKFILL_SEPARATION_OF_DUTIES_REQUIRED",
                    "The finance approver and backfill executor must be different users");
        }
        if (plan.previewerId().equals(executor.getId())) {
            throw new ConflictException("LEDGER_BACKFILL_SEPARATION_OF_DUTIES_REQUIRED",
                    "The backfill preparer and executor must be different users");
        }
        Instant cutoff = plan.sourceCutoff();
        if (!plan.fingerprint().equals(evidenceFingerprint(cutoff))) {
            throw new ConflictException("LEDGER_BACKFILL_PLAN_STALE",
                    "Source evidence or existing journals changed after approval; create a new preview plan");
        }
        FinancialLedgerBackfillReport preview = run(true, cutoff);
        List<String> currentCandidates = preview.journalAssessments().stream()
                .map(a -> a.sourceType() + "|" + a.sourceId() + "|" + a.eventType()).toList();
        if (!plan.candidateIdentities().equals(currentCandidates)
                || !plan.validationJson().equals(writeJson(preview))) {
            throw new ConflictException("LEDGER_BACKFILL_PLAN_STALE",
                    "Backfill candidates or validation results changed after approval");
        }
        if (preview.journalConflicts() > 0 || preview.candidatesWithInsufficientEvidence() > 0) {
            throw unresolvedCandidates(preview);
        }
        FinancialLedgerBackfillReport applied = run(false, cutoff);
        if (applied.journalConflicts() > 0 || applied.candidatesWithInsufficientEvidence() > 0) {
            throw unresolvedCandidates(applied);
        }
        List<Long> journalIds = resultingJournalIds(applied);
        Instant completedAt = Instant.now();
        Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.put("planId", plan.id());
        metadata.put("planVersion", plan.version());
        metadata.put("scope", plan.scope());
        metadata.put("sourceCutoff", plan.sourceCutoff());
        metadata.put("approverUserId", plan.approverId());
        metadata.put("executorUserId", executor.getId());
        metadata.put("approvalTimestamp", plan.approvedAt());
        metadata.put("reconciliationEvidenceReference", plan.evidenceReference());
        metadata.put("outcome", "APPLIED");
        metadata.put("resultingJournalIds", journalIds);
        audit.record(executor, "FINANCIAL_LEDGER_BACKFILL_APPLIED", "FINANCIAL_LEDGER_BACKFILL_PLAN",
                null, plan.evidenceReference(), plan.id(), metadata);
        jdbc.update("""
                update financial_ledger_backfill_plans set status='APPLIED', executor_user_id=?, executed_at=?,
                    outcome='APPLIED', resulting_journal_ids_json=?, result_report_json=? where id=? and status='APPROVED'
                """, executor.getId(), Timestamp.from(completedAt), writeJson(journalIds), writeJson(applied), plan.id());
        return new FinancialLedgerBackfillPlanResponse(plan.id(), plan.version(), plan.scope(), cutoff, "APPLIED",
                plan.candidateIdentities(), applied, plan.previewerId(), plan.approverId(), plan.approvedAt(),
                plan.evidenceReference(), executor.getId(), completedAt, "APPLIED", journalIds);
    }

    private void requireAuthorizedFinanceUser(User user, StaffPermission permission) {
        if (user == null || !user.isActive()
                || !user.hasStaffPermission(permission)) {
            throw new ConflictException("FINANCE_LEDGER_BACKFILL_PERMISSION_REQUIRED",
                    "An active staff account with the required ledger backfill permission is required");
        }
        staffAuthorization.requireCurrentPermission(new BingoUserPrincipal(user), permission.name());
    }

    private BackfillPlan readPlanForUpdate(String id) {
        return jdbc.query("""
                select id, plan_version, selected_scope, source_cutoff, candidate_identities_json,
                       validation_results_json, source_fingerprint, status, previewed_by_user_id,
                       approver_user_id, approved_at, reconciliation_evidence_reference, executor_user_id,
                       executed_at, outcome, resulting_journal_ids_json, result_report_json
                from financial_ledger_backfill_plans where id=? for update
                """, this::mapPlan, id).stream().findFirst().orElseThrow(() ->
                new BadRequestException("LEDGER_BACKFILL_PLAN_NOT_FOUND", "Backfill plan was not found"));
    }

    private BackfillPlan readPlan(String id) {
        return jdbc.query("""
                select id, plan_version, selected_scope, source_cutoff, candidate_identities_json,
                       validation_results_json, source_fingerprint, status, previewed_by_user_id,
                       approver_user_id, approved_at, reconciliation_evidence_reference, executor_user_id,
                       executed_at, outcome, resulting_journal_ids_json, result_report_json
                from financial_ledger_backfill_plans where id=?
                """, this::mapPlan, id).stream().findFirst().orElseThrow(() ->
                new BadRequestException("LEDGER_BACKFILL_PLAN_NOT_FOUND", "Backfill plan was not found"));
    }

    private BackfillPlan mapPlan(ResultSet result, int row) throws SQLException {
        return new BackfillPlan(result.getString("id"), result.getInt("plan_version"),
                result.getString("selected_scope"), result.getTimestamp("source_cutoff").toInstant(),
                readJson(result.getString("candidate_identities_json"), new TypeReference<List<String>>() {}),
                result.getString("validation_results_json"), result.getString("source_fingerprint"),
                result.getString("status"), result.getLong("previewed_by_user_id"),
                nullableLong(result, "approver_user_id"), instant(result, "approved_at"),
                result.getString("reconciliation_evidence_reference"), nullableLong(result, "executor_user_id"),
                instant(result, "executed_at"), result.getString("outcome"),
                result.getString("resulting_journal_ids_json") == null ? List.of()
                        : readJson(result.getString("resulting_journal_ids_json"), new TypeReference<List<Long>>() {}),
                result.getString("result_report_json"));
    }

    private FinancialLedgerBackfillPlanResponse toResponse(BackfillPlan plan) {
        FinancialLedgerBackfillReport report = readJson(plan.resultReportJson() == null
                ? plan.validationJson() : plan.resultReportJson(), new TypeReference<>() {});
        return new FinancialLedgerBackfillPlanResponse(plan.id(), plan.version(), plan.scope(), plan.sourceCutoff(),
                plan.status(), plan.candidateIdentities(), report, plan.previewerId(), plan.approverId(),
                plan.approvedAt(), plan.evidenceReference(), plan.executorId(), plan.executedAt(), plan.outcome(),
                plan.resultJournalIds());
    }

    private List<Long> resultingJournalIds(FinancialLedgerBackfillReport report) {
        List<Long> ids = new ArrayList<>();
        for (FinancialLedgerBackfillAssessment candidate : report.journalAssessments()) {
            List<Long> matches = jdbc.query("""
                    select id from financial_ledger_journals
                    where (source_type=? and source_id=? and event_type=?)
                       or reversal_of_journal_id=(select id from financial_ledger_journals
                           where source_type=? and source_id=? and event_type=? limit 1)
                    order by id
                    """, (result, row) -> result.getLong(1), candidate.sourceType(), candidate.sourceId(),
                    candidate.eventType(), candidate.sourceType(), candidate.sourceId(), candidate.eventType());
            ids.addAll(matches);
        }
        return ids.stream().distinct().sorted().toList();
    }

    private String evidenceFingerprint(Instant cutoff) {
        Timestamp at = Timestamp.from(cutoff);
        List<Object> snapshot = new ArrayList<>();
        for (String query : List.of(
                "select * from wallet_transactions where created_at<=? order by id",
                "select * from wallet_transfers where created_at<=? order by id",
                "select * from bingo_tickets where purchased_at<=? order by id",
                "select * from bingo_sessions where created_at<=? order by id",
                "select * from bingo_prize_entitlements where created_at<=? order by id",
                "select * from bingo_win_claims where created_at<=? order by id",
                "select * from wallet_withdrawal_requests where created_at<=? order by id",
                "select * from signup_reward_grants where awarded_at<=? order by id",
                "select * from wallet_adjustment_requests where submitted_at<=? order by id")) {
            snapshot.add(jdbc.queryForList(query, at));
        }
        snapshot.add(jdbc.queryForList("""
                select j.*, l.line_number, l.account_code, l.wallet_owner_id, l.debit_amount, l.credit_amount, l.currency
                from financial_ledger_journals j left join financial_ledger_journal_lines l on l.journal_id=j.id
                where j.posted_at<=? order by j.id, l.line_number
                """, at));
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(writeJson(snapshot).getBytes(java.nio.charset.StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (java.security.NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is unavailable", exception);
        }
    }

    private String writeJson(Object value) {
        try { return objectMapper.writeValueAsString(value); }
        catch (com.fasterxml.jackson.core.JsonProcessingException exception) {
            throw new IllegalStateException("Unable to serialize ledger backfill plan", exception);
        }
    }

    private <T> T readJson(String json, TypeReference<T> type) {
        try { return objectMapper.readValue(json, type); }
        catch (Exception exception) { throw new IllegalStateException("Unable to read ledger backfill plan", exception); }
    }

    private record BackfillPlan(String id, int version, String scope, Instant sourceCutoff,
            List<String> candidateIdentities, String validationJson, String fingerprint, String status,
            Long previewerId, Long approverId, Instant approvedAt, String evidenceReference, Long executorId,
            Instant executedAt, String outcome, List<Long> resultJournalIds, String resultReportJson) { }

    private ConflictException unresolvedCandidates(FinancialLedgerBackfillReport report) {
        return new ConflictException("LEDGER_BACKFILL_UNRESOLVED_CANDIDATES",
                "Ledger backfill stopped because the selected scope contains "
                        + report.journalConflicts() + " conflicting journals and "
                        + report.candidatesWithInsufficientEvidence() + " candidates with insufficient evidence");
    }

    private FinancialLedgerBackfillReport run(boolean dryRun) {
        return run(dryRun, null);
    }

    private FinancialLedgerBackfillReport run(boolean dryRun, Instant cutoff) {
        Counters counters = new Counters();
        Set<String> plannedSources = new HashSet<>();
        Map<String, FinancialLedgerPosting> plannedPostings = new HashMap<>();
        List<LegacyWalletTransaction> transactions = readWalletTransactions(cutoff);
        Map<Long, List<LegacyWalletTransaction>> transactionsByReference = new HashMap<>();
        for (LegacyWalletTransaction transaction : transactions) {
            if (transaction.referenceId() != null) transactionsByReference
                    .computeIfAbsent(transaction.referenceId(), ignored -> new ArrayList<>()).add(transaction);
        }
        Map<Long, PrizeEntitlement> entitlementById = new HashMap<>();
        List<PrizeEntitlement> entitlementRows = entitlements.findAll().stream()
                .filter(row -> cutoff == null || !row.getCreatedAt().isAfter(cutoff)).toList();
        for (PrizeEntitlement entitlement : entitlementRows) entitlementById.put(entitlement.getId(), entitlement);
        counters.scanned = transactions.size();

        for (LegacyWalletTransaction transaction : transactions) {
            try {
                processWalletTransaction(transaction, dryRun, plannedSources, plannedPostings, counters, transactionsByReference,
                        entitlementById);
            } catch (MappingException exception) {
                counters.recordEvidenceGap("WALLET_TRANSACTION", transaction.id().toString(), transaction.type(),
                        "wallet transaction #" + transaction.id() + ": " + exception.getMessage());
            }
        }

        for (WithdrawalStage withdrawal : readWithdrawalStages(cutoff)) {
            if (withdrawal.completionSubmittedAt() == null) {
                if ("COMPLETED".equals(withdrawal.status()) || "COMPLETION_PENDING".equals(withdrawal.status())
                        || ("REJECTED".equals(withdrawal.status()) && withdrawal.completionMakerUserId() != null)) {
                    counters.recordEvidenceGap("WALLET_WITHDRAWAL", withdrawal.id().toString(),
                            "WITHDRAWAL_PAYMENT_SUBMITTED", "withdrawal #" + withdrawal.id()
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
                    withdrawal.completionMakerUserId() == null,
                    withdrawal.completionMakerUserId(),
                    null,
                    withdrawal.completionSubmittedAt(),
                    List.of(
                            FinancialLedgerLine.debit("WITHDRAWAL_PAYABLE", null, withdrawal.amount()),
                            FinancialLedgerLine.credit("WITHDRAWAL_SUSPENSE", null, withdrawal.amount()))),
                    dryRun, plannedSources, plannedPostings, counters);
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
                        dryRun, plannedSources, plannedPostings, counters);
            }
        }

        for (PrizeEntitlement entitlement : entitlementRows) {
            postPrizeEntitlement(entitlement, dryRun, plannedSources, plannedPostings, counters, transactionsByReference);
        }

        for (WinClaim claim : claims.findAll().stream()
                .filter(row -> cutoff == null || !row.getCreatedAt().isAfter(cutoff)).toList()) {
            if (claim.getStatus() != WinClaimStatus.REJECTED || !claim.isServerValidationPassed()
                    || claim.getEntitlement() != null) {
                continue;
            }
            BigDecimal amount = winners.share(claim);
            if (amount.signum() <= 0) {
                counters.recordEvidenceGap("WIN_CLAIM", claim.getId().toString(), "VALID_CLAIM_REJECTED",
                        "valid rejected claim #" + claim.getId() + " has no positive authoritative prize amount");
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
                    dryRun, plannedSources, plannedPostings, counters);
        }

        return new FinancialLedgerBackfillReport(
                dryRun,
                counters.scanned,
                counters.planned,
                counters.posted,
                counters.alreadyPosted,
                countWalletMismatches(),
                List.copyOf(counters.exceptions),
                counters.exceptionCount > counters.exceptions.size(),
                counters.assessed,
                counters.matched,
                counters.conflicting,
                counters.insufficientEvidence,
                List.copyOf(counters.assessments),
                counters.assessmentCount > counters.assessments.size());
    }

    private void processWalletTransaction(LegacyWalletTransaction transaction, boolean dryRun,
            Set<String> plannedSources, Map<String, FinancialLedgerPosting> plannedPostings, Counters counters,
            Map<Long, List<LegacyWalletTransaction>> transactionsByReference,
            Map<Long, PrizeEntitlement> entitlementById) {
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
                        dryRun, plannedSources, plannedPostings, counters);
            }
            case WALLET_WITHDRAWAL_DEBIT -> {
                requireReference(referenceType, "WALLET_WITHDRAWAL", referenceId);
                post(posting("WALLET_WITHDRAWAL", referenceId, "WITHDRAWAL_REQUEST", transaction.operationId(),
                        "WITHDRAWAL-" + referenceId + "-WITHDRAWAL_REQUEST", transaction.currency(),
                        "Withdrawal request submitted", false, transaction.createdAt(), List.of(
                                FinancialLedgerLine.debit("PLAYER_WALLET_LIABILITY", transaction.ownerId(),
                                        transaction.amount()),
                                FinancialLedgerLine.credit("WITHDRAWAL_PAYABLE", null, transaction.amount()))),
                        dryRun, plannedSources, plannedPostings, counters);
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
                        dryRun, plannedSources, plannedPostings, counters);
            }
            case TICKET_PURCHASE_DEBIT -> postTicketSale(transaction, referenceType, referenceId,
                        dryRun, plannedSources, plannedPostings, counters);
            case TICKET_REFUND_CREDIT -> {
                requireReference(referenceType, "CANCELLED_TICKET", referenceId);
                validateTicketRefund(transaction, transactionsByReference.getOrDefault(referenceId, List.of()),
                        plannedPostings);
                if (ledger.hasSourceEvent("BINGO_TICKET", referenceId.toString(), "TICKET_SALE")
                        || plannedPostings.containsKey(sourceKey("BINGO_TICKET", referenceId.toString(), "TICKET_SALE"))) {
                    reverse("BINGO_TICKET", referenceId.toString(), "TICKET_SALE",
                            "Cancelled session #" + ticketSessionId(referenceId) + " ticket #" + referenceId + " refund",
                            transaction.createdAt(), dryRun, plannedSources, plannedPostings, counters);
                }
            }
            case WALLET_TRANSFER_DEBIT -> postTransfer(transaction, referenceType, referenceId,
                    dryRun, plannedSources, plannedPostings, counters, transactionsByReference.getOrDefault(referenceId, List.of()));
            case WALLET_TRANSFER_CREDIT -> {
                requireReference(referenceType, "WALLET_TRANSFER", referenceId);
                validateTransfer(transaction, transactionsByReference.getOrDefault(referenceId, List.of()));
            }
            case SIGNUP_REWARD_CREDIT, PROMOTIONAL_REWARD_CREDIT -> postPromotionalReward(transaction, type,
                    referenceType, referenceId, dryRun, plannedSources, plannedPostings, counters);
            case WALLET_ADJUSTMENT -> postWalletAdjustment(transaction, referenceType, referenceId,
                        dryRun, plannedSources, plannedPostings, counters);
            case PRIZE_CREDIT -> {
                requireReference(referenceType, "BINGO_PRIZE", referenceId);
                validatePrizeCredit(transaction, entitlementById.get(referenceId),
                        transactionsByReference.getOrDefault(referenceId, List.of()));
            }
        }
    }

    void validatePrizeCredit(LegacyWalletTransaction transaction, PrizeEntitlement entitlement,
            List<LegacyWalletTransaction> related) {
        Long entitlementId = transaction.referenceId();
        List<LegacyWalletTransaction> credits = related.stream()
                .filter(row -> "PRIZE_CREDIT".equals(row.type())
                        && "BINGO_PRIZE".equals(row.referenceType())).toList();
        if (entitlement == null || entitlement.getStatus() != PrizeEntitlementStatus.SETTLED
                || credits.size() != 1 || !entitlementId.equals(transaction.prizeEntitlementId())) {
            throw new MappingException("prize entitlement #" + entitlementId
                    + " requires exactly one settled PRIZE_CREDIT; found transaction IDs " + ids(credits));
        }
        if (entitlement.getClaimant() == null || !entitlement.getClaimant().getId().equals(transaction.ownerId())
                || entitlement.getPrizeAmount().compareTo(transaction.amount()) != 0
                || !entitlement.getCurrency().equals(transaction.currency())) {
            throw new MappingException("prize entitlement #" + entitlementId + " and wallet transaction #"
                    + transaction.id() + " disagree on claimant owner, exact amount, or currency");
        }
    }

    private void postTicketSale(LegacyWalletTransaction transaction, String referenceType, Long ticketId,
            boolean dryRun, Set<String> plannedSources, Map<String, FinancialLedgerPosting> plannedPostings,
            Counters counters) {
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
                false, transaction.createdAt(), lines, transaction.ownerId()), dryRun, plannedSources, plannedPostings, counters);
    }

    private void postTransfer(LegacyWalletTransaction transaction, String referenceType, Long transferId,
            boolean dryRun, Set<String> plannedSources, Map<String, FinancialLedgerPosting> plannedPostings, Counters counters,
            List<LegacyWalletTransaction> related) {
        requireReference(referenceType, "WALLET_TRANSFER", transferId);
        validateTransfer(transaction, related);
        post(posting("WALLET_TRANSFER", transferId, "TRANSFER_COMPLETED", transaction.operationId(),
                "WALLET-TRANSFER-" + transferId, transaction.currency(), "Player wallet transfer", false,
                transaction.createdAt(), List.of(
                        FinancialLedgerLine.debit("PLAYER_WALLET_LIABILITY", transaction.transferSenderId(),
                                transaction.amount()),
                        FinancialLedgerLine.credit("PLAYER_WALLET_LIABILITY", transaction.transferRecipientId(),
                                transaction.amount()))),
                        dryRun, plannedSources, plannedPostings, counters);
    }

    void validateTransfer(LegacyWalletTransaction transaction, List<LegacyWalletTransaction> related) {
        Long transferId = transaction.referenceId();
        List<LegacyWalletTransaction> debits = related.stream()
                .filter(row -> "WALLET_TRANSFER_DEBIT".equals(row.type())).toList();
        List<LegacyWalletTransaction> credits = related.stream()
                .filter(row -> "WALLET_TRANSFER_CREDIT".equals(row.type())).toList();
        if (!"COMPLETED".equals(transaction.transferStatus()) || debits.size() != 1 || credits.size() != 1) {
            throw new MappingException("transfer #" + transferId + " requires one completed transfer record, "
                    + "one sender debit and one recipient credit; found debits=" + debits.size()
                    + " credits=" + credits.size());
        }
        LegacyWalletTransaction debit = debits.getFirst();
        LegacyWalletTransaction credit = credits.getFirst();
        if (!"WALLET_TRANSFER".equals(debit.referenceType()) || !transferId.equals(debit.referenceId())
                || !"WALLET_TRANSFER".equals(credit.referenceType()) || !transferId.equals(credit.referenceId())
                || transaction.transferSenderId() == null || transaction.transferRecipientId() == null
                || !transaction.transferSenderId().equals(debit.ownerId())
                || !transaction.transferRecipientId().equals(credit.ownerId())
                || !transaction.transferSenderId().equals(debit.transferSenderId())
                || !transaction.transferRecipientId().equals(debit.transferRecipientId())
                || debit.amount().compareTo(credit.amount()) != 0
                || debit.amount().compareTo(transaction.transferAmount()) != 0
                || !debit.currency().equals(credit.currency()) || !debit.currency().equals(transaction.transferCurrency())
                || !java.util.Objects.equals(debit.operationId(), transaction.transferOperationId())
                || !java.util.Objects.equals(credit.operationId(), transaction.transferOperationId())) {
            throw new MappingException("transfer #" + transferId
                    + " has inconsistent source reference, owners, amount, currency, or operation evidence"
                    + " (wallet transaction IDs " + debit.id() + "," + credit.id() + ")");
        }
    }

    void validateTicketRefund(LegacyWalletTransaction refund, List<LegacyWalletTransaction> related) {
        validateTicketRefund(refund, related, Map.of());
    }

    void validateTicketRefundWithPlannedSale(LegacyWalletTransaction refund,
            List<LegacyWalletTransaction> related, FinancialLedgerPosting plannedSale) {
        validateTicketRefund(refund, related,
                Map.of(sourceKey(plannedSale.sourceType(), plannedSale.sourceId(), plannedSale.eventType()), plannedSale));
    }

    private void validateTicketRefund(LegacyWalletTransaction refund, List<LegacyWalletTransaction> related,
            Map<String, FinancialLedgerPosting> plannedPostings) {
        Long ticketId = refund.referenceId();
        List<LegacyWalletTransaction> purchases = related.stream()
                .filter(row -> "TICKET_PURCHASE_DEBIT".equals(row.type())
                        && "BINGO_TICKET".equals(row.referenceType())).toList();
        List<LegacyWalletTransaction> refunds = related.stream()
                .filter(row -> "TICKET_REFUND_CREDIT".equals(row.type())
                        && "CANCELLED_TICKET".equals(row.referenceType())).toList();
        if (purchases.size() != 1 || refunds.size() != 1) {
            throw new MappingException("ticket #" + ticketId + " requires exactly one purchase and one refund; found "
                    + "purchases=" + purchases.size() + " refunds=" + refunds.size()
                    + " (wallet transaction IDs " + ids(purchases) + "," + ids(refunds) + ")");
        }
        LegacyWalletTransaction purchase = purchases.getFirst();
        BigDecimal purchaseCash = purchase.cashBefore() == null || purchase.cashAfter() == null ? null
                : purchase.cashBefore().subtract(purchase.cashAfter());
        BigDecimal purchasePromo = purchase.promotionalBefore() == null || purchase.promotionalAfter() == null ? null
                : purchase.promotionalBefore().subtract(purchase.promotionalAfter());
        BigDecimal refundCash = refund.cashBefore() == null || refund.cashAfter() == null ? null
                : refund.cashAfter().subtract(refund.cashBefore());
        BigDecimal refundPromo = refund.promotionalBefore() == null || refund.promotionalAfter() == null ? null
                : refund.promotionalAfter().subtract(refund.promotionalBefore());
        if (!purchase.ownerId().equals(refund.ownerId()) || !purchase.currency().equals(refund.currency())
                || purchase.amount().compareTo(refund.amount()) != 0
                || purchaseCash == null || purchasePromo == null || refundCash == null || refundPromo == null
                || purchaseCash.signum() < 0 || purchasePromo.signum() < 0
                || refundCash.compareTo(purchaseCash) != 0 || refundPromo.compareTo(purchasePromo) != 0
                || refundCash.add(refundPromo).compareTo(refund.amount()) != 0
                || purchaseCash.add(purchasePromo).compareTo(purchase.amount()) != 0
                || refund.ticketPrice() == null || purchase.amount().compareTo(refund.ticketPrice()) != 0
                || !purchase.currency().equals(refund.sessionCurrency())
                || purchase.sessionId() == null || refund.sessionId() == null
                || !purchase.sessionId().equals(refund.sessionId())) {
            throw new MappingException("ticket #" + ticketId + " refund transaction #" + refund.id()
                    + " does not match purchase transaction #" + purchase.id()
                    + " owner, currency, total price, or transferable/promotional split");
        }
        List<FinancialLedgerLine> saleLines = new ArrayList<>();
        if (purchaseCash.signum() > 0) saleLines.add(FinancialLedgerLine.debit(
                "PLAYER_WALLET_LIABILITY", purchase.ownerId(), purchaseCash));
        if (purchasePromo.signum() > 0) saleLines.add(FinancialLedgerLine.debit(
                "PLAYER_PROMOTIONAL_WALLET_LIABILITY", purchase.ownerId(), purchasePromo));
        saleLines.add(FinancialLedgerLine.credit("TICKET_SALES_REVENUE", null, purchase.amount()));
        FinancialLedgerPosting expectedSale = posting("BINGO_TICKET", ticketId, "TICKET_SALE",
                purchase.operationId(), "TICKET-SALE-" + ticketId,
                purchase.currency(), "Ticket sale for session #" + purchase.sessionId() + " ticket #" + ticketId,
                false, purchase.createdAt(), saleLines, purchase.ownerId());
        String saleKey = sourceKey("BINGO_TICKET", ticketId.toString(), "TICKET_SALE");
        JournalAssessment saleAssessment = ledger.assess(expectedSale);
        if (saleAssessment.status() == JournalAssessment.Status.MISSING) {
            if (plannedPostings.containsKey(saleKey)) {
                if (!samePosting(plannedPostings.get(saleKey), expectedSale)) {
                    throw new MappingException("ticket #" + ticketId + " has conflicting purchases for one sale journal");
                }
                return;
            }
            plannedPostings.put(saleKey, expectedSale);
            return;
        }
        if (saleAssessment.status() != JournalAssessment.Status.MATCHED) {
            throw new MappingException("ticket #" + ticketId + " original sale journal for wallet transaction #"
                    + purchase.id() + " is " + saleAssessment.status() + ": "
                    + String.join(", ", saleAssessment.mismatchReasons()));
        }
    }

    private boolean samePosting(FinancialLedgerPosting left, FinancialLedgerPosting right) {
        return left.sourceType().equals(right.sourceType()) && left.sourceId().equals(right.sourceId())
                && left.eventType().equals(right.eventType()) && java.util.Objects.equals(left.operationId(), right.operationId())
                && java.util.Objects.equals(left.postingReference(), right.postingReference())
                && java.util.Objects.equals(left.currency(), right.currency())
                && java.util.Objects.equals(left.description(), right.description()) && left.synthetic() == right.synthetic()
                && java.util.Objects.equals(left.actorUserId(), right.actorUserId())
                && java.util.Objects.equals(left.postedAt(), right.postedAt())
                && java.util.Objects.equals(left.lines(), right.lines());
    }

    private String ids(List<LegacyWalletTransaction> rows) {
        return rows.stream().map(row -> row.id().toString()).toList().toString();
    }

    private void postPromotionalReward(LegacyWalletTransaction transaction, WalletTransactionType type,
            String referenceType, Long grantId, boolean dryRun, Set<String> plannedSources,
            Map<String, FinancialLedgerPosting> plannedPostings, Counters counters) {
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
                        dryRun, plannedSources, plannedPostings, counters);
    }

    private void postWalletAdjustment(LegacyWalletTransaction transaction, String referenceType, Long requestId,
            boolean dryRun, Set<String> plannedSources, Map<String, FinancialLedgerPosting> plannedPostings,
            Counters counters) {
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
                        dryRun, plannedSources, plannedPostings, counters);
    }

    private void postPrizeEntitlement(PrizeEntitlement entitlement, boolean dryRun, Set<String> plannedSources,
            Map<String, FinancialLedgerPosting> plannedPostings, Counters counters,
            Map<Long, List<LegacyWalletTransaction>> transactionsByReference) {
        Long reviewerUserId = entitlement.getWinClaim().getReviewedBy() == null
                ? null
                : entitlement.getWinClaim().getReviewedBy().getId();
        Long settlementActorUserId = entitlement.getSettledBy() == null
                ? null
                : entitlement.getSettledBy().getId();
        post(posting("PRIZE_ENTITLEMENT", entitlement.getId(), "PRIZE_ENTITLEMENT_CREATED",
                entitlement.getOperationId(), "PRIZE-ENTITLEMENT-" + entitlement.getId(),
                entitlement.getCurrency(), "Eligible bingo prize entitlement created", false,
                entitlement.getCreatedAt(), List.of(
                        FinancialLedgerLine.debit("PRIZE_EXPENSE", null, entitlement.getPrizeAmount()),
                        FinancialLedgerLine.credit("PRIZE_PAYABLE", null, entitlement.getPrizeAmount())),
                reviewerUserId),
                dryRun, plannedSources, plannedPostings, counters);
        if (entitlement.getStatus() == PrizeEntitlementStatus.VOID) {
            post(posting("PRIZE_ENTITLEMENT", entitlement.getId(), "PRIZE_ENTITLEMENT_SUSPENSE",
                    entitlement.getOperationId(), "PRIZE-SUSPENSE-" + entitlement.getId(),
                    entitlement.getCurrency(), "Expired prize entitlement held in suspense", false,
                    entitlement.getSettledAt() == null ? entitlement.getCreatedAt() : entitlement.getSettledAt(),
                    List.of(
                            FinancialLedgerLine.debit("PRIZE_PAYABLE", null, entitlement.getPrizeAmount()),
                            FinancialLedgerLine.credit("PRIZE_SUSPENSE", null, entitlement.getPrizeAmount()))),
                    dryRun, plannedSources, plannedPostings, counters);
        } else if (entitlement.getStatus() == PrizeEntitlementStatus.SETTLED) {
            List<LegacyWalletTransaction> credits = transactionsByReference
                    .getOrDefault(entitlement.getId(), List.of()).stream()
                    .filter(row -> "PRIZE_CREDIT".equals(row.type())
                            && "BINGO_PRIZE".equals(row.referenceType())).toList();
            if (credits.size() != 1 || !entitlementMatchesCredit(entitlement, credits.getFirst())) {
                counters.recordEvidenceGap("PRIZE_ENTITLEMENT", entitlement.getId().toString(),
                        "PRIZE_WALLET_CREDIT", "settled prize entitlement #" + entitlement.getId()
                                + " requires exactly one matching wallet-credit transaction; found IDs " + ids(credits));
                return;
            }
            FinancialLedgerPosting payoutPosting = posting("PRIZE_ENTITLEMENT", entitlement.getId(),
                    "PRIZE_WALLET_CREDIT",
                    entitlement.getOperationId(), "PRIZE-SETTLEMENT-" + entitlement.getId(),
                    entitlement.getCurrency(), "Approved bingo prize credited to player wallet", false,
                    entitlement.getSettledAt() == null ? entitlement.getCreatedAt() : entitlement.getSettledAt(),
                    List.of(
                            FinancialLedgerLine.debit("PRIZE_PAYABLE", null, entitlement.getPrizeAmount()),
                            FinancialLedgerLine.credit("PLAYER_WALLET_LIABILITY", entitlement.getClaimant().getId(),
                                    entitlement.getPrizeAmount())),
                    settlementActorUserId);
            if (settlementActorUserId == null) {
                JournalAssessment recordedActorAssessment = ledger.assessWithRecordedActor(payoutPosting);
                if (recordedActorAssessment.existingJournalId() == null) {
                    counters.recordEvidenceGap("PRIZE_ENTITLEMENT", entitlement.getId().toString(),
                            "PRIZE_WALLET_CREDIT", "settled prize entitlement #" + entitlement.getId()
                                    + " has no recorded settlement actor or payout journal actor");
                    return;
                }
                if (recordedActorAssessment.status() != JournalAssessment.Status.MATCHED
                        || recordedActorAssessment.existingActorUserId() == null) {
                    counters.recordAssessment(payoutPosting, recordedActorAssessment);
                    counters.recordException("journal PRIZE_ENTITLEMENT|" + entitlement.getId()
                            + "|PRIZE_WALLET_CREDIT cannot be reconciled to its recorded settlement actor: "
                            + String.join(", ", recordedActorAssessment.mismatchReasons()));
                    return;
                }
                payoutPosting = posting("PRIZE_ENTITLEMENT", entitlement.getId(), "PRIZE_WALLET_CREDIT",
                        entitlement.getOperationId(), "PRIZE-SETTLEMENT-" + entitlement.getId(),
                        entitlement.getCurrency(), "Approved bingo prize credited to player wallet", false,
                        entitlement.getSettledAt() == null ? entitlement.getCreatedAt() : entitlement.getSettledAt(),
                        List.of(
                                FinancialLedgerLine.debit("PRIZE_PAYABLE", null, entitlement.getPrizeAmount()),
                                FinancialLedgerLine.credit("PLAYER_WALLET_LIABILITY",
                                        entitlement.getClaimant().getId(), entitlement.getPrizeAmount())),
                        recordedActorAssessment.existingActorUserId());
            }
            post(payoutPosting, dryRun, plannedSources, plannedPostings, counters);
        }
    }

    private boolean entitlementMatchesCredit(PrizeEntitlement entitlement, LegacyWalletTransaction credit) {
        return "BINGO_PRIZE".equals(credit.referenceType())
                && entitlement.getId().equals(credit.referenceId())
                && entitlement.getId().equals(credit.prizeEntitlementId())
                && entitlement.getClaimant() != null
                && entitlement.getClaimant().getId().equals(credit.ownerId())
                && entitlement.getPrizeAmount().compareTo(credit.amount()) == 0
                && entitlement.getCurrency().equals(credit.currency());
    }

    private List<LegacyWalletTransaction> readWalletTransactions(Instant cutoff) {
        return jdbc.query("""
                select wt.id, wt.operation_id, wt.transaction_type, wt.amount, wt.transferable_balance_before,
                       wt.transferable_balance_after, wt.promotional_balance_before, wt.promotional_balance_after,
                       wt.currency, wt.reference_type, wt.reference_id, wt.note, wt.created_at,
                       w.owner_id, ticket.session_id, session.ticket_price_snapshot, session.currency_snapshot,
                       transfer.sender_id as transfer_sender_id,
                       transfer.recipient_id as transfer_recipient_id, transfer.status as transfer_status,
                       transfer.amount as transfer_amount, transfer.currency as transfer_currency,
                       transfer.operation_id as transfer_operation_id,
                       prize.id as prize_entitlement_id
                from wallet_transactions wt
                join wallets w on w.id=wt.wallet_id
                left join bingo_tickets ticket
                  on wt.reference_type in ('BINGO_TICKET','CANCELLED_TICKET') and wt.reference_id=ticket.id
                left join bingo_sessions session on ticket.session_id=session.id
                left join wallet_transfers transfer
                  on wt.reference_type='WALLET_TRANSFER' and wt.reference_id=transfer.id
                left join bingo_prize_entitlements prize
                  on wt.reference_type='BINGO_PRIZE' and wt.reference_id=prize.id
                where (? is null or wt.created_at<=?)
                order by wt.created_at, wt.id
                """, this::mapWalletTransaction, cutoff == null ? null : Timestamp.from(cutoff),
                cutoff == null ? null : Timestamp.from(cutoff));
    }

    private List<WithdrawalStage> readWithdrawalStages(Instant cutoff) {
        return jdbc.query("""
                select id, amount, currency, status, completion_submitted_at, completion_maker_user_id,
                       reviewed_by, reviewed_at
                from wallet_withdrawal_requests
                where (? is null or created_at<=?)
                order by id
                """, (result, rowNumber) -> new WithdrawalStage(
                result.getLong("id"), result.getBigDecimal("amount"), result.getString("currency"),
                result.getString("status"), instant(result, "completion_submitted_at"),
                nullableLong(result, "completion_maker_user_id"), nullableLong(result, "reviewed_by"),
                instant(result, "reviewed_at")), cutoff == null ? null : Timestamp.from(cutoff),
                cutoff == null ? null : Timestamp.from(cutoff));
    }

    private void post(FinancialLedgerPosting posting, boolean dryRun, Set<String> plannedSources,
            Map<String, FinancialLedgerPosting> plannedPostings,
            Counters counters) {
        String key = sourceKey(posting.sourceType(), posting.sourceId(), posting.eventType());
        JournalAssessment assessment;
        try {
            assessment = ledger.assess(posting);
        } catch (BadRequestException | ConflictException exception) {
            counters.recordEvidenceGap(posting.sourceType(), posting.sourceId(), posting.eventType(),
                    "journal candidate " + key + " could not be validated: " + exception.getMessage());
            return;
        }
        if (assessment.status() == JournalAssessment.Status.MISSING && plannedSources.contains(key)
                && !plannedPostings.containsKey(key)) {
            assessment = new JournalAssessment(JournalAssessment.Status.CONFLICTING, null,
                    List.of("multiple historical candidates map to the same source event"));
        }
        counters.recordAssessment(posting, assessment);
        if (assessment.status() == JournalAssessment.Status.CONFLICTING) {
            String reason = String.join(", ", assessment.mismatchReasons());
            counters.recordException("journal " + key + " is CONFLICTING: " + reason);
            if (!dryRun) {
                throw new ConflictException("LEDGER_BACKFILL_JOURNAL_CONFLICT",
                        "Backfill journal " + key + " conflicts with existing metadata or lines: " + reason);
            }
            return;
        }
        if (assessment.status() == JournalAssessment.Status.MATCHED) {
            counters.alreadyPosted++;
            plannedSources.add(key);
            plannedPostings.put(key, posting);
            return;
        }
        if (dryRun) counters.planned++;
        else {
            ledger.post(posting);
            counters.posted++;
        }
        plannedSources.add(key);
        plannedPostings.put(key, posting);
    }

    private void reverse(String sourceType, String sourceId, String eventType, String reason, Instant reversedAt,
            boolean dryRun, Set<String> plannedSources, Map<String, FinancialLedgerPosting> plannedPostings,
            Counters counters) {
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

    private FinancialLedgerPosting posting(String sourceType, Long sourceId, String eventType, String operationId,
            String postingReference, String currency, String description, boolean synthetic, Instant postedAt,
            List<FinancialLedgerLine> lines, Long actorUserId) {
        return new FinancialLedgerPosting(sourceType, sourceId.toString(), eventType, operationId,
                postingReference, currency, description, synthetic, actorUserId, null, postedAt, lines);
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

    private long countWalletMismatches() {
        Long count = jdbc.queryForObject("""
                with wallet_balances as (
                    select owner_id, currency, available_balance, promotional_balance from wallets
                ),
                ledger_balances as (
                    select l.wallet_owner_id as owner_id, l.currency,
                           sum(case when l.account_code='PLAYER_WALLET_LIABILITY'
                               then l.credit_amount-l.debit_amount else 0 end) as transferable,
                           sum(case when l.account_code='PLAYER_PROMOTIONAL_WALLET_LIABILITY'
                               then l.credit_amount-l.debit_amount else 0 end) as promotional
                    from financial_ledger_journal_lines l
                    join financial_ledger_journals j on j.id=l.journal_id
                    where l.wallet_owner_id is not null
                      and l.account_code in ('PLAYER_WALLET_LIABILITY', 'PLAYER_PROMOTIONAL_WALLET_LIABILITY')
                      and j.synthetic=false
                    group by l.wallet_owner_id, l.currency
                ),
                reconciliation_keys as (
                    select owner_id, currency from wallet_balances
                    union
                    select owner_id, currency from ledger_balances
                )
                select count(*)
                from reconciliation_keys k
                left join wallet_balances w on w.owner_id=k.owner_id and w.currency=k.currency
                left join ledger_balances l on l.owner_id=k.owner_id and l.currency=k.currency
                where w.owner_id is null
                   or w.available_balance<>coalesce(l.transferable, 0.00)
                   or w.promotional_balance<>coalesce(l.promotional, 0.00)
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
                result.getString("transfer_status"), nullableLong(result, "prize_entitlement_id"),
                result.getBigDecimal("transfer_amount"), result.getString("transfer_currency"),
                result.getString("transfer_operation_id"), result.getBigDecimal("ticket_price_snapshot"),
                result.getString("currency_snapshot"));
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
        private int assessed;
        private int matched;
        private int conflicting;
        private int insufficientEvidence;
        private int assessmentCount;
        private final List<String> exceptions = new ArrayList<>();
        private final List<FinancialLedgerBackfillAssessment> assessments = new ArrayList<>();

        private void recordException(String message) {
            exceptionCount++;
            if (exceptions.size() < MAX_REPORTED_EXCEPTIONS) exceptions.add(message);
        }

        private void recordEvidenceGap(String sourceType, String sourceId, String eventType, String reason) {
            assessed++;
            insufficientEvidence++;
            assessmentCount++;
            assessments.add(new FinancialLedgerBackfillAssessment(sourceType, sourceId, eventType,
                    JournalAssessment.Status.INSUFFICIENT_EVIDENCE.name(), reason));
            recordException(sourceType + " #" + sourceId + " is INSUFFICIENT_EVIDENCE: " + reason);
        }

        private void recordAssessment(FinancialLedgerPosting posting, JournalAssessment assessment) {
            assessed++;
            switch (assessment.status()) {
                case MATCHED -> matched++;
                case CONFLICTING -> conflicting++;
                case MISSING -> { }
                case INSUFFICIENT_EVIDENCE -> insufficientEvidence++;
            }
            assessmentCount++;
            assessments.add(new FinancialLedgerBackfillAssessment(posting.sourceType(), posting.sourceId(),
                    posting.eventType(), assessment.status().name(),
                    String.join(", ", assessment.mismatchReasons())));
        }

    }

    record LegacyWalletTransaction(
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
            Long prizeEntitlementId,
            BigDecimal transferAmount,
            String transferCurrency,
            String transferOperationId,
            BigDecimal ticketPrice,
            String sessionCurrency) {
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
