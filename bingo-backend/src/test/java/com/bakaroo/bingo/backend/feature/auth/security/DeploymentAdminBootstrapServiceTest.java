package com.bakaroo.bingo.backend.feature.auth.security;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.bakaroo.bingo.backend.feature.auth.service.AdminAccountActivationTokenGenerator;
import com.bakaroo.bingo.backend.feature.auth.service.AdminAccountNotificationService;
import com.bakaroo.bingo.backend.feature.auth.service.AdminPasswordGenerator;
import com.bakaroo.bingo.backend.feature.auth.permission.StaffRole;
import com.bakaroo.bingo.backend.feature.auth.permission.StaffRoleRepository;
import com.bakaroo.bingo.backend.feature.auth.permission.StaffRoleTemplate;
import com.bakaroo.bingo.backend.feature.auth.permission.StaffPermission;
import com.bakaroo.bingo.backend.feature.user.entity.AccountStatus;
import com.bakaroo.bingo.backend.feature.user.entity.ActivationEmailStatus;
import com.bakaroo.bingo.backend.feature.user.entity.User;
import com.bakaroo.bingo.backend.feature.user.entity.UserIdentityType;
import com.bakaroo.bingo.backend.feature.user.entity.UserRole;
import com.bakaroo.bingo.backend.feature.user.repository.UserRepository;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.springframework.jdbc.core.JdbcTemplate;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.mail.MailSendException;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

class DeploymentAdminBootstrapServiceTest {
    private final UserRepository users = mock(UserRepository.class);
    private final StaffRoleRepository staffRoles = mock(StaffRoleRepository.class);
    private final AdminPasswordGenerator passwordGenerator = mock(AdminPasswordGenerator.class);
    private final AdminAccountActivationTokenGenerator tokenGenerator = mock(AdminAccountActivationTokenGenerator.class);
    private final AdminAccountNotificationService notifications = mock(AdminAccountNotificationService.class);
    private final JdbcTemplate jdbc = mock(JdbcTemplate.class);
    private final BCryptPasswordEncoder encoder = new BCryptPasswordEncoder(4);
    private final StaffIdentityBootstrapService staffIdentityBootstrap = new StaffIdentityBootstrapService(staffRoles);
    private final DeploymentAdminBootstrapService service = new DeploymentAdminBootstrapService(
            users, encoder, passwordGenerator, tokenGenerator, notifications, staffIdentityBootstrap, jdbc,
            "https://admin.bingo.bakaroo.com/activate-account");

