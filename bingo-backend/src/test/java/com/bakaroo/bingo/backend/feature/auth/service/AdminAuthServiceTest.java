package com.bakaroo.bingo.backend.feature.auth.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.doThrow;

import com.bakaroo.bingo.backend.config.JwtProperties;
import com.bakaroo.bingo.backend.common.exception.ConflictException;
import com.bakaroo.bingo.backend.feature.auth.dto.AdminAccountActivationRequest;
import com.bakaroo.bingo.backend.feature.auth.dto.ChangePasswordRequest;
import com.bakaroo.bingo.backend.feature.auth.dto.AdminLoginRequest;
import com.bakaroo.bingo.backend.feature.auth.permission.StaffRole;
import com.bakaroo.bingo.backend.feature.auth.permission.StaffRoleTemplate;
import com.bakaroo.bingo.backend.feature.user.entity.AccountStatus;
import com.bakaroo.bingo.backend.feature.user.entity.User;
import com.bakaroo.bingo.backend.feature.user.entity.UserIdentityType;
import com.bakaroo.bingo.backend.feature.user.entity.UserRole;
import com.bakaroo.bingo.backend.feature.user.repository.UserRepository;
import java.time.Instant;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.util.ReflectionTestUtils;

class AdminAuthServiceTest {

    UserRepository userRepository;
    PasswordEncoder passwordEncoder;
    JwtService jwtService;
    AdminAccountActivationTokenGenerator activationTokenGenerator;
    StaffAccountOnboardingService onboardingService;

    AdminAuthService service;

    User admin;
    User support;
    User player;

    @BeforeEach
    void setUp() {
        userRepository = mock(UserRepository.class);
        passwordEncoder = mock(PasswordEncoder.class);
        jwtService = new JwtService(new JwtProperties("01234567890123456789012345678901", 3600L));
        activationTokenGenerator = new AdminAccountActivationTokenGenerator();
        onboardingService = mock(StaffAccountOnboardingService.class);
        service = new AdminAuthService(
                userRepository,
                passwordEncoder,
                jwtService,
                mock(AuthenticationAttemptThrottleService.class),
                activationTokenGenerator,
                onboardingService);

        Instant now = Instant.parse("2026-01-01T00:00:00Z");
        admin = User.create("251911000001", "Admin One", "hash", AccountStatus.ACTIVE,
                UserIdentityType.STAFF, Set.of(), now);
        admin.replaceStaffRoles(Set.of(staffRole("SYSTEM_ADMIN", now)));
        admin.setEmail("admin@example.com");
        support = User.create("251911000002", "Support One", "hash", AccountStatus.ACTIVE,
                UserIdentityType.STAFF, Set.of(), now);
        support.replaceStaffRoles(Set.of(staffRole("CUSTOMER_SUPPORT", now)));
        player = User.create("251911000003", "Player One", "hash", AccountStatus.ACTIVE, UserIdentityType.PLAYER,
        Set.of(UserRole.PLAYER), now);
        ReflectionTestUtils.setField(admin, "id", 11L);
        ReflectionTestUtils.setField(support, "id", 12L);
        ReflectionTestUtils.setField(player, "id", 13L);
    }

    @Test
    void loginAcceptsSystemAdminAccountsAndReturnsEffectivePermissions() {
        when(userRepository.findByEmail("admin@example.com")).thenReturn(Optional.of(admin));
        when(passwordEncoder.matches("Secret123!", admin.getPasswordHash())).thenReturn(true);

        var response = service.login(new AdminLoginRequest("  ADMIN@example.com  ", "Secret123!"));

        assertThat(response.accessToken()).isNotBlank();
        assertThat(response.tokenType()).isEqualTo("Bearer");
        assertThat(response.user().id()).isEqualTo(11L);
        assertThat(response.user().staffRoles()).containsExactly("SYSTEM_ADMIN");
        assertThat(response.user().effectivePermissions()).contains("ADMIN_ROLE_VIEW", "DASHBOARD_VIEW");
        verify(userRepository).recordLastLoginAt(eq(11L), any(Instant.class));
    }

