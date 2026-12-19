package com.bakaroo.bingo.backend.feature.notification.dto;

/** Small best-effort socket hint; REST remains authoritative for inbox content and read state. */
public record NotificationRealtimeMessage(String type, Long notificationId, long unreadCount) { }
