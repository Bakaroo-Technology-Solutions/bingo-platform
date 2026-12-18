package com.bakaroo.bingo.backend.feature.support.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.mail.MailException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;

@Component
public class SupportTicketNotificationListener {
    private static final Logger log = LoggerFactory.getLogger(SupportTicketNotificationListener.class);
    private final JavaMailSender mailSender;

    public SupportTicketNotificationListener(JavaMailSender mailSender) { this.mailSender = mailSender; }

    @TransactionalEventListener
    public void send(SupportTicketNotificationEvent event) {
        if (event.email() == null || event.email().isBlank()) return;
        SimpleMailMessage message = new SimpleMailMessage();
        message.setTo(event.email());
        message.setSubject("Support ticket " + event.ticketNumber() + ": " + event.subject());
        message.setText(event.headline() + "\n\n" + event.detail());
        try { mailSender.send(message); }
        catch (MailException exception) {
            log.atWarn()
                    .addKeyValue("event", "support_ticket_notification")
                    .addKeyValue("ticketId", event.ticketId())
                    .addKeyValue("ticketNumber", event.ticketNumber())
                    .addKeyValue("outcome", "delivery_failed")
                    .addKeyValue("failureType", exception.getClass().getSimpleName())
                    .log("Support ticket email delivery failed");
        }
    }
}
