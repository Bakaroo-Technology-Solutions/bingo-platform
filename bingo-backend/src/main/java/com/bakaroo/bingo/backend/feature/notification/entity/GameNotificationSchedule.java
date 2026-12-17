package com.bakaroo.bingo.backend.feature.notification.entity;

import java.time.Instant;

public record GameNotificationSchedule(
        long id,
        long gameSessionId,
        long userId,
        int reminderOffsetSeconds,
        Instant scheduledAt,
        NotificationDeliveryStatus status) {
}
