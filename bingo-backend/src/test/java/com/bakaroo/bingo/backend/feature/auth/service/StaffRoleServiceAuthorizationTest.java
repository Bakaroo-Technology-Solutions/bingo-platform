package com.bakaroo.bingo.backend.feature.auth.service;

import com.bakaroo.bingo.backend.feature.auth.permission.StaffRoleTemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.bakaroo.bingo.backend.feature.audit.service.AuditLogService;
import com.bakaroo.bingo.backend.feature.auth.dto.StaffRoleAccessRequestResponse;
import com.bakaroo.bingo.backend.feature.auth.dto.StaffRoleAssignmentRequest;
import com.bakaroo.bingo.backend.feature.auth.dto.StaffRoleAssignmentResponse;
import com.bakaroo.bingo.backend.feature.auth.dto.StaffLedgerPermissionRequest;
import com.bakaroo.bingo.backend.feature.auth.dto.StaffRoleCreateRequest;
import com.bakaroo.bingo.backend.feature.auth.dto.StaffRoleUpdateRequest;
import com.bakaroo.bingo.backend.feature.auth.dto.StaffRoleResponse;
import com.bakaroo.bingo.backend.feature.auth.permission.StaffPermission;
import com.bakaroo.bingo.backend.feature.auth.permission.StaffRole;
import com.bakaroo.bingo.backend.feature.auth.permission.StaffRoleRepository;
import com.bakaroo.bingo.backend.feature.user.entity.AccountStatus;
import com.bakaroo.bingo.backend.feature.user.entity.User;
import com.bakaroo.bingo.backend.feature.user.entity.UserIdentityType;
import com.bakaroo.bingo.backend.feature.user.entity.UserRole;
import com.bakaroo.bingo.backend.feature.user.repository.UserRepository;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;

class StaffRoleServiceAuthorizationTest {
    @Test
    void retiredLedgerRoleAssignmentsAreRejected() {
        StaffRoleRepository roles = mock(StaffRoleRepository.class);
        UserRepository users = mock(UserRepository.class);
        StaffRoleAccessRequestService requests = mock(StaffRoleAccessRequestService.class);
        StaffRoleService service = service(roles, users, mock(AuditLogService.class), requests);
        StaffRole systemAdmin = role("SYSTEM_ADMIN", Set.of(StaffPermission.ADMIN_ROLE_ASSIGN));
        StaffRole retired = role("LEDGER_BACKFILL_PREPARER", Set.of(StaffPermission.FINANCE_LEDGER_BACKFILL_PREPARE));
        User actor = principal(UserIdentityType.STAFF,
                role("CUSTOM_ROLE_MANAGER", Set.of(StaffPermission.ADMIN_ROLE_ASSIGN))).getUser();
        User target = staffUser(12L);
        when(roles.findByRoleKeyForUpdate("SYSTEM_ADMIN")).thenReturn(Optional.of(systemAdmin));
        when(roles.findAllByRoleKeyForUpdate(Set.of("LEDGER_BACKFILL_PREPARER"))).thenReturn(List.of(retired));
        when(users.findByIdForUpdate(10L)).thenReturn(Optional.of(actor));
        when(users.findByIdForUpdate(12L)).thenReturn(Optional.of(target));

        assertThatThrownBy(() -> service.assignRoles(12L, new BingoUserPrincipal(actor),
                new StaffRoleAssignmentRequest(Set.of("LEDGER_BACKFILL_PREPARER"), 0L, "Legacy access"), null))
                .isInstanceOf(com.bakaroo.bingo.backend.common.exception.ConflictException.class)
                .hasMessageContaining("Retired finance roles");
        verifyNoInteractions(requests);
    }