    @Test
    void loginAcceptsCustomerSupportAccounts() {
        when(userRepository.findByEmail("support@example.com")).thenReturn(Optional.of(support));
        when(passwordEncoder.matches("Secret123!", support.getPasswordHash())).thenReturn(true);

        var profile = service.login(new AdminLoginRequest("support@example.com", "Secret123!")).user();
        assertThat(profile.id()).isEqualTo(12L);
        assertThat(profile.staffRoles()).containsExactly("CUSTOMER_SUPPORT");
        assertThat(profile.effectivePermissions())
                .contains("SUPPORT_TICKET_VIEW", "FINANCE_DEPOSIT_VIEW", "FINANCE_WITHDRAWAL_VIEW");
        verify(userRepository).recordLastLoginAt(eq(12L), any(Instant.class));
    }

    @Test
    void loginRejectsPlayerAccounts() {
        when(userRepository.findByEmail("player@example.com")).thenReturn(Optional.of(player));

        assertThrows(BadCredentialsException.class,
                () -> service.login(new AdminLoginRequest("player@example.com", "Secret123!")));
    }

    @Test
    void loginRejectsSuspendedAdminAccounts() {
        admin.setStatus(AccountStatus.SUSPENDED);
        when(userRepository.findByEmail("admin@example.com")).thenReturn(Optional.of(admin));

        assertThrows(BadCredentialsException.class,
                () -> service.login(new AdminLoginRequest("admin@example.com", "Secret123!")));
    }

    @Test
    void loginRejectsBadCredentialsAndBlankEmail() {
        assertThrows(BadCredentialsException.class, () -> service.login(new AdminLoginRequest("   ", "Secret123!")));

        when(userRepository.findByEmail("admin@example.com")).thenReturn(Optional.of(admin));
        when(passwordEncoder.matches(any(), any())).thenReturn(false);

        assertThrows(BadCredentialsException.class,
                () -> service.login(new AdminLoginRequest("admin@example.com", "WrongPass!")));
    }

    @Test
    void changePasswordValidatesCurrentPasswordAndPersistsNewHash() {
        when(userRepository.findByIdForUpdate(11L)).thenReturn(Optional.of(admin));
        when(passwordEncoder.matches("OldPass123!", admin.getPasswordHash())).thenReturn(true);
        when(passwordEncoder.encode("NewPass123!")).thenReturn("new-hash");
        admin.requirePasswordChangeUntil(Instant.now().plusSeconds(3600));

        service.changePassword(new BingoUserPrincipal(admin), new ChangePasswordRequest("OldPass123!", "NewPass123!"));

        assertThat(admin.getPasswordHash()).isEqualTo("new-hash");
        assertThat(admin.getSecurityTokenVersion()).isEqualTo(2L);
        assertFalse(admin.isMustChangePassword());
        assertThat(admin.getTemporaryPasswordExpiresAt()).isNull();
        verify(userRepository).save(admin);
    }

    @Test
    void loginRejectsExpiredTemporaryPassword() {
        admin.requirePasswordChangeUntil(Instant.now().minusSeconds(1));
        when(userRepository.findByEmail("admin@example.com")).thenReturn(Optional.of(admin));

        assertThrows(BadCredentialsException.class,
                () -> service.login(new AdminLoginRequest("admin@example.com", "Secret123!")));
    }

    private static StaffRole staffRole(String roleKey, Instant now) {
        return new StaffRole(roleKey, roleKey, roleKey, true,
                StaffRoleTemplate.valueOf(roleKey).permissions(), now);
    }

    @Test
    void loginRejectsAccountsAwaitingActivation() {
        admin.requireAccountActivation(activationTokenGenerator.hashToken("activation-token"),
                Instant.now().plusSeconds(3600));
        when(userRepository.findByEmail("admin@example.com")).thenReturn(Optional.of(admin));

        assertThrows(BadCredentialsException.class,
                () -> service.login(new AdminLoginRequest("admin@example.com", "Secret123!")));
    }

