package com.bakaroo.bingo.backend.feature.wallet.dto;

import java.time.Instant;

public record PaymentGatewayOperationalAlertResponse(
        Long id,
        String alertType,
        String deviceIdentifier,
        String status,
        Instant firstSeenAt,
        Instant lastSeenAt,
        long occurrenceCount,
        Instant resolvedAt) {
}
