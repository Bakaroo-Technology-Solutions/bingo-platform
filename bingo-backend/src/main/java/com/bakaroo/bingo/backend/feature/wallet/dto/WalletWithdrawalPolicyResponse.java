package com.bakaroo.bingo.backend.feature.wallet.dto;

import com.bakaroo.bingo.backend.feature.wallet.entity.WalletWithdrawalPolicy;
import java.math.BigDecimal;
import java.time.Instant;

public record WalletWithdrawalPolicyResponse(Long id, boolean enabled, BigDecimal minimumAmount, BigDecimal maximumAmount,
        BigDecimal dailyAmountLimit, int dailyRequestLimit,
        String currency, Instant effectiveFrom, Instant effectiveUntil, Long changedByUserId, String reason,
        Instant createdAt, Instant updatedAt, boolean activeNow) {
    public static WalletWithdrawalPolicyResponse from(WalletWithdrawalPolicy p, Instant now) {
        return new WalletWithdrawalPolicyResponse(p.getId(), p.isEnabled(), p.getMinimumAmount(), p.getMaximumAmount(), p.getDailyAmountLimit(), p.getDailyRequestLimit(),
                p.getCurrency(), p.getEffectiveFrom(), p.getEffectiveUntil(), p.getChangedBy() == null ? null : p.getChangedBy().getId(),
                p.getReason(), p.getCreatedAt(), p.getUpdatedAt(), p.isActiveNow(now));
    }
}
