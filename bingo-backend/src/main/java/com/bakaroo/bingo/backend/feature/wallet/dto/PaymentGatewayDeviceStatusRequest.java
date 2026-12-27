package com.bakaroo.bingo.backend.feature.wallet.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record PaymentGatewayDeviceStatusRequest(
        @NotBlank @Size(max = 500) String reason) {
}
