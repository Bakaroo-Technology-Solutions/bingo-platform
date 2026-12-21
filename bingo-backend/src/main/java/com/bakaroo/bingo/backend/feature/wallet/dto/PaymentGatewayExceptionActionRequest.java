package com.bakaroo.bingo.backend.feature.wallet.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record PaymentGatewayExceptionActionRequest(
        @NotBlank @Pattern(regexp = "RESOLVED|IGNORED") String action,
        @NotBlank @Size(max = 500) String reason) {
}