    @Test
    void retiredLedgerRolesAreExcludedFromTheCatalogWithoutHidingCustomRoles() {
        StaffRoleRepository roles = mock(StaffRoleRepository.class);
        StaffRoleService service = service(roles, mock(UserRepository.class),
                mock(AuditLogService.class), mock(StaffRoleAccessRequestService.class));
        when(roles.findAllByOrderByDisplayNameAsc()).thenReturn(List.of(
                role("LEDGER_BACKFILL_PREPARER", Set.of(StaffPermission.FINANCE_LEDGER_BACKFILL_PREPARE)),
                role("LEDGER_BACKFILL_APPROVER", Set.of(StaffPermission.FINANCE_LEDGER_BACKFILL_APPROVE)),
                role("LEDGER_BACKFILL_EXECUTOR", Set.of(StaffPermission.FINANCE_LEDGER_BACKFILL_EXECUTE)),
                role("FINANCE_OFFICER", Set.of(StaffPermission.FINANCE_LEDGER_VIEW)),
                role("CUSTOM_LEDGER_VIEW", Set.of(StaffPermission.FINANCE_LEDGER_VIEW))));

        assertThat(service.listRoles()).extracting(StaffRoleResponse::roleKey)
                .containsExactlyInAnyOrder("FINANCE_OFFICER", "CUSTOM_LEDGER_VIEW")
                .doesNotContain(
                        "LEDGER_BACKFILL_PREPARER", "LEDGER_BACKFILL_APPROVER", "LEDGER_BACKFILL_EXECUTOR");
    }

    @Test
    void exceptionalLedgerAccessIsRequestedSeparatelyForAnEligibleFinanceOfficer() {
        StaffRoleRepository roles = mock(StaffRoleRepository.class);
        UserRepository users = mock(UserRepository.class);
        StaffRoleAccessRequestService requests = mock(StaffRoleAccessRequestService.class);
        StaffRoleService service = service(roles, users, mock(AuditLogService.class), requests);
        StaffRole systemAdmin = role("SYSTEM_ADMIN", Set.of(StaffPermission.ADMIN_ROLE_ASSIGN));
        StaffRole officerRole = role("FINANCE_OFFICER", Set.of(StaffPermission.FINANCE_LEDGER_VIEW));
        User actor = principal(UserIdentityType.STAFF,
                role("CUSTOM_ROLE_MANAGER", Set.of(StaffPermission.ADMIN_ROLE_ASSIGN))).getUser();
        User target = staffUser(12L);
        target.replaceStaffRoles(Set.of(officerRole));
        StaffRoleAccessRequestResponse pending = response(51L, "PENDING", "DIRECT_PERMISSION");
        when(roles.findByRoleKeyForUpdate("SYSTEM_ADMIN")).thenReturn(Optional.of(systemAdmin));
        when(users.findByIdForUpdate(10L)).thenReturn(Optional.of(actor));
        when(users.findByIdForUpdate(12L)).thenReturn(Optional.of(target));
        when(roles.findDelegatedPermissionKeysForUser(10L))
                .thenReturn(Set.of("FINANCE_LEDGER_BACKFILL_PREPARE"));
        when(requests.submitDirectPermissionRequest(eq(actor), eq(target), anyCollection(), anyCollection(),
                anyCollection(), anyMap(), anyCollection(), eq("Approved migration work"), eq("cid")))
                .thenReturn(pending);

        var result = service.requestLedgerPermissions(12L, new BingoUserPrincipal(actor),
                new StaffLedgerPermissionRequest(Set.of("FINANCE_LEDGER_BACKFILL_PREPARE"),
                        target.getSecurityTokenVersion(), "Approved migration work"), "cid");

        assertThat(result.requestType()).isEqualTo("DIRECT_PERMISSION");
        assertThat(target.getDirectStaffPermissionKeys()).isEmpty();
        verify(requests).submitDirectPermissionRequest(eq(actor), eq(target), anyCollection(), anyCollection(),
                anyCollection(), anyMap(), anyCollection(), eq("Approved migration work"), eq("cid"));
    }

