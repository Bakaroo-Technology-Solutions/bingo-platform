package com.bakaroo.bingo.backend.feature.notification.entity;

import java.time.Instant;

public record NotificationPreference(
        long userId,
        NotificationCategory category,
        NotificationChannel channel,
        boolean enabled,
        Instant updatedAt) {
}
