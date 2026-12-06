package com.bakaroo.bingo.backend.feature.wallet.dto;

import com.bakaroo.bingo.backend.feature.wallet.entity.WalletDepositPolicy;
import java.math.BigDecimal;
import java.time.Instant;

public record WalletDepositPolicyResponse(
        Long id,
        BigDecimal maximumAmount,
        String currency,
        Instant effectiveFrom,
        Long changedByUserId,
        String reason,
        Instant createdAt,
        Instant updatedAt,
        boolean deploymentFallback) {

    public static WalletDepositPolicyResponse from(WalletDepositPolicy policy) {
        return new WalletDepositPolicyResponse(
                policy.getId(),
                policy.getMaximumAmount(),
                policy.getCurrency(),
                policy.getEffectiveFrom(),
                policy.getChangedBy() == null ? null : policy.getChangedBy().getId(),
                policy.getReason(),
                policy.getCreatedAt(),
                policy.getUpdatedAt(),
                false);
    }
}
