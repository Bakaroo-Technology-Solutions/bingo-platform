package com.bakaroo.bingo.backend.feature.wallet.dto;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

public record PaymentGatewayAssignmentRequest(
        @NotNull @Positive Integer expectedAssignmentVersion,
        @NotNull Long receivingBankAccountId,
        @PositiveOrZero Long receivingSubscriptionId,
        boolean singleSimAuthorized,
        @NotBlank @Size(max = 500) String reason) {

    @AssertTrue(message = "Configure one subscription ID or explicitly authorize a single-SIM device")
    public boolean hasUnambiguousSimAssignment() {
        return (receivingSubscriptionId != null) ^ singleSimAuthorized;
    }
}