    @Test
    void createsOnePendingAdminWithDurableIndependentAuthorizationEvidence() {
        String email = "bakarooapptesting@gmail.com";
        stubFreshBootstrap();
        when(users.findByEmailIgnoreCase(email)).thenReturn(Optional.empty());
        when(users.saveAndFlush(any(User.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(passwordGenerator.generate()).thenReturn("Unshared12!");
        when(tokenGenerator.generateToken()).thenReturn("one-time-activation-token");
        when(tokenGenerator.hashToken("one-time-activation-token")).thenReturn("hashed-activation-token");
        when(staffRoles.findById("SYSTEM_ADMIN")).thenReturn(Optional.of(new StaffRole(
                "SYSTEM_ADMIN", "System Admin", "Full system administration", true,
                StaffRoleTemplate.SYSTEM_ADMIN.permissions(), Instant.now())));

        assertTrue(service.initializeInitialAdministrator(" BAKAROOAPPTESTING@gmail.com ",
                "deployment-operator", "security-approver", "IDV-245", "CHG-245"));

        ArgumentCaptor<User> saved = ArgumentCaptor.forClass(User.class);
        verify(users, times(2)).saveAndFlush(saved.capture());
        User user = saved.getAllValues().getFirst();
        assertEquals(email, user.getEmail());
        assertEquals(UserIdentityType.STAFF, user.getIdentityType());
        assertTrue(user.getRoles().isEmpty());
        assertEquals(Set.of("SYSTEM_ADMIN"), user.getStaffRoleKeys());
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
        verify(jdbc).update(contains("insert into staff_admin_initial_bootstrap"),
                any(), eq(email), eq("deployment-operator"), eq("security-approver"),
                eq("IDV-245"), eq("CHG-245"), matches("[a-f0-9]{64}"), any());
    }

    @Test
    void existingIdentityCannotBePromotedByInitialBootstrap() {
        stubFreshBootstrap();
        when(users.findByEmailIgnoreCase("equarhishe@gmail.com")).thenReturn(Optional.of(mock(User.class)));
        assertThrows(IllegalStateException.class, () -> service.initializeInitialAdministrator(
                "equarhishe@gmail.com", "operator", "approver", "IDV-1", "CHG-1"));
        verify(users, never()).saveAndFlush(any());
        verifyNoInteractions(passwordGenerator, tokenGenerator, notifications);
    }

    @Test
    void completedBootstrapRestoresSystemAdminForRecordedTargetAndKeepsItsStaffIdentity() {
        when(jdbc.queryForObject(contains("initialization_mode"), eq(String.class))).thenReturn("FRESH");
        when(jdbc.queryForObject(contains("select count(*) from staff_admin_initial_bootstrap"), eq(Long.class)))
                .thenReturn(1L);
        when(jdbc.queryForList(contains("staff_admin_initial_bootstrap_targets")))
                .thenReturn(List.of(Map.of(
                        "target_user_id", 48L,
                        "target_email", "bootstrap@example.test",
                        "authorized_operator", "deployment-operator",
                        "approving_operator", "independent-approver",
                        "identity_verification_reference", "IDV-BOOT-48",
                        "approval_reference", "CHG-BOOT-48",
                        "system_admin_permissions_sha256", "a".repeat(64),
                        "completed_at", java.sql.Timestamp.from(Instant.now()))));
        when(staffRoles.findById("SYSTEM_ADMIN")).thenReturn(Optional.of(new StaffRole(
                "SYSTEM_ADMIN", "System Admin", "Full system administration", true,
                StaffRoleTemplate.SYSTEM_ADMIN.permissions(), Instant.now())));
        User target = User.create(null, "Bootstrap Admin", "hash", AccountStatus.ACTIVE,
                UserIdentityType.STAFF, Set.of(), Instant.now());
        target.setEmail("bootstrap@example.test");
        StaffRole support = new StaffRole("CUSTOMER_SUPPORT", "Customer Support", "Support access", true,
                StaffRoleTemplate.CUSTOMER_SUPPORT.permissions(), Instant.now());
        target.replaceStaffRoles(Set.of(support));
        when(users.findByIdForUpdate(48L)).thenReturn(Optional.of(target));
        when(users.saveAndFlush(any(User.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(jdbc.queryForObject(contains("from user_staff_roles"), eq(Long.class), any())).thenReturn(1L);
        when(jdbc.queryForObject(contains("from user_staff_roles assignment"), eq(Long.class), any()))
                .thenReturn((long) StaffRoleTemplate.SYSTEM_ADMIN.permissions().size());

        assertEquals(1, service.reconcileInitialBootstrapAuthorization());

        assertEquals(Set.of("SYSTEM_ADMIN", "CUSTOMER_SUPPORT"), target.getStaffRoleKeys());
        org.assertj.core.api.Assertions.assertThat(target.getEffectiveStaffPermissions())
                .containsAll(StaffRoleTemplate.SYSTEM_ADMIN.permissions().stream().map(Enum::name).toList())
                .containsAll(StaffRoleTemplate.CUSTOMER_SUPPORT.permissions().stream().map(Enum::name).toList());
        verify(users).saveAndFlush(target);
    }

    @Test
    void completedBootstrapRejectsRecipientWithoutIndependentRecordedApprovalBeforeRepair() {
        when(jdbc.queryForObject(contains("initialization_mode"), eq(String.class))).thenReturn("FRESH");
        when(jdbc.queryForObject(contains("select count(*) from staff_admin_initial_bootstrap"), eq(Long.class)))
                .thenReturn(1L);
        when(jdbc.queryForList(contains("staff_admin_initial_bootstrap_targets")))
                .thenReturn(List.of(Map.of(
                        "target_user_id", 48L,
                        "target_email", "bootstrap@example.test",
                        "authorized_operator", "same-operator",
                        "approving_operator", "same-operator",
                        "identity_verification_reference", "IDV-BOOT-48",
                        "approval_reference", "CHG-BOOT-48",
                        "system_admin_permissions_sha256", "a".repeat(64),
                        "completed_at", java.sql.Timestamp.from(Instant.now()))));
        when(staffRoles.findById("SYSTEM_ADMIN")).thenReturn(Optional.of(new StaffRole(
                "SYSTEM_ADMIN", "System Admin", "Full system administration", true,
                StaffRoleTemplate.SYSTEM_ADMIN.permissions(), Instant.now())));

        IllegalStateException failure = assertThrows(
                IllegalStateException.class, service::reconcileInitialBootstrapAuthorization);

        assertTrue(failure.getMessage().contains("independent operators"));
        verify(users, never()).findByIdForUpdate(48L);
        verify(users, never()).saveAndFlush(any(User.class));
    }

    @Test
    void expiredInvitationRecoveryRejectsChangedInitialAdminEmail() {
        when(jdbc.queryForObject(contains("from staff_rbac_initialization_state"), eq(String.class)))
                .thenReturn("FRESH");
        when(jdbc.queryForObject(contains("select count(*) from staff_admin_initial_bootstrap"), eq(Long.class)))
                .thenReturn(1L);
        when(jdbc.queryForObject(contains("select target_user_id"), eq(Long.class))).thenReturn(123L);
        when(jdbc.queryForObject(contains("select target_email"), eq(String.class)))
                .thenReturn("original@example.com");
        User target = mock(User.class);
        when(target.getEmail()).thenReturn("changed@example.com");
        when(users.findByIdForUpdate(123L)).thenReturn(Optional.of(target));

        IllegalStateException error = assertThrows(IllegalStateException.class,
                () -> service.resendExpiredInitialInvitation(
                        "operator", "approver", "IDV-5", "CHG-5", "Expired invitation"));
        assertTrue(error.getMessage().contains("email no longer matches"));
        verifyNoInteractions(tokenGenerator, notifications);
        verify(users, never()).saveAndFlush(any());
    }

    @Test
    void mailFailurePropagatesWithoutLeakingCredentials() {
        stubFreshBootstrap();
        when(users.findByEmailIgnoreCase(anyString())).thenReturn(Optional.empty());
        when(users.saveAndFlush(any(User.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(passwordGenerator.generate()).thenReturn("Unshared12!");
        when(tokenGenerator.generateToken()).thenReturn("one-time-activation-token");
        when(tokenGenerator.hashToken(anyString())).thenReturn("hashed-activation-token");
        doThrow(new MailSendException("sensitive message body"))
                .when(notifications).sendActivationLinkSynchronously(any(User.class), anyString());
        IllegalStateException error = assertThrows(IllegalStateException.class,
                () -> service.initializeInitialAdministrator(
                        "bootstrap@example.com", "operator", "approver", "IDV-2", "CHG-2"));
        assertNull(error.getCause());
        assertFalse(error.getMessage().contains("sensitive"));
        verify(jdbc, never()).update(contains("insert into staff_admin_initial_bootstrap"), any(Object[].class));
    }

    @Test
    void invalidEmailDoesNotWriteOrSend() {
        stubFreshBootstrap();
        assertThrows(IllegalArgumentException.class, () -> service.initializeInitialAdministrator(
                "bad\n@example.com", "operator", "approver", "IDV-3", "CHG-3"));
        verifyNoInteractions(users, passwordGenerator, tokenGenerator, notifications);
    }

    @Test
    void equalBootstrapOperatorsAreRejectedBeforeAccountCreation() {
        stubFreshBootstrap();
        assertThrows(IllegalArgumentException.class, () -> service.initializeInitialAdministrator(
                "bootstrap@example.com", "same-operator", "SAME-OPERATOR", "IDV-4", "CHG-4"));
        verifyNoInteractions(users, passwordGenerator, tokenGenerator, notifications);
    }

    @Test
    void staffBootstrapNeverPromotesPlayerSuspendedDisabledOrMigrationHoldIdentities() {
        User player = User.create("251911000001", "Player", "hash", AccountStatus.ACTIVE,
                UserIdentityType.PLAYER, Set.of(UserRole.PLAYER), Instant.now());
        User suspended = User.create(null, "Suspended", "hash", AccountStatus.SUSPENDED,
                UserIdentityType.STAFF, Set.of(), Instant.now());
        User disabled = User.create(null, "Disabled", "hash", AccountStatus.DISABLED,
                UserIdentityType.STAFF, Set.of(), Instant.now());
        User migrationHold = User.create(null, "Migration hold", "hash", AccountStatus.PENDING,
                UserIdentityType.MIGRATION_HOLD, Set.of(), Instant.now());

        assertThrows(IllegalStateException.class, () -> staffIdentityBootstrap.assignSystemAdmin(player));
        assertThrows(IllegalStateException.class, () -> staffIdentityBootstrap.assignSystemAdmin(suspended));
        assertThrows(IllegalStateException.class, () -> staffIdentityBootstrap.assignSystemAdmin(disabled));
        assertThrows(IllegalStateException.class, () -> staffIdentityBootstrap.assignSystemAdmin(migrationHold));
        verifyNoInteractions(staffRoles);
    }

    @Test
    void bootstrapRejectsSystemAdminMappingsOutsideTheProtectedTemplate() {
        staffRoleWithPermissions(Set.of(
                StaffPermission.ADMIN_ROLE_MANAGE, StaffPermission.FINANCE_DEPOSIT_CONFIRM));
        User staff = User.create(null, "Staff", "hash", AccountStatus.PENDING,
                UserIdentityType.STAFF, Set.of(), Instant.now());

        assertThrows(IllegalStateException.class, () -> staffIdentityBootstrap.assignSystemAdmin(staff));
    }

    private void stubFreshBootstrap() {
        when(jdbc.queryForObject(contains("initialization_mode"), eq(String.class)))
                .thenReturn("FRESH", "FRESH");
        when(jdbc.queryForObject(contains("users_at_migration"), eq(Long.class))).thenReturn(0L);
        when(jdbc.queryForObject(contains("staff_admin_initial_bootstrap"), eq(Long.class))).thenReturn(0L);
        when(jdbc.queryForObject(contains("user_staff_roles"), eq(Long.class))).thenReturn(0L);
        when(jdbc.queryForObject(contains("from user_staff_roles"), eq(Long.class), any()))
                .thenReturn(1L);
        when(jdbc.queryForObject(contains("from user_staff_roles assignment"), eq(Long.class), any()))
                .thenReturn((long) StaffRoleTemplate.SYSTEM_ADMIN.permissions().size());
        when(users.count()).thenReturn(0L);
    }

    private void staffRoleWithPermissions(Set<StaffPermission> permissions) {
        when(staffRoles.findById("SYSTEM_ADMIN")).thenReturn(Optional.of(new StaffRole(
                "SYSTEM_ADMIN", "System Admin", "Test template mismatch", true, permissions, Instant.now())));
    }
}
