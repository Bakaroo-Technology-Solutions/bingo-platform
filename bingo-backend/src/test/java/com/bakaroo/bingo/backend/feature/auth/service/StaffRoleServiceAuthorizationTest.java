package com.bakaroo.bingo.backend.feature.auth.service;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.bakaroo.bingo.backend.feature.audit.service.AuditLogService;
import com.bakaroo.bingo.backend.feature.auth.dto.StaffRoleAssignmentRequest;
import com.bakaroo.bingo.backend.feature.auth.dto.StaffRoleCreateRequest;
import com.bakaroo.bingo.backend.feature.auth.permission.StaffPermission;
import com.bakaroo.bingo.backend.feature.auth.permission.StaffRole;
import com.bakaroo.bingo.backend.feature.auth.permission.StaffRoleRepository;
import com.bakaroo.bingo.backend.feature.user.entity.AccountStatus;
import com.bakaroo.bingo.backend.feature.user.entity.User;
import com.bakaroo.bingo.backend.feature.user.entity.UserRole;
import com.bakaroo.bingo.backend.feature.user.repository.UserRepository;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.AccessDeniedException;

class StaffRoleServiceAuthorizationTest {
    @Test
    void legacyAdminCannotCreateRolesWithoutExplicitRoleManagementPermission() {
        StaffRoleRepository roles = mock(StaffRoleRepository.class);
        UserRepository users = mock(UserRepository.class);
        AuditLogService audit = mock(AuditLogService.class);
        StaffRoleService service = new StaffRoleService(roles, users, audit);
        BingoUserPrincipal actor = principal(UserRole.ADMIN);

        assertThatThrownBy(() -> service.createRole(actor,
                new StaffRoleCreateRequest("Custom", "Custom role", Set.of(StaffPermission.DASHBOARD_VIEW), "Test"),
                null))
                .isInstanceOf(AccessDeniedException.class);
        verifyNoInteractions(roles, users, audit);
    }

    @Test
    void roleAssignmentCannotGrantSensitivePermissionsWithoutIndependentAuthorization() {
        StaffRoleRepository roles = mock(StaffRoleRepository.class);
        UserRepository users = mock(UserRepository.class);
        AuditLogService audit = mock(AuditLogService.class);
        StaffRoleService service = new StaffRoleService(roles, users, audit);
        StaffRole systemAdmin = role("SYSTEM_ADMIN", Set.of(StaffPermission.ADMIN_ROLE_ASSIGN));
        StaffRole financeApprover = role("FINANCE_APPROVER",
                Set.of(StaffPermission.FINANCE_DEPOSIT_CONFIRM, StaffPermission.FINANCE_WITHDRAWAL_CONFIRM));
        BingoUserPrincipal actor = principal(UserRole.SUPPORT,
                role("CUSTOM_DELEGATOR", Set.of(StaffPermission.ADMIN_ROLE_ASSIGN)));
        User target = User.create("+251911000002", "Target", "hash", AccountStatus.ACTIVE,
                Set.of(UserRole.ADMIN), Instant.now());
        setId(target, 12L);
        when(roles.findByRoleKeyForUpdate("SYSTEM_ADMIN")).thenReturn(Optional.of(systemAdmin));
        when(users.findByIdForUpdate(12L)).thenReturn(Optional.of(target));
        when(roles.findAllById(Set.of("FINANCE_APPROVER"))).thenReturn(List.of(financeApprover));

        assertThatThrownBy(() -> service.assignRoles(12L, actor,
                new StaffRoleAssignmentRequest(Set.of("FINANCE_APPROVER"), 0L, "Finance coverage"), null))
                .isInstanceOf(AccessDeniedException.class);

        org.mockito.Mockito.verify(users).findByIdForUpdate(12L);
        verifyNoInteractions(audit);
    }

    @Test
    void bootstrapCannotGrantAnotherSystemAdminAfterTheInitialAssignment() {
        StaffRoleRepository roles = mock(StaffRoleRepository.class);
        UserRepository users = mock(UserRepository.class);
        AuditLogService audit = mock(AuditLogService.class);
        StaffRoleService service = new StaffRoleService(roles, users, audit);
        StaffRole systemAdmin = role("SYSTEM_ADMIN", Set.of(StaffPermission.ADMIN_ROLE_ASSIGN));
        User target = User.create("+251911000003", "Target", "hash", AccountStatus.ACTIVE,
                Set.of(UserRole.SUPPORT), Instant.now());
        setId(target, 13L);
        when(roles.findByRoleKeyForUpdate("SYSTEM_ADMIN")).thenReturn(Optional.of(systemAdmin));
        when(users.findByIdForUpdate(13L)).thenReturn(Optional.of(target));
        when(roles.countActiveAssignees("SYSTEM_ADMIN")).thenReturn(1L);

        assertThatThrownBy(() -> service.assignRoles(13L, principal(UserRole.ADMIN),
                new StaffRoleAssignmentRequest(Set.of("SYSTEM_ADMIN"), 0L, "Bootstrap"), null))
                .isInstanceOf(AccessDeniedException.class);

        verifyNoInteractions(audit);
    }

    private static BingoUserPrincipal principal(UserRole role, StaffRole... staffRoles) {
        User user = User.create("+251911000010", "Actor", "hash", AccountStatus.ACTIVE, Set.of(role), Instant.now());
        setId(user, 10L);
        if (staffRoles.length > 0) {
            user.replaceStaffRoles(Set.of(staffRoles));
        }
        return new BingoUserPrincipal(user);
    }

    private static void setId(User user, Long id) {
        try {
            var field = User.class.getDeclaredField("id");
            field.setAccessible(true);
            field.set(user, id);
        } catch (ReflectiveOperationException exception) {
            throw new AssertionError("Unable to set the persisted test user id", exception);
        }
    }

    private static StaffRole role(String key, Set<StaffPermission> permissions) {
        return new StaffRole(key, key, key, key.equals("SYSTEM_ADMIN"), permissions, Instant.now());
    }
}
