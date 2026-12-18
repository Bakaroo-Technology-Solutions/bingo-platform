package com.bakaroo.bingo.backend.feature.notification.service;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import java.util.Base64;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.jdbc.core.JdbcTemplate;

@ExtendWith(MockitoExtension.class)
class NotificationDeviceTokenServiceTest {
    @Mock JdbcTemplate jdbc;

    @Test
    void registrationStoresCiphertextAndOnlySessionOwnedTokenFingerprint() {
        String aes = Base64.getEncoder().encodeToString(new byte[32]);
        String hmac = Base64.getEncoder().encodeToString(new byte[32]);
        var service = new NotificationDeviceTokenService(jdbc, aes, hmac);
        String raw = "fcm-registration-token-that-must-not-be-stored";

        service.register(71, "session-71", "ANDROID", raw);

        ArgumentCaptor<Object[]> arguments = ArgumentCaptor.forClass(Object[].class);
        verify(jdbc).update(contains("insert into notification_device_tokens"), arguments.capture());
        Object[] values = arguments.getValue();
        assertEquals(71L, values[0]);
        assertEquals("session-71", values[1]);
        assertNotEquals(raw, values[3]);
        assertNotEquals(raw, values[4]);
        assertTrue(values[3].toString().matches("[0-9a-f]{64}"));
    }

    @Test
    void malformedOrMissingEnvironmentKeysDisableRegistrationWithoutPersistingToken() {
        var service = new NotificationDeviceTokenService(jdbc, "", "invalid");
        assertFalse(service.isConfigured());
        assertThrows(IllegalStateException.class, () -> service.register(1, "session", "ANDROID", "token-value-long-enough-for-tests"));
        verifyNoInteractions(jdbc);
    }

    @Test
    void logoutAndSessionReplacementDisassociateOnlyTheMatchingBinding() {
        var service = new NotificationDeviceTokenService(jdbc, "", "");
        service.disassociateSession(42, "session-42");
        verify(jdbc).update(contains("user_id=? and session_id=?"), eq(42L), eq("session-42"));
    }
}
