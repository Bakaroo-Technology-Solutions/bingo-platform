package com.bakaroo.bingo.backend.feature.notification.service;

import com.bakaroo.bingo.backend.feature.notification.entity.NotificationChannel;

/** Provider adapter contract. Implementations perform external I/O outside business transactions. */
public interface NotificationDeliverySender {
    NotificationChannel channel();

    /** False means this channel is intentionally disabled in this environment. */
    default boolean isAvailable() { return true; }

    void send(long notificationId, long recipientUserId);
}
