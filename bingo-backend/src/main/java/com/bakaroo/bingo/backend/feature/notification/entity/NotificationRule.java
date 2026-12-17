package com.bakaroo.bingo.backend.feature.notification.entity;

import java.time.Instant;

public record NotificationRule(
        long id,
        NotificationCategory category,
        NotificationChannel channel,
        boolean enabled,
        Instant updatedAt) {
}
