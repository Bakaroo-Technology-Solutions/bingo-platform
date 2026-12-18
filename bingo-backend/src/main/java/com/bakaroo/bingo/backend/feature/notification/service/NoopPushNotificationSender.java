package com.bakaroo.bingo.backend.feature.notification.service;

import com.bakaroo.bingo.backend.feature.notification.entity.NotificationChannel;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnMissingBean(FirebasePushNotificationSender.class)
public class NoopPushNotificationSender implements NotificationDeliverySender {
    @Override public NotificationChannel channel() { return NotificationChannel.PUSH; }
    @Override public boolean isAvailable() { return false; }
    @Override public void send(long notificationId, long recipientUserId) { }
}