    @Test
    void removingAnEligibleFinanceRoleRequiresExceptionalGrantsToBeRevokedFirst() {
        StaffRoleRepository roles = mock(StaffRoleRepository.class);
        UserRepository users = mock(UserRepository.class);
        StaffRoleAccessRequestService requests = mock(StaffRoleAccessRequestService.class);
        StaffRoleService service = service(roles, users, mock(AuditLogService.class), requests);
        StaffRole systemAdmin = role("SYSTEM_ADMIN", Set.of(StaffPermission.ADMIN_ROLE_ASSIGN));
        StaffRole officerRole = role("FINANCE_OFFICER", Set.of(StaffPermission.FINANCE_LEDGER_VIEW));
        User actor = principal(UserIdentityType.STAFF,
                role("CUSTOM_ROLE_MANAGER", Set.of(StaffPermission.ADMIN_ROLE_ASSIGN))).getUser();
        User target = staffUser(12L);
        target.replaceStaffRoles(Set.of(officerRole));
        target.grantSensitiveLedgerPermissions(Set.of(StaffPermission.FINANCE_LEDGER_BACKFILL_PREPARE));
        when(roles.findByRoleKeyForUpdate("SYSTEM_ADMIN")).thenReturn(Optional.of(systemAdmin));
        when(roles.findAllByRoleKeyForUpdate(Set.of())).thenReturn(List.of());
        when(users.findByIdForUpdate(10L)).thenReturn(Optional.of(actor));
        when(users.findByIdForUpdate(12L)).thenReturn(Optional.of(target));

        assertThatThrownBy(() -> service.assignRoles(12L, new BingoUserPrincipal(actor),
                new StaffRoleAssignmentRequest(Set.of(), target.getSecurityTokenVersion(), "Role removal"), null))
                .isInstanceOf(com.bakaroo.bingo.backend.common.exception.ConflictException.class)
                .hasMessageContaining("Revoke exceptional ledger access");
        verifyNoInteractions(requests);
    }

    @Test
    void changingCustomRolePermissionsRevokesEveryAssigneesTokenVersion() {
        StaffRoleRepository roles = mock(StaffRoleRepository.class);
        UserRepository users = mock(UserRepository.class);
        AuditLogService audit = mock(AuditLogService.class);
        StaffRoleAccessRequestService requests = mock(StaffRoleAccessRequestService.class);
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        StaffRoleService service = new StaffRoleService(
                roles, users, audit, requests, mock(StaffAccountOnboardingService.class), jdbc);
        StaffRole systemAdmin = role("SYSTEM_ADMIN", Set.of(StaffPermission.ADMIN_ROLE_MANAGE));
        StaffRole customRole = role("CUSTOM_REPORT_VIEW", Set.of(
                StaffPermission.DASHBOARD_VIEW, StaffPermission.PLAYER_VIEW));
        User actor = principal(UserIdentityType.STAFF,
                role("CUSTOM_ROLE_MANAGER", Set.of(StaffPermission.ADMIN_ROLE_MANAGE))).getUser();
        when(roles.findByRoleKeyForUpdate("SYSTEM_ADMIN")).thenReturn(Optional.of(systemAdmin));
        when(roles.findByRoleKeyForUpdate("CUSTOM_REPORT_VIEW")).thenReturn(Optional.of(customRole));
        when(users.findByIdForUpdate(10L)).thenReturn(Optional.of(actor));
        when(roles.findDelegatedPermissionKeysForUser(10L)).thenReturn(Set.of("ADMIN_ROLE_MANAGE"));
        when(roles.saveAndFlush(customRole)).thenReturn(customRole);

        service.updateRole("CUSTOM_REPORT_VIEW", new BingoUserPrincipal(actor),
                new StaffRoleUpdateRequest("Report view", "Updated report role",
                        Set.of(StaffPermission.DASHBOARD_VIEW), 0L, "Revoke player visibility"), "cid");

        verify(jdbc).update(
                org.mockito.ArgumentMatchers.contains("set security_token_version=security_token_version+1"),
                eq("CUSTOM_REPORT_VIEW"));
        verify(jdbc).batchUpdate(anyString(), anyList());
    }

