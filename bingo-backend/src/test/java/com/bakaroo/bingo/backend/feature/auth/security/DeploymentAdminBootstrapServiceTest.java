package com.bakaroo.bingo.backend.feature.auth.security;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.bakaroo.bingo.backend.feature.auth.service.AdminAccountActivationTokenGenerator;
import com.bakaroo.bingo.backend.feature.auth.service.AdminAccountNotificationService;
import com.bakaroo.bingo.backend.feature.auth.service.AdminPasswordGenerator;
import com.bakaroo.bingo.backend.feature.user.entity.AccountStatus;
import com.bakaroo.bingo.backend.feature.user.entity.ActivationEmailStatus;
import com.bakaroo.bingo.backend.feature.user.entity.User;
import com.bakaroo.bingo.backend.feature.user.entity.UserRole;
import com.bakaroo.bingo.backend.feature.user.repository.UserRepository;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.mail.MailSendException;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

class DeploymentAdminBootstrapServiceTest {
    private final UserRepository users = mock(UserRepository.class);
    private final AdminPasswordGenerator passwordGenerator = mock(AdminPasswordGenerator.class);
    private final AdminAccountActivationTokenGenerator tokenGenerator = mock(AdminAccountActivationTokenGenerator.class);
    private final AdminAccountNotificationService notifications = mock(AdminAccountNotificationService.class);
    private final BCryptPasswordEncoder encoder = new BCryptPasswordEncoder(4);
    private final DeploymentAdminBootstrapService service = new DeploymentAdminBootstrapService(
            users, encoder, passwordGenerator, tokenGenerator, notifications,
            "https://admin.bingo.bakaroo.com/activate-account");

    @Test
    void createsPendingAdminAndSendsPasswordSetupLink() {
        String email = "bakarooapptesting@gmail.com";
        when(users.findByEmailIgnoreCase(email)).thenReturn(Optional.empty());
        when(passwordGenerator.generate()).thenReturn("Unshared12!");
        when(tokenGenerator.generateToken()).thenReturn("one-time-activation-token");
        when(tokenGenerator.hashToken("one-time-activation-token")).thenReturn("hashed-activation-token");

        assertTrue(service.bootstrap(" BAKAROOAPPTESTING@gmail.com "));

        ArgumentCaptor<User> saved = ArgumentCaptor.forClass(User.class);
        verify(users).saveAndFlush(saved.capture());
        User user = saved.getValue();
        assertEquals(email, user.getEmail());
        assertTrue(user.hasRole(UserRole.ADMIN));
        assertEquals(AccountStatus.PENDING, user.getStatus());
        assertNull(user.getNormalizedPhone());
        assertTrue(user.isMustChangePassword());
        assertNull(user.getTemporaryPasswordExpiresAt());
        assertEquals("hashed-activation-token", user.getAccountActivationTokenHash());
        assertEquals(ActivationEmailStatus.SENT, user.getActivationEmailStatus());
        assertNotNull(user.getActivationEmailSentAt());
        assertTrue(encoder.matches("Unshared12!", user.getPasswordHash()));
        assertEquals("bakarooapptesting", user.getDisplayName());
        assertTrue(user.getAccountActivationExpiresAt().isAfter(Instant.now().plus(Duration.ofHours(23))));
        assertTrue(user.getAccountActivationExpiresAt().isBefore(Instant.now().plus(Duration.ofHours(24)).plusSeconds(1)));
        verify(notifications).sendActivationLinkSynchronously(user,
                "https://admin.bingo.bakaroo.com/activate-account#token=one-time-activation-token");
    }

    @Test
    void existingIdentityIsNeverChangedPromotedOrEmailed() {
        when(users.findByEmailIgnoreCase("equarhishe@gmail.com")).thenReturn(Optional.of(mock(User.class)));
        assertFalse(service.bootstrap("equarhishe@gmail.com"));
        verify(users, never()).saveAndFlush(any());
        verifyNoInteractions(passwordGenerator, tokenGenerator, notifications);
    }

    @Test
    void mailFailurePropagatesWithoutLeakingCredentials() {
        when(users.findByEmailIgnoreCase(anyString())).thenReturn(Optional.empty());
        when(passwordGenerator.generate()).thenReturn("Unshared12!");
        when(tokenGenerator.generateToken()).thenReturn("one-time-activation-token");
        when(tokenGenerator.hashToken(anyString())).thenReturn("hashed-activation-token");
        doThrow(new MailSendException("sensitive message body"))
                .when(notifications).sendActivationLinkSynchronously(any(User.class), anyString());
        IllegalStateException error = assertThrows(IllegalStateException.class,
                () -> service.bootstrap("bootstrap@example.com"));
        assertNull(error.getCause());
        assertFalse(error.getMessage().contains("sensitive"));
    }

    @Test
    void invalidEmailDoesNotWriteOrSend() {
        assertThrows(IllegalArgumentException.class, () -> service.bootstrap("bad\n@example.com"));
        verifyNoInteractions(users, passwordGenerator, tokenGenerator, notifications);
    }
}
