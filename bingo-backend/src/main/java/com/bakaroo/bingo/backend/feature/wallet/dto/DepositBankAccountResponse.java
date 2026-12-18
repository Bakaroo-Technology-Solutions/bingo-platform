package com.bakaroo.bingo.backend.feature.wallet.dto;

import java.time.Instant;

public record DepositBankAccountResponse(
        Long id,
        String bankName,
        String maskedAccountNumber,
        String accountHolderName,
        String currency,
        boolean active,
        boolean playerDepositsEnabled,
        Instant createdAt,
        Instant updatedAt) {
}
