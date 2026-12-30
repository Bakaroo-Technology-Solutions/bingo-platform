package com.bakaroo.bingo.backend.feature.wallet.service;

import com.bakaroo.bingo.backend.common.exception.BadRequestException;
import com.bakaroo.bingo.backend.common.reporting.StableReportPageable;
import com.bakaroo.bingo.backend.common.exception.ConflictException;
import com.bakaroo.bingo.backend.common.exception.NotFoundException;
import com.bakaroo.bingo.backend.common.exception.PersistedConflictException;
import com.bakaroo.bingo.backend.common.idempotency.IdempotentResult;
import com.bakaroo.bingo.backend.common.idempotency.IdempotencyService;
import com.bakaroo.bingo.backend.common.money.MoneyValues;
import com.bakaroo.bingo.backend.common.request.RequestHashService;
import com.bakaroo.bingo.backend.feature.auth.service.BingoUserPrincipal;
import com.bakaroo.bingo.backend.feature.notification.dto.TemplatedNotificationEventRequest;
import com.bakaroo.bingo.backend.feature.notification.entity.NotificationCategory;
import com.bakaroo.bingo.backend.feature.notification.entity.NotificationPriority;
import com.bakaroo.bingo.backend.feature.notification.service.NotificationEventService;
import com.bakaroo.bingo.backend.feature.user.entity.User;
import com.bakaroo.bingo.backend.feature.auth.permission.StaffPermission;
import com.bakaroo.bingo.backend.feature.user.repository.UserRepository;
import com.bakaroo.bingo.backend.feature.wallet.config.WalletProperties;
import com.bakaroo.bingo.backend.feature.wallet.dto.DepositClaimRequest;
import com.bakaroo.bingo.backend.feature.wallet.dto.DepositClaimResponse;
import com.bakaroo.bingo.backend.feature.wallet.dto.PlayerDepositReceivingAccountResponse;
import com.bakaroo.bingo.backend.feature.wallet.dto.DepositReviewRequest;
import com.bakaroo.bingo.backend.feature.wallet.dto.DepositReportResponse;
import com.bakaroo.bingo.backend.feature.wallet.dto.PaymentInstructionsResponse;
import com.bakaroo.bingo.backend.feature.wallet.dto.WalletAdjustmentRequest;
import com.bakaroo.bingo.backend.feature.wallet.dto.WalletAdjustmentResponse;
import com.bakaroo.bingo.backend.feature.wallet.dto.WalletBalanceResponse;
import com.bakaroo.bingo.backend.feature.wallet.dto.WalletTransactionResponse;
import com.bakaroo.bingo.backend.feature.wallet.entity.DepositClaim;
import com.bakaroo.bingo.backend.feature.wallet.entity.DepositClaimStatus;
import com.bakaroo.bingo.backend.feature.wallet.entity.DepositSubmissionMethod;
import com.bakaroo.bingo.backend.feature.wallet.entity.Wallet;
import com.bakaroo.bingo.backend.feature.wallet.entity.WalletTransaction;
import com.bakaroo.bingo.backend.feature.wallet.entity.WalletTransactionType;
import com.bakaroo.bingo.backend.feature.wallet.payment.PaymentProvider;
import com.bakaroo.bingo.backend.feature.wallet.repository.DepositClaimRepository;
import com.bakaroo.bingo.backend.feature.wallet.repository.WalletRepository;
import com.bakaroo.bingo.backend.feature.wallet.repository.WalletTransactionRepository;
import com.bakaroo.bingo.backend.feature.wallet.service.PaymentGatewayPayerPhoneFingerprintService.Fingerprint;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.beans.factory.annotation.Value;

@Service
public class WalletService {

    private static final BigDecimal MINIMUM_DEPOSIT_AMOUNT = new BigDecimal("0.01");

