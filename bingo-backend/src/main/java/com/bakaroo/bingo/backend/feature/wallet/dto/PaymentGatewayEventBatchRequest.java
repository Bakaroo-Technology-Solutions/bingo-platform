package com.bakaroo.bingo.backend.feature.wallet.dto;

import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;
import java.util.List;

public record PaymentGatewayEventBatchRequest(
        @NotEmpty @Size(max = 50) List<PaymentGatewayEventRequest> events) {
}
