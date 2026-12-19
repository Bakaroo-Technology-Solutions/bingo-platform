package com.bakaroo.bingo.backend.feature.notification.service;

import com.bakaroo.bingo.backend.feature.notification.dto.TemplatedNotificationEventRequest;
import com.bakaroo.bingo.backend.feature.notification.entity.NotificationCategory;
import com.bakaroo.bingo.backend.feature.notification.entity.NotificationPriority;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

/** Small helper for business services writing localized player events to the transactional outbox. */
@Component
public class PlayerNotificationWriter {
    private final NotificationEventService events;

    public PlayerNotificationWriter(NotificationEventService events) { this.events = events; }

    public void send(String key, String type, NotificationCategory category, Long recipient,
            String deepLink, Map<String, Object> variables) {
        send(key, type, category, recipient, deepLink, variables, NotificationPriority.NORMAL);
    }

    public void send(String key, String type, NotificationCategory category, Long recipient,
            String deepLink, Map<String, Object> variables, NotificationPriority priority) {
        events.enqueueTemplated(new TemplatedNotificationEventRequest(key, type, category, priority,
                List.of(recipient), deepLink, Instant.now().plusSeconds(60L * 60 * 24 * 90), variables));
    }
}
