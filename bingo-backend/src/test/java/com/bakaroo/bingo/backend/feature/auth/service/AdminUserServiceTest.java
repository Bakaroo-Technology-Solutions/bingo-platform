package com.bakaroo.bingo.backend.feature.auth.service;

import com.bakaroo.bingo.backend.feature.auth.permission.StaffRoleTemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.mock;

import com.bakaroo.bingo.backend.common.exception.ConflictException;
import com.bakaroo.bingo.backend.common.exception.NotFoundException;
import com.bakaroo.bingo.backend.feature.auth.dto.AdminUserCreateRequest;
import com.bakaroo.bingo.backend.feature.auth.dto.AdminUserUpdateRequest;
import com.bakaroo.bingo.backend.feature.auth.permission.StaffPermission;
import com.bakaroo.bingo.backend.feature.auth.permission.StaffRole;
import com.bakaroo.bingo.backend.feature.auth.permission.StaffRoleRepository;
import com.bakaroo.bingo.backend.feature.auth.service.EthiopianPhoneNormalizer;
import com.bakaroo.bingo.backend.feature.user.entity.AccountStatus;
import com.bakaroo.bingo.backend.feature.user.entity.PasswordResetEmailStatus;
import com.bakaroo.bingo.backend.feature.user.entity.User;
import com.bakaroo.bingo.backend.feature.user.entity.UserIdentityType;
import com.bakaroo.bingo.backend.feature.user.entity.UserRole;
import com.bakaroo.bingo.backend.feature.user.repository.UserRepository;
import java.time.Instant;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.util.ReflectionTestUtils;

class AdminUserServiceTest {

        UserRepository userRepository;

        StaffRoleRepository staffRoleRepository;

        PasswordEncoder passwordEncoder;

        AdminPasswordGenerator passwordGenerator;

        AdminAccountActivationTokenGenerator activationTokenGenerator;

        StaffAccountOnboardingService onboardingService;

        RecordingAdminAccountNotificationService notificationService;

        EthiopianPhoneNormalizer phoneNormalizer = new EthiopianPhoneNormalizer();

        AdminUserService service;

        @BeforeEach
        void setUp() {
                userRepository = mock(UserRepository.class);
                staffRoleRepository = mock(StaffRoleRepository.class);
                when(staffRoleRepository.findByRoleKeyForUpdate("SYSTEM_ADMIN"))
                                .thenReturn(Optional.of(systemAdminRole()));
                passwordEncoder = mock(PasswordEncoder.class);
                passwordGenerator = new AdminPasswordGenerator() {
                        @Override
                        public String generate() {
                                return "Secret123!";
                        }
                };
                activationTokenGenerator = new AdminAccountActivationTokenGenerator();
                notificationService = new RecordingAdminAccountNotificationService();
                onboardingService = mock(StaffAccountOnboardingService.class);
                when(onboardingService.pendingApprovalTargets(anyCollection())).thenReturn(Set.of());
                when(onboardingService.state(any(User.class), anyBoolean())).thenAnswer(invocation -> {
                        User user = invocation.getArgument(0);
                        return switch (user.getStatus()) {
                                case ACTIVE -> com.bakaroo.bingo.backend.feature.auth.dto.StaffOnboardingState.ACTIVE;
                                case SUSPENDED -> com.bakaroo.bingo.backend.feature.auth.dto.StaffOnboardingState.SUSPENDED;
                                case DISABLED -> com.bakaroo.bingo.backend.feature.auth.dto.StaffOnboardingState.DISABLED;
                                case PENDING -> user.getEffectiveStaffPermissions().isEmpty()
                                                ? com.bakaroo.bingo.backend.feature.auth.dto.StaffOnboardingState.PENDING_ROLE_ASSIGNMENT
                                                : com.bakaroo.bingo.backend.feature.auth.dto.StaffOnboardingState.READY_FOR_ACTIVATION;
                        };
                });
                service = new AdminUserService(userRepository, staffRoleRepository, passwordEncoder, phoneNormalizer, passwordGenerator,
                                notificationService, activationTokenGenerator, onboardingService,
                                "https://admin.bingo.bakaroo.com/activate-account", "");
        }