    private final WalletRepository walletRepository;
    private final WalletTransactionRepository walletTransactionRepository;
    private final DepositClaimRepository depositClaimRepository;
    private final UserRepository userRepository;
    private final WalletProperties walletProperties;
    private final PaymentProvider paymentProvider;
    private final TelebirrReferenceNormalizer telebirrReferenceNormalizer;
    private final IdempotencyService idempotencyService;
    private final RequestHashService requestHashService;
    private final DepositBankAccountService depositBankAccountService;
    private final WalletDepositPolicyService depositPolicyService;
    private final JdbcTemplate jdbc;
    private final NotificationEventService notificationEvents;
    private final PaymentGatewayPayerPhoneFingerprintService phoneFingerprints;
    private final PaymentGatewayClaimConflictRecorder claimConflictRecorder;
    private final PaymentGatewayReferenceLockService referenceLocks;
    private final ApplicationEventPublisher applicationEvents;
    private final boolean simulationEnabled;

    public WalletService(WalletRepository walletRepository,
            WalletTransactionRepository walletTransactionRepository,
            DepositClaimRepository depositClaimRepository,
            UserRepository userRepository,
            WalletProperties walletProperties,
            PaymentProvider paymentProvider,
            TelebirrReferenceNormalizer telebirrReferenceNormalizer,
            IdempotencyService idempotencyService,
            RequestHashService requestHashService,
            DepositBankAccountService depositBankAccountService,
            WalletDepositPolicyService depositPolicyService,
            JdbcTemplate jdbc,
            NotificationEventService notificationEvents,
            PaymentGatewayPayerPhoneFingerprintService phoneFingerprints,
            PaymentGatewayClaimConflictRecorder claimConflictRecorder,
            PaymentGatewayReferenceLockService referenceLocks,
            ApplicationEventPublisher applicationEvents,
            @Value("${app.wallet.deposit-simulation-enabled:false}") boolean simulationEnabled) {
        this.walletRepository = walletRepository;
        this.walletTransactionRepository = walletTransactionRepository;
        this.depositClaimRepository = depositClaimRepository;
        this.userRepository = userRepository;
        this.walletProperties = walletProperties;
        this.paymentProvider = paymentProvider;
        this.telebirrReferenceNormalizer = telebirrReferenceNormalizer;
        this.idempotencyService = idempotencyService;
        this.requestHashService = requestHashService;
        this.depositBankAccountService = depositBankAccountService;
        this.depositPolicyService = depositPolicyService;
        this.jdbc = jdbc;
        this.notificationEvents = notificationEvents;
        this.phoneFingerprints = phoneFingerprints;
        this.claimConflictRecorder = claimConflictRecorder;
        this.referenceLocks = referenceLocks;
        this.applicationEvents = applicationEvents;
        this.simulationEnabled = simulationEnabled;
    }

    @Transactional
    public WalletBalanceResponse getBalance(BingoUserPrincipal principal) {
        User player = requirePlayer(principal);
        Wallet wallet = ensureWallet(player);
        BigDecimal depositMaximumAmount = depositPolicyService.currentMaximumAmount();
        return new WalletBalanceResponse(wallet.getId(), wallet.getCurrency(), wallet.getAvailableBalance(),
                wallet.getPromotionalBalance(), wallet.getTotalBalance(), wallet.getUpdatedAt(),
                MINIMUM_DEPOSIT_AMOUNT, depositMaximumAmount.toPlainString());
    }

    @Transactional
    public Page<WalletTransactionResponse> getTransactions(BingoUserPrincipal principal, Pageable pageable) {
        User player = requirePlayer(principal);
        ensureWallet(player);
        return walletTransactionRepository.findByOwnerId(player.getId(), pageable).map(this::toTransactionResponse);
    }

    @Transactional(readOnly = true)
    public Page<WalletTransactionResponse> getAdminPlayerTransactions(Long playerId, Pageable pageable) {
        requirePlayerTarget(playerId);
        return walletTransactionRepository.findByOwnerId(playerId, pageable).map(this::toTransactionResponse);
    }

    @Transactional(readOnly = true)
    public Page<DepositClaimResponse> getOwnDeposits(BingoUserPrincipal principal, Pageable pageable) {
        User player = requirePlayer(principal);
        return depositClaimRepository.findByPlayerId(player.getId(), pageable)
                .map(claim -> toDepositResponse(claim, false));
    }