    @Test
    void activationSetsPasswordAndConsumesTheSingleUseToken() {
        String rawToken = "activation-token";
        String tokenHash = activationTokenGenerator.hashToken(rawToken);
        admin.setStatus(AccountStatus.PENDING);
        admin.requireAccountActivation(tokenHash, Instant.now().plusSeconds(3600));
        when(userRepository.findByAccountActivationTokenHashForUpdate(tokenHash)).thenReturn(Optional.of(admin));
        when(passwordEncoder.encode("NewPass123!")).thenReturn("new-hash");

        service.activateAccount(new AdminAccountActivationRequest(rawToken, "NewPass123!"));

        assertThat(admin.getPasswordHash()).isEqualTo("new-hash");
        assertFalse(admin.isMustChangePassword());
        assertThat(admin.getAccountActivationTokenHash()).isNull();
        assertThat(admin.getAccountActivationExpiresAt()).isNull();
        verify(userRepository).save(admin);
    }

    @Test
    void activationValidationRejectsConsumedExpiredAndActiveAccountLinks() {
        String rawToken = "activation-validation-token";
        String tokenHash = activationTokenGenerator.hashToken(rawToken);
        admin.setStatus(AccountStatus.PENDING);
        admin.requireAccountActivation(tokenHash, Instant.now().plusSeconds(3600));
        when(userRepository.findByAccountActivationTokenHash(tokenHash)).thenReturn(Optional.of(admin));
        when(userRepository.findByAccountActivationTokenHashForUpdate(tokenHash)).thenReturn(Optional.of(admin));
        when(passwordEncoder.encode("FirstPassword123!")).thenReturn("first-hash");
        assertDoesNotThrow(() -> service.validateAccountActivationToken(rawToken));
        service.activateAccount(new AdminAccountActivationRequest(rawToken, "FirstPassword123!"));
        assertThrows(BadCredentialsException.class, () -> service.validateAccountActivationToken(rawToken));
        assertThrows(BadCredentialsException.class,
                () -> service.activateAccount(new AdminAccountActivationRequest(rawToken, "DifferentPassword123!")));
        assertThat(admin.getPasswordHash()).isEqualTo("first-hash");
        admin.requireAccountActivation(tokenHash, Instant.now().plusSeconds(3600));
        assertThrows(BadCredentialsException.class, () -> service.validateAccountActivationToken(rawToken));
        admin.setStatus(AccountStatus.PENDING);
        admin.requireAccountActivation(tokenHash, Instant.now().minusSeconds(1));
        assertThrows(BadCredentialsException.class, () -> service.validateAccountActivationToken(rawToken));
        assertThrows(BadCredentialsException.class, () -> service.validateAccountActivationToken("unknown"));
    }

    @Test
    void activationRejectsExpiredOrUnknownTokens() {
        String expiredToken = "expired-token";
        String expiredHash = activationTokenGenerator.hashToken(expiredToken);
        admin.requireAccountActivation(expiredHash, Instant.now().minusSeconds(1));
        when(userRepository.findByAccountActivationTokenHashForUpdate(expiredHash)).thenReturn(Optional.of(admin));

        assertThrows(BadCredentialsException.class,
                () -> service.activateAccount(new AdminAccountActivationRequest(expiredToken, "NewPass123!")));
        assertThrows(BadCredentialsException.class,
                () -> service.activateAccount(new AdminAccountActivationRequest("unknown-token", "NewPass123!")));
    }

    @Test
    void activationIsBlockedUntilAnInitialStaffRoleIsProvisioned() {
        String rawToken = "roleless-activation-token";
        String tokenHash = activationTokenGenerator.hashToken(rawToken);
        User unprovisionedStaff = User.create(
                null, "New Staff", "hash", AccountStatus.PENDING, UserIdentityType.STAFF, Set.of(), Instant.now());
        unprovisionedStaff.requireAccountActivation(tokenHash, Instant.now().plusSeconds(3600));
        when(userRepository.findByAccountActivationTokenHash(tokenHash)).thenReturn(Optional.of(unprovisionedStaff));
        when(userRepository.findByAccountActivationTokenHashForUpdate(tokenHash)).thenReturn(Optional.of(unprovisionedStaff));
        when(onboardingService.state(unprovisionedStaff)).thenReturn(
                com.bakaroo.bingo.backend.feature.auth.dto.StaffOnboardingState.PENDING_ROLE_ASSIGNMENT);
        doThrow(new ConflictException("STAFF_INITIAL_ROLE_ASSIGNMENT_REQUIRED", "Initial staff role is required"))
                .when(onboardingService).requireReadyForActivation(unprovisionedStaff);

        assertThat(service.validateAccountActivationToken(rawToken).onboardingState())
                .isEqualTo(com.bakaroo.bingo.backend.feature.auth.dto.StaffOnboardingState.PENDING_ROLE_ASSIGNMENT);
        assertThrows(ConflictException.class,
                () -> service.activateAccount(new AdminAccountActivationRequest(rawToken, "NewPassword123!")));
        assertThat(unprovisionedStaff.getStatus()).isEqualTo(AccountStatus.PENDING);
        assertThat(unprovisionedStaff.getSecurityTokenVersion()).isZero();
    }

