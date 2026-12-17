package com.bakaroo.bingo.backend.feature.notification.service;

public class PermanentNotificationDeliveryException extends RuntimeException {
    public PermanentNotificationDeliveryException(String code) {
        super(code);
    }
}