        @Test
        void listUsersNormalizesSearchAndMapsUsers() {
                User admin = User.create("251911000001", "Admin User", "hash", AccountStatus.ACTIVE,
                                UserIdentityType.STAFF, Set.of(), Instant.parse("2026-01-01T00:00:00Z"));
                ReflectionTestUtils.setField(admin, "id", 11L);
                admin.setEmail("admin@example.com");
                admin.setPasswordResetEmailStatus(PasswordResetEmailStatus.SENT);

                when(userRepository.findUsersByIdentityType(
                                eq(UserIdentityType.STAFF), eq("support"), eq(AccountStatus.ACTIVE),
                                eq(PageRequest.of(1, 20))))
                                .thenReturn(new PageImpl<>(List.of(admin)));

                var result = service.listUsers(PageRequest.of(1, 20), "  Support  ", AccountStatus.ACTIVE);

                assertThat(result).hasSize(1);
                assertThat(result.getContent().get(0).id()).isEqualTo(11L);
                assertThat(result.getContent().get(0).displayName()).isEqualTo("Admin User");
                assertThat(result.getContent().get(0).email()).isEqualTo("admin@example.com");
                assertThat(result.getContent().get(0).passwordResetEmailStatus())
                                .isEqualTo(PasswordResetEmailStatus.SENT);
                assertThat(result.getContent().get(0).passwordResetEmailStatusUpdatedAt()).isNotNull();
                verify(userRepository).findUsersByIdentityType(
                                eq(UserIdentityType.STAFF), eq("support"), eq(AccountStatus.ACTIVE),
                                eq(PageRequest.of(1, 20)));
        }

        @Test
        void getAdminUserMapsStaffAccountDetails() {
                User support = User.create("251911000011", "Support User", "hash", AccountStatus.ACTIVE,
                                UserIdentityType.STAFF, Set.of(), Instant.parse("2026-01-01T00:00:00Z"));
                ReflectionTestUtils.setField(support, "id", 11L);
                support.setEmail("support@example.com");
                support.setCreatedByDisplayName("Platform Owner");
                Instant lastLoginAt = Instant.parse("2026-01-03T00:00:00Z");
                support.setLastLoginAt(lastLoginAt);
                when(userRepository.findById(11L)).thenReturn(Optional.of(support));

                var result = service.getAdminUser(11L);

                assertThat(result.id()).isEqualTo(11L);
                assertThat(result.displayName()).isEqualTo("Support User");
                assertThat(result.email()).isEqualTo("support@example.com");
                assertThat(result.identityType()).isEqualTo(UserIdentityType.STAFF);
                assertThat(result.roles()).isEmpty();
                assertThat(result.createdByDisplayName()).isEqualTo("Platform Owner");
                assertThat(result.lastLoginAt()).isEqualTo(lastLoginAt);
        }

        @Test
        void getAdminUserDoesNotExposePlayersOrMissingAccounts() {
                User player = User.create("251911000012", "Player User", "hash", AccountStatus.ACTIVE, UserIdentityType.PLAYER,
                Set.of(UserRole.PLAYER), Instant.parse("2026-01-01T00:00:00Z"));
                ReflectionTestUtils.setField(player, "id", 12L);
                when(userRepository.findById(12L)).thenReturn(Optional.of(player));

                assertThrows(NotFoundException.class, () -> service.getAdminUser(12L));
                assertThrows(NotFoundException.class, () -> service.getAdminUser(99L));
        }

        @Test
        void resetPasswordMarksEmailSendingAndQueuesResetLink() {
                User admin = User.create("251911000009", "Admin User", "hash", AccountStatus.ACTIVE,
                                UserIdentityType.STAFF, Set.of(), Instant.parse("2026-01-01T00:00:00Z"));
                ReflectionTestUtils.setField(admin, "id", 45L);
                admin.setEmail("admin@example.com");
                when(userRepository.findByIdForUpdate(45L)).thenReturn(Optional.of(admin));

                service.resetPassword(45L, 99L, "Operations Admin");

                assertThat(admin.getPasswordResetEmailStatus()).isEqualTo(PasswordResetEmailStatus.SENDING);
                assertThat(admin.getPasswordResetEmailStatusUpdatedAt()).isNotNull();
                assertThat(admin.getUpdatedByDisplayName()).isEqualTo("Operations Admin");
                assertThat(notificationService.lastUser).isSameAs(admin);
                assertThat(notificationService.lastResetLink)
                                .startsWith("https://admin.bingo.bakaroo.com/reset-password#token=");
                String rawToken = org.springframework.web.util.UriComponentsBuilder
                                .fromUriString(notificationService.lastResetLink)
                                .build()
                                .getFragment()
                                .substring("token=".length());
                assertThat(activationTokenGenerator.hashToken(rawToken))
                                .isEqualTo(admin.getAccountActivationTokenHash());
        }

