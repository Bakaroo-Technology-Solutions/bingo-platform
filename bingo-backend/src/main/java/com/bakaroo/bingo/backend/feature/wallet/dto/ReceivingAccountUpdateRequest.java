package com.bakaroo.bingo.backend.feature.wallet.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

public record ReceivingAccountUpdateRequest(
        @NotNull @Positive Integer expectedConfigurationVersion,
        @Size(max = 500) String internalDescription,
        @NotNull Boolean active,
        @NotNull Boolean playerDepositsEnabled,
        @NotNull Boolean gatewayAssignmentEnabled,
        @NotBlank @Size(min = 3, max = 500) String reason) {
}
