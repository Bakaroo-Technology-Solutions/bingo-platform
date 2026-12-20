package com.bakaroo.bingo.backend.feature.notification.service;

import com.bakaroo.bingo.backend.feature.notification.entity.NotificationChannel;

/** Provider adapter contract. Implementations perform external I/O outside business transactions. */
public interface NotificationDeliverySender {
    NotificationChannel channel();

    /** False means this channel is intentionally disabled in this environment. */
    default boolean isAvailable() { return true; }

    void send(long notificationId, long recipientUserId);

    /** Callback runs only after execution capacity is secured and immediately before provider I/O. */
    default void send(long notificationId, long recipientUserId, Runnable beforeProviderAttempt) {
        beforeProviderAttempt.run();
        send(notificationId, recipientUserId);
    }
}
