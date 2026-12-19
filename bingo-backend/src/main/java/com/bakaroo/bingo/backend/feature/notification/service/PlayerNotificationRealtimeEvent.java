package com.bakaroo.bingo.backend.feature.notification.service;

/** Internal after-commit signal. Contains identifiers only, never notification or financial content. */
public record PlayerNotificationRealtimeEvent(long userId, String type, Long notificationId) { }
