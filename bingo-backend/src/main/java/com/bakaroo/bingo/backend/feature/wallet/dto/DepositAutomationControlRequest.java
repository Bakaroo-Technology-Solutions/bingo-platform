package com.bakaroo.bingo.backend.feature.wallet.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record DepositAutomationControlRequest(
        @NotNull Boolean paused,
        @NotBlank @Size(max = 500) String reason) {
}
