package com.bakaroo.bingo.backend.feature.notification.entity;

import java.time.Instant;

public record NotificationRecipient(long id, long notificationId, long userId, Instant readAt, Instant createdAt) {
}
