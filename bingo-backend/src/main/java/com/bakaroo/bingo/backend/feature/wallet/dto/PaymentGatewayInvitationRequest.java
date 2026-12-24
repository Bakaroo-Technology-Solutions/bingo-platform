package com.bakaroo.bingo.backend.feature.wallet.dto;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

public record PaymentGatewayInvitationRequest(
        @NotBlank @Size(max = 120) String displayName,
        @NotNull Long receivingBankAccountId,
        @NotBlank @Pattern(regexp = "[A-Z][A-Z0-9_]{1,31}") String paymentProvider,
        @PositiveOrZero Long receivingSubscriptionId,
        boolean singleSimAuthorized) {

    @AssertTrue(message = "Configure one subscription ID or explicitly authorize a single-SIM device")
    public boolean hasUnambiguousSimAssignment() {
        return (receivingSubscriptionId != null) ^ singleSimAuthorized;
    }
}
