package com.bakaroo.bingo.backend.feature.wallet.service;

import com.bakaroo.bingo.backend.common.exception.BadRequestException;
import com.bakaroo.bingo.backend.common.exception.ConflictException;
import com.bakaroo.bingo.backend.common.exception.NotFoundException;
import com.bakaroo.bingo.backend.common.idempotency.IdempotencyService;
import com.bakaroo.bingo.backend.common.idempotency.IdempotentResult;
import com.bakaroo.bingo.backend.common.money.MoneyValues;
import com.bakaroo.bingo.backend.common.request.RequestHashService;
import com.bakaroo.bingo.backend.feature.accounting.service.FinancialLedgerLine;
import com.bakaroo.bingo.backend.feature.accounting.service.FinancialLedgerPosting;
import com.bakaroo.bingo.backend.feature.accounting.service.FinancialLedgerService;
import com.bakaroo.bingo.backend.feature.auth.service.BingoUserPrincipal;
import com.bakaroo.bingo.backend.feature.auth.service.TransactionalStaffAuthorizationService;
import com.bakaroo.bingo.backend.feature.notification.dto.TemplatedNotificationEventRequest;
import com.bakaroo.bingo.backend.feature.notification.entity.NotificationCategory;
import com.bakaroo.bingo.backend.feature.notification.entity.NotificationPriority;
import com.bakaroo.bingo.backend.feature.notification.service.NotificationEventService;
import com.bakaroo.bingo.backend.feature.user.entity.User;
import com.bakaroo.bingo.backend.feature.wallet.config.WalletProperties;
import com.bakaroo.bingo.backend.feature.wallet.dto.WithdrawalRequestDto;
import com.bakaroo.bingo.backend.feature.wallet.dto.WithdrawalResponse;
import com.bakaroo.bingo.backend.feature.wallet.dto.WithdrawalReviewDto;
import com.bakaroo.bingo.backend.feature.wallet.dto.WalletWithdrawalPolicyRequest;
import com.bakaroo.bingo.backend.feature.wallet.dto.WalletWithdrawalPolicyResponse;
import com.bakaroo.bingo.backend.feature.wallet.dto.PlayerWithdrawalLimitsResponse;
import com.bakaroo.bingo.backend.feature.wallet.entity.Wallet;
import com.bakaroo.bingo.backend.feature.wallet.entity.WithdrawalApprovalReason;
import com.bakaroo.bingo.backend.feature.wallet.entity.WalletTransaction;
import com.bakaroo.bingo.backend.feature.wallet.entity.WalletTransactionType;
import com.bakaroo.bingo.backend.feature.wallet.entity.WithdrawalRequest;
import com.bakaroo.bingo.backend.feature.wallet.entity.WithdrawalRejectionReason;
import com.bakaroo.bingo.backend.feature.wallet.entity.WithdrawalStatus;
import com.bakaroo.bingo.backend.feature.wallet.entity.WalletWithdrawalPolicy;
import com.bakaroo.bingo.backend.feature.wallet.repository.WalletRepository;
import com.bakaroo.bingo.backend.feature.wallet.repository.WalletTransactionRepository;
import com.bakaroo.bingo.backend.feature.wallet.repository.WithdrawalRequestRepository;
import com.bakaroo.bingo.backend.feature.wallet.repository.WithdrawalTransferReferenceReservationRepository;
import com.bakaroo.bingo.backend.feature.wallet.repository.WalletWithdrawalPolicyRepository;
import java.math.BigDecimal;
import java.time.Instant;
import java.math.RoundingMode;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import org.springframework.dao.CannotAcquireLockException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class WithdrawalService {
    private final WithdrawalRequestRepository requests;
    private final WalletRepository wallets;
    private final WalletTransactionRepository transactions;
    private final WalletProperties properties;
    private final IdempotencyService idempotency;
    private final RequestHashService hashes;
    private final WithdrawalTransferReferenceReservationRepository referenceReservations;
    private final WithdrawalReferenceNormalizer referenceNormalizer;
    private final WalletWithdrawalPolicyRepository policyRepository;
    private final FinancialLedgerService financialLedgerService;
    private final NotificationEventService notificationEvents;
    private final TransactionalStaffAuthorizationService staffAuthorization;

    public WithdrawalService(WithdrawalRequestRepository requests, WalletRepository wallets,
            WalletTransactionRepository transactions, WalletProperties properties, IdempotencyService idempotency,
            RequestHashService hashes, WithdrawalTransferReferenceReservationRepository referenceReservations,
            WithdrawalReferenceNormalizer referenceNormalizer, WalletWithdrawalPolicyRepository policyRepository,
            FinancialLedgerService financialLedgerService, NotificationEventService notificationEvents,
            TransactionalStaffAuthorizationService staffAuthorization) {
        this.requests = requests;
        this.wallets = wallets;
        this.transactions = transactions;
        this.properties = properties;
        this.idempotency = idempotency;
        this.hashes = hashes;
        this.referenceReservations = referenceReservations;
        this.referenceNormalizer = referenceNormalizer;
        this.policyRepository = policyRepository;
        this.financialLedgerService = financialLedgerService;
        this.notificationEvents = notificationEvents;
        this.staffAuthorization = staffAuthorization;
    }

    @Transactional(readOnly = true)
    public Page<WithdrawalResponse> own(BingoUserPrincipal principal, Pageable page) {
        return requests.findByPlayerIdOrderByCreatedAtDescIdDesc(principal.getUser().getId(), page)
                .map(WithdrawalResponse::fromPlayer);
    }

    @Transactional(readOnly = true)
    public Page<WithdrawalResponse> search(String query, WithdrawalStatus status, Pageable page) {
        String normalized = query == null || query.isBlank() ? null : query.trim().toLowerCase(Locale.ROOT);
        Long id = null;
        if (normalized != null) {
            try {
                id = Long.valueOf(normalized);
            } catch (NumberFormatException ignored) {
                // Search by the text fields when query isn't a numeric request ID.
            }
        }
        return requests.search(normalized, id, status, page).map(WithdrawalResponse::from);
    }

    @Transactional(readOnly = true)
    public WithdrawalResponse getAdminWithdrawal(Long id) {
        WithdrawalRequest request = requests.findById(id)
                .orElseThrow(() -> new NotFoundException("WITHDRAWAL_NOT_FOUND", "Withdrawal not found"));
        return WithdrawalResponse.from(request);
    }

    @Transactional
    public IdempotentResult<WithdrawalResponse> submit(BingoUserPrincipal principal, WithdrawalRequestDto dto,
            String idempotencyKey) {
        User player = principal.getUser();
        if (!player.isPlayerIdentity()) {
            throw new BadRequestException("PLAYER_ROLE_REQUIRED", "Player account required");
        }
        if (!properties.currency().equalsIgnoreCase(dto.currency())) {
            throw new BadRequestException("UNSUPPORTED_CURRENCY", "Unsupported currency");
        }
        String destinationType = dto.destinationType().toUpperCase(Locale.ROOT);
        if (destinationType.equals("TELEBIRR") && (dto.phoneNumber() == null || dto.phoneNumber().isBlank())) {
            throw new BadRequestException("PHONE_REQUIRED", "Telebirr phone number is required");
        }
        if (destinationType.equals("BANK")
                && (dto.bankName() == null || dto.bankName().isBlank()
                        || dto.accountNumber() == null || dto.accountNumber().isBlank())) {
            throw new BadRequestException("BANK_DETAILS_REQUIRED", "Bank name and account number are required");
        }
        BigDecimal amount;
        try {
            amount = MoneyValues.requireMoneyPrecision(dto.amount());
        } catch (IllegalArgumentException exception) {
            throw new BadRequestException("INVALID_AMOUNT_PRECISION", "Withdrawal amounts must fit two decimal places");
        }
        if (amount.signum() <= 0) {
            throw new BadRequestException("WITHDRAWAL_AMOUNT_INVALID", "Withdrawal amount must be greater than zero");
        }
        String hash = hashes.hash("POST", "/api/v1/wallet/withdrawals", dto);
        String operationId = UUID.randomUUID().toString();
        return idempotency.execute(player.getId(), idempotencyKey, hash, operationId,
                HttpStatus.CREATED.value(), WithdrawalResponse.class, () -> {
                    Instant now = Instant.now();
                    var limits = currentLimits(now);
                    if (amount.compareTo(limits.minimumAmount()) < 0
                            || amount.compareTo(limits.maximumAmount()) > 0) {
                        throw new BadRequestException("WITHDRAWAL_AMOUNT_OUT_OF_RANGE",
                                "Withdrawal amount must be between " + limits.minimumAmount().toPlainString()
                                        + " and " + limits.maximumAmount().toPlainString() + " ETB");
                    }
                    Wallet wallet = wallets.findByOwnerIdForUpdate(player.getId())
                            .orElseThrow(() -> new NotFoundException("WALLET_NOT_FOUND", "Wallet not found"));
                    enforceDailyLimits(player.getId(), amount, limits, now);
                    BigDecimal before = wallet.getAvailableBalance();
                    if (before.compareTo(amount) < 0) {
                        throw new ConflictException("INSUFFICIENT_BALANCE", "Available wallet balance is insufficient");
                    }
                    BigDecimal after = MoneyValues.money(before.subtract(amount));
                    wallet.setAvailableBalance(after);
                    WithdrawalRequest request = requests.save(WithdrawalRequest.create(player, operationId, amount,
                            wallet.getCurrency(), destinationType, dto.accountName().trim(), blank(dto.phoneNumber()),
                            blank(dto.bankName()), blank(dto.accountNumber()), Instant.now()));
                    transactions.save(WalletTransaction.create(wallet, operationId,
                            WalletTransactionType.WALLET_WITHDRAWAL_DEBIT, amount, before, after,
                            wallet.getPromotionalBalance(), wallet.getPromotionalBalance(), wallet.getCurrency(),
                            "WALLET_WITHDRAWAL", request.getId(), "Withdrawal request submitted", null, Instant.now()));
                    postLedger(request, "WITHDRAWAL_REQUEST", operationId, player.getId(),
                            "Withdrawal request submitted", Instant.now(), List.of(
                                    FinancialLedgerLine.debit("PLAYER_WALLET_LIABILITY", player.getId(), amount),
                                    FinancialLedgerLine.credit("WITHDRAWAL_PAYABLE", null, amount)));
                    enqueueWithdrawalNotification(request, "WITHDRAWAL_SUBMITTED",
                            "withdrawal:" + request.getId() + ":submitted", NotificationPriority.NORMAL,
                            Map.of("amount", amount, "currency", request.getCurrency()));
                    return WithdrawalResponse.from(request);
                });
    }

    @Transactional(readOnly = true)
    public WalletWithdrawalPolicyResponse currentPolicy() {
        Instant now = Instant.now();
        return policyRepository.findAllByEnabledTrueOrderByEffectiveFromDescIdDesc().stream()
                .filter(policy -> policy.isActiveNow(now)).findFirst()
                .map(policy -> WalletWithdrawalPolicyResponse.from(policy, now))
                .orElseGet(() -> new WalletWithdrawalPolicyResponse(null, true, properties.withdrawalMinimumAmount(),
                        properties.withdrawalMaximumAmount(), properties.withdrawalDailyAmountLimit(), properties.withdrawalDailyRequestLimit(), properties.currency(), Instant.EPOCH, null, null,
                        "Deployment fallback policy", Instant.EPOCH, Instant.EPOCH, true));
    }

    @Transactional(readOnly = true)
    public PlayerWithdrawalLimitsResponse playerLimits(BingoUserPrincipal principal) {
        Instant now = Instant.now();
        WithdrawalLimits limits = currentLimits(now);
        Instant start = WithdrawalDailyWindow.start(now);
        var rows = requests.findPlayerSince(principal.getUser().getId(), start);
        BigDecimal used = BigDecimal.ZERO;
        long count = 0;
        for (WithdrawalRequest row : rows) {
            if (!countsTowardLimits(row.getStatus())) continue;
            used = used.add(row.getAmount()); count++;
        }
        return new PlayerWithdrawalLimitsResponse(limits.minimumAmount, limits.maximumAmount, limits.dailyAmountLimit,
                used.setScale(2, RoundingMode.UNNECESSARY), limits.dailyRequestLimit, count, properties.currency(),
                WithdrawalDailyWindow.BUSINESS_ZONE.getId(), start);
    }

    @Transactional(readOnly = true)
    public Page<WalletWithdrawalPolicyResponse> policyHistory(String query, Boolean enabled, Pageable pageable) {
        return policyRepository.searchHistory(query == null || query.isBlank() ? null : query.trim().toLowerCase(Locale.ROOT),
                enabled, pageable).map(policy -> WalletWithdrawalPolicyResponse.from(policy, Instant.now()));
    }

    @Transactional
    public IdempotentResult<WalletWithdrawalPolicyResponse> savePolicy(BingoUserPrincipal principal, WalletWithdrawalPolicyRequest request, String idempotencyKey) {
        requireCurrentPermission(principal, "FINANCE_WITHDRAWAL_POLICY_MANAGE");
        String hash = hashes.hash("POST", "/api/v1/admin/wallet/withdrawals/policy", request);
        return idempotency.execute(principal.getUser().getId(), idempotencyKey, hash, UUID.randomUUID().toString(),
                HttpStatus.OK.value(), WalletWithdrawalPolicyResponse.class, () -> savePolicyOnce(principal, request));
    }

    @Transactional
    public WalletWithdrawalPolicyResponse savePolicy(BingoUserPrincipal principal, WalletWithdrawalPolicyRequest request) {
        return savePolicy(principal, request, UUID.randomUUID().toString()).body();
    }

    private WalletWithdrawalPolicyResponse savePolicyOnce(BingoUserPrincipal principal, WalletWithdrawalPolicyRequest request) {
        BigDecimal minimum;
        BigDecimal maximum;
        try {
            minimum = MoneyValues.requireMoneyPrecision(request.minimumAmount());
            maximum = MoneyValues.requireMoneyPrecision(request.maximumAmount());
        } catch (IllegalArgumentException exception) {
            throw new BadRequestException("INVALID_AMOUNT_PRECISION", "Withdrawal limits must fit two decimal places");
        }
        if (minimum.compareTo(maximum) > 0) throw new BadRequestException("INVALID_WITHDRAWAL_POLICY_RANGE",
                "Withdrawal maximum must be greater than or equal to its minimum");
        if (!properties.currency().equalsIgnoreCase(request.currency())) throw new BadRequestException("UNSUPPORTED_CURRENCY",
                "Withdrawal policy currency must match the wallet currency");
        if (request.effectiveUntil() != null && !request.effectiveUntil().isAfter(request.effectiveFrom()))
            throw new BadRequestException("INVALID_POLICY_WINDOW", "Policy end must be after its start");
        if (request.enabled()) ensureNoOverlappingPolicy(request.effectiveFrom(), request.effectiveUntil(), null);
        Instant now = Instant.now();
        BigDecimal dailyAmountLimit = MoneyValues.requireMoneyPrecision(request.dailyAmountLimit());
        var saved = policyRepository.save(WalletWithdrawalPolicy.create(request.enabled(), minimum, maximum,
                dailyAmountLimit, request.dailyRequestLimit(),
                request.currency().toUpperCase(Locale.ROOT), request.effectiveFrom(), request.effectiveUntil(),
                principal.getUser(), request.reason(), now));
        return WalletWithdrawalPolicyResponse.from(saved, now);
    }

    @Transactional
    public IdempotentResult<WalletWithdrawalPolicyResponse> setPolicyStatus(BingoUserPrincipal principal, Long policyId, boolean enabled, String idempotencyKey) {
        requireCurrentPermission(principal, "FINANCE_WITHDRAWAL_POLICY_MANAGE");
        String path = "/api/v1/admin/wallet/withdrawals/policy/" + policyId + "/status";
        String hash = hashes.hash("PUT", path, java.util.Map.of("enabled", enabled));
        return idempotency.execute(principal.getUser().getId(), idempotencyKey, hash, UUID.randomUUID().toString(),
                HttpStatus.OK.value(), WalletWithdrawalPolicyResponse.class, () -> setPolicyStatusOnce(principal, policyId, enabled));
    }

    @Transactional
    public WalletWithdrawalPolicyResponse setPolicyStatus(BingoUserPrincipal principal, Long policyId, boolean enabled) {
        return setPolicyStatus(principal, policyId, enabled, UUID.randomUUID().toString()).body();
    }

    private WalletWithdrawalPolicyResponse setPolicyStatusOnce(BingoUserPrincipal principal, Long policyId, boolean enabled) {
        var policy = policyRepository.findById(policyId).orElseThrow(() -> new NotFoundException(
                "WALLET_WITHDRAWAL_POLICY_NOT_FOUND", "Wallet withdrawal policy not found"));
        if (enabled) ensureNoOverlappingPolicy(policy.getEffectiveFrom(), policy.getEffectiveUntil(), policy.getId());
        policy.setEnabled(enabled);
        policy.setChangedBy(principal.getUser());
        return WalletWithdrawalPolicyResponse.from(policy, Instant.now());
    }

    private WithdrawalLimits currentLimits(Instant now) {
        return policyRepository.findAllByEnabledTrueOrderByEffectiveFromDescIdDesc().stream()
                .filter(policy -> policy.isActiveNow(now)).findFirst()
                .map(policy -> new WithdrawalLimits(policy.getMinimumAmount(), policy.getMaximumAmount(), policy.getDailyAmountLimit(), policy.getDailyRequestLimit()))
                .orElseGet(() -> new WithdrawalLimits(properties.withdrawalMinimumAmount(), properties.withdrawalMaximumAmount(), properties.withdrawalDailyAmountLimit(), properties.withdrawalDailyRequestLimit()));
    }

    private void enforceDailyLimits(Long playerId, BigDecimal amount, WithdrawalLimits limits, Instant now) {
        Instant start = WithdrawalDailyWindow.start(now);
        BigDecimal used = BigDecimal.ZERO;
        long count = 0;
        for (WithdrawalRequest row : requests.findPlayerSinceForUpdate(playerId, start)) {
            if (!countsTowardLimits(row.getStatus())) continue;
            used = used.add(row.getAmount()); count++;
        }
        if (count >= limits.dailyRequestLimit) throw new ConflictException("WITHDRAWAL_DAILY_REQUEST_LIMIT_REACHED", "Daily withdrawal request limit reached");
        if (used.add(amount).compareTo(limits.dailyAmountLimit) > 0) throw new ConflictException("WITHDRAWAL_DAILY_AMOUNT_LIMIT_REACHED", "Daily withdrawal amount limit exceeded");
    }

    private boolean countsTowardLimits(WithdrawalStatus status) {
        return status == WithdrawalStatus.PENDING || status == WithdrawalStatus.COMPLETION_PENDING || status == WithdrawalStatus.COMPLETED;
    }

    private void ensureNoOverlappingPolicy(Instant from, Instant until, Long excludedId) {
        boolean overlaps = policyRepository.findAllByEnabledTrueOrderByEffectiveFromDescIdDesc().stream()
                .filter(existing -> excludedId == null || !excludedId.equals(existing.getId()))
                .anyMatch(existing -> (until == null || existing.getEffectiveFrom().isBefore(until))
                        && (existing.getEffectiveUntil() == null || existing.getEffectiveUntil().isAfter(from)));
        if (overlaps) throw new ConflictException("WALLET_WITHDRAWAL_POLICY_ALREADY_ACTIVE",
                "An enabled withdrawal policy already overlaps this effective period. Disable it or choose a different period.");
    }

    private record WithdrawalLimits(BigDecimal minimumAmount, BigDecimal maximumAmount, BigDecimal dailyAmountLimit, int dailyRequestLimit) {}

    /** Maker records the external payment that is ready for independent approval. */
    @Transactional
    public IdempotentResult<WithdrawalResponse> submitCompletion(Long id, BingoUserPrincipal principal,
            WithdrawalReviewDto dto, String idempotencyKey) {
        requireCurrentPermission(principal, "FINANCE_WITHDRAWAL_PREPARE");
        User maker = principal.getUser();
        if (dto.transferReference() == null || dto.transferReference().isBlank()) {
            throw new BadRequestException("TRANSFER_REFERENCE_REQUIRED", "The external transfer reference is required");
        }
        String normalizedReference = referenceNormalizer.normalize(dto.transferReference());
        if (dto.approvalReason() == null) {
            throw new BadRequestException("WITHDRAWAL_APPROVAL_REASON_REQUIRED", "A payout approval reason is required");
        }
        String path = "/api/v1/admin/wallet/withdrawals/" + id + "/completion";
        String hash = hashes.hash("POST", path, dto);
        String operationId = "WITHDRAWAL-" + id + "-PAYMENT";
        return idempotency.execute(maker.getId(), idempotencyKey, hash, UUID.randomUUID().toString(),
                HttpStatus.OK.value(), WithdrawalResponse.class, () -> {
                    WithdrawalRequest request = lockRequest(id);
                    if (request.getStatus() != WithdrawalStatus.PENDING) {
                        throw alreadyReviewed();
                    }
                    if (maker.getId().equals(request.getPlayer().getId())) {
                        throw new ConflictException("WITHDRAWAL_SELF_REVIEW", "You cannot submit payment for your own withdrawal");
                    }
                    String reference = dto.transferReference().trim();
                    Instant now = Instant.now();
                    referenceReservations.reserve(providerKey(request), normalizedReference, request.getId(), now);
                    request.requestCompletion(maker, reference, normalizedReference, providerKey(request),
                            blank(dto.paymentEvidence()), blank(dto.reviewNote()), dto.approvalReason(), now);
                    postLedger(request, "WITHDRAWAL_PAYMENT_SUBMITTED", operationId, maker.getId(),
                            "External withdrawal payment submitted for independent review", now, List.of(
                                    FinancialLedgerLine.debit("WITHDRAWAL_PAYABLE", null, request.getAmount()),
                                    FinancialLedgerLine.credit("WITHDRAWAL_SUSPENSE", null, request.getAmount())));
                    enqueueWithdrawalNotification(request, "WITHDRAWAL_COMPLETION_PENDING",
                            "withdrawal:" + id + ":completion-pending", NotificationPriority.NORMAL,
                            Map.of("amount", request.getAmount(), "currency", request.getCurrency()));
                    return WithdrawalResponse.from(requests.save(request));
                });
    }

    /** Checker confirms a maker's pending external payment; no wallet credit is repeated. */
    @Transactional
    public IdempotentResult<WithdrawalResponse> complete(Long id, BingoUserPrincipal principal, String idempotencyKey) {
        requireCurrentPermission(principal, "FINANCE_WITHDRAWAL_CONFIRM");
        User checker = principal.getUser();
        String path = "/api/v1/admin/wallet/withdrawals/" + id + "/complete";
        String hash = hashes.hash("POST", path, Map.of());
        String operationId = "WITHDRAWAL-" + id + "-COMPLETION";
        try {
            return idempotency.execute(checker.getId(), idempotencyKey, hash, operationId,
                    HttpStatus.OK.value(), WithdrawalResponse.class, () -> {
                    WithdrawalRequest request = lockRequest(id);
                    if (request.getStatus() != WithdrawalStatus.COMPLETION_PENDING) {
                        throw alreadyReviewed();
                    }
                    User maker = request.getCompletionMaker();
                    if (maker == null || !maker.isActive()
                            || !maker.getEffectiveStaffPermissions().contains("FINANCE_WITHDRAWAL_PREPARE")) {
                        throw new ConflictException("WITHDRAWAL_COMPLETION_MAKER_NOT_AUTHORIZED",
                                "The payment maker is no longer authorized to prepare withdrawals");
                    }
                    if (request.getCompletionMaker() == null
                            || checker.getId().equals(request.getCompletionMaker().getId())
                            || checker.getId().equals(request.getPlayer().getId())) {
                        throw new ConflictException("WITHDRAWAL_SEPARATION_OF_DUTIES_REQUIRED",
                                "The payment maker and completion checker must be different staff members");
                    }
                    Instant now = Instant.now();
                    request.complete(checker, null, now);
                    postLedger(request, "WITHDRAWAL_PAYMENT_COMPLETED", operationId, checker.getId(),
                            "Verified external withdrawal payment", now, List.of(
                                    FinancialLedgerLine.debit("WITHDRAWAL_SUSPENSE", null, request.getAmount()),
                                    FinancialLedgerLine.credit("BANK_CASH_ASSET", null, request.getAmount())));
                    WithdrawalRequest completed = requests.save(request);
                    enqueueWithdrawalNotification(completed, "WITHDRAWAL_COMPLETED",
                            "withdrawal:" + id + ":completed", NotificationPriority.HIGH,
                            Map.of("amount", completed.getAmount(), "currency", completed.getCurrency()));
                    return WithdrawalResponse.from(completed);
                    });
        } catch (CannotAcquireLockException concurrentCompletion) {
            throw new ConflictException("WITHDRAWAL_COMPLETION_CONCURRENT_UPDATE",
                    "Another completion review is in progress; reload the withdrawal before retrying");
        }
    }

    @Transactional
    public IdempotentResult<WithdrawalResponse> reject(Long id, BingoUserPrincipal principal,
            WithdrawalReviewDto dto, String idempotencyKey) {
        requireCurrentPermission(principal, "FINANCE_WITHDRAWAL_REJECT");
        User checker = principal.getUser();
        if (dto.rejectionReason() == null) {
            throw new BadRequestException("WITHDRAWAL_REJECTION_REASON_REQUIRED", "A withdrawal rejection reason is required");
        }
        if (dto.rejectionReason() == WithdrawalRejectionReason.OTHER
                && (dto.reviewNote() == null || dto.reviewNote().isBlank())) {
            throw new BadRequestException("WITHDRAWAL_REJECTION_DETAILS_REQUIRED", "Provide details when selecting Other");
        }
        String path = "/api/v1/admin/wallet/withdrawals/" + id + "/reject";
        String hash = hashes.hash("POST", path, dto);
        String operationId = UUID.randomUUID().toString();
        return idempotency.execute(checker.getId(), idempotencyKey, hash, operationId,
                HttpStatus.OK.value(), WithdrawalResponse.class, () -> {
                    WithdrawalRequest request = lockRequest(id);
                    if (checker.getId().equals(request.getPlayer().getId())) {
                        throw new ConflictException("WITHDRAWAL_SELF_REVIEW", "The withdrawing player cannot review their own request");
                    }
                    if (request.getStatus() != WithdrawalStatus.PENDING
                            && request.getStatus() != WithdrawalStatus.COMPLETION_PENDING) {
                        throw alreadyReviewed();
                    }
                    boolean paymentWasSubmitted = request.getStatus() == WithdrawalStatus.COMPLETION_PENDING;
                    if (request.getStatus() == WithdrawalStatus.COMPLETION_PENDING
                            && (request.getCompletionMaker() == null
                                    || checker.getId().equals(request.getCompletionMaker().getId())
                                    || checker.getId().equals(request.getPlayer().getId()))) {
                        throw new ConflictException("WITHDRAWAL_SEPARATION_OF_DUTIES_REQUIRED",
                                "The payment maker and completion checker must be different staff members");
                    }
                    Instant now = Instant.now();
                    request.reject(checker, dto.rejectionReason(), blank(dto.reviewNote()), now);
                    Wallet wallet = wallets.findByOwnerIdForUpdate(request.getPlayer().getId()).orElseThrow();
                    BigDecimal before = wallet.getAvailableBalance();
                    BigDecimal after = MoneyValues.money(before.add(request.getAmount()));
                    wallet.setAvailableBalance(after);
                    wallets.save(wallet);
                    transactions.save(WalletTransaction.create(wallet, operationId,
                            WalletTransactionType.WALLET_WITHDRAWAL_REFUND, request.getAmount(), before, after,
                            wallet.getPromotionalBalance(), wallet.getPromotionalBalance(), wallet.getCurrency(),
                            "WALLET_WITHDRAWAL", request.getId(), dto.rejectionReason().name(), null, now));
                    postLedger(request, "WITHDRAWAL_REFUND", operationId, checker.getId(),
                            "Rejected withdrawal request refund: " + dto.rejectionReason().name(), now, List.of(
                                    FinancialLedgerLine.debit(
                                            paymentWasSubmitted ? "WITHDRAWAL_SUSPENSE" : "WITHDRAWAL_PAYABLE",
                                            null, request.getAmount()),
                                    FinancialLedgerLine.credit("PLAYER_WALLET_LIABILITY",
                                            request.getPlayer().getId(), request.getAmount())));
                    WithdrawalRequest rejected = requests.save(request);
                    enqueueWithdrawalNotification(rejected, "WITHDRAWAL_REJECTED",
                            "withdrawal:" + id + ":rejected", NotificationPriority.HIGH,
                            Map.of("amount", rejected.getAmount(), "currency", rejected.getCurrency(),
                                    "rejectionReason", publicWithdrawalRejectionReason(dto.rejectionReason())));
                    return WithdrawalResponse.from(rejected);
                });
    }

    private void postLedger(WithdrawalRequest request, String eventType, String operationId, Long actorUserId,
            String description, Instant postedAt, List<FinancialLedgerLine> lines) {
        financialLedgerService.post(new FinancialLedgerPosting(
                "WALLET_WITHDRAWAL", request.getId().toString(), eventType, operationId,
                "WITHDRAWAL-" + request.getId() + "-" + eventType, request.getCurrency(), description,
                false, actorUserId, null, postedAt, lines));
    }

    private WithdrawalRequest lockRequest(Long id) {
        return requests.findByIdForUpdate(id)
                .orElseThrow(() -> new NotFoundException("WITHDRAWAL_NOT_FOUND", "Withdrawal not found"));
    }

    private ConflictException alreadyReviewed() {
        return new ConflictException("WITHDRAWAL_ALREADY_REVIEWED", "Only eligible pending withdrawal requests can be reviewed");
    }

    private void requireCurrentPermission(BingoUserPrincipal principal, String permission) {
        principal.requirePermission(permission);
        staffAuthorization.requireCurrentPermission(principal, permission);
    }

    private String providerKey(WithdrawalRequest request) {
        return request.getDestinationType().equals("BANK")
                ? request.getBankName().trim().toUpperCase(Locale.ROOT)
                : "TELEBIRR";
    }

    private String blank(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private void enqueueWithdrawalNotification(WithdrawalRequest request, String eventType, String eventKey,
            NotificationPriority priority, Map<String, Object> variables) {
        notificationEvents.enqueueTemplated(new TemplatedNotificationEventRequest(eventKey, eventType,
                NotificationCategory.WITHDRAWAL, priority, List.of(request.getPlayer().getId()),
                "/wallet/withdrawals/" + request.getId(), null, variables));
    }

    private static String publicWithdrawalRejectionReason(WithdrawalRejectionReason reason) {
        return switch (reason) {
            case DUPLICATE_REQUEST -> "DUPLICATE_REQUEST";
            case TRANSFER_NOT_RECEIVED -> "PAYMENT_NOT_SETTLED";
            case PLAYER_REQUESTED_CANCELLATION -> "REQUESTED_CANCELLATION";
            default -> "INVALID_DETAILS";
        };
    }
}