    @Test
    void legacyAdminCannotCreateRolesWithoutExplicitRoleManagementPermission() {
        StaffRoleRepository roles = mock(StaffRoleRepository.class);
        UserRepository users = mock(UserRepository.class);
        AuditLogService audit = mock(AuditLogService.class);
        StaffRoleAccessRequestService requests = mock(StaffRoleAccessRequestService.class);
        StaffRoleService service = service(roles, users, audit, requests);
        StaffRole systemAdmin = role("SYSTEM_ADMIN", Set.of(StaffPermission.ADMIN_ROLE_ASSIGN));
        User actor = principal(UserIdentityType.STAFF).getUser();
        when(roles.findByRoleKeyForUpdate("SYSTEM_ADMIN")).thenReturn(Optional.of(systemAdmin));
        when(users.findByIdForUpdate(10L)).thenReturn(Optional.of(actor));

        assertThatThrownBy(() -> service.createRole(new BingoUserPrincipal(actor),
                new StaffRoleCreateRequest("Custom", "Custom role", Set.of(StaffPermission.DASHBOARD_VIEW), "Test"),
                null))
                .isInstanceOf(AccessDeniedException.class);
        verifyNoInteractions(audit, requests);
    }

    @Test
    void customRoleCreationRejectsPermissionsOutsideTheActorsDelegationScope() {
        StaffRoleRepository roles = mock(StaffRoleRepository.class);
        UserRepository users = mock(UserRepository.class);
        AuditLogService audit = mock(AuditLogService.class);
        StaffRoleAccessRequestService requests = mock(StaffRoleAccessRequestService.class);
        StaffRoleService service = service(roles, users, audit, requests);
        StaffRole systemAdmin = role("SYSTEM_ADMIN", Set.of(StaffPermission.ADMIN_ROLE_ASSIGN));
        User actor = principal(UserIdentityType.STAFF,
                role("CUSTOM_ROLE_MANAGER", Set.of(StaffPermission.ADMIN_ROLE_MANAGE))).getUser();
        when(roles.findByRoleKeyForUpdate("SYSTEM_ADMIN")).thenReturn(Optional.of(systemAdmin));
        when(users.findByIdForUpdate(10L)).thenReturn(Optional.of(actor));
        when(roles.findDelegatedPermissionKeysForUser(10L)).thenReturn(Set.of("ADMIN_ROLE_MANAGE"));

        assertThatThrownBy(() -> service.createRole(new BingoUserPrincipal(actor),
                new StaffRoleCreateRequest("Finance", "Finance view", Set.of(StaffPermission.DASHBOARD_VIEW),
                        "Out of scope test"), null))
                .isInstanceOf(AccessDeniedException.class);
        verify(roles, never()).saveAndFlush(any(StaffRole.class));
        verifyNoInteractions(audit, requests);
    }

    @Test
    void roleAssignmentRejectsSensitiveGrantsOutsideExplicitDelegationScope() {
        StaffRoleRepository roles = mock(StaffRoleRepository.class);
        UserRepository users = mock(UserRepository.class);
        AuditLogService audit = mock(AuditLogService.class);
        StaffRoleAccessRequestService requests = mock(StaffRoleAccessRequestService.class);
        StaffRoleService service = service(roles, users, audit, requests);
        StaffRole systemAdmin = role("SYSTEM_ADMIN", Set.of(StaffPermission.ADMIN_ROLE_ASSIGN));
        StaffRole financeApprover = role("FINANCE_MANAGER",
                Set.of(StaffPermission.FINANCE_DEPOSIT_CONFIRM, StaffPermission.FINANCE_WITHDRAWAL_CONFIRM));
        User actor = principal(UserIdentityType.STAFF,
                role("CUSTOM_DELEGATOR", Set.of(StaffPermission.ADMIN_ROLE_ASSIGN))).getUser();
        User target = staffUser(12L);
        when(roles.findByRoleKeyForUpdate("SYSTEM_ADMIN")).thenReturn(Optional.of(systemAdmin));
        when(users.findByIdForUpdate(10L)).thenReturn(Optional.of(actor));
        when(users.findByIdForUpdate(12L)).thenReturn(Optional.of(target));
        when(roles.findAllByRoleKeyForUpdate(Set.of("FINANCE_MANAGER"))).thenReturn(List.of(financeApprover));
        when(roles.findDelegatedPermissionKeysForUser(10L)).thenReturn(Set.of("ADMIN_ROLE_ASSIGN"));

        assertThatThrownBy(() -> service.assignRoles(12L, new BingoUserPrincipal(actor),
                new StaffRoleAssignmentRequest(Set.of("FINANCE_MANAGER"), 0L, "Finance coverage"), null))
                .isInstanceOf(AccessDeniedException.class);

        verify(requests, never()).submitAssignment(any(), any(), anyCollection(), anyCollection(),
                anyCollection(), anyCollection(), anyCollection(), anyCollection(), anyMap(), any(), any());
        verifyNoInteractions(audit);
    }

