package com.bakaroo.bingo.backend.feature.notification.dto;

import com.bakaroo.bingo.backend.feature.notification.entity.NotificationCategory;
import com.bakaroo.bingo.backend.feature.notification.entity.NotificationPriority;
import java.time.Instant;

public record NotificationResponse(
        long id,
        NotificationCategory category,
        NotificationPriority priority,
        String title,
        String body,
        String actionLabel,
        String deepLink,
        Instant createdAt,
        Instant expiresAt,
        Instant readAt,
        boolean read,
        String groupKey) {
}
