package com.bakaroo.bingo.backend.feature.notification.entity;

import java.time.Instant;

public record NotificationEvent(
        long id,
        String eventKey,
        String eventType,
        NotificationCategory category,
        NotificationPriority priority,
        NotificationEventStatus status,
        int processingClaimCount,
        Instant availableAt,
        Instant occurredAt,
        String claimToken) {
    public NotificationEvent(long id, String eventKey, String eventType, NotificationCategory category,
            NotificationPriority priority, NotificationEventStatus status, int processingClaimCount,
            Instant availableAt, Instant occurredAt) {
        this(id, eventKey, eventType, category, priority, status, processingClaimCount, availableAt, occurredAt, null);
    }

    /** Compatibility accessor for existing event processing retry code. */
    public int attemptCount() { return processingClaimCount; }
}