    @Transactional(readOnly = true)
    public Page<DepositClaimResponse> getAdminPlayerDeposits(Long playerId, Pageable pageable,
            BingoUserPrincipal principal) {
        User viewer = requireFinanceViewer(principal);
        requirePlayerTarget(playerId);
        return depositClaimRepository.findByPlayerId(playerId, pageable)
                .map(claim -> toDepositResponse(claim, canVerifyReference(viewer, claim)));
    }

    @Transactional(readOnly = true)
    public Page<DepositClaimResponse> getAdminDeposits(DepositClaimStatus status, String query, Pageable pageable,
            BingoUserPrincipal principal) {
        User viewer = requireFinanceViewer(principal);
        String normalizedQuery = query == null || query.isBlank() ? null : query.trim().toLowerCase(Locale.ROOT);
        Long referenceId = null;
        if (normalizedQuery != null) {
            try {
                referenceId = Long.valueOf(normalizedQuery);
            } catch (NumberFormatException ignored) {
                referenceId = null;
            }
        }
        Page<DepositClaim> page = depositClaimRepository.searchAdminDeposits(status, normalizedQuery, referenceId, pageable);
        return page.map(claim -> toDepositResponse(claim, canVerifyReference(viewer, claim)));
    }

    @Transactional(readOnly = true)
    public DepositClaimResponse getAdminDeposit(Long depositId, BingoUserPrincipal principal) {
        User viewer = requireFinanceViewer(principal);
        DepositClaim claim = depositClaimRepository.findById(depositId)
                .orElseThrow(() -> new NotFoundException("DEPOSIT_NOT_FOUND", "Deposit not found"));
        return toDepositResponse(claim, canVerifyReference(viewer, claim));
    }

    @Transactional(readOnly = true)
    public java.util.List<PlayerDepositReceivingAccountResponse> playerDepositAccounts(BingoUserPrincipal principal) {
        requirePlayer(principal);
        return depositBankAccountService.playerEligibleAccounts(walletProperties.currency());
    }

    @Transactional(readOnly = true)
    public Page<DepositReportResponse> depositReport(
            Instant from, Instant to, String query, DepositClaimStatus status, Pageable pageable) {
        String normalizedQuery = query == null || query.isBlank() ? null : query.trim().toLowerCase(Locale.ROOT);
        Long numericQuery = null;
        if (normalizedQuery != null) {
            try {
                numericQuery = Long.valueOf(normalizedQuery);
            } catch (NumberFormatException ignored) {
                numericQuery = null;
            }
        }
        return depositClaimRepository
                .searchReport(from, to, normalizedQuery, numericQuery, status,
                        StableReportPageable.withDefault(pageable, "submittedAt"))
                .map(DepositReportResponse::from);
    }

