package com.bakaroo.bingo.backend.feature.wallet.service;

import com.bakaroo.bingo.backend.common.exception.BadRequestException;
import com.bakaroo.bingo.backend.common.idempotency.IdempotentResult;
import com.bakaroo.bingo.backend.common.idempotency.IdempotencyService;
import com.bakaroo.bingo.backend.common.money.MoneyValues;
import com.bakaroo.bingo.backend.common.request.RequestHashService;
import com.bakaroo.bingo.backend.feature.auth.service.BingoUserPrincipal;
import com.bakaroo.bingo.backend.feature.auth.service.TransactionalStaffAuthorizationService;
import com.bakaroo.bingo.backend.feature.auth.permission.StaffPermission;
import com.bakaroo.bingo.backend.feature.wallet.config.WalletProperties;
import com.bakaroo.bingo.backend.feature.wallet.dto.WalletDepositPolicyRequest;
import com.bakaroo.bingo.backend.feature.wallet.dto.WalletDepositPolicyResponse;
import com.bakaroo.bingo.backend.feature.wallet.entity.WalletDepositPolicy;
import com.bakaroo.bingo.backend.feature.wallet.repository.WalletDepositPolicyRepository;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.Locale;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class WalletDepositPolicyService {
    private static final String POLICY_PATH = "/api/v1/admin/wallet/deposit-policy";

    private final WalletDepositPolicyRepository policyRepository;
    private final WalletProperties properties;
    private final IdempotencyService idempotency;
    private final RequestHashService hashes;
    private final TransactionalStaffAuthorizationService staffAuthorization;

    public WalletDepositPolicyService(
            WalletDepositPolicyRepository policyRepository,
            WalletProperties properties,
            IdempotencyService idempotency,
            RequestHashService hashes,
            TransactionalStaffAuthorizationService staffAuthorization) {
        this.policyRepository = policyRepository;
        this.properties = properties;
        this.idempotency = idempotency;
        this.hashes = hashes;
        this.staffAuthorization = staffAuthorization;
    }

    @Transactional(readOnly = true)
    public BigDecimal currentMaximumAmount() {
        return policyRepository.findFirstByEffectiveFromLessThanEqualOrderByEffectiveFromDescIdDesc(Instant.now())
                .map(WalletDepositPolicy::getMaximumAmount)
                .orElse(properties.depositMaximumAmount());
    }

    @Transactional(readOnly = true)
    public WalletDepositPolicyResponse currentPolicy() {
        return policyRepository.findFirstByEffectiveFromLessThanEqualOrderByEffectiveFromDescIdDesc(Instant.now())
                .map(WalletDepositPolicyResponse::from)
                .orElseGet(() -> new WalletDepositPolicyResponse(
                        null,
                        properties.depositMaximumAmount().setScale(2, RoundingMode.UNNECESSARY).toPlainString(),
                        properties.currency(),
                        null,
                        null,
                        null,
                        null,
                        null,
                        true));
    }

    @Transactional(readOnly = true)
    public Page<WalletDepositPolicyResponse> policyHistory(Pageable pageable) {
        return policyRepository.findAllByOrderByEffectiveFromDescIdDesc(pageable)
                .map(WalletDepositPolicyResponse::from);
    }

    @Transactional
    public IdempotentResult<WalletDepositPolicyResponse> savePolicy(
            BingoUserPrincipal principal,
            WalletDepositPolicyRequest request,
            String idempotencyKey) {
        requireAdmin(principal);
        String hash = hashes.hash("POST", POLICY_PATH, request);
        return idempotency.execute(
                principal.getUser().getId(),
                idempotencyKey,
                hash,
                UUID.randomUUID().toString(),
                HttpStatus.OK.value(),
                WalletDepositPolicyResponse.class,
                () -> savePolicyOnce(principal, request));
    }

    private WalletDepositPolicyResponse savePolicyOnce(
            BingoUserPrincipal principal,
            WalletDepositPolicyRequest request) {
        BigDecimal maximumAmount;
        try {
            maximumAmount = MoneyValues.requireMoneyPrecision(new BigDecimal(request.maximumAmount()));
        } catch (IllegalArgumentException exception) {
            throw new BadRequestException("INVALID_AMOUNT_PRECISION", "Deposit maximum must fit two decimal places");
        }
        if (maximumAmount.signum() <= 0) {
            throw new BadRequestException("INVALID_DEPOSIT_POLICY", "Deposit maximum must be greater than zero");
        }

        Instant now = Instant.now();
        var saved = policyRepository.save(WalletDepositPolicy.create(
                maximumAmount,
                properties.currency().toUpperCase(Locale.ROOT),
                now,
                principal.getUser(),
                request.reason(),
                now));
        return WalletDepositPolicyResponse.from(saved);
    }

    private void requireAdmin(BingoUserPrincipal principal) {
        if (principal == null) {
            throw new BadRequestException("DEPOSIT_POLICY_PERMISSION_REQUIRED",
                    "An active staff account with deposit-policy permission is required");
        }
        principal.requirePermission(StaffPermission.FINANCE_DEPOSIT_POLICY_MANAGE.name());
        staffAuthorization.requireCurrentPermission(principal, StaffPermission.FINANCE_DEPOSIT_POLICY_MANAGE.name());
    }
}