    @Test
    void authorizedManagerCanProvisionAStaffRoleBeforeAccountActivation() {
        StaffRoleRepository roles = mock(StaffRoleRepository.class);
        UserRepository users = mock(UserRepository.class);
        AuditLogService audit = mock(AuditLogService.class);
        StaffRoleAccessRequestService requests = mock(StaffRoleAccessRequestService.class);
        StaffRoleService service = service(roles, users, audit, requests);
        StaffRole systemAdmin = role("SYSTEM_ADMIN", Set.of(StaffPermission.ADMIN_ROLE_ASSIGN));
        StaffRole supportRole = role("CUSTOM_SUPPORT", Set.of(StaffPermission.SUPPORT_TICKET_VIEW));
        User actor = principal(UserIdentityType.STAFF,
                role("CUSTOM_ROLE_MANAGER", Set.of(StaffPermission.ADMIN_ROLE_ASSIGN))).getUser();
        User target = staffUser(12L);
        target.setStatus(AccountStatus.PENDING);
        when(roles.findByRoleKeyForUpdate("SYSTEM_ADMIN")).thenReturn(Optional.of(systemAdmin));
        when(users.findByIdForUpdate(10L)).thenReturn(Optional.of(actor));
        when(users.findByIdForUpdate(12L)).thenReturn(Optional.of(target));
        when(users.saveAndFlush(target)).thenReturn(target);
        when(roles.findAllByRoleKeyForUpdate(Set.of("CUSTOM_SUPPORT"))).thenReturn(List.of(supportRole));
        when(roles.findDelegatedPermissionKeysForUser(10L)).thenReturn(Set.of("SUPPORT_TICKET_VIEW"));

        service.assignRoles(12L, new BingoUserPrincipal(actor),
                new StaffRoleAssignmentRequest(Set.of("CUSTOM_SUPPORT"), 0L, "Initial staff provisioning"), "cid");

        assertThat(target.getStaffRoleKeys()).containsExactly("CUSTOM_SUPPORT");
        assertThat(target.getStatus()).isEqualTo(AccountStatus.PENDING);
        verify(users).saveAndFlush(target);
    }

