package com.bakaroo.bingo.backend.feature.notification.service;

import static org.junit.jupiter.api.Assertions.assertFalse;
import org.junit.jupiter.api.Test;

class NoopPushNotificationSenderTest {
    @Test
    void pushIsExplicitlyUnavailableWithoutProviderConfiguration() {
        assertFalse(new NoopPushNotificationSender().isAvailable());
    }
}
