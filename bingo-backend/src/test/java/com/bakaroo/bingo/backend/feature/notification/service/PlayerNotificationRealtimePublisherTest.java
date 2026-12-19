package com.bakaroo.bingo.backend.feature.notification.service;

import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.bakaroo.bingo.backend.feature.notification.dto.NotificationRealtimeMessage;
import com.bakaroo.bingo.backend.feature.notification.repository.NotificationInboxRepository;
import org.junit.jupiter.api.Test;
import org.springframework.messaging.simp.SimpMessagingTemplate;

class PlayerNotificationRealtimePublisherTest {

    @Test
    void routesOnlyAnOpaqueHintToTheStablePlayerIdAndIncludesUnreadCount() {
        SimpMessagingTemplate messaging = org.mockito.Mockito.mock(SimpMessagingTemplate.class);
        NotificationInboxRepository inbox = org.mockito.Mockito.mock(NotificationInboxRepository.class);
        when(inbox.unreadCount(org.mockito.ArgumentMatchers.eq(42L), org.mockito.ArgumentMatchers.any()))
                .thenReturn(3L);
        PlayerNotificationRealtimePublisher publisher = new PlayerNotificationRealtimePublisher(messaging, inbox);

        publisher.publish(new PlayerNotificationRealtimeEvent(42L, "NOTIFICATION_CREATED", 812L));

        verify(messaging).convertAndSendToUser("42", "/queue/notifications",
                new NotificationRealtimeMessage("NOTIFICATION_CREATED", 812L, 3L));
    }

    @Test
    void ignoresBrokerFailuresBecauseRestInboxIsAuthoritative() {
        SimpMessagingTemplate messaging = org.mockito.Mockito.mock(SimpMessagingTemplate.class);
        NotificationInboxRepository inbox = org.mockito.Mockito.mock(NotificationInboxRepository.class);
        when(inbox.unreadCount(org.mockito.ArgumentMatchers.eq(42L), org.mockito.ArgumentMatchers.any()))
                .thenReturn(3L);
        org.mockito.Mockito.doThrow(new IllegalStateException("broker down"))
                .when(messaging).convertAndSendToUser(org.mockito.ArgumentMatchers.anyString(),
                        org.mockito.ArgumentMatchers.anyString(), org.mockito.ArgumentMatchers.any());
        PlayerNotificationRealtimePublisher publisher = new PlayerNotificationRealtimePublisher(messaging, inbox);

        publisher.publish(new PlayerNotificationRealtimeEvent(42L, "NOTIFICATION_READ", 812L));
    }
}