    @Test
    void roleAssignmentRejectsSuspendedDisabledPlayerAndMigrationHoldTargets() {
        StaffRoleRepository roles = mock(StaffRoleRepository.class);
        UserRepository users = mock(UserRepository.class);
        AuditLogService audit = mock(AuditLogService.class);
        StaffRoleAccessRequestService requests = mock(StaffRoleAccessRequestService.class);
        StaffRoleService service = service(roles, users, audit, requests);
        StaffRole systemAdmin = role("SYSTEM_ADMIN", Set.of(StaffPermission.ADMIN_ROLE_ASSIGN));
        User actor = principal(UserIdentityType.STAFF,
                role("CUSTOM_ROLE_MANAGER", Set.of(StaffPermission.ADMIN_ROLE_ASSIGN))).getUser();
        List<User> invalidTargets = List.of(
                user(11L, AccountStatus.SUSPENDED, UserIdentityType.STAFF),
                user(12L, AccountStatus.DISABLED, UserIdentityType.STAFF),
                user(13L, AccountStatus.ACTIVE, UserIdentityType.PLAYER),
                user(14L, AccountStatus.ACTIVE, UserIdentityType.MIGRATION_HOLD));
        when(roles.findByRoleKeyForUpdate("SYSTEM_ADMIN")).thenReturn(Optional.of(systemAdmin));
        when(users.findByIdForUpdate(10L)).thenReturn(Optional.of(actor));
        invalidTargets.forEach(target -> when(users.findByIdForUpdate(target.getId())).thenReturn(Optional.of(target)));

        for (User target : invalidTargets) {
            assertThatThrownBy(() -> service.assignRoles(target.getId(), new BingoUserPrincipal(actor),
                    new StaffRoleAssignmentRequest(Set.of(), 0L, "Initial role provisioning"), null))
                    .isInstanceOf(com.bakaroo.bingo.backend.common.exception.ConflictException.class)
                    .hasMessageContaining("pending or active staff account");
        }
        verify(requests, never()).submitAssignment(any(), any(), anyCollection(), anyCollection(),
                anyCollection(), anyCollection(), anyCollection(), anyCollection(), anyMap(), any(), any());
        verifyNoInteractions(audit);
    }

    @Test
    void sensitiveRoleGrantCreatesPendingRequestWithoutChangingTargetRoles() {
        StaffRoleRepository roles = mock(StaffRoleRepository.class);
        UserRepository users = mock(UserRepository.class);
        AuditLogService audit = mock(AuditLogService.class);
        StaffRoleAccessRequestService requests = mock(StaffRoleAccessRequestService.class);
        StaffRoleService service = service(roles, users, audit, requests);
        StaffRole systemAdmin = role("SYSTEM_ADMIN", Set.of(StaffPermission.ADMIN_ROLE_ASSIGN));
        StaffRole financeApprover = role("FINANCE_MANAGER",
                Set.of(StaffPermission.FINANCE_DEPOSIT_CONFIRM, StaffPermission.FINANCE_WITHDRAWAL_CONFIRM));
        User actor = principal(UserIdentityType.STAFF,
                role("CUSTOM_DELEGATOR", Set.of(StaffPermission.ADMIN_ROLE_ASSIGN))).getUser();
        User target = staffUser(12L);
        StaffRoleAccessRequestResponse pending = response(41L, "PENDING");
        when(roles.findByRoleKeyForUpdate("SYSTEM_ADMIN")).thenReturn(Optional.of(systemAdmin));
        when(users.findByIdForUpdate(10L)).thenReturn(Optional.of(actor));
        when(users.findByIdForUpdate(12L)).thenReturn(Optional.of(target));
        when(roles.findAllByRoleKeyForUpdate(Set.of("FINANCE_MANAGER"))).thenReturn(List.of(financeApprover));
        when(roles.findDelegatedPermissionKeysForUser(10L)).thenReturn(Set.of(
                "FINANCE_DEPOSIT_CONFIRM", "FINANCE_WITHDRAWAL_CONFIRM"));
        when(requests.submitAssignment(eq(actor), eq(target), anyCollection(), anyCollection(), anyCollection(),
                anyCollection(), anyCollection(), anyCollection(), anyMap(), eq("Finance coverage"), eq("cid")))
                .thenReturn(pending);

        StaffRoleAssignmentResponse result = service.assignRoles(12L, new BingoUserPrincipal(actor),
                new StaffRoleAssignmentRequest(Set.of("FINANCE_MANAGER"), 0L, "Finance coverage"), "cid");

        assertThat(result.accessRequestId()).isEqualTo(41L);
        assertThat(result.accessRequestStatus()).isEqualTo("PENDING");
        assertThat(target.getStaffRoleKeys()).isEmpty();
        verify(users, never()).saveAndFlush(any(User.class));
        verify(requests).submitAssignment(eq(actor), eq(target), anyCollection(), anyCollection(), anyCollection(),
                anyCollection(), anyCollection(), anyCollection(), anyMap(), eq("Finance coverage"), eq("cid"));
        verifyNoInteractions(audit);
    }

