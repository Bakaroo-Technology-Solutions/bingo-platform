package com.bakaroo.bingo.backend.feature.notification.service;

import java.time.Instant;

public class NotificationDeliveryDeferredException extends RuntimeException {
    private final Instant availableAt;
    public NotificationDeliveryDeferredException(Instant availableAt) { this.availableAt = availableAt; }
    public Instant availableAt() { return availableAt; }
}
