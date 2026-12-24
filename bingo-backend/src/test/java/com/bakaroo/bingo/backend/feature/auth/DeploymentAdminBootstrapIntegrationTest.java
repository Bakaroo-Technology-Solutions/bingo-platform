package com.bakaroo.bingo.backend.feature.auth;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

import com.bakaroo.bingo.backend.MySqlIntegrationTest;
import com.bakaroo.bingo.backend.feature.auth.service.AdminAccountNotificationService;
import com.bakaroo.bingo.backend.feature.auth.security.DeploymentAdminBootstrapService;
import com.bakaroo.bingo.backend.feature.user.entity.AccountStatus;
import com.bakaroo.bingo.backend.feature.user.entity.ActivationEmailStatus;
import com.bakaroo.bingo.backend.feature.user.entity.User;
import com.bakaroo.bingo.backend.feature.user.repository.UserRepository;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mail.MailSendException;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.support.TransactionTemplate;

@SpringBootTest(properties = "app.admin-account-email.activation-url=https://admin.bingo.bakaroo.com/activate-account")
@ActiveProfiles("test")
class DeploymentAdminBootstrapIntegrationTest extends MySqlIntegrationTest {
    @Autowired DeploymentAdminBootstrapService service;
    @Autowired UserRepository users;
    @Autowired TransactionTemplate transactions;
    @MockitoBean AdminAccountNotificationService notifications;

    @Test
    void deliveryFailureRollsBackAndNextAttemptCreatesPendingAdminOnce() {
        String email = "bootstrap-" + UUID.randomUUID() + "@example.test";
        try {
            doThrow(new MailSendException("simulated delivery failure"))
                    .when(notifications).sendActivationLinkSynchronously(any(User.class), anyString());
            assertThrows(IllegalStateException.class, () -> service.bootstrap(email));
            assertTrue(users.findByEmailIgnoreCase(email).isEmpty());

            reset(notifications);
            assertTrue(service.bootstrap(email));
            User admin = users.findByEmailIgnoreCase(email).orElseThrow();
            assertEquals(AccountStatus.PENDING, admin.getStatus());
            assertTrue(admin.getStaffRoleKeys().contains("SYSTEM_ADMIN"));
            assertTrue(admin.getEffectiveStaffPermissions().contains("ADMIN_ROLE_MANAGE"));
            assertEquals(ActivationEmailStatus.SENT, admin.getActivationEmailStatus());
            assertNotNull(admin.getAccountActivationTokenHash());
            assertFalse(service.bootstrap(email));
            verify(notifications, times(1))
                    .sendActivationLinkSynchronously(
                            argThat(notifiedAdmin -> email.equals(notifiedAdmin.getEmail())),
                            contains("#token="));
        } finally {
            transactions.executeWithoutResult(status -> users.findByEmailIgnoreCase(email).ifPresent(users::delete));
        }
    }
}
