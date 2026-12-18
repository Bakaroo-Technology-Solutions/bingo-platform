package com.bakaroo.bingo.backend.feature.notification.service;

import com.bakaroo.bingo.backend.feature.notification.dto.NotificationRealtimeMessage;
import com.bakaroo.bingo.backend.feature.notification.repository.NotificationInboxRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/** Sends private user-destination hints only after notification rows are committed. */
@Component
public class PlayerNotificationRealtimePublisher {
    private static final Logger log = LoggerFactory.getLogger(PlayerNotificationRealtimePublisher.class);
    private final SimpMessagingTemplate messaging;
    private final NotificationInboxRepository inbox;

    public PlayerNotificationRealtimePublisher(SimpMessagingTemplate messaging, NotificationInboxRepository inbox) {
        this.messaging = messaging;
        this.inbox = inbox;
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void publish(PlayerNotificationRealtimeEvent event) {
        try {
            long unread = inbox.unreadCount(event.userId(), java.time.Instant.now());
            messaging.convertAndSendToUser(Long.toString(event.userId()), "/queue/notifications",
                    new NotificationRealtimeMessage(event.type(), event.notificationId(), unread));
        } catch (RuntimeException unavailable) {
            // WebSocket is best-effort. The inbox and read status are durable and REST-reconcilable.
            log.debug("Private notification hint could not be delivered for player {}", event.userId());
        }
    }
}
