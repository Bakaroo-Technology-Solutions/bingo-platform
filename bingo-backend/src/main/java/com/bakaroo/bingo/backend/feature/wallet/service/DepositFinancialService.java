package com.bakaroo.bingo.backend.feature.wallet.service;

import com.bakaroo.bingo.backend.common.exception.BadRequestException;
import com.bakaroo.bingo.backend.common.exception.ConflictException;
import com.bakaroo.bingo.backend.common.exception.NotFoundException;
import com.bakaroo.bingo.backend.common.idempotency.IdempotentResult;
import com.bakaroo.bingo.backend.common.idempotency.IdempotencyService;
import com.bakaroo.bingo.backend.common.money.MoneyValues;
import com.bakaroo.bingo.backend.common.request.RequestHashService;
import com.bakaroo.bingo.backend.feature.audit.service.AuditLogService;
import com.bakaroo.bingo.backend.feature.accounting.service.FinancialLedgerLine;
import com.bakaroo.bingo.backend.feature.accounting.service.FinancialLedgerPosting;
import com.bakaroo.bingo.backend.feature.accounting.service.FinancialLedgerService;
import com.bakaroo.bingo.backend.feature.auth.service.BingoUserPrincipal;
import com.bakaroo.bingo.backend.feature.auth.service.TransactionalStaffAuthorizationService;
import com.bakaroo.bingo.backend.feature.user.entity.User;
import com.bakaroo.bingo.backend.feature.auth.permission.StaffPermission;
import com.bakaroo.bingo.backend.feature.user.repository.UserRepository;
import com.bakaroo.bingo.backend.feature.notification.dto.TemplatedNotificationEventRequest;
import com.bakaroo.bingo.backend.feature.notification.entity.NotificationCategory;
import com.bakaroo.bingo.backend.feature.notification.entity.NotificationPriority;
import com.bakaroo.bingo.backend.feature.notification.service.NotificationEventService;
import com.bakaroo.bingo.backend.feature.wallet.config.WalletProperties;
import com.bakaroo.bingo.backend.feature.wallet.dto.DepositApprovalRequest;
import com.bakaroo.bingo.backend.feature.wallet.dto.DepositClaimResponse;
import com.bakaroo.bingo.backend.feature.wallet.dto.DepositJournalLineResponse;
import com.bakaroo.bingo.backend.feature.wallet.dto.DepositPaymentEvidenceResponse;
import com.bakaroo.bingo.backend.feature.wallet.dto.DepositPostingResponse;
import com.bakaroo.bingo.backend.feature.wallet.dto.DepositRejectionRequest;
import com.bakaroo.bingo.backend.feature.wallet.dto.DepositVerificationRequest;
import com.bakaroo.bingo.backend.feature.wallet.dto.DepositVerificationResponse;
import com.bakaroo.bingo.backend.feature.wallet.dto.DepositVerificationDiscrepancyResponse;
import com.bakaroo.bingo.backend.feature.wallet.dto.DepositStatementEntryResponse;
import com.bakaroo.bingo.backend.feature.wallet.dto.DepositStatementReconciliationRequest;
import com.bakaroo.bingo.backend.feature.wallet.dto.DepositReceivingAccountRemediationRequest;
import com.bakaroo.bingo.backend.feature.wallet.dto.PaymentInstructionsResponse;
import com.bakaroo.bingo.backend.feature.wallet.entity.DepositClaim;
import com.bakaroo.bingo.backend.feature.wallet.entity.DepositClaimStatus;
import com.bakaroo.bingo.backend.feature.wallet.entity.DepositRejectionReason;
import com.bakaroo.bingo.backend.feature.wallet.entity.DepositVerificationMode;
import com.bakaroo.bingo.backend.feature.wallet.entity.Wallet;
import com.bakaroo.bingo.backend.feature.wallet.entity.WalletTransaction;
import com.bakaroo.bingo.backend.feature.wallet.entity.WalletTransactionType;
import com.bakaroo.bingo.backend.feature.wallet.payment.PaymentProvider;
import com.bakaroo.bingo.backend.feature.wallet.repository.DepositClaimRepository;
import com.bakaroo.bingo.backend.feature.wallet.repository.WalletRepository;
import com.bakaroo.bingo.backend.feature.wallet.repository.WalletTransactionRepository;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class DepositFinancialService {
    private static final String SYNTHETIC_SOURCE = "SYNTHETIC_QA_BANK_STATEMENT";
    private static final String PLAYER_REFERENCE_MATCH = "PLAYER_REFERENCE_MATCH";
    private static final String PLAYER_REFERENCE_CHECK = "PLAYER_REFERENCE_CHECK";
    private static final String CREDIT_ACCOUNT = "PLAYER_WALLET_LIABILITY";

    private final JdbcTemplate jdbc;
    private final DepositClaimRepository claims;
    private final WalletRepository wallets;
    private final WalletTransactionRepository transactions;
    private final UserRepository users;
    private final TransactionalStaffAuthorizationService staffAuthorization;
    private final PaymentProvider paymentProvider;
    private final WalletProperties walletProperties;
    private final IdempotencyService idempotencyService;
    private final RequestHashService requestHashService;
    private final TelebirrReferenceNormalizer referenceNormalizer;
    private final LocalFinancialSimulationGuard simulationGuard;
    private final boolean simulationEnabled;
    private final AuditLogService auditLogService;
    private final SignupRewardService signupRewardService;
    private final WalletService walletService;
    private final DepositBankAccountService depositBankAccountService;
    private final FinancialLedgerService financialLedgerService;
    private final NotificationEventService notificationEvents;
    private final PaymentGatewayReferenceLockService referenceLocks;

    public DepositFinancialService(JdbcTemplate jdbc,
            DepositClaimRepository claims,
            WalletRepository wallets,
            WalletTransactionRepository transactions,
            UserRepository users,
            TransactionalStaffAuthorizationService staffAuthorization,
            PaymentProvider paymentProvider,
            WalletProperties walletProperties,
            IdempotencyService idempotencyService,
            RequestHashService requestHashService,
            TelebirrReferenceNormalizer referenceNormalizer,
            LocalFinancialSimulationGuard simulationGuard,
            AuditLogService auditLogService,
            SignupRewardService signupRewardService,
            WalletService walletService,
            DepositBankAccountService depositBankAccountService,
            FinancialLedgerService financialLedgerService,
            NotificationEventService notificationEvents,
            PaymentGatewayReferenceLockService referenceLocks,
            @Value("${app.wallet.deposit-simulation-enabled:false}") boolean simulationEnabled) {
        this.jdbc = jdbc;
        this.claims = claims;
        this.wallets = wallets;
        this.transactions = transactions;
        this.users = users;
        this.staffAuthorization = staffAuthorization;
        this.paymentProvider = paymentProvider;
        this.walletProperties = walletProperties;
        this.idempotencyService = idempotencyService;
        this.requestHashService = requestHashService;
        this.referenceNormalizer = referenceNormalizer;
        this.simulationGuard = simulationGuard;
        this.auditLogService = auditLogService;
        this.signupRewardService = signupRewardService;
        this.walletService = walletService;
        this.depositBankAccountService = depositBankAccountService;
        this.financialLedgerService = financialLedgerService;
        this.notificationEvents = notificationEvents;
        this.referenceLocks = referenceLocks;
        this.simulationEnabled = simulationEnabled;
        simulationGuard.validateConfiguration(simulationEnabled, "Player deposit");
    }

    @Transactional
    public DepositVerificationResponse verify(Long depositId, BingoUserPrincipal principal,
            DepositVerificationRequest input) {
        return verify(depositId, principal, input, UUID.randomUUID().toString()).body();
    }

    @Transactional
    public IdempotentResult<DepositVerificationResponse> verify(Long depositId, BingoUserPrincipal principal,
            DepositVerificationRequest input, String idempotencyKey) {
        User verifier = requireCurrentFinancePermission(principal, "FINANCE_DEPOSIT_VERIFY");
        String path = "/api/v1/admin/deposits/" + depositId + "/verify";
        String hash = requestHashService.hash("POST", path, input);
        try {
            return idempotencyService.execute(verifier.getId(), idempotencyKey, hash, UUID.randomUUID().toString(),
                    HttpStatus.OK.value(), DepositVerificationResponse.class,
                    () -> withMaskedReference(verifyOnce(depositId, verifier, input)));
        } catch (org.springframework.dao.DataIntegrityViolationException exception) {
            if (exception.getMessage() != null && exception.getMessage().toLowerCase().contains("statement")) {
                throw new ConflictException("DEPOSIT_BANK_TRANSACTION_ALREADY_USED",
                        "This bank transaction has already been matched to another deposit");
            }
            throw exception;
        }
    }

    @Transactional
    public IdempotentResult<DepositStatementEntryResponse> reconcileStatementEntry(
            BingoUserPrincipal principal, DepositStatementReconciliationRequest input, String idempotencyKey) {
        User recorder = requireCurrentFinancePermission(principal, "FINANCE_DEPOSIT_EVIDENCE_RECORD");
        String hash = requestHashService.hash("POST", "/api/v1/admin/deposits/statement-entries", input);
        return idempotencyService.execute(recorder.getId(), idempotencyKey, hash, UUID.randomUUID().toString(),
                HttpStatus.CREATED.value(), DepositStatementEntryResponse.class, () -> {
                    depositBankAccountService.requireConfigured(input.receivingBankAccountId(), input.currency());
                    if (!"ETB".equals(input.currency())) {
                        throw new BadRequestException("UNSUPPORTED_CURRENCY", "Only ETB bank deposits are supported");
                    }
                    String normalizedReference = referenceNormalizer.normalize(input.transactionReference());
                    if (input.transactionDate().isAfter(LocalDate.now())) {
                        throw new BadRequestException("FUTURE_BANK_TRANSACTION_DATE",
                                "A reconciled bank transaction cannot have a future date");
                    }
                    try {
                        jdbc.update("""
                                insert into deposit_bank_statement_entries
                                    (receiving_bank_account_id, transaction_reference, amount, currency,
                                     transaction_date, settlement_state, source, synthetic,
                                     recorded_by_user_id, recorded_at)
                                values (?, ?, ?, ?, ?, ?, 'BANK_STATEMENT_RECONCILIATION', false, ?, ?)
                                """, input.receivingBankAccountId(), normalizedReference, input.amount(),
                                input.currency(), input.transactionDate(), input.settlementState(), recorder.getId(),
                                Timestamp.from(Instant.now()));
                    } catch (org.springframework.dao.DataIntegrityViolationException exception) {
                        throw new ConflictException("DUPLICATE_BANK_TRANSACTION",
                                "This transaction reference was already reconciled for the receiving account");
                    }
                    Long entryId = jdbc.queryForObject("select last_insert_id()", Long.class);
                    auditLogService.record(recorder, "DEPOSIT_BANK_STATEMENT_RECONCILED", "BANK_STATEMENT_ENTRY",
                            entryId, "Statement transaction reconciled", null,
                            Map.of("receivingBankAccountId", input.receivingBankAccountId()));
                    // The recorder is not necessarily eligible to verify this claim. Keep the
                    // full bank reference inside the service and return only its masked form.
                    return statementEntryResponse(findStatement(entryId), false);
                });
    }

    @Transactional(readOnly = true)
    public Page<DepositStatementEntryResponse> searchStatementEntries(Long depositId,
            BingoUserPrincipal principal, String query, Pageable pageable) {
        User verifier = requireFinancePermission(principal, "FINANCE_DEPOSIT_VIEW");
        DepositClaim claim = claims.findById(depositId)
                .orElseThrow(() -> new NotFoundException("DEPOSIT_NOT_FOUND", "Deposit claim not found"));
        if (claim.getReceivingBankAccountId() == null) {
            throw new ConflictException("DEPOSIT_RECEIVING_ACCOUNT_REMEDIATION_REQUIRED",
                    "An audited receiving-account link is required before evidence search");
        }
        if (!canVerifyClaim(verifier, claim)) {
            throw new ConflictException("DEPOSIT_REFERENCE_SEARCH_NOT_AUTHORIZED",
                    "Statement evidence search is available only to the staff member eligible to verify this claim");
        }
        String normalized = query == null || query.isBlank() ? null : referenceNormalizer.normalize(query);
        Pageable safePage = PageRequest.of(Math.max(0, pageable.getPageNumber()),
                Math.max(1, Math.min(100, pageable.getPageSize())));
        if (normalized == null || normalized.length() < 4) {
            return new PageImpl<>(List.of(), safePage, 0);
        }
        long offset = safePage.getOffset();
        List<DepositStatementEntryResponse> entries = jdbc.query("""
                select s.id, s.receiving_bank_account_id, s.transaction_reference, s.amount, s.currency,
                       s.transaction_date, s.settlement_state, s.source, s.recorded_by_user_id
                from deposit_bank_statement_entries s
                where s.currency=? and s.receiving_bank_account_id=?
                  and s.transaction_reference like concat('%', ?, '%')
                  and not exists (
                      select 1 from deposit_statement_evidence_matches m
                      where m.statement_entry_id=s.id and m.deposit_claim_id <> ?
                  )
                order by s.transaction_date desc, s.id desc limit ? offset ?
                """, (rs, row) -> new DepositStatementEntryResponse(rs.getLong("id"),
                    rs.getLong("receiving_bank_account_id"), maskReference(rs.getString("transaction_reference")),
                    rs.getBigDecimal("amount"), rs.getString("currency"),
                    rs.getDate("transaction_date").toLocalDate(), rs.getString("settlement_state"),
                    rs.getString("source"), rs.getLong("recorded_by_user_id")),
                claim.getCurrency(), claim.getReceivingBankAccountId(), normalized, depositId,
                safePage.getPageSize(), offset);
        Long total = jdbc.queryForObject("""
                select count(*) from deposit_bank_statement_entries s
                where s.currency=? and s.receiving_bank_account_id=?
                  and s.transaction_reference like concat('%', ?, '%')
                  and not exists (
                      select 1 from deposit_statement_evidence_matches m
                      where m.statement_entry_id=s.id and m.deposit_claim_id <> ?
                  )
                """, Long.class, claim.getCurrency(), claim.getReceivingBankAccountId(), normalized,
                depositId);
        return new PageImpl<>(entries, safePage, total == null ? 0 : total);
    }

    @Transactional
    public IdempotentResult<DepositClaimResponse> remediateReceivingAccount(Long depositId,
            BingoUserPrincipal principal, DepositReceivingAccountRemediationRequest request, String idempotencyKey) {
        User actor = requireCurrentFinancePermission(principal, "GATEWAY_RECEIVING_ACCOUNT_ACTIVATE");
        claims.findByIdForUpdate(depositId)
                .orElseThrow(() -> new NotFoundException("DEPOSIT_NOT_FOUND", "Deposit claim not found"));
        String path = "/api/v1/admin/deposits/" + depositId + "/receiving-account-remediation";
        String hash = requestHashService.hash("POST", path, request);
        return idempotencyService.execute(actor.getId(), idempotencyKey, hash, UUID.randomUUID().toString(),
                HttpStatus.OK.value(), DepositClaimResponse.class, () -> {
                    DepositClaim claim = claims.findByIdForUpdate(depositId)
                            .orElseThrow(() -> new NotFoundException("DEPOSIT_NOT_FOUND", "Deposit claim not found"));
                    if (claim.getReceivingBankAccountId() != null) {
                        throw new ConflictException("DEPOSIT_RECEIVING_ACCOUNT_ALREADY_BOUND",
                                "The claim already has a receiving account");
                    }
                    if (claim.getStatus() != DepositClaimStatus.PENDING
                            && claim.getStatus() != DepositClaimStatus.REJECTED) {
                        throw new ConflictException("DEPOSIT_REMEDIATION_NOT_ALLOWED",
                                "Only unposted claims can be remediated");
                    }
                    Integer evidence = jdbc.queryForObject("""
                            select (select count(*) from deposit_verification_attempts where deposit_claim_id=?)
                                 + (select count(*) from deposit_accounting_journals where deposit_claim_id=?)
                            """, Integer.class, depositId, depositId);
                    if (evidence != null && evidence != 0) {
                        throw new ConflictException("DEPOSIT_REMEDIATION_NOT_ALLOWED",
                                "Claims with prior verification or posting history cannot be rebound");
                    }
                    depositBankAccountService.requireConfigured(request.receivingBankAccountId(), claim.getCurrency());
                    String evidenceReference = request.supportingEvidenceReference().trim();
                    if (evidenceReference.isEmpty()) {
                        throw new BadRequestException("DEPOSIT_REMEDIATION_EVIDENCE_REQUIRED",
                                "A reference to reviewed supporting evidence is required");
                    }
                    claim.setReceivingBankAccountId(request.receivingBankAccountId());
                    claims.save(claim);
                    jdbc.update("""
                            insert into deposit_claim_receiving_account_remediations
                                (deposit_claim_id, receiving_bank_account_id, actor_user_id,
                                 supporting_evidence_reference, created_at)
                            values (?, ?, ?, ?, ?)
                            """, depositId, request.receivingBankAccountId(), actor.getId(), evidenceReference,
                            Timestamp.from(Instant.now()));
                    auditLogService.record(actor, "DEPOSIT_RECEIVING_ACCOUNT_REMEDIATED", "DEPOSIT_CLAIM",
                            depositId, "Bound a missing receiving account after reviewing supporting evidence",
                            claim.getOperationId(), Map.of("receivingBankAccountId", request.receivingBankAccountId(),
                                    "supportingEvidenceReference", evidenceReference));
                    return toDepositResponse(claim);
                });
    }

    private boolean canVerifyClaim(User user, DepositClaim claim) {
        if (!user.isActive() || claim.getReceivingBankAccountId() == null) {
            return false;
        }
        if (claim.getStatus() == DepositClaimStatus.PENDING) {
            return claim.getVerifiedBy() == null
                    && user.hasStaffPermission(StaffPermission.FINANCE_DEPOSIT_VERIFY);
        }
        return claim.getStatus() == DepositClaimStatus.REJECTED
                && user.hasStaffPermission(StaffPermission.FINANCE_DEPOSIT_APPROVAL_PREPARE)
                && (claim.getVerifiedBy() == null || !claim.getVerifiedBy().getId().equals(user.getId()));
    }

    private void requireNoOpenPaymentGatewayReview(Long depositId) {
        int openReviews = jdbc.query("select id from payment_gateway_exceptions where deposit_claim_id=? "
                + "and status='OPEN' for update", (rs, row) -> rs.getLong(1), depositId).size();
        openReviews += jdbc.query("select id from deposit_payment_claim_conflicts where existing_deposit_claim_id=? "
                + "and status='OPEN' for update", (rs, row) -> rs.getLong(1), depositId).size();
        openReviews += jdbc.query("""
                select e.id from deposit_payment_matches m
                join payment_gateway_exceptions e on e.payment_event_id=m.payment_event_id
                where m.deposit_claim_id=? and e.status='OPEN' for update
                """, (rs, row) -> rs.getLong(1), depositId).size();
        if (openReviews > 0) {
            throw new ConflictException("DEPOSIT_PAYMENT_REVIEW_REQUIRED",
                    "Open payment or competing-claim evidence must be resolved before financial review");
        }
    }

    private PostingEvidence requireEligiblePostingEvidence(DepositClaim claim, User approver) {
        if (claim.getReceivingBankAccountId() == null) {
            throw new ConflictException("DEPOSIT_VERIFICATION_REQUIRED",
                    "An assigned receiving account and independently verified settled payment are required");
        }
        depositBankAccountService.requireConfigured(claim.getReceivingBankAccountId(), claim.getCurrency());
        PostingEvidence evidence = jdbc.query("""
                select v.id verification_attempt_id, v.reviewer_user_id verifier_user_id,
                       v.outcome, v.evidence_source, coalesce(v.verified_at, v.created_at) verified_at,
                       s.id statement_entry_id, s.receiving_bank_account_id, s.transaction_reference,
                       s.amount, s.currency, s.settlement_state, s.source statement_source,
                       s.synthetic, s.recorded_by_user_id, s.transaction_date
                from deposit_verification_attempts v
                left join deposit_bank_statement_entries s on s.id=v.statement_entry_id
                where v.id=(select max(id) from deposit_verification_attempts where deposit_claim_id=?)
                order by v.id desc limit 1 for update
                """, rs -> rs.next() ? new PostingEvidence(rs.getLong("verification_attempt_id"),
                    rs.getLong("verifier_user_id"), nullableLong(rs, "statement_entry_id"),
                    nullableLong(rs, "receiving_bank_account_id"), rs.getString("transaction_reference"),
                    rs.getBigDecimal("amount"), rs.getString("currency"), rs.getString("settlement_state"),
                    rs.getString("statement_source"), rs.getBoolean("synthetic"),
                    nullableLong(rs, "recorded_by_user_id"), rs.getDate("transaction_date") == null ? null
                            : rs.getDate("transaction_date").toLocalDate(), rs.getString("outcome"),
                    rs.getString("evidence_source"), rs.getTimestamp("verified_at")) : null, claim.getId());
        if (evidence == null || evidence.statementEntryId() == null || !"MATCHED".equals(evidence.outcome())
                || evidence.verifiedAt() == null
                || !claim.getReceivingBankAccountId().equals(evidence.receivingAccountId())
                || !claim.getNormalizedTelebirrReference().equals(referenceNormalizer.normalize(evidence.reference()))
                || evidence.amount() == null
                || MoneyValues.money(claim.getSubmittedCashAmount()).compareTo(MoneyValues.money(evidence.amount())) != 0
                || !claim.getCurrency().equals(evidence.currency())
                || !"SETTLED".equals(evidence.settlementState())
                || evidence.transactionDate().isAfter(LocalDate.now(java.time.ZoneOffset.UTC))
                || evidence.statementRecordedByUserId().equals(evidence.verifierUserId())
                || evidence.statementRecordedByUserId().equals(approver.getId())
                || evidence.verifierUserId().equals(approver.getId())
                || hasAcceptedReversal("TELEBIRR", evidence.receivingAccountId(),
                        referenceNormalizer.normalize(evidence.reference()))
                || (evidence.synthetic() && (!simulationEnabled || !SYNTHETIC_SOURCE.equals(evidence.source())
                        || !SYNTHETIC_SOURCE.equals(evidence.evidenceSource())))
                || (!evidence.synthetic() && (!"BANK_STATEMENT_RECONCILIATION".equals(evidence.source())
                        || !"BANK_STATEMENT_RECONCILIATION".equals(evidence.evidenceSource())))) {
            throw new ConflictException("DEPOSIT_INDEPENDENT_EVIDENCE_REQUIRED",
                    "A current, exact, settled statement verification is required before wallet posting");
        }
        User verifier = users.findById(evidence.verifierUserId())
                .orElseThrow(() -> new ConflictException("DEPOSIT_VERIFIER_NOT_AUTHORIZED",
                        "The verifying user is no longer authorized"));
        if (!verifier.isActive() || !verifier.hasStaffPermission(StaffPermission.FINANCE_DEPOSIT_VERIFY)
                || verifier.getId().equals(approver.getId())
                || !verifier.getId().equals(claim.getVerifiedBy() == null ? null : claim.getVerifiedBy().getId())
                || claim.getVerifiedAt() == null
                || claim.getVerifiedAt().isBefore(evidence.verifiedAt().toInstant())) {
            throw new ConflictException("DEPOSIT_VERIFIER_NOT_AUTHORIZED",
                    "The verification record must retain its authorized verifier and current success state");
        }
        return evidence;
    }

    private DepositVerificationResponse verifyOnce(Long depositId, User verifier,
            DepositVerificationRequest input) {
        DepositClaim claim = claims.findByIdForUpdate(depositId)
                .orElseThrow(() -> new NotFoundException("DEPOSIT_NOT_FOUND", "Deposit claim not found"));
        if (claim.getStatus() == DepositClaimStatus.APPROVED) {
            Long existingVerification = input.statementEntryId() == null
                    ? findMatchedPlayerReferenceVerificationId(depositId)
                    : findMatchedStatementVerificationId(depositId, input.statementEntryId());
            boolean sameEvidence = input.statementEntryId() == null && input.paymentReference() != null
                    && claim.getNormalizedTelebirrReference().equals(
                            referenceNormalizer.normalize(input.paymentReference()))
                    || input.statementEntryId() != null && existingVerification != null;
            if (sameEvidence && existingVerification != null) {
                return withMaskedReference(toVerification(existingVerification));
            }
            throw new ConflictException("DEPOSIT_ALREADY_REVIEWED", "This deposit has already been posted");
        }
        requireNoOpenPaymentGatewayReview(depositId);
        boolean adminReview = verifier.hasStaffPermission(StaffPermission.FINANCE_DEPOSIT_APPROVAL_PREPARE)
                && claim.getStatus() == DepositClaimStatus.REJECTED;
        if (verifier.hasStaffPermission(StaffPermission.FINANCE_DEPOSIT_APPROVAL_PREPARE)
                && !verifier.hasStaffPermission(StaffPermission.FINANCE_DEPOSIT_VERIFY) && !adminReview) {
            throw new ConflictException("DEPOSIT_ADMIN_REVIEW_REQUIRED",
                    "Administrators can only review deposits rejected by support");
        }
        if (verifier.getId().equals(claim.getPlayer().getId())) {
            throw new ConflictException("DEPOSIT_SELF_VERIFICATION_DENIED",
                    "A player cannot verify their own deposit");
        }
        if (!adminReview && claim.getStatus() != DepositClaimStatus.PENDING
                && claim.getStatus() != DepositClaimStatus.COMPLETION_PENDING) {
            throw new ConflictException("DEPOSIT_NOT_VERIFIABLE", "Only unposted deposit claims can be verified");
        }
        boolean playerReferenceCheck = input.statementEntryId() == null
                && input.paymentReference() != null && !input.paymentReference().isBlank();
        if (playerReferenceCheck && !simulationEnabled) {
            throw new ConflictException("DEPOSIT_INDEPENDENT_EVIDENCE_REQUIRED",
                    "A player-submitted payment reference is not independent payment evidence; reconcile a statement entry first");
        }
        if (claim.getReceivingBankAccountId() == null) {
            throw new ConflictException("DEPOSIT_RECEIVING_ACCOUNT_REMEDIATION_REQUIRED",
                    "A receiving account must be bound with supporting evidence before verification");
        }

        BankStatement statement = input.statementEntryId() == null ? null
                : findStatement(input.statementEntryId(), true);
        if (statement != null && statement.recordedByUserId().equals(verifier.getId())) {
            throw new ConflictException("DEPOSIT_SEPARATION_OF_DUTIES_REQUIRED",
                    "A different staff member must verify recorded statement evidence");
        }
        if (statement == null && !playerReferenceCheck) {
            throw new BadRequestException("DEPOSIT_EVIDENCE_REQUIRED",
                    "A payment reference or reconciled bank statement entry is required");
        }
        if (statement == null && simulationEnabled) {
            simulationGuard.requireEnabled(simulationEnabled, "Player deposit verification");
        }
        String outcome = statement == null
                ? (referenceNormalizer.normalize(input.paymentReference()).equals(claim.getNormalizedTelebirrReference())
                        ? "MATCHED" : "REFERENCE_MISMATCH")
                : matchOutcome(claim, statement);
        if ("MATCHED".equals(outcome) && statement != null) {
            reserveStatementEvidence(depositId, statement.id());
        }
        Long existingVerification = "MATCHED".equals(outcome)
                ? statement == null ? findMatchedPlayerReferenceVerificationId(depositId)
                        : findMatchedStatementVerificationId(depositId, statement.id())
                : null;
        if (existingVerification != null) {
            DepositVerificationResponse existing = toVerification(existingVerification);
            Long latestVerificationId = jdbc.query("""
                    select id from deposit_verification_attempts
                    where deposit_claim_id=? order by id desc limit 1
                    """, rs -> rs.next() ? rs.getLong(1) : null, depositId);
            if (!existing.verifierUserId().equals(verifier.getId())
                    || !existing.verificationId().equals(latestVerificationId)) {
                existingVerification = null;
            }
        }
        String evidenceSource = statement == null
                ? ("MATCHED".equals(outcome)
                        ? (simulationEnabled ? SYNTHETIC_SOURCE : PLAYER_REFERENCE_MATCH)
                        : PLAYER_REFERENCE_CHECK)
                : ("MATCHED".equals(outcome) ? "BANK_STATEMENT_RECONCILIATION" : "BANK_STATEMENT_RECONCILIATION_CHECK");
        long verificationId = existingVerification == null
                ? insertVerification(depositId, verifier.getId(), outcome,
                        "MATCHED".equals(outcome) && statement != null ? statement.id() : null, evidenceSource)
                : existingVerification;
        boolean reusedMatchedEvidence = existingVerification != null;

        Instant now = Instant.now();
        if ("MATCHED".equals(outcome)) {
            if (reusedMatchedEvidence) {
                DepositVerificationResponse existing = toVerification(verificationId);
                User originalVerifier = users.findById(existing.verifierUserId())
                        .orElseThrow(() -> new ConflictException("DEPOSIT_VERIFIER_NOT_AUTHORIZED",
                                "The verifying user is no longer authorized"));
                claim.setVerifiedBy(originalVerifier);
                claim.setVerifiedAt(existing.verifiedAt());
            } else {
                claim.setVerifiedBy(verifier);
                claim.setVerifiedAt(now);
            }
        } else {
            claim.setVerifiedBy(null);
            claim.setVerifiedAt(null);
        }
        claims.save(claim);
        if (claim.getStatus() == DepositClaimStatus.PENDING) {
            enqueueDepositNotification(claim, "DEPOSIT_UNDER_REVIEW",
                    "deposit:" + claim.getId() + ":under-review", NotificationPriority.NORMAL,
                    Map.of("amount", claim.getSubmittedCashAmount(), "currency", claim.getCurrency()));
        }
        if (adminReview) {
            auditLogService.record(verifier, "PLAYER_DEPOSIT_REJECTION_REVIEWED", "DEPOSIT_CLAIM", depositId,
                    claim.getReviewNote(), null, Map.of("verificationOutcome", outcome));
        }
        return withMaskedReference(toVerification(verificationId));
    }

    @Transactional
    public IdempotentResult<DepositClaimResponse> approve(Long depositId, BingoUserPrincipal principal,
            DepositApprovalRequest request, String idempotencyKey) {
        User maker = requireCurrentFinancePermission(principal, "FINANCE_DEPOSIT_APPROVAL_PREPARE");
        if (request.paymentReference() == null || request.paymentReference().isBlank()) {
            throw new BadRequestException("DEPOSIT_PAYMENT_REFERENCE_REQUIRED",
                    "A payment reference is required to submit deposit approval");
        }
        if (request.approvalReason() == null) {
            throw new BadRequestException("DEPOSIT_APPROVAL_REASON_REQUIRED",
                    "Choose a reason for approving the deposit");
        }
        String normalizedPaymentReference = referenceNormalizer.normalize(request.paymentReference());
        referenceLocks.lock(normalizedPaymentReference);
        String path = "/api/v1/admin/deposits/" + depositId + "/approve";
        String requestHash = requestHashService.hash("POST", path, request);
        String operationId = UUID.nameUUIDFromBytes(("PLAYER-DEPOSIT-APPROVAL-" + depositId)
                .getBytes(StandardCharsets.UTF_8)).toString();
        // The actor row lock already serializes this actor's idempotency keys. Avoid taking
        // an additional missing-row index lock before the claim lock: different reviewers
        // can otherwise deadlock while competing to approve the same deposit.
        return idempotencyService.executeWithoutRecordLock(maker.getId(), idempotencyKey, requestHash, operationId,
                HttpStatus.OK.value(), DepositClaimResponse.class, () -> {
                    DepositClaim claim = claims.findByIdForUpdate(depositId)
                            .orElseThrow(() -> new NotFoundException("DEPOSIT_NOT_FOUND", "Deposit claim not found"));
                    requireNoOpenPaymentGatewayReview(depositId);
                    if (claim.getStatus() != DepositClaimStatus.PENDING
                            && claim.getStatus() != DepositClaimStatus.REJECTED) {
                        throw new ConflictException("DEPOSIT_ALREADY_REVIEWED",
                                "Only a pending or rejected deposit can be submitted for approval");
                    }
                    if (!claim.getNormalizedTelebirrReference().equals(normalizedPaymentReference)) {
                        throw new BadRequestException("DEPOSIT_PAYMENT_REFERENCE_MISMATCH",
                                "The payment reference must match the player's submitted reference");
                    }
                    boolean reopeningRejectedClaim = claim.getStatus() == DepositClaimStatus.REJECTED;
                    if (reopeningRejectedClaim) {
                        auditLogService.record(maker, "PLAYER_DEPOSIT_REJECTION_REVIEWED", "DEPOSIT_CLAIM",
                                depositId, claim.getReviewNote(), null, Map.of("resubmittedForApproval", true));
                    }
                    Instant now = Instant.now();
                    claim.submitApproval(maker, normalizedPaymentReference, request.approvalReason(), now);
                    claims.save(claim);
                    enqueueDepositNotification(claim,
                            reopeningRejectedClaim ? "DEPOSIT_REOPENED" : "DEPOSIT_COMPLETION_PENDING",
                            "deposit:" + claim.getId() + (reopeningRejectedClaim
                                    ? ":reopened:" + now : ":completion-pending"),
                            reopeningRejectedClaim ? NotificationPriority.HIGH : NotificationPriority.NORMAL,
                            Map.of("amount", claim.getSubmittedCashAmount(), "currency", claim.getCurrency()));
                    auditLogService.record(maker, "PLAYER_DEPOSIT_APPROVAL_SUBMITTED", "DEPOSIT_CLAIM",
                            depositId, request.approvalReason().name(), null,
                            Map.of("approvalReason", request.approvalReason().name()));
                    return walletService.getAdminDeposit(depositId, principal);
                });
    }

    @Transactional
    public IdempotentResult<DepositClaimResponse> confirmApproval(Long depositId, BingoUserPrincipal principal,
            String idempotencyKey) {
        User checker = requireCurrentFinancePermission(principal, "FINANCE_DEPOSIT_CONFIRM");
        String path = "/api/v1/admin/deposits/" + depositId + "/confirm";
        String requestHash = requestHashService.hash("POST", path, Map.of());
        String operationId = UUID.nameUUIDFromBytes(("PLAYER-DEPOSIT-" + depositId)
                .getBytes(StandardCharsets.UTF_8)).toString();
        String claimReference = claims.findById(depositId)
                .orElseThrow(() -> new NotFoundException("DEPOSIT_NOT_FOUND", "Deposit claim not found"))
                .getNormalizedTelebirrReference();
        referenceLocks.lock(claimReference);
        return idempotencyService.execute(checker.getId(), idempotencyKey, requestHash, operationId,
                HttpStatus.OK.value(), DepositClaimResponse.class, () -> {
                    DepositClaim claim = claims.findByIdForUpdate(depositId)
                            .orElseThrow(() -> new NotFoundException("DEPOSIT_NOT_FOUND", "Deposit claim not found"));
                    if (claim.getStatus() == DepositClaimStatus.APPROVED) {
                        requireExistingPosting(depositId);
                        return walletService.getAdminDeposit(depositId, principal);
                    }
                    if (claim.getStatus() != DepositClaimStatus.COMPLETION_PENDING) {
                        throw new ConflictException("DEPOSIT_APPROVAL_NOT_PENDING",
                                "Only an approval pending deposit can be confirmed");
                    }
                    requireNoOpenPaymentGatewayReview(depositId);
                    if (claim.getVerificationMode() == DepositVerificationMode.AUTOMATIC_VERIFIED) {
                        throw new ConflictException("AUTOMATIC_DEPOSIT_APPROVAL_UNAVAILABLE",
                                "Automatic verified approval is unavailable until trusted verification and policy authorization are configured");
                    }
                    User maker = claim.getApprovalMaker();
                    if (maker == null || !maker.isActive()
                            || !maker.getEffectiveStaffPermissions()
                                    .contains("FINANCE_DEPOSIT_APPROVAL_PREPARE")) {
                        throw new ConflictException("DEPOSIT_APPROVAL_MAKER_NOT_AUTHORIZED",
                                "The approval maker is no longer an authorized staff member");
                    }
                    if (checker.getId().equals(maker.getId())) {
                        throw new ConflictException("DEPOSIT_SEPARATION_OF_DUTIES_REQUIRED",
                                "A different administrator must confirm the approval");
                    }
                    PostingEvidence evidence = requireEligiblePostingEvidence(claim, checker);
                    if (claim.getApprovalPaymentReference() == null
                            || !claim.getNormalizedTelebirrReference().equals(
                                    referenceNormalizer.normalize(claim.getApprovalPaymentReference()))
                            || claim.getApprovalReason() == null) {
                        throw new ConflictException("DEPOSIT_APPROVAL_DETAILS_INVALID",
                                "The recorded payment reference or approval reason is invalid");
                    }
                    if (BigDecimal.ONE.compareTo(walletProperties.depositConversionRate()) != 0
                            || claim.getConversionRateSnapshot() == null
                            || BigDecimal.ONE.compareTo(claim.getConversionRateSnapshot()) != 0
                            || !"ETB".equals(claim.getCurrency())
                            || claim.getSubmittedCashAmount().compareTo(claim.getCalculatedCreditAmount()) != 0) {
                        throw new ConflictException("DEPOSIT_ACCOUNTING_REVIEW_REQUIRED",
                                "Deposit conversion requires an approved balancing account before posting");
                    }
                    Wallet wallet = wallets.findByOwnerIdForUpdate(claim.getPlayer().getId()).orElseGet(() -> {
                        walletService.createWalletIfMissing(claim.getPlayer());
                        return wallets.findByOwnerIdForUpdate(claim.getPlayer().getId()).orElseThrow(
                                () -> new ConflictException("WALLET_NOT_FOUND",
                                        "Player wallet could not be provisioned for deposit approval"));
                    });
                    if (!"ETB".equals(wallet.getCurrency())) {
                        throw new ConflictException("DEPOSIT_WALLET_CURRENCY_MISMATCH",
                                "Player wallet currency does not match the verified deposit");
                    }
                    BigDecimal amount = MoneyValues.money(claim.getCalculatedCreditAmount());
                    if (amount.signum() <= 0) {
                        throw new BadRequestException("INVALID_DEPOSIT_AMOUNT",
                                "A deposit must have a positive credit amount");
                    }
                    BigDecimal before = MoneyValues.money(wallet.getAvailableBalance());
                    BigDecimal after = MoneyValues.money(before.add(amount));
                    Instant now = Instant.now();
                    String postingReference = "PLAYER-DEPOSIT-" + depositId;
                    Long paymentEventId = findReservedPaymentEventForPosting(claim);
                    jdbc.update("""
                            insert into deposit_accounting_journals
                            (deposit_claim_id, payment_event_id, verification_attempt_id, posting_reference,
                             currency, simulated, statement_recorded_by_user_id, player_reference_match,
                             verifier_user_id, approver_user_id, approval_maker_user_id,
                             evidence_policy_version, created_at)
                            values (?, ?, ?, ?, 'ETB', ?, ?, false, ?, ?, ?, 1, ?)
                            """, depositId, paymentEventId, evidence.verificationAttemptId(), postingReference,
                            evidence.synthetic(), evidence.statementRecordedByUserId(), evidence.verifierUserId(),
                            checker.getId(), maker.getId(), Timestamp.from(now));
                    Long journalId = jdbc.queryForObject("select last_insert_id()", Long.class);
                    jdbc.update("""
                            insert into deposit_accounting_journal_lines
                            (journal_id, line_number, account_code, debit_amount, credit_amount, currency)
                            values (?, 1, 'BANK_CASH_ASSET', ?, 0.00, 'ETB'), (?, 2, ?, 0.00, ?, 'ETB')
                            """, journalId, amount, journalId, CREDIT_ACCOUNT, amount);
                    assertBalancedJournal(journalId, amount);
                    financialLedgerService.post(new FinancialLedgerPosting(
                            "DEPOSIT_CLAIM",
                            depositId.toString(),
                            "DEPOSIT_CREDIT",
                            operationId,
                            postingReference,
                            "ETB",
                            "Verified player deposit",
                            evidence.synthetic(),
                            checker.getId(),
                            null,
                            now,
                            List.of(
                                    FinancialLedgerLine.debit("BANK_CASH_ASSET", null, amount),
                                    FinancialLedgerLine.credit(CREDIT_ACCOUNT, claim.getPlayer().getId(), amount))));
                    wallet.setAvailableBalance(after);
                    wallets.save(wallet);
                    transactions.save(WalletTransaction.create(wallet, operationId,
                            WalletTransactionType.DEPOSIT_CREDIT, amount, before, after,
                            wallet.getPromotionalBalance(), wallet.getPromotionalBalance(), wallet.getCurrency(),
                            "DEPOSIT_CLAIM", claim.getId(), "Deposit from "
                                    + paymentProvider.currentInstructions().providerName(),
                            "{\"journalId\":" + journalId + ",\"simulated\":" + evidence.synthetic() + "}", now));
                    signupRewardService.grantWalletCreditReward(claim.getPlayer());
                    signupRewardService.releaseEligibleSignupRewards(claim.getPlayer());
                    claim.confirmApproval(checker, now);
                    claims.save(claim);
                    auditLogService.record(checker, "PLAYER_DEPOSIT_APPROVED", "DEPOSIT_CLAIM", depositId,
                            claim.getApprovalReason().name(), operationId,
                            Map.of("approvalMakerUserId", maker.getId(), "approvalReason",
                                    claim.getApprovalReason().name(), "postingReference", postingReference,
                                    "verifierUserId", evidence.verifierUserId(),
                                    "statementRecordedByUserId", evidence.statementRecordedByUserId(),
                                    "verificationAttemptId", evidence.verificationAttemptId(),
                                    "approverUserId", checker.getId()));
                    enqueueDepositNotification(claim, "DEPOSIT_APPROVED", "deposit:" + depositId + ":approved",
                            NotificationPriority.HIGH, Map.of("amount", amount, "currency", claim.getCurrency()));
                    return walletService.getAdminDeposit(depositId, principal);
                });
    }

    @Transactional
    public IdempotentResult<DepositClaimResponse> reject(Long depositId, BingoUserPrincipal principal,
            DepositRejectionRequest request, String idempotencyKey) {
        User reviewer = requireCurrentFinancePermission(principal, "FINANCE_DEPOSIT_REJECT");
        if (request.rejectionReason() == null) {
            throw new BadRequestException("DEPOSIT_REJECTION_REASON_REQUIRED",
                    "Choose a supported reason for rejecting the deposit");
        }
        String path = "/api/v1/admin/deposits/" + depositId + "/reject";
        String requestHash = requestHashService.hash("POST", path, request);
        return idempotencyService.execute(reviewer.getId(), idempotencyKey, requestHash,
                UUID.randomUUID().toString(), HttpStatus.OK.value(), DepositClaimResponse.class, () -> {
                    DepositClaim claim = claims.findByIdForUpdate(depositId)
                            .orElseThrow(() -> new NotFoundException("DEPOSIT_NOT_FOUND", "Deposit claim not found"));
                    if (claim.getStatus() != DepositClaimStatus.PENDING
                            && claim.getStatus() != DepositClaimStatus.COMPLETION_PENDING) {
                        throw new ConflictException("DEPOSIT_ALREADY_REVIEWED",
                                "Only an open deposit claim can be rejected");
                    }
                    Instant now = Instant.now();
                    claim.reject(reviewer, request.rejectionReason().name(), now);
                    claims.save(claim);
                    auditLogService.record(reviewer, "PLAYER_DEPOSIT_REJECTED", "DEPOSIT_CLAIM", depositId,
                            request.rejectionReason().name(), claim.getOperationId(),
                            Map.of("rejectionReason", request.rejectionReason().name()));
                    enqueueDepositNotification(claim, "DEPOSIT_REJECTED",
                            "deposit:" + depositId + ":rejected:" + now,
                            NotificationPriority.HIGH,
                            Map.of("rejectionReason", publicDepositRejectionReason(request.rejectionReason())));
                    return walletService.getAdminDeposit(depositId, principal);
                });
    }

    @Transactional(readOnly = true)
    public List<DepositVerificationResponse> verificationHistory(Long depositId, BingoUserPrincipal principal) {
        User viewer = requireFinancePermission(principal, "FINANCE_DEPOSIT_VIEW");
        DepositClaim claim = claims.findById(depositId)
                .orElseThrow(() -> new NotFoundException("DEPOSIT_NOT_FOUND", "Deposit claim not found"));
        boolean reveal = canVerifyClaim(viewer, claim);
        return jdbc.query("""
                select id from deposit_verification_attempts
                where deposit_claim_id=? order by id
                """, (rs, row) -> {
                    DepositVerificationResponse result = toVerification(rs.getLong(1));
                    return reveal ? result : withMaskedReference(result);
                }, depositId);
    }

    @Transactional(readOnly = true)
    public List<DepositPaymentEvidenceResponse> paymentEvidence(Long depositId, BingoUserPrincipal principal) {
        User viewer = requireFinancePermission(principal, "FINANCE_DEPOSIT_VIEW");
        DepositClaim claim = claims.findById(depositId)
                .orElseThrow(() -> new NotFoundException("DEPOSIT_NOT_FOUND", "Deposit claim not found"));
        boolean revealReference = canVerifyClaim(viewer, claim);
        return jdbc.query("""
                select e.id, e.event_identifier, e.payment_provider, e.event_kind, e.transaction_direction,
                       e.provider_transaction_reference, e.receiving_bank_account_id, e.payer_phone_masked,
                       e.amount, e.currency, m.matching_result, m.matching_failure_reason, m.matched_at,
                       e.provider_transaction_at, e.sms_received_at, e.backend_received_at,
                       e.matching_status, e.verification_status, e.settlement_status,
                       case
                         when m.payer_validation_status is not null then m.payer_validation_status
                         when m.matching_failure_reason='PAYER_MISMATCH' then 'NUMBER_MISMATCH'
                         when m.matching_failure_reason='MISSING_MATCH_DATA' then 'NUMBER_UNAVAILABLE'
                         when m.matching_result='EXACT' then 'MATCHED'
                         else 'NOT_CONFIRMED'
                       end as payer_validation_status,
                       case
                         when d.receiving_bank_account_id is null then 'NOT_ASSIGNED'
                         when d.receiving_bank_account_id=e.receiving_bank_account_id then 'MATCHED'
                         else 'MISMATCH'
                       end as account_validation_status,
                       case
                         when d.player_transaction_at is null then 'NOT_PROVIDED'
                         when m.matching_failure_reason='INVALID_TRANSACTION_TIME' then 'MISMATCH'
                         when m.matching_result='EXACT' then 'MATCHED'
                         else 'NOT_CONFIRMED'
                       end as timestamp_validation_status
                from deposit_payment_matches m
                join payment_gateway_events e on e.id=m.payment_event_id
                join deposit_claims d on d.id=m.deposit_claim_id
                where m.deposit_claim_id=?
                order by m.matched_at desc, m.id desc
                limit 20
                """, (rs, row) -> new DepositPaymentEvidenceResponse(
                rs.getLong("id"), rs.getString("event_identifier"), rs.getString("payment_provider"),
                rs.getString("event_kind"), rs.getString("transaction_direction"), rs.getBigDecimal("amount"),
                rs.getString("currency"), rs.getString("matching_result"),
                rs.getString("matching_failure_reason"), instant(rs.getTimestamp("matched_at")),
                instant(rs.getTimestamp("provider_transaction_at")), instant(rs.getTimestamp("sms_received_at")),
                instant(rs.getTimestamp("backend_received_at")), rs.getString("matching_status"),
                rs.getString("verification_status"), rs.getString("settlement_status"),
                revealReference ? rs.getString("provider_transaction_reference")
                        : maskReference(rs.getString("provider_transaction_reference")),
                rs.getLong("receiving_bank_account_id"), rs.getString("payer_phone_masked"),
                rs.getString("payer_validation_status"), rs.getString("account_validation_status"),
                rs.getString("timestamp_validation_status")), depositId);
    }

    private DepositVerificationResponse withMaskedReference(DepositVerificationResponse row) {
        String reference = row.transactionReference();
        String masked = reference == null || reference.length() <= 4
                ? "••••" : "*".repeat(reference.length() - 4) + reference.substring(reference.length() - 4);
        return new DepositVerificationResponse(row.verificationId(), row.depositClaimId(), row.statementEntryId(),
                row.receivingBankAccountId(), row.statementRecordedByUserId(), masked, row.clearedAmount(), row.currency(), row.transactionDate(),
                row.outcome(), row.evidenceSource(), row.synthetic(), row.verifierUserId(), row.verifiedAt());
    }

    private void enqueueDepositNotification(DepositClaim claim, String eventType, String eventKey,
            NotificationPriority priority, Map<String, Object> variables) {
        notificationEvents.enqueueTemplated(new TemplatedNotificationEventRequest(eventKey, eventType,
                NotificationCategory.DEPOSIT, priority, List.of(claim.getPlayer().getId()),
                "/wallet/deposits/" + claim.getId(), null, variables));
    }

    private static String publicDepositRejectionReason(DepositRejectionReason reason) {
        return switch (reason) {
            case DUPLICATE_OR_ALREADY_USED -> "DUPLICATE_REQUEST";
            case PAYMENT_NOT_SETTLED -> "PAYMENT_NOT_SETTLED";
            default -> "INVALID_DETAILS";
        };
    }

    @Transactional(readOnly = true)
    public DepositPostingResponse getPosting(Long depositId) {
        return jdbc.query("""
                select id, deposit_claim_id, posting_reference, currency, simulated, verifier_user_id,
                       approver_user_id, approval_maker_user_id, statement_recorded_by_user_id,
                       verification_attempt_id, created_at
                from deposit_accounting_journals where deposit_claim_id=?
                """, (rs, row) -> posting(rs), depositId).stream().findFirst()
                .orElseThrow(() -> new NotFoundException("DEPOSIT_POSTING_NOT_FOUND",
                        "No financial posting exists for this deposit"));
    }

    @Transactional(readOnly = true)
    public List<DepositVerificationDiscrepancyResponse> verificationDiscrepancies() {
        return jdbc.query("""
                select c.id deposit_claim_id, j.id journal_id,
                       c.normalized_payment_reference as normalized_telebirr_reference,
                       c.submitted_cash_amount, c.currency,
                       case
                         when j.id is null then 'APPROVED_WITHOUT_JOURNAL'
                         when j.player_reference_match=true then 'PLAYER_REFERENCE_ONLY_JOURNAL'
                         when v.id is null or v.outcome<>'MATCHED' then 'MISSING_SUCCESSFUL_VERIFICATION'
                         when s.id is null then 'MISSING_STATEMENT_EVIDENCE'
                         when s.receiving_bank_account_id<>c.receiving_bank_account_id then 'RECEIVING_ACCOUNT_MISMATCH'
                         when s.transaction_reference<>c.normalized_payment_reference then 'REFERENCE_MISMATCH'
                         when s.amount<>c.submitted_cash_amount or s.currency<>c.currency then 'AMOUNT_OR_CURRENCY_MISMATCH'
                         when s.settlement_state<>'SETTLED' then 'PAYMENT_NOT_SETTLED'
                         when exists (select 1 from payment_gateway_events e
                           where e.payment_provider='TELEBIRR'
                             and e.receiving_bank_account_id=s.receiving_bank_account_id
                             and e.normalized_transaction_reference=s.transaction_reference
                             and e.event_kind='REVERSAL' and e.ingestion_status='ACCEPTED') then 'PAYMENT_REVERSED'
                         when j.approval_maker_user_id is null then 'MISSING_APPROVAL_MAKER'
                         when v.reviewer_user_id is null or v.reviewer_user_id<>j.verifier_user_id then 'VERIFIER_ATTRIBUTION_MISMATCH'
                         when not exists (select 1 from users u
                           where u.id=j.verifier_user_id and u.status='ACTIVE' and u.identity_type='STAFF'
                             and exists (select 1 from user_staff_roles assignment
                               join staff_roles assigned_role on assigned_role.role_key=assignment.role_key
                                 and assigned_role.active=1
                               join staff_role_permissions role_permission on role_permission.role_key=assigned_role.role_key
                                 and role_permission.permission_key='FINANCE_DEPOSIT_VERIFY'
                               where assignment.user_id=u.id))
                              then 'VERIFIER_NO_LONGER_AUTHORIZED'
                         when not (j.approval_maker_user_id <=> c.approval_maker_user_id) then 'APPROVAL_MAKER_MISMATCH'
                         when s.recorded_by_user_id=j.verifier_user_id or s.recorded_by_user_id=j.approver_user_id
                              or j.verifier_user_id=j.approver_user_id then 'SEPARATION_OF_DUTIES_FAILURE'
                         when j.evidence_policy_version=0 then 'HISTORICAL_EVIDENCE_NOT_ATTESTED'
                         else 'VERIFICATION_POLICY_REVIEW_REQUIRED'
                       end discrepancy
                from deposit_claims c
                left join deposit_accounting_journals j on j.deposit_claim_id=c.id
                left join deposit_verification_attempts v on v.id=j.verification_attempt_id
                left join deposit_bank_statement_entries s on s.id=v.statement_entry_id
                where c.status='APPROVED' and (
                    j.id is null or j.evidence_policy_version=0 or j.player_reference_match=true
                    or v.id is null or v.outcome<>'MATCHED' or s.id is null
                    or s.receiving_bank_account_id<>c.receiving_bank_account_id
                    or s.transaction_reference<>c.normalized_payment_reference
                    or s.amount<>c.submitted_cash_amount or s.currency<>c.currency
                    or s.settlement_state<>'SETTLED'
                    or j.approval_maker_user_id is null
                    or v.reviewer_user_id is null or v.reviewer_user_id<>j.verifier_user_id
                    or not exists (select 1 from users u
                      where u.id=j.verifier_user_id and u.status='ACTIVE' and u.identity_type='STAFF'
                        and exists (select 1 from user_staff_roles assignment
                          join staff_roles assigned_role on assigned_role.role_key=assignment.role_key
                            and assigned_role.active=1
                          join staff_role_permissions role_permission on role_permission.role_key=assigned_role.role_key
                            and role_permission.permission_key='FINANCE_DEPOSIT_VERIFY'
                          where assignment.user_id=u.id))
                    or not (j.approval_maker_user_id <=> c.approval_maker_user_id)
                    or exists (select 1 from payment_gateway_events e
                      where e.payment_provider='TELEBIRR'
                        and e.receiving_bank_account_id=s.receiving_bank_account_id
                        and e.normalized_transaction_reference=s.transaction_reference
                        and e.event_kind='REVERSAL' and e.ingestion_status='ACCEPTED')
                    or s.recorded_by_user_id=j.verifier_user_id or s.recorded_by_user_id=j.approver_user_id
                    or j.verifier_user_id=j.approver_user_id
                )
                order by c.id
                """, (rs, row) -> new DepositVerificationDiscrepancyResponse(rs.getLong("deposit_claim_id"),
                    nullableLong(rs, "journal_id"), maskReference(rs.getString("normalized_telebirr_reference")),
                    rs.getBigDecimal("submitted_cash_amount"), rs.getString("currency"),
                    rs.getString("discrepancy")));
    }

    private String matchOutcome(DepositClaim claim, BankStatement statement) {
        if (claim.getReceivingBankAccountId() == null
                || !claim.getReceivingBankAccountId().equals(statement.receivingBankAccountId())) {
            return "RECEIVING_ACCOUNT_MISMATCH";
        }
        if (statement.synthetic() && !SYNTHETIC_SOURCE.equals(statement.source())) {
            return "UNTRUSTED_EVIDENCE";
        }
        if (!statement.synthetic() && !"BANK_STATEMENT_RECONCILIATION".equals(statement.source())) {
            return "UNTRUSTED_EVIDENCE";
        }
        if (!referenceNormalizer.normalize(statement.reference())
                .equals(claim.getNormalizedTelebirrReference())) {
            return "REFERENCE_MISMATCH";
        }
        if (!"ETB".equals(statement.currency()) || !claim.getCurrency().equals(statement.currency())) {
            return "CURRENCY_MISMATCH";
        }
        if (MoneyValues.money(claim.getSubmittedCashAmount()).compareTo(MoneyValues.money(statement.amount())) != 0) {
            return "AMOUNT_MISMATCH";
        }
        if (!"SETTLED".equals(statement.settlementState())) {
            return "UNSETTLED_OR_REVERSED";
        }
        if (statement.transactionDate().isAfter(LocalDate.now())) {
            return "FUTURE_TRANSACTION_DATE";
        }
        return "MATCHED";
    }

    private long insertVerification(Long depositId, Long verifierId, String outcome, Long statementEntryId,
            String evidenceSource) {
        Instant verifiedAt = "MATCHED".equals(outcome) ? Instant.now() : null;
        jdbc.update("""
                insert into deposit_verification_attempts
                (deposit_claim_id, statement_entry_id, reviewer_user_id, outcome, exception_reason,
                 evidence_source, created_at, verified_at)
                values (?, ?, ?, ?, ?, ?, ?, ?)
                """, depositId, statementEntryId, verifierId, outcome, "MATCHED".equals(outcome) ? null : outcome,
                evidenceSource,
                Timestamp.from(verifiedAt == null ? Instant.now() : verifiedAt),
                verifiedAt == null ? null : Timestamp.from(verifiedAt));
        return jdbc.queryForObject("select last_insert_id()", Long.class);
    }

    private Long findMatchedPlayerReferenceVerificationId(Long depositId) {
        return jdbc.query("""
                select id from deposit_verification_attempts
                where deposit_claim_id=? and statement_entry_id is null and outcome='MATCHED'
                  and evidence_source in (?, ?)
                order by id desc limit 1
                """, rs -> rs.next() ? rs.getLong(1) : null, depositId, SYNTHETIC_SOURCE,
                PLAYER_REFERENCE_MATCH);
    }

    private Long findMatchedStatementVerificationId(Long depositId, Long statementEntryId) {
        return jdbc.query("""
                select id from deposit_verification_attempts
                where deposit_claim_id=? and statement_entry_id=? and outcome='MATCHED'
                order by id desc limit 1
                """, rs -> rs.next() ? rs.getLong(1) : null, depositId, statementEntryId);
    }

    private BankStatement findStatement(Long id) {
        return findStatement(id, false);
    }

    private BankStatement findStatement(Long id, boolean lockForVerification) {
        String sql = """
                select s.id, s.receiving_bank_account_id, s.transaction_reference, s.amount, s.currency,
                       s.transaction_date, s.settlement_state, s.source, s.synthetic, s.recorded_by_user_id
                from deposit_bank_statement_entries s
                where s.id=?
                """ + (lockForVerification ? " for update" : "");
        return jdbc.query(sql, (rs, row) -> new BankStatement(rs.getLong("id"),
                    rs.getLong("receiving_bank_account_id"), rs.getString("transaction_reference"),
                    rs.getBigDecimal("amount"), rs.getString("currency"), rs.getDate("transaction_date").toLocalDate(),
                    rs.getString("settlement_state"), rs.getString("source"), rs.getBoolean("synthetic"),
                    rs.getLong("recorded_by_user_id")), id).stream().findFirst()
                .orElseThrow(() -> new NotFoundException("BANK_STATEMENT_ENTRY_NOT_FOUND",
                        "Bank statement entry not found"));
    }

    private void reserveStatementEvidence(Long depositId, Long statementEntryId) {
        Long existingDepositId = jdbc.query("""
                select deposit_claim_id from deposit_statement_evidence_matches
                where statement_entry_id=? for update
                """, rs -> rs.next() ? rs.getLong(1) : null, statementEntryId);
        if (existingDepositId != null) {
            if (!existingDepositId.equals(depositId)) {
                throw new ConflictException("DEPOSIT_BANK_TRANSACTION_ALREADY_USED",
                        "This bank transaction has already been matched to another deposit");
            }
            return;
        }
        jdbc.update("""
                insert into deposit_statement_evidence_matches
                (statement_entry_id, deposit_claim_id, matched_at)
                values (?, ?, ?)
                """, statementEntryId, depositId, Timestamp.from(Instant.now()));
    }

    private DepositVerificationResponse latestVerification(Long depositId) {
        Long id = jdbc.query("""
                select id from deposit_verification_attempts
                where deposit_claim_id=? order by id desc limit 1
                """, rs -> rs.next() ? rs.getLong(1) : null, depositId);
        if (id == null) {
            throw new ConflictException("DEPOSIT_VERIFICATION_REQUIRED",
                    "No payment reference verification record exists");
        }
        return toVerification(id);
    }

    private DepositVerificationResponse toVerification(Long id) {
        return jdbc.query("""
                select v.id, v.deposit_claim_id, v.statement_entry_id, v.reviewer_user_id, v.outcome,
                       v.evidence_source, v.created_at, s.receiving_bank_account_id, s.recorded_by_user_id, s.transaction_reference,
                       s.amount, s.currency, s.transaction_date, s.synthetic,
                       c.normalized_payment_reference as normalized_telebirr_reference
                from deposit_verification_attempts v
                left join deposit_bank_statement_entries s on s.id=v.statement_entry_id
                join deposit_claims c on c.id=v.deposit_claim_id
                where v.id=? and v.deposit_claim_id is not null
                """, (rs, row) -> new DepositVerificationResponse(rs.getLong("id"),
                    rs.getLong("deposit_claim_id"), nullableLong(rs, "statement_entry_id"),
                    nullableLong(rs, "receiving_bank_account_id"), nullableLong(rs, "recorded_by_user_id"),
                    rs.getString("transaction_reference") == null
                            ? rs.getString("normalized_telebirr_reference") : rs.getString("transaction_reference"),
                    rs.getBigDecimal("amount"), rs.getString("currency"),
                    rs.getDate("transaction_date") == null ? null : rs.getDate("transaction_date").toLocalDate(),
                    rs.getString("outcome"), rs.getString("evidence_source"),
                    rs.getBoolean("synthetic") || SYNTHETIC_SOURCE.equals(rs.getString("evidence_source")),
                    rs.getLong("reviewer_user_id"), rs.getTimestamp("created_at").toInstant()), id).stream()
                .findFirst().orElseThrow(() -> new NotFoundException("DEPOSIT_VERIFICATION_NOT_FOUND",
                        "Deposit verification record not found"));
    }

    private DepositPostingResponse posting(ResultSet rs) throws SQLException {
        Long journalId = rs.getLong("id");
        List<DepositJournalLineResponse> lines = jdbc.query("""
                select line_number, account_code, debit_amount, credit_amount, currency
                from deposit_accounting_journal_lines where journal_id=? order by line_number
                """, (line, row) -> new DepositJournalLineResponse(line.getInt("line_number"),
                    line.getString("account_code"), line.getBigDecimal("debit_amount"),
                    line.getBigDecimal("credit_amount"), line.getString("currency")), journalId);
        BigDecimal balanceBefore = transactions.findFirstByReferenceTypeAndReferenceIdOrderByCreatedAtDescIdDesc(
                        "DEPOSIT_CLAIM", rs.getLong("deposit_claim_id"))
                .map(WalletTransaction::getTransferableBalanceBefore).orElse(BigDecimal.ZERO.setScale(2));
        BigDecimal balanceAfter = transactions.findFirstByReferenceTypeAndReferenceIdOrderByCreatedAtDescIdDesc(
                        "DEPOSIT_CLAIM", rs.getLong("deposit_claim_id"))
                .map(WalletTransaction::getTransferableBalanceAfter).orElse(balanceBefore);
        return new DepositPostingResponse(journalId, rs.getLong("deposit_claim_id"),
                rs.getString("posting_reference"), rs.getString("currency"), rs.getBoolean("simulated"),
                balanceBefore, balanceAfter, rs.getLong("verifier_user_id"), rs.getLong("approver_user_id"),
                nullableLong(rs, "approval_maker_user_id"), nullableLong(rs, "statement_recorded_by_user_id"),
                nullableLong(rs, "verification_attempt_id"),
                rs.getTimestamp("created_at").toInstant(), lines);
    }

    private void assertBalancedJournal(Long journalId, BigDecimal amount) {
        List<BigDecimal> totals = jdbc.query("""
                select coalesce(sum(debit_amount),0), coalesce(sum(credit_amount),0)
                from deposit_accounting_journal_lines where journal_id=?
                """, (rs, row) -> List.of(rs.getBigDecimal(1), rs.getBigDecimal(2)), journalId)
                .stream().findFirst().orElseThrow();
        if (totals.get(0).compareTo(totals.get(1)) != 0 || totals.get(0).compareTo(amount) != 0) {
            throw new IllegalStateException("Player deposit journal is not balanced");
        }
    }

    private Long findReservedPaymentEventForPosting(DepositClaim claim) {
        Long paymentEventId = jdbc.query("""
                select payment_event_id
                from deposit_payment_match_selections
                where deposit_claim_id=? and matching_result='EXACT'
                for update
                """, rs -> rs.next() ? rs.getLong(1) : null, claim.getId());
        if (paymentEventId == null) {
            if (claim.getVerificationMode() == DepositVerificationMode.SMS_ASSISTED) {
                throw new ConflictException("DEPOSIT_SMS_PAYMENT_RESERVATION_REQUIRED",
                        "The SMS-assisted payment reservation is unavailable; return the deposit to review");
            }
            return null;
        }
        ReservedPayment payment = jdbc.query("""
                select id, payment_provider, receiving_bank_account_id, normalized_transaction_reference,
                       event_kind, transaction_direction, amount, currency, matching_status,
                       verification_status, settlement_status
                from payment_gateway_events where id=? for update
                """, rs -> rs.next() ? new ReservedPayment(
                rs.getLong("id"), rs.getString("payment_provider"), rs.getLong("receiving_bank_account_id"),
                rs.getString("normalized_transaction_reference"), rs.getString("event_kind"),
                rs.getString("transaction_direction"), rs.getBigDecimal("amount"), rs.getString("currency"),
                rs.getString("matching_status"), rs.getString("verification_status"),
                rs.getString("settlement_status")) : null, paymentEventId);
        boolean exact = payment != null && "TELEBIRR".equals(payment.provider())
                && claim.getReceivingBankAccountId() != null
                && claim.getReceivingBankAccountId().equals(payment.receivingAccountId())
                && claim.getNormalizedTelebirrReference().equals(payment.normalizedReference())
                && "PAYMENT".equals(payment.eventKind())
                && "INCOMING".equals(payment.direction())
                && payment.amount() != null
                && payment.amount().compareTo(claim.getSubmittedCashAmount()) == 0
                && claim.getCurrency().equals(payment.currency())
                && "MATCHED".equals(payment.matchingStatus())
                && "UNVERIFIED".equals(payment.verificationStatus())
                && "UNKNOWN".equals(payment.settlementStatus());
        if (!exact || hasAcceptedReversal(payment.provider(), payment.receivingAccountId(),
                payment.normalizedReference())) {
            throw new ConflictException("DEPOSIT_PAYMENT_RESERVATION_NOT_ELIGIBLE",
                    "The matched SMS payment is reversed, changed, or no longer eligible for manual review");
        }
        return payment.id();
    }

    private boolean hasAcceptedReversal(String provider, Long receivingAccountId, String normalizedReference) {
        return !jdbc.query("""
                select id from payment_gateway_events
                where payment_provider=? and receiving_bank_account_id=?
                  and normalized_transaction_reference=? and event_kind='REVERSAL'
                  and ingestion_status='ACCEPTED'
                order by id limit 1 for update
                """, (rs, row) -> rs.getLong(1), provider, receivingAccountId, normalizedReference).isEmpty();
    }

    private void requireExistingPosting(Long depositId) {
        if (jdbc.queryForObject("select count(*) from deposit_accounting_journals where deposit_claim_id=?",
                Integer.class, depositId) != 1) {
            throw new ConflictException("DEPOSIT_POSTING_INCONSISTENT",
                    "Approved deposit is missing its unique accounting journal");
        }
    }

    private DepositClaimResponse toDepositResponse(DepositClaim claim) {
        var instructions = paymentProvider.currentInstructions();
        return new DepositClaimResponse(claim.getId(), claim.getOperationId(), claim.getPlayer().getId(),
                claim.getReceivingBankAccountId(), claim.getPlayer().getDisplayName(), claim.getPlayer().getNormalizedPhone(),
                claim.getSubmittedCashAmount(), claim.getCurrency(), claim.getConversionRateSnapshot(),
                claim.getCalculatedCreditAmount(), maskReference(claim.getNormalizedTelebirrReference()), claim.getStatus().name(),
                claim.getVerificationMode().name(),
                claim.getSubmittedAt(), claim.getReviewedBy() == null ? null : claim.getReviewedBy().getId(),
                claim.getReviewedAt(), claim.getReviewNote(),
                claim.getVerifiedBy() == null ? null : claim.getVerifiedBy().getId(), claim.getVerifiedAt(),
                jdbc.query("""
                        select s.recorded_by_user_id from deposit_verification_attempts v
                        join deposit_bank_statement_entries s on s.id=v.statement_entry_id
                        where v.deposit_claim_id=? and v.outcome='MATCHED'
                        order by v.id desc limit 1
                        """, rs -> rs.next() ? rs.getLong(1) : null, claim.getId()),
                hasSufficientVerificationEvidence(claim),
                new PaymentInstructionsResponse(instructions.providerName(), instructions.businessAccount(),
                        instructions.paymentInstructions(), instructions.currency()),
                claim.getApprovalPaymentReference() == null ? null : maskReference(claim.getApprovalPaymentReference()),
                claim.getApprovalReason() == null ? null : claim.getApprovalReason().name(),
                claim.getApprovalMaker() == null ? null : claim.getApprovalMaker().getId(),
                claim.getApprovalSubmittedAt(), null, claim.getSubmissionMethod().name(),
                claim.getRecipientAccountSuffix(), claim.getPlayerTransactionAt(),
                claim.getPaymentProvider(), maskReference(claim.getNormalizedPaymentReference()));
    }

    private boolean hasSufficientVerificationEvidence(DepositClaim claim) {
        Long verifierId = jdbc.query("""
                select v.reviewer_user_id
                from deposit_verification_attempts v
                join deposit_bank_statement_entries s on s.id=v.statement_entry_id
                where v.id=(select max(id) from deposit_verification_attempts where deposit_claim_id=?)
                  and v.outcome='MATCHED' and s.settlement_state='SETTLED'
                  and s.receiving_bank_account_id=? and s.transaction_reference=?
                  and s.amount=? and s.currency=?
                  and s.recorded_by_user_id<>v.reviewer_user_id
                  and (s.synthetic=false or ?=true)
                  and ((s.synthetic=false and s.source='BANK_STATEMENT_RECONCILIATION'
                        and v.evidence_source='BANK_STATEMENT_RECONCILIATION')
                    or (s.synthetic=true and s.source=? and v.evidence_source=?))
                  and not exists (select 1 from payment_gateway_events e
                    where e.payment_provider='TELEBIRR' and e.receiving_bank_account_id=s.receiving_bank_account_id
                      and e.normalized_transaction_reference=s.transaction_reference
                      and e.event_kind='REVERSAL' and e.ingestion_status='ACCEPTED')
                """, rs -> rs.next() ? rs.getLong(1) : null, claim.getId(), claim.getReceivingBankAccountId(),
                claim.getNormalizedTelebirrReference(), claim.getSubmittedCashAmount(), claim.getCurrency(),
                simulationEnabled, SYNTHETIC_SOURCE, SYNTHETIC_SOURCE);
        if (verifierId == null || claim.getVerifiedBy() == null
                || !verifierId.equals(claim.getVerifiedBy().getId()) || claim.getVerifiedAt() == null) return false;
        return users.findById(verifierId).filter(User::isActive)
                .map(user -> user.getEffectiveStaffPermissions().contains("FINANCE_DEPOSIT_VERIFY"))
                .orElse(false);
    }

    private DepositStatementEntryResponse statementEntryResponse(BankStatement statement, boolean revealReference) {
        return new DepositStatementEntryResponse(statement.id(), statement.receivingBankAccountId(),
                revealReference ? statement.reference() : maskReference(statement.reference()), statement.amount(),
                statement.currency(), statement.transactionDate(), statement.settlementState(), statement.source(),
                statement.recordedByUserId());
    }

    private String maskReference(String reference) {
        if (reference == null || reference.length() <= 4) return "••••";
        return "*".repeat(reference.length() - 4) + reference.substring(reference.length() - 4);
    }

    private User requireFinancePermission(BingoUserPrincipal principal, String permission) {
        principal.requirePermission(permission);
        return principal.getUser();
    }

    private User requireCurrentFinancePermission(BingoUserPrincipal principal, String permission) {
        staffAuthorization.requireCurrentPermission(principal, permission);
        return principal.getUser();
    }

    private Long nullableLong(ResultSet rs, String column) throws SQLException {
        long value = rs.getLong(column);
        return rs.wasNull() ? null : value;
    }

    private static Instant instant(Timestamp timestamp) {
        return timestamp == null ? null : timestamp.toInstant();
    }

    private record BankStatement(Long id, Long receivingBankAccountId, String reference, BigDecimal amount,
            String currency, LocalDate transactionDate, String settlementState, String source,
            boolean synthetic, Long recordedByUserId) { }

    private record ReservedPayment(Long id, String provider, Long receivingAccountId, String normalizedReference,
            String eventKind, String direction, BigDecimal amount, String currency, String matchingStatus,
            String verificationStatus, String settlementStatus) { }

    private record PostingEvidence(Long verificationAttemptId, Long verifierUserId, Long statementEntryId,
            Long receivingAccountId, String reference, BigDecimal amount, String currency, String settlementState,
            String source, boolean synthetic, Long statementRecordedByUserId, LocalDate transactionDate, String outcome,
            String evidenceSource, Timestamp verifiedAt) { }

}
