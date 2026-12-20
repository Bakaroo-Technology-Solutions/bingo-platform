package com.bakaroo.bingo.backend.feature.notification.entity;

import java.time.Instant;

public record NotificationDelivery(
        long id,
        long recipientId,
        NotificationChannel channel,
        NotificationDeliveryStatus status,
        int attemptCount,
        Instant availableAt,
        String lastErrorCode,
        String claimToken) {
    public NotificationDelivery(long id, long recipientId, NotificationChannel channel,
            NotificationDeliveryStatus status, int attemptCount, Instant availableAt, String lastErrorCode) {
        this(id, recipientId, channel, status, attemptCount, availableAt, lastErrorCode, null);
    }
}
