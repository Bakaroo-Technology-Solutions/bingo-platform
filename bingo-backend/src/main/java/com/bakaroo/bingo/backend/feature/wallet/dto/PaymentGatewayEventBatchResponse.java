package com.bakaroo.bingo.backend.feature.wallet.dto;

import java.util.List;

public record PaymentGatewayEventBatchResponse(
        List<String> durablyAcceptedEventIds,
        List<PaymentGatewayEventResult> results) {
}
