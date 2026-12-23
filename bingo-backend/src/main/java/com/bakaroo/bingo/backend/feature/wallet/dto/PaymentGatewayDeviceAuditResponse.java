package com.bakaroo.bingo.backend.feature.wallet.dto;

import java.time.Instant;

public record PaymentGatewayDeviceAuditResponse(
        long id,
        String action,
        Long actorUserId,
        String reason,
        Instant occurredAt) {
}
