package com.bakaroo.bingo.backend.feature.wallet.dto;

import jakarta.validation.constraints.*;
import java.math.BigDecimal;
import java.time.Instant;

public record WalletWithdrawalPolicyRequest(boolean enabled,
        @NotNull @DecimalMin("0.01") @DecimalMax("99999999999999999.99") @Digits(integer = 17, fraction = 2) BigDecimal minimumAmount,
        @NotNull @DecimalMin("0.01") @DecimalMax("99999999999999999.99") @Digits(integer = 17, fraction = 2) BigDecimal maximumAmount,
        @NotBlank @Size(max = 3) String currency, @NotNull Instant effectiveFrom, Instant effectiveUntil,
        @Size(max = 500) String reason) {}
