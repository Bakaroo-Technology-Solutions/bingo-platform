package com.bakaroo.bingo.backend.feature.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.reset;

import com.bakaroo.bingo.backend.MySqlIntegrationTest;
import com.bakaroo.bingo.backend.config.V59MigrationSafetyCallback;
import com.bakaroo.bingo.backend.feature.auth.security.DeploymentAdminBootstrapService;
import com.bakaroo.bingo.backend.feature.auth.security.StaffRbacMigrationSafetyCallback;
import com.bakaroo.bingo.backend.feature.auth.service.AdminAccountNotificationService;
import com.bakaroo.bingo.backend.feature.user.entity.AccountStatus;
import com.bakaroo.bingo.backend.feature.user.entity.ActivationEmailStatus;
import com.bakaroo.bingo.backend.feature.user.entity.User;
import com.bakaroo.bingo.backend.feature.user.entity.UserIdentityType;
import com.bakaroo.bingo.backend.feature.user.repository.UserRepository;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;
import org.flywaydb.core.Flyway;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mail.MailSendException;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

@SpringBootTest(properties = "app.admin-account-email.activation-url=https://admin.bingo.bakaroo.com/activate-account")
@ActiveProfiles("test")
class DeploymentAdminBootstrapIntegrationTest extends MySqlIntegrationTest {
    @Autowired DeploymentAdminBootstrapService service;
    @Autowired UserRepository users;
    @Autowired JdbcTemplate jdbc;
    @MockitoBean AdminAccountNotificationService notifications;

    @Test
    void freshBootstrapRollsBackMailFailureAndAuthorizedRecoveryResendsOnlyExpiredInvitation() {
        Assumptions.assumeTrue(
                "true".equalsIgnoreCase(System.getenv("BINGO_RBAC_MIGRATION_RECREATE_TEST_SCHEMA")),
                "Set BINGO_RBAC_MIGRATION_RECREATE_TEST_SCHEMA=true only for the disposable local MySQL 8 schema.");
        Flyway flyway = flyway();
        flyway.clean();
        flyway.migrate();
        String email = "bootstrap-" + UUID.randomUUID() + "@example.test";
        try {
            doThrow(new MailSendException("simulated delivery failure"))
                    .when(notifications).sendActivationLinkSynchronously(any(User.class), anyString());
            assertThrows(IllegalStateException.class, () -> service.initializeInitialAdministrator(
                    email, "bootstrap-operator", "security-approver", "IDV-BOOT-001", "CHG-BOOT-001"));
            assertThat(users.findByEmailIgnoreCase(email)).isEmpty();
            assertThat(jdbc.queryForObject(
                    "select count(*) from staff_admin_initial_bootstrap", Integer.class)).isZero();

            reset(notifications);
            assertThat(service.initializeInitialAdministrator(
                    email, "bootstrap-operator", "security-approver", "IDV-BOOT-001", "CHG-BOOT-001")).isTrue();
            User admin = users.findByEmailIgnoreCase(email).orElseThrow();
            assertThat(admin.getIdentityType()).isEqualTo(UserIdentityType.STAFF);
            assertThat(admin.getStatus()).isEqualTo(AccountStatus.PENDING);
            assertThat(admin.getStaffRoleKeys()).containsOnly("SYSTEM_ADMIN");
            assertThat(admin.getEffectiveStaffPermissions()).doesNotContain(
                    "FINANCE_DEPOSIT_CONFIRM", "FINANCE_WITHDRAWAL_CONFIRM", "FINANCE_LEDGER_BACKFILL_EXECUTE");
            assertThat(admin.getEffectiveStaffPermissions()).contains("ADMIN_ROLE_MANAGE");
            assertThat(admin.getActivationEmailStatus()).isEqualTo(ActivationEmailStatus.SENT);
            assertThat(jdbc.queryForObject(
                    "select count(*) from staff_admin_initial_bootstrap where target_user_id=?",
                    Integer.class, admin.getId())).isEqualTo(1);

            jdbc.update("delete from user_staff_roles where user_id=?", admin.getId());
            assertThat(users.findById(admin.getId()).orElseThrow().getStaffRoleKeys()).isEmpty();
            assertThat(service.reconcileInitialBootstrapAuthorization()).isEqualTo(1);
            User reconciled = users.findById(admin.getId()).orElseThrow();
            assertThat(reconciled.getStaffRoleKeys()).containsOnly("SYSTEM_ADMIN");
            assertThat(reconciled.getEffectiveStaffPermissions()).contains("ADMIN_ROLE_MANAGE", "ADMIN_USER_VIEW");

            jdbc.update("update users set account_activation_expires_at=? where id=?",
                    Timestamp.from(Instant.now().minusSeconds(1)), admin.getId());
            assertThat(service.resendExpiredInitialInvitation(
                    "incident-operator", "independent-approver", "IDV-RECOVERY-001",
                    "INC-RECOVERY-001", "Initial activation invitation expired")).isTrue();
            User recovered = users.findById(admin.getId()).orElseThrow();
            assertThat(recovered.getStatus()).isEqualTo(AccountStatus.PENDING);
            assertThat(recovered.getIdentityType()).isEqualTo(UserIdentityType.STAFF);
            assertThat(recovered.getStaffRoleKeys()).containsOnly("SYSTEM_ADMIN");
            assertThat(recovered.getPasswordHash()).isEqualTo(admin.getPasswordHash());
            assertThat(recovered.getAccountActivationExpiresAt()).isAfter(Instant.now());
            assertThat(jdbc.queryForObject(
                    "select count(*) from staff_admin_bootstrap_recovery_audit where target_user_id=?",
                    Integer.class, admin.getId())).isEqualTo(1);
            assertThrows(IllegalStateException.class, () -> service.resendExpiredInitialInvitation(
                    "incident-operator", "independent-approver", "IDV-RECOVERY-002",
                    "INC-RECOVERY-002", "Repeated resend before expiry"));
        } finally {
            flyway.clean();
        }
    }

    private Flyway flyway() {
        TestDatabase database = requireIsolatedTestDatabase();
        return Flyway.configure()
                .dataSource(database.url(), database.username(), database.password())
                .locations("classpath:db/migration/common", "classpath:db/migration/test")
                .schemas(DATABASE)
                .defaultSchema(DATABASE)
                .cleanDisabled(false)
                .callbacks(new V59MigrationSafetyCallback(), new StaffRbacMigrationSafetyCallback(true))
                .load();
    }
}