    @Test
    void passwordResetTokenValidationAcceptsOnlyAnActiveUnexpiredStaffResetLink() {
        String rawToken = "reset-token";
        String tokenHash = activationTokenGenerator.hashToken(rawToken);
        admin.requirePasswordReset(tokenHash, Instant.now().plusSeconds(3600));
        when(userRepository.findByAccountActivationTokenHash(tokenHash)).thenReturn(Optional.of(admin));

        assertDoesNotThrow(() -> service.validatePasswordResetToken(rawToken));

        User playerReset = User.create(
                "251911000003", "Player One", "hash", AccountStatus.ACTIVE, UserIdentityType.PLAYER,
                Set.of(UserRole.PLAYER), Instant.now());
        playerReset.requirePasswordReset(tokenHash, Instant.now().plusSeconds(3600));
        when(userRepository.findByAccountActivationTokenHash(tokenHash)).thenReturn(Optional.of(playerReset));
        assertThrows(BadCredentialsException.class, () -> service.validatePasswordResetToken(rawToken));

        admin.requirePasswordReset(tokenHash, Instant.now().minusSeconds(1));
        when(userRepository.findByAccountActivationTokenHash(tokenHash)).thenReturn(Optional.of(admin));
        assertThrows(BadCredentialsException.class, () -> service.validatePasswordResetToken(rawToken));
    }

    @Test
    void resetPasswordConsumesTokenAndSubsequentValidationRejectsIt() {
        String rawToken = "single-use-reset-token";
        String tokenHash = activationTokenGenerator.hashToken(rawToken);
        admin.requirePasswordReset(tokenHash, Instant.now().plusSeconds(3600));
        when(userRepository.findByAccountActivationTokenHashForUpdate(tokenHash)).thenReturn(Optional.of(admin));
        when(passwordEncoder.encode("NewPass123!")).thenReturn("new-hash");

        service.resetPassword(new AdminAccountActivationRequest(rawToken, "NewPass123!"));

        assertThat(admin.getAccountActivationTokenHash()).isNull();
        assertThat(admin.getAccountActivationExpiresAt()).isNull();
        assertFalse(admin.isMustChangePassword());
        when(userRepository.findByAccountActivationTokenHash(tokenHash)).thenReturn(Optional.empty());
        assertThrows(BadCredentialsException.class, () -> service.validatePasswordResetToken(rawToken));
    }

    @Test
    void changePasswordRejectsReusingCurrentPassword() {
        when(userRepository.findByIdForUpdate(11L)).thenReturn(Optional.of(admin));
        when(passwordEncoder.matches("OldPass123!", admin.getPasswordHash())).thenReturn(true);

        assertThrows(ConflictException.class,
                () -> service.changePassword(new BingoUserPrincipal(admin), new ChangePasswordRequest("OldPass123!", "OldPass123!")));
    }

    @Test
    void changePasswordRejectsIncorrectCurrentPassword() {
        when(userRepository.findByIdForUpdate(11L)).thenReturn(Optional.of(admin));
        when(passwordEncoder.matches("WrongPass!", admin.getPasswordHash())).thenReturn(false);

        assertThrows(BadCredentialsException.class,
                () -> service.changePassword(new BingoUserPrincipal(admin), new ChangePasswordRequest("WrongPass!", "NewPass123!")));
    }

    @Test
    void changePasswordServiceRejectsNonStaffPrincipal() {
        assertThrows(org.springframework.security.access.AccessDeniedException.class,
                () -> service.changePassword(new BingoUserPrincipal(player),
                        new ChangePasswordRequest("OldPass123!", "NewPass123!")));
    }
}
