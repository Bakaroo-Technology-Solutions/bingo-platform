package com.bakaroo.bingo.backend.feature.wallet.dto;

import jakarta.validation.constraints.*;
import java.math.BigDecimal;
import java.time.Instant;

public record WalletWithdrawalPolicyRequest(boolean enabled,
        @NotNull @DecimalMin("0.01") @DecimalMax("99999999999999999.99") @Digits(integer = 17, fraction = 2) BigDecimal minimumAmount,
        @NotNull @DecimalMin("0.01") @DecimalMax("99999999999999999.99") @Digits(integer = 17, fraction = 2) BigDecimal maximumAmount,
        @NotNull @DecimalMin("0.01") @DecimalMax("99999999999999999.99") @Digits(integer = 17, fraction = 2) BigDecimal dailyAmountLimit,
        @Min(1) @Max(1000) int dailyRequestLimit,
        @NotBlank @Size(max = 3) String currency, @NotNull Instant effectiveFrom, Instant effectiveUntil,
        @Size(max = 500) String reason) {
    public WalletWithdrawalPolicyRequest(boolean enabled, BigDecimal minimumAmount, BigDecimal maximumAmount,
            String currency, Instant effectiveFrom, Instant effectiveUntil, String reason) {
        this(enabled, minimumAmount, maximumAmount, new BigDecimal("10000.00"), 5, currency,
                effectiveFrom, effectiveUntil, reason);
    }
}