    @Test
    void sensitiveRoleAdditionStillNeedsApprovalWhenPermissionIsAlreadyEffective() {
        StaffRoleRepository roles = mock(StaffRoleRepository.class);
        UserRepository users = mock(UserRepository.class);
        AuditLogService audit = mock(AuditLogService.class);
        StaffRoleAccessRequestService requests = mock(StaffRoleAccessRequestService.class);
        StaffRoleService service = service(roles, users, audit, requests);
        StaffRole systemAdmin = role("SYSTEM_ADMIN", Set.of(StaffPermission.ADMIN_ROLE_ASSIGN));
        StaffRole existing = role("CUSTOM_FINANCE_VIEW", Set.of(StaffPermission.FINANCE_DEPOSIT_CONFIRM));
        StaffRole financeApprover = role("FINANCE_MANAGER",
                Set.of(StaffPermission.FINANCE_DEPOSIT_CONFIRM));
        User actor = principal(UserIdentityType.STAFF,
                role("CUSTOM_DELEGATOR", Set.of(StaffPermission.ADMIN_ROLE_ASSIGN))).getUser();
        User target = staffUser(12L);
        target.replaceStaffRoles(Set.of(existing));
        StaffRoleAccessRequestResponse pending = response(42L, "PENDING");
        when(roles.findByRoleKeyForUpdate("SYSTEM_ADMIN")).thenReturn(Optional.of(systemAdmin));
        when(users.findByIdForUpdate(10L)).thenReturn(Optional.of(actor));
        when(users.findByIdForUpdate(12L)).thenReturn(Optional.of(target));
        when(roles.findAllByRoleKeyForUpdate(Set.of("CUSTOM_FINANCE_VIEW", "FINANCE_MANAGER")))
                .thenReturn(List.of(existing, financeApprover));
        when(roles.findDelegatedPermissionKeysForUser(10L))
                .thenReturn(Set.of("FINANCE_DEPOSIT_CONFIRM"));
        when(requests.submitAssignment(eq(actor), eq(target), anyCollection(), anyCollection(), anyCollection(),
                anyCollection(), anyCollection(), anyCollection(), anyMap(), eq("Finance coverage"), eq("cid")))
                .thenReturn(pending);

        StaffRoleAssignmentResponse result = service.assignRoles(12L, new BingoUserPrincipal(actor),
                new StaffRoleAssignmentRequest(
                        Set.of("CUSTOM_FINANCE_VIEW", "FINANCE_MANAGER"), 1L, "Finance coverage"), "cid");

        assertThat(result.accessRequestId()).isEqualTo(42L);
        assertThat(result.accessRequestStatus()).isEqualTo("PENDING");
        assertThat(target.getStaffRoleKeys()).containsExactly("CUSTOM_FINANCE_VIEW");
        verify(users, never()).saveAndFlush(any(User.class));
    }

    @Test
    void legacyAdminCannotGrantAnotherSystemAdminWithoutStaffAssignmentPermission() {
        StaffRoleRepository roles = mock(StaffRoleRepository.class);
        UserRepository users = mock(UserRepository.class);
        AuditLogService audit = mock(AuditLogService.class);
        StaffRoleAccessRequestService requests = mock(StaffRoleAccessRequestService.class);
        StaffRoleService service = service(roles, users, audit, requests);
        StaffRole systemAdmin = role("SYSTEM_ADMIN", Set.of(StaffPermission.ADMIN_ROLE_ASSIGN));
        User actor = principal(UserIdentityType.STAFF).getUser();
        User target = staffUser(12L);
        when(roles.findByRoleKeyForUpdate("SYSTEM_ADMIN")).thenReturn(Optional.of(systemAdmin));
        when(users.findByIdForUpdate(10L)).thenReturn(Optional.of(actor));
        when(users.findByIdForUpdate(12L)).thenReturn(Optional.of(target));

        assertThatThrownBy(() -> service.assignRoles(12L, new BingoUserPrincipal(actor),
                new StaffRoleAssignmentRequest(Set.of("SYSTEM_ADMIN"), 0L, "Bootstrap"), null))
                .isInstanceOf(AccessDeniedException.class);

        verify(requests, never()).submitAssignment(any(), any(), anyCollection(), anyCollection(),
                anyCollection(), anyCollection(), anyCollection(), anyCollection(), anyMap(), any(), any());
        verifyNoInteractions(audit);
    }

