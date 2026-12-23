package com.bakaroo.bingo.backend.feature.wallet.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record PaymentGatewayCredentialRotationRequest(
        @NotBlank @Size(max = 700) String publicKeyBase64) {
}
