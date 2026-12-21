package com.bakaroo.bingo.backend.feature.wallet.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record PaymentGatewayInvitationRequest(
        @NotBlank @Size(max = 120) String displayName,
        @NotNull Long receivingBankAccountId,
        @NotBlank @Pattern(regexp = "TELEBIRR") String paymentProvider) {
}