        @Test
        void createUserNormalizesInputsAndPersistsSummary() {
                when(passwordEncoder.encode("Secret123!")).thenReturn("encoded-password");

                User saved = User.create("251911000001", "New Admin", "encoded-password", AccountStatus.PENDING,
                                UserIdentityType.STAFF, Set.of(), Instant.parse("2026-01-01T00:00:00Z"));
                ReflectionTestUtils.setField(saved, "id", 21L);
                saved.setEmail("admin@example.com");
                saved.setCreatedByDisplayName("Platform Owner");
                saved.setUpdatedByDisplayName("Platform Owner");
                when(userRepository.save(any(User.class))).thenReturn(saved);

                var response = service.createUser(new AdminUserCreateRequest("  New Admin  ", "Admin@Example.com ",
                                "0911000001", AccountStatus.ACTIVE),
                                "Platform Owner");

                assertThat(response.id()).isEqualTo(21L);
                assertThat(response.displayName()).isEqualTo("New Admin");
                assertThat(response.email()).isEqualTo("admin@example.com");
                assertThat(response.phoneNumber()).isEqualTo("251911000001");
                assertThat(response.createdByDisplayName()).isEqualTo("Platform Owner");
                assertThat(response.updatedByDisplayName()).isEqualTo("Platform Owner");

                ArgumentCaptor<User> userCaptor = ArgumentCaptor.forClass(User.class);
                verify(userRepository).save(userCaptor.capture());
                User createdUser = userCaptor.getValue();
                assertThat(createdUser.getDisplayName()).isEqualTo("New Admin");
                assertThat(createdUser.getEmail()).isEqualTo("admin@example.com");
                assertThat(createdUser.getCreatedByDisplayName()).isEqualTo("Platform Owner");
                assertThat(createdUser.getUpdatedByDisplayName()).isEqualTo("Platform Owner");
                assertThat(createdUser.getPasswordHash()).isEqualTo("encoded-password");
                assertThat(createdUser.getIdentityType()).isEqualTo(UserIdentityType.STAFF);
                assertThat(createdUser.getRoles()).isEmpty();
                assertThat(createdUser.isMustChangePassword()).isTrue();
                assertThat(createdUser.getStatus()).isEqualTo(AccountStatus.PENDING);
                assertThat(createdUser.getAccountActivationTokenHash()).isNull();
                assertThat(response.onboardingState()).isEqualTo(
                                com.bakaroo.bingo.backend.feature.auth.dto.StaffOnboardingState.PENDING_ROLE_ASSIGNMENT);
                assertThat(notificationService.lastUser).isNull();
                assertThat(notificationService.lastActivationLink).isNull();
        }

        @Test
        void updateUserUpdatesExistingRecordAndKeepsPasswordWhenBlank() {
                User existing = User.create("251911000003", "Existing Admin", "old-password", AccountStatus.ACTIVE,
                                UserIdentityType.STAFF, Set.of(), Instant.parse("2026-01-01T00:00:00Z"));
                ReflectionTestUtils.setField(existing, "id", 31L);
                existing.setEmail("existing@example.com");

                when(userRepository.findByIdForUpdate(31L)).thenReturn(Optional.of(existing));
                when(userRepository.save(existing)).thenReturn(existing);

                var response = service.updateUser(31L,
                                new AdminUserUpdateRequest(" Updated Admin ", "existing@example.com",
                                                "0911000003", AccountStatus.SUSPENDED), 17L, "Operations Admin");

                assertThat(response.displayName()).isEqualTo("Updated Admin");
                assertThat(response.email()).isEqualTo("existing@example.com");
                assertThat(response.phoneNumber()).isEqualTo("251911000003");
                assertThat(response.updatedByDisplayName()).isEqualTo("Operations Admin");
                assertThat(existing.getPasswordHash()).isEqualTo("old-password");
                assertThat(existing.getStatus()).isEqualTo(AccountStatus.SUSPENDED);
                assertThat(existing.getSecurityTokenVersion()).isEqualTo(1);
                assertThat(existing.getRoles()).isEmpty();
                assertThat(existing.getUpdatedByDisplayName()).isEqualTo("Operations Admin");
        }

        @Test
        void updateUserCannotSuspendTheLastActiveSystemAdministrator() {
                User existing = User.create(null, "System Admin", "hash", AccountStatus.ACTIVE,
                                UserIdentityType.STAFF, Set.of(), Instant.parse("2026-01-01T00:00:00Z"));
                ReflectionTestUtils.setField(existing, "id", 32L);
                existing.setEmail("system-admin@example.com");
                existing.replaceStaffRoles(Set.of(systemAdminRole()));
                when(userRepository.findByIdForUpdate(32L)).thenReturn(Optional.of(existing));
                when(staffRoleRepository.countOtherActiveAssignees("SYSTEM_ADMIN", 32L)).thenReturn(0L);

                assertThrows(ConflictException.class, () -> service.updateUser(32L,
                                new AdminUserUpdateRequest("System Admin", "system-admin@example.com", "",
                                                AccountStatus.SUSPENDED), 17L, "Operations Admin"));

                assertThat(existing.getStatus()).isEqualTo(AccountStatus.ACTIVE);
                org.mockito.Mockito.verify(userRepository, org.mockito.Mockito.never()).save(any(User.class));
        }

