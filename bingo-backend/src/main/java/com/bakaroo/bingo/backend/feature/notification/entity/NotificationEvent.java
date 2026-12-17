package com.bakaroo.bingo.backend.feature.notification.entity;

import java.time.Instant;

public record NotificationEvent(
        long id,
        String eventKey,
        String eventType,
        NotificationCategory category,
        NotificationPriority priority,
        NotificationEventStatus status,
        int attemptCount,
        Instant availableAt,
        Instant occurredAt) {
}