    @Transactional(noRollbackFor = PersistedConflictException.class)
    public IdempotentResult<DepositClaimResponse> submitDeposit(BingoUserPrincipal principal,
            DepositClaimRequest request,
            String idempotencyKey) {
        User player = requirePlayer(principal);
        if (!walletProperties.currency().equalsIgnoreCase(request.currency())) {
            throw new BadRequestException("UNSUPPORTED_CURRENCY",
                    "Only " + walletProperties.currency() + " deposits are supported");
        }
        BigDecimal submittedAmount = request.submittedCashAmount();
        if (submittedAmount == null || submittedAmount.compareTo(MINIMUM_DEPOSIT_AMOUNT) < 0) {
            throw new BadRequestException("DEPOSIT_AMOUNT_BELOW_MINIMUM", "Deposit amount must be at least 0.01");
        }
        if (submittedAmount.scale() > 2 || submittedAmount.precision() - submittedAmount.scale() > 17) {
            throw new BadRequestException("DEPOSIT_AMOUNT_PRECISION_INVALID",
                    "Deposit amount must have no more than 17 integer digits and 2 decimal places");
        }
        if (BigDecimal.ONE.compareTo(walletProperties.depositConversionRate()) != 0) {
            throw new ConflictException("DEPOSIT_CONVERSION_UNSUPPORTED",
                    "Deposits require a configured 1:1 cash-to-credit conversion rate");
        }
        String normalizedReference = telebirrReferenceNormalizer.normalize(request.telebirrReference());
        referenceLocks.lock(normalizedReference);
        String requestHash = requestHashService.hash("POST", "/api/v1/wallet/deposits", request);
        String operationId = UUID.randomUUID().toString();

        try {
            return idempotencyService.execute(
                    player.getId(), idempotencyKey, requestHash, operationId,
                    HttpStatus.CREATED.value(), DepositClaimResponse.class, () -> {
                    BigDecimal maximumDepositAmount = depositPolicyService.currentMaximumAmount();
                    if (submittedAmount.compareTo(maximumDepositAmount) > 0) {
                        throw new BadRequestException("DEPOSIT_AMOUNT_ABOVE_MAXIMUM",
                                "Deposit amount exceeds the configured maximum of "
                                        + maximumDepositAmount.toPlainString());
                    }
                    com.bakaroo.bingo.backend.feature.wallet.dto.DepositBankAccountResponse receivingAccount = null;
                    if (request.receivingBankAccountId() != null) {
                        receivingAccount = depositBankAccountService.requireActive(
                                request.receivingBankAccountId(), request.currency());
                    }
                    String paymentProviderCode = receivingAccount == null
                            ? paymentProvider.currentInstructions().providerName()
                            : receivingAccount.paymentProviderCode();
                    if (paymentProviderCode == null || paymentProviderCode.isBlank()) {
                        paymentProviderCode = receivingAccount == null
                                ? null
                                : PaymentGatewayProviderCatalog.providerCodeForReceivingAccount(
                                        receivingAccount.bankName());
                    }
                    if (!PaymentGatewayProviderCatalog.supportsPlayerDeposits(paymentProviderCode)) {
                        throw new BadRequestException("UNSUPPORTED_PAYMENT_PROVIDER",
                                "The selected payment provider is not available for player deposits");
                    }
                    DepositClaim existingClaim = depositClaimRepository
                            .findByPaymentProviderAndNormalizedPaymentReference(
                                    paymentProviderCode, normalizedReference).orElse(null);
                    Instant submittedAt = Instant.now();
                    String payerPhoneNumber = request.payerPhoneNumber();
                    if (payerPhoneNumber == null || payerPhoneNumber.isBlank()) {
                        payerPhoneNumber = player.getNormalizedPhone();
                    }
                    Fingerprint payerFingerprint = phoneFingerprints.create(
                            payerPhoneNumber, submittedAt);
                    if (existingClaim != null) {
                        boolean competing = !existingClaim.getPlayer().getId().equals(player.getId())
                                || existingClaim.getSubmittedCashAmount().compareTo(submittedAmount) != 0
                                || !existingClaim.getCurrency().equals(request.currency())
                                || !java.util.Objects.equals(existingClaim.getReceivingBankAccountId(),
                                        request.receivingBankAccountId())
                                || !java.util.Objects.equals(existingClaim.getPayerPhoneFingerprint(),
                                        payerFingerprint == null ? null : payerFingerprint.value());
                        if (competing) {
                            claimConflictRecorder.record(paymentProviderCode, existingClaim.getId(),
                                    normalizedReference, player.getId(), submittedAmount, request.currency(),
                                    request.receivingBankAccountId(),
                                    payerFingerprint, operationId);
                        }
                        throw new PersistedConflictException("DUPLICATE_TELEBIRR_REFERENCE",
                                "That payment reference has already been submitted");
                    }

                    BigDecimal cashAmount = MoneyValues.requireMoneyPrecision(request.submittedCashAmount());
                    BigDecimal conversionRate = MoneyValues.conversionRate(walletProperties.depositConversionRate());
                    BigDecimal creditAmount = MoneyValues.creditAmount(cashAmount, conversionRate);

                    DepositClaim claim = DepositClaim.create(
                            player,
                            cashAmount,
                            walletProperties.currency(),
                            conversionRate,
                            creditAmount,
                            normalizedReference,
                            operationId,
                            submittedAt,
                            request.receivingBankAccountId(),
                            payerFingerprint == null ? null : payerFingerprint.value(),
                            payerFingerprint == null ? null : payerFingerprint.keyId(),
                            payerFingerprint == null ? null : payerFingerprint.expiresAt(),
                            request.recipientAccountSuffix(),
                            request.playerTransactionAt());
                    claim.setPaymentIdentity(paymentProviderCode, normalizedReference);
                    claim.setSubmissionMethod(request.submissionMethod() == null
                            ? DepositSubmissionMethod.MANUAL : request.submissionMethod());
                    claim = depositClaimRepository.save(claim);
                    applicationEvents.publishEvent(new PaymentGatewayDepositSubmitted(claim.getId()));

                    notificationEvents.enqueueTemplated(new TemplatedNotificationEventRequest(
                            "deposit:" + claim.getId() + ":submitted", "DEPOSIT_SUBMITTED",
                            NotificationCategory.DEPOSIT, NotificationPriority.NORMAL,
                            java.util.List.of(player.getId()), "/wallet/deposits/" + claim.getId(), null,
                            java.util.Map.of("amount", claim.getSubmittedCashAmount(), "currency", claim.getCurrency())));

                    return toDepositResponse(claim, false);
                    });
        } catch (org.springframework.dao.DataIntegrityViolationException exception) {
            if (isDuplicatePaymentReference(exception)) {
                throw new ConflictException("DUPLICATE_TELEBIRR_REFERENCE",
                        "That payment reference has already been submitted");
            }
            throw exception;
        }
    }

