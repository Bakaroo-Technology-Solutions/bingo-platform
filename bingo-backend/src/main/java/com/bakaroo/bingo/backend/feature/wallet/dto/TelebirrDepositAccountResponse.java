package com.bakaroo.bingo.backend.feature.wallet.dto;

public record TelebirrDepositAccountResponse(
        Long id,
        String paymentProviderCode,
        String fullName,
        String phoneNumber,
        boolean active,
        boolean playerDepositsEnabled) {
}
