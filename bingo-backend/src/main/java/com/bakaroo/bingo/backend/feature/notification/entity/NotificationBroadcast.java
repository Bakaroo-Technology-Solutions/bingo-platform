package com.bakaroo.bingo.backend.feature.notification.entity;

import java.time.Instant;

public record NotificationBroadcast(
        long id,
        NotificationCategory category,
        String status,
        Instant scheduledAt,
        Instant expiresAt,
        long createdByUserId,
        Instant createdAt,
        Instant publishedAt) {
}
