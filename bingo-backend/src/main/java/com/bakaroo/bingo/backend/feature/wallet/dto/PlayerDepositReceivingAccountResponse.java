package com.bakaroo.bingo.backend.feature.wallet.dto;

public record PlayerDepositReceivingAccountResponse(Long id, String bankName,
        String accountNumber, String accountHolderName, String currency, String paymentProviderCode) {
}
