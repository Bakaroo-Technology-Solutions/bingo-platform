package com.bakaroo.bingo.backend.feature.notification.service;

public class NotificationDeliverySkippedException extends RuntimeException {
    public NotificationDeliverySkippedException(String code) { super(code); }
}