    private boolean isDuplicatePaymentReference(Throwable failure) {
        for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
            if (cause instanceof org.hibernate.exception.ConstraintViolationException constraintFailure
                    && ("uk_deposit_claims_provider_reference".equalsIgnoreCase(
                            constraintFailure.getConstraintName())
                    || "uk_deposit_claims_reference".equalsIgnoreCase(constraintFailure.getConstraintName()))) {
                return true;
            }
            String message = cause.getMessage();
            if (message != null && (message.toLowerCase(Locale.ROOT)
                    .contains("uk_deposit_claims_provider_reference")
                    || message.toLowerCase(Locale.ROOT).contains("uk_deposit_claims_reference"))) {
                return true;
            }
        }
        return false;
    }

    @Transactional
    public IdempotentResult<DepositClaimResponse> approveDeposit(Long depositId,
            BingoUserPrincipal principal,
            DepositReviewRequest request,
            String idempotencyKey) {
        principal.requirePermission(StaffPermission.FINANCE_DEPOSIT_APPROVAL_PREPARE.name());
        throw new ConflictException("DEPOSIT_VERIFICATION_REQUIRED",
                "An unverified deposit cannot be approved or credited");
    }

    @Transactional
    public IdempotentResult<WalletAdjustmentResponse> adjustPlayerWallet(Long playerId,
            BingoUserPrincipal principal,
            WalletAdjustmentRequest request,
            String idempotencyKey) {
        principal.requirePermission(StaffPermission.FINANCE_WALLET_ADJUSTMENT_REQUEST.name());
        throw new ConflictException("WALLET_ADJUSTMENT_MAKER_CHECKER_REQUIRED",
                "Direct wallet adjustments are disabled; submit a maker-checker request instead");
    }

    @Transactional(readOnly = true)
    public PaymentInstructionsResponse currentPaymentInstructions() {
        return toPaymentInstructions();
    }

    @Transactional
    public Wallet createWalletIfMissing(User owner) {
        return ensureWallet(owner);
    }

    private User requirePlayer(BingoUserPrincipal principal) {
        User user = principal.getUser();
        if (!user.isPlayerIdentity()) {
            throw new BadRequestException("PLAYER_ROLE_REQUIRED", "This endpoint is available to player accounts only");
        }
        return user;
    }

    private User requirePlayerTarget(Long playerId) {
        return userRepository.findById(playerId)
                .filter(User::isPlayerIdentity)
                .orElseThrow(() -> new NotFoundException("PLAYER_NOT_FOUND", "Player account not found"));
    }

    private Wallet ensureWallet(User owner) {
        return walletRepository.findByOwnerId(owner.getId()).orElseGet(() -> {
            // MySQL's unique-key upsert recovers concurrent first-wallet creation
            // without poisoning the current transaction after a duplicate insert.
            walletRepository.insertIfMissing(owner.getId(), walletProperties.currency());
            return walletRepository.findByOwnerIdForUpdate(owner.getId()).orElseThrow(
                    () -> new IllegalStateException("Wallet provisioning did not create or recover a wallet"));
        });
    }

    private Wallet lockWalletForUpdate(User owner) {
        return walletRepository.findByOwnerIdForUpdate(owner.getId()).orElseGet(() -> ensureWallet(owner));
    }

    private WalletTransactionResponse toTransactionResponse(WalletTransaction transaction) {
        return new WalletTransactionResponse(
                transaction.getId(),
                transaction.getOperationId(),
                transaction.getTransactionType().name(),
                transaction.getAmount(),
                transaction.getBalanceBefore(),
                transaction.getBalanceAfter(),
                transaction.getTransferableBalanceBefore(),
                transaction.getTransferableBalanceAfter(),
                transaction.getPromotionalBalanceBefore(),
                transaction.getPromotionalBalanceAfter(),
                transaction.getCurrency(),
                transaction.getReferenceType(),
                transaction.getReferenceId(),
                transaction.getNote(),
                transaction.getMetadataJson(),
                transaction.getCreatedAt());
    }

    private DepositClaimResponse toDepositResponse(DepositClaim claim) {
        return toDepositResponse(claim, true);
    }

    private DepositClaimResponse toDepositResponse(DepositClaim claim, boolean revealReference) {
        return new DepositClaimResponse(
                claim.getId(),
                claim.getOperationId(),
                claim.getPlayer().getId(),
                claim.getReceivingBankAccountId(),
                claim.getPlayer().getDisplayName(),
                claim.getPlayer().getNormalizedPhone(),
                claim.getSubmittedCashAmount(),
                claim.getCurrency(),
                claim.getConversionRateSnapshot(),
                claim.getCalculatedCreditAmount(),
                revealReference ? claim.getNormalizedTelebirrReference() : maskReference(claim.getNormalizedTelebirrReference()),
                claim.getStatus().name(),
                claim.getVerificationMode().name(),
                claim.getSubmittedAt(),
                claim.getReviewedBy() == null ? null : claim.getReviewedBy().getId(),
                claim.getReviewedAt(),
                claim.getReviewNote(),
                claim.getVerifiedBy() == null ? null : claim.getVerifiedBy().getId(),
                claim.getVerifiedAt(),
                jdbc.query("""
                        select s.recorded_by_user_id from deposit_verification_attempts v
                        join deposit_bank_statement_entries s on s.id=v.statement_entry_id
                        where v.deposit_claim_id=? and v.outcome='MATCHED'
                        order by v.id desc limit 1
                        """, rs -> rs.next() ? rs.getLong(1) : null, claim.getId()),
                hasSufficientVerificationEvidence(claim),
                toPaymentInstructions(),
                claim.getApprovalPaymentReference() == null
                        ? null
                        : revealReference ? claim.getApprovalPaymentReference()
                                : maskReference(claim.getApprovalPaymentReference()),
                claim.getApprovalReason() == null ? null : claim.getApprovalReason().name(),
                claim.getApprovalMaker() == null ? null : claim.getApprovalMaker().getId(),
                claim.getApprovalSubmittedAt(),
                paymentProgress(claim),
                claim.getSubmissionMethod().name(),
                claim.getRecipientAccountSuffix(),
                claim.getPlayerTransactionAt(),
                claim.getPaymentProvider(),
                revealReference ? claim.getNormalizedPaymentReference()
                        : maskReference(claim.getNormalizedPaymentReference()));
    }

    private boolean hasSufficientVerificationEvidence(DepositClaim claim) {
        if (claim.getReceivingBankAccountId() == null || claim.getVerifiedBy() == null || claim.getVerifiedAt() == null) {
            return false;
        }
        Integer count = jdbc.queryForObject("""
                select count(*) from deposit_verification_attempts v
                join deposit_bank_statement_entries s on s.id=v.statement_entry_id
                join users verifier on verifier.id=v.reviewer_user_id
                    and verifier.status='ACTIVE' and verifier.identity_type='STAFF'
                where exists (
                    select 1 from user_staff_roles assignment
                    join staff_roles assigned_role on assigned_role.role_key=assignment.role_key
                        and assigned_role.active=1
                    join staff_role_permissions role_permission on role_permission.role_key=assigned_role.role_key
                        and role_permission.permission_key='FINANCE_DEPOSIT_VERIFY'
                    where assignment.user_id=verifier.id
                )
                  and v.id=(select max(id) from deposit_verification_attempts where deposit_claim_id=?)
                  and v.outcome='MATCHED' and v.reviewer_user_id=? and s.settlement_state='SETTLED'
                  and s.receiving_bank_account_id=? and s.transaction_reference=?
                  and s.amount=? and s.currency=?
                  and s.recorded_by_user_id<>v.reviewer_user_id
                  and ((s.synthetic=false and s.source='BANK_STATEMENT_RECONCILIATION'
                        and v.evidence_source='BANK_STATEMENT_RECONCILIATION')
                    or (s.synthetic=true and ?=true and s.source='SYNTHETIC_QA_BANK_STATEMENT'
                        and v.evidence_source='SYNTHETIC_QA_BANK_STATEMENT'))
                  and not exists (select 1 from payment_gateway_events e
                    where e.payment_provider='TELEBIRR' and e.receiving_bank_account_id=s.receiving_bank_account_id
                      and e.normalized_transaction_reference=s.transaction_reference
                      and e.event_kind='REVERSAL' and e.ingestion_status='ACCEPTED')
                """, Integer.class, claim.getId(), claim.getVerifiedBy().getId(),
                claim.getReceivingBankAccountId(), claim.getNormalizedTelebirrReference(),
                claim.getSubmittedCashAmount(), claim.getCurrency(), simulationEnabled);
        return count != null && count > 0;
    }

    private String paymentProgress(DepositClaim claim) {
        if (claim.getStatus() != DepositClaimStatus.PENDING) {
            return null;
        }
        return jdbc.queryForObject("""
                select case
                    when exists (
                        select 1 from payment_gateway_exceptions
                        where deposit_claim_id=? and status='OPEN'
                    ) or exists (
                        select 1 from deposit_payment_claim_conflicts
                        where existing_deposit_claim_id=? and status='OPEN'
                    ) then 'ADDITIONAL_REVIEW_REQUIRED'
                    when exists (
                        select 1 from deposit_payment_matches
                        where deposit_claim_id=? and matching_result in ('EXACT', 'MANUAL_LINK')
                    ) then 'PAYMENT_MATCHED'
                    when exists (
                        select 1 from deposit_payment_matches
                        where deposit_claim_id=? and matching_result in ('MISMATCH', 'AMBIGUOUS')
                    ) then 'ADDITIONAL_REVIEW_REQUIRED'
                    else 'WAITING_FOR_PAYMENT'
                end
                """, String.class, claim.getId(), claim.getId(), claim.getId(), claim.getId());
    }

    private User requireFinanceViewer(BingoUserPrincipal principal) {
        User user = principal.getUser();
        if (!user.isActive() || !user.hasStaffPermission(StaffPermission.FINANCE_DEPOSIT_VIEW)) {
            throw new ConflictException("DEPOSIT_STAFF_AUTHORIZATION_REQUIRED",
                    "An active staff account with deposit-view permission is required");
        }
        return user;
    }

    private boolean canVerifyReference(User viewer, DepositClaim claim) {
        return viewer.isActive() && claim.getReceivingBankAccountId() != null && claim.getVerifiedBy() == null
                && (claim.getStatus() == DepositClaimStatus.PENDING
                                && viewer.hasStaffPermission(StaffPermission.FINANCE_DEPOSIT_VERIFY)
                        || claim.getStatus() == DepositClaimStatus.REJECTED
                                && viewer.hasStaffPermission(StaffPermission.FINANCE_DEPOSIT_APPROVAL_PREPARE));
    }

    private String maskReference(String reference) {
        if (reference == null || reference.length() <= 4) return "••••";
        return "*".repeat(reference.length() - 4) + reference.substring(reference.length() - 4);
    }

    private PaymentInstructionsResponse toPaymentInstructions() {
        var current = paymentProvider.currentInstructions();
        return new PaymentInstructionsResponse(
                current.providerName(),
                current.businessAccount(),
                current.paymentInstructions(),
                current.currency());
    }
}
