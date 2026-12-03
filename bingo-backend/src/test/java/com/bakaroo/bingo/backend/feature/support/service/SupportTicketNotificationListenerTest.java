package com.bakaroo.bingo.backend.feature.support.service;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import org.junit.jupiter.api.Test;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;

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
}
