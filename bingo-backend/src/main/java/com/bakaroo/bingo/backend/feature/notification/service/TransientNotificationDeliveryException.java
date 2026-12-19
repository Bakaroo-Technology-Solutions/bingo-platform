package com.bakaroo.bingo.backend.feature.notification.service;

public class TransientNotificationDeliveryException extends RuntimeException {
    public TransientNotificationDeliveryException(String code) {
        super(code);
    }
}
