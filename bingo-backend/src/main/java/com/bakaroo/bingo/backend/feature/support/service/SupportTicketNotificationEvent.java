package com.bakaroo.bingo.backend.feature.support.service;

public record SupportTicketNotificationEvent(String email, String ticketNumber, String subject,
        String headline, String detail, Long ticketId) {
    public SupportTicketNotificationEvent(String email, String ticketNumber, String subject,
            String headline, String detail) {
        this(email, ticketNumber, subject, headline, detail, null);
    }
}