    @Test
    void selfRoleAssignmentIsRejectedEvenWhenActorHasAssignmentAuthority() {
        StaffRoleRepository roles = mock(StaffRoleRepository.class);
        UserRepository users = mock(UserRepository.class);
        AuditLogService audit = mock(AuditLogService.class);
        StaffRoleAccessRequestService requests = mock(StaffRoleAccessRequestService.class);
        StaffRoleService service = service(roles, users, audit, requests);
        StaffRole systemAdmin = role("SYSTEM_ADMIN", Set.of(StaffPermission.ADMIN_ROLE_ASSIGN));
        User actor = principal(UserIdentityType.STAFF,
                role("CUSTOM_ROLE_MANAGER", Set.of(StaffPermission.ADMIN_ROLE_ASSIGN))).getUser();
        when(roles.findByRoleKeyForUpdate("SYSTEM_ADMIN")).thenReturn(Optional.of(systemAdmin));
        when(users.findByIdForUpdate(10L)).thenReturn(Optional.of(actor));

        assertThatThrownBy(() -> service.assignRoles(10L, new BingoUserPrincipal(actor),
                new StaffRoleAssignmentRequest(Set.of("SYSTEM_ADMIN"), 0L, "Self-escalation test"), null))
                .isInstanceOf(com.bakaroo.bingo.backend.common.exception.ConflictException.class)
                .hasMessageContaining("cannot change your own");
        verify(requests, never()).submitAssignment(any(), any(), anyCollection(), anyCollection(),
                anyCollection(), anyCollection(), anyCollection(), anyCollection(), anyMap(), any(), any());
        verifyNoInteractions(audit);
    }

    private static StaffRoleService service(StaffRoleRepository roles, UserRepository users,
            AuditLogService audit, StaffRoleAccessRequestService requests) {
        return new StaffRoleService(
                roles, users, audit, requests, mock(StaffAccountOnboardingService.class), mock(JdbcTemplate.class));
    }

    private static BingoUserPrincipal principal(UserIdentityType identityType, StaffRole... staffRoles) {
        User user = User.create("+251911000010", "Actor", "hash", AccountStatus.ACTIVE,
                identityType, Set.of(), Instant.now());
        setId(user, 10L);
        if (staffRoles.length > 0) {
            user.replaceStaffRoles(Set.of(staffRoles));
        }
        return new BingoUserPrincipal(user);
    }

    private static User staffUser(Long id) {
        User user = User.create("+251911000002", "Target", "hash", AccountStatus.ACTIVE,
                UserIdentityType.STAFF, Set.of(), Instant.now());
        setId(user, id);
        return user;
    }

    private static User user(Long id, AccountStatus status, UserIdentityType identityType) {
        Set<UserRole> playerRoles = identityType == UserIdentityType.PLAYER ? Set.of(UserRole.PLAYER) : Set.of();
        User user = User.create("+251911000002", "Target", "hash", status, identityType, playerRoles, Instant.now());
        setId(user, id);
        return user;
    }

    private static StaffRoleAccessRequestResponse response(Long id, String status) {
        return response(id, status, "ROLE_ASSIGNMENT");
    }

    private static StaffRoleAccessRequestResponse response(Long id, String status, String requestType) {
        return new StaffRoleAccessRequestResponse(id, 0, 12L, "Target", "target@example.test",
                List.of(), List.of(), List.of("FINANCE_MANAGER"), requestType, List.of(), List.of(),
                List.of("FINANCE_DEPOSIT_CONFIRM", "FINANCE_WITHDRAWAL_CONFIRM"),
                10L, "Actor", null, null, "Finance coverage", status,
                Instant.now(), null, null, null, null, null);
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
