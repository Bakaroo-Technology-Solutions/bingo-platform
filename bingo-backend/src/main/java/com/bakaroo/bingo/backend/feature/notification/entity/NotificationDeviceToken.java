package com.bakaroo.bingo.backend.feature.notification.entity;

import java.time.Instant;

public record NotificationDeviceToken(
        long id,
        long userId,
        String platform,
        String tokenHash,
        boolean active,
        Instant lastSeenAt) {
}