        @Test
        void updateUserRejectsEmailChanges() {
                User existing = User.create("251911000008", "Existing Admin", "old-password", AccountStatus.ACTIVE,
                                UserIdentityType.STAFF, Set.of(), Instant.parse("2026-01-01T00:00:00Z"));
                ReflectionTestUtils.setField(existing, "id", 42L);
                existing.setEmail("existing@example.com");
                when(userRepository.findByIdForUpdate(42L)).thenReturn(Optional.of(existing));

                assertThrows(ConflictException.class, () -> service.updateUser(42L,
                                new AdminUserUpdateRequest("Existing Admin", "updated@example.com", "0911000008",
                                                AccountStatus.ACTIVE)));

                verify(userRepository, org.mockito.Mockito.never()).save(any(User.class));
                assertThat(existing.getEmail()).isEqualTo("existing@example.com");
                assertThat(existing.getRoles()).isEmpty();
        }

        @Test
        void updateUserThrowsWhenMissing() {
                when(userRepository.findByIdForUpdate(99L)).thenReturn(Optional.empty());

                assertThrows(NotFoundException.class, () -> service.updateUser(99L, new AdminUserUpdateRequest(
                                "Admin", "admin@example.com", "0911000005", AccountStatus.ACTIVE)));
        }

        @Test
        void updateUserDoesNotModifyPlayerOrMigrationHoldIdentities() {
                User player = User.create("251911000013", "Player", "hash", AccountStatus.ACTIVE,
                                UserIdentityType.PLAYER, Set.of(UserRole.PLAYER), Instant.parse("2026-01-01T00:00:00Z"));
                User held = User.create("251911000014", "Held", "hash", AccountStatus.ACTIVE,
                                UserIdentityType.MIGRATION_HOLD, Set.of(),
                                Instant.parse("2026-01-01T00:00:00Z"));
                ReflectionTestUtils.setField(player, "id", 43L);
                ReflectionTestUtils.setField(held, "id", 44L);
                when(userRepository.findByIdForUpdate(43L)).thenReturn(Optional.of(player));
                when(userRepository.findByIdForUpdate(44L)).thenReturn(Optional.of(held));
                var request = new AdminUserUpdateRequest("Changed", "staff@example.com", "", AccountStatus.DISABLED);

                assertThrows(NotFoundException.class, () -> service.updateUser(43L, request));
                assertThrows(NotFoundException.class, () -> service.updateUser(44L, request));

                assertThat(player.getDisplayName()).isEqualTo("Player");
                assertThat(player.getStatus()).isEqualTo(AccountStatus.ACTIVE);
                assertThat(held.getDisplayName()).isEqualTo("Held");
                assertThat(held.getStatus()).isEqualTo(AccountStatus.ACTIVE);
                verify(userRepository, org.mockito.Mockito.never()).save(any(User.class));
        }

        @Test
        void updateUserRejectsDuplicateEmailForAnotherAccount() {
                User existing = User.create("251911000006", "Existing Admin", "hash", AccountStatus.ACTIVE,
                                UserIdentityType.STAFF, Set.of(), Instant.parse("2026-01-01T00:00:00Z"));
                ReflectionTestUtils.setField(existing, "id", 40L);
                existing.setEmail("existing@example.com");
                User other = User.create("251911000007", "Other Admin", "hash", AccountStatus.ACTIVE,
                                UserIdentityType.STAFF, Set.of(), Instant.parse("2026-01-01T00:00:00Z"));
                ReflectionTestUtils.setField(other, "id", 41L);
                other.setEmail("taken@example.com");

                when(userRepository.findByIdForUpdate(40L)).thenReturn(Optional.of(existing));
                when(userRepository.findByEmail("taken@example.com")).thenReturn(Optional.of(other));

                assertThrows(ConflictException.class, () -> service.updateUser(40L, new AdminUserUpdateRequest(
                                "Admin", "taken@example.com", "0911000006", AccountStatus.ACTIVE)));
        }

        private static final class RecordingAdminAccountNotificationService extends AdminAccountNotificationService {

                private User lastUser;
                private String lastActivationLink;
                private String lastResetLink;

                private RecordingAdminAccountNotificationService() {
                        super(mock(JavaMailSender.class), "no-reply@example.com");
                }

                @Override
                public void sendActivationLink(User user, String activationLink, String activationTokenHash) {
                        this.lastUser = user;
                        this.lastActivationLink = activationLink;
                }

                @Override
                public void sendPasswordResetLink(User user, String resetLink) {
                        this.lastUser = user;
                        this.lastResetLink = resetLink;
                }

        }

        private static StaffRole systemAdminRole() {
                return new StaffRole("SYSTEM_ADMIN", "System administrator", "Manage platform administration",
                                true, Set.of(StaffPermission.ADMIN_ROLE_MANAGE, StaffPermission.ADMIN_ROLE_ASSIGN),
                                Instant.parse("2026-01-01T00:00:00Z"));
        }
}
