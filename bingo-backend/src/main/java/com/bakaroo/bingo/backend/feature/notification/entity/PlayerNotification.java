package com.bakaroo.bingo.backend.feature.notification.entity;

import java.time.Instant;

public record PlayerNotification(
        long id,
        NotificationCategory category,
        NotificationPriority priority,
        String titleEn,
        String titleAm,
        String titleTi,
        String bodyEn,
        String bodyAm,
        String bodyTi,
        String actionLabelEn,
        String actionLabelAm,
        String actionLabelTi,
        String deepLink,
        Instant createdAt,
        Instant expiresAt,
        Instant readAt,
        String groupKey) {
}
