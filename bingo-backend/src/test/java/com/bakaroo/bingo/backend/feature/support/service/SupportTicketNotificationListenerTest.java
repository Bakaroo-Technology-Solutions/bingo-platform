package com.bakaroo.bingo.backend.feature.support.service;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import org.junit.jupiter.api.Test;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;

class SupportTicketNotificationListenerTest {
    @Test
    void sendsStaffReplyAndResolutionNoticesThroughConfiguredMailSender() {
        JavaMailSender sender = org.mockito.Mockito.mock(JavaMailSender.class);
        SupportTicketNotificationListener listener = new SupportTicketNotificationListener(sender);
        listener.send(new SupportTicketNotificationEvent("player@example.test", "SB-1", "Wallet", "Staff replied", "Please provide a reference"));
        listener.send(new SupportTicketNotificationEvent("player@example.test", "SB-1", "Wallet", "Resolved", "Refunded"));
        verify(sender, org.mockito.Mockito.times(2)).send(any(SimpleMailMessage.class));
    }

    @Test
    void skipsNotificationsWhenRequesterHasNoEmailAddress() {
        JavaMailSender sender = org.mockito.Mockito.mock(JavaMailSender.class);
        new SupportTicketNotificationListener(sender).send(new SupportTicketNotificationEvent(" ", "SB-2", "Help", "Resolved", "Done"));
        verify(sender, never()).send(any(SimpleMailMessage.class));
    }

    @Test
    void listenerRunsAfterCommitAndDeliveryFailuresAreSwallowedForObservability() throws Exception {
        var annotation = SupportTicketNotificationListener.class
                .getMethod("send", SupportTicketNotificationEvent.class)
                .getAnnotation(TransactionalEventListener.class);
        assertEquals(TransactionPhase.AFTER_COMMIT, annotation.phase());

        JavaMailSender sender = org.mockito.Mockito.mock(JavaMailSender.class);
        org.mockito.Mockito.doThrow(new org.springframework.mail.MailSendException("mail unavailable"))
                .when(sender).send(any(SimpleMailMessage.class));
        assertDoesNotThrow(() -> new SupportTicketNotificationListener(sender)
                .send(new SupportTicketNotificationEvent("staff@example.test", "SB-3", "Help", "Player replied", "Details", 3L)));
    }
}
