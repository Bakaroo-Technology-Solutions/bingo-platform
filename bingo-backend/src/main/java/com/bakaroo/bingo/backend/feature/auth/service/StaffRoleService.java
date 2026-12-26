package com.bakaroo.bingo.backend.feature.auth.service;

import com.bakaroo.bingo.backend.common.exception.ConflictException;
import com.bakaroo.bingo.backend.common.exception.NotFoundException;
import com.bakaroo.bingo.backend.feature.audit.service.AuditLogService;
import com.bakaroo.bingo.backend.feature.auth.dto.StaffPermissionResponse;
import com.bakaroo.bingo.backend.feature.auth.dto.StaffRoleAssignmentRequest;
import com.bakaroo.bingo.backend.feature.auth.dto.StaffRoleAssignmentResponse;
import com.bakaroo.bingo.backend.feature.auth.dto.StaffRoleAccessRequestResponse;
import com.bakaroo.bingo.backend.feature.auth.dto.StaffLedgerPermissionRequest;
import com.bakaroo.bingo.backend.feature.auth.dto.StaffLedgerPermissionRevokeRequest;
import com.bakaroo.bingo.backend.feature.auth.dto.StaffRoleCreateRequest;
import com.bakaroo.bingo.backend.feature.auth.dto.StaffRoleResponse;
import com.bakaroo.bingo.backend.feature.auth.dto.StaffRoleUpdateRequest;
import com.bakaroo.bingo.backend.feature.auth.permission.StaffPermission;
import com.bakaroo.bingo.backend.feature.auth.permission.StaffRole;
import com.bakaroo.bingo.backend.feature.auth.permission.StaffRoleRepository;
import com.bakaroo.bingo.backend.feature.user.entity.AccountStatus;
import com.bakaroo.bingo.backend.feature.user.entity.User;
import com.bakaroo.bingo.backend.feature.user.repository.UserRepository;
import java.time.Instant;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import java.util.stream.Collectors;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class StaffRoleService {
    private static final String SYSTEM_ADMIN = "SYSTEM_ADMIN";
    private static final Set<String> RETIRED_FINANCE_ROLE_KEYS = Set.of(
            "FINANCE_APPROVER", "FINANCE_POLICY_MANAGER", "FINANCE_LEDGER_PREPARER",
            "FINANCE_LEDGER_APPROVER", "FINANCE_LEDGER_EXECUTOR",
            "LEDGER_BACKFILL_PREPARER", "LEDGER_BACKFILL_APPROVER", "LEDGER_BACKFILL_EXECUTOR");
    private static final String ROLE_MANAGE = "ADMIN_ROLE_MANAGE";
    private static final String ROLE_ASSIGN = "ADMIN_ROLE_ASSIGN";
    private static final Set<String> ROLE_CONTROL_PERMISSIONS = Set.of(
            ROLE_MANAGE, ROLE_ASSIGN, "ADMIN_ROLE_ASSIGN_SENSITIVE");

    private final StaffRoleRepository staffRoleRepository;
    private final UserRepository userRepository;
    private final AuditLogService auditLogService;
    private final StaffRoleAccessRequestService accessRequestService;
    private final StaffAccountOnboardingService onboardingService;
    private final JdbcTemplate jdbc;

    public StaffRoleService(StaffRoleRepository staffRoleRepository, UserRepository userRepository,
            AuditLogService auditLogService, StaffRoleAccessRequestService accessRequestService,
            StaffAccountOnboardingService onboardingService, JdbcTemplate jdbc) {
        this.staffRoleRepository = staffRoleRepository;
        this.userRepository = userRepository;
        this.auditLogService = auditLogService;
        this.accessRequestService = accessRequestService;
        this.onboardingService = onboardingService;
        this.jdbc = jdbc;
    }

    @Transactional(readOnly = true)
    public List<StaffRoleResponse> listRoles() {
        return staffRoleRepository.findAllByOrderByDisplayNameAsc().stream()
                .filter(role -> !isRetiredRoleKey(role.getRoleKey()))
                .map(StaffRoleService::toResponse)
                .toList();
    }

    @Transactional(readOnly = true)
    public StaffRoleResponse getRole(String roleKey) {
        if (isRetiredRoleKey(roleKey)) {
            throw new NotFoundException("STAFF_ROLE_NOT_FOUND", "Staff role not found");
        }
        return toResponse(findRole(roleKey));
    }

    @Transactional(readOnly = true)
    public List<StaffPermissionResponse> listPermissions(BingoUserPrincipal principal) {
        Set<String> delegationScope = staffRoleRepository.findDelegatedPermissionKeysForUser(
                principal.getUser().getId());
        return Arrays.stream(StaffPermission.values())
                .map(permission -> new StaffPermissionResponse(
                        permission.name(), permission.domain(), permission.description(), permission.sensitive(),
                        delegationScope.contains(permission.name())))
                .sorted(Comparator.comparing(StaffPermissionResponse::domain)
                        .thenComparing(StaffPermissionResponse::key))
                .toList();
    }

    @Transactional
    public StaffRoleResponse createRole(BingoUserPrincipal actor, StaffRoleCreateRequest request,
            String correlationId) {
        lockSystemAdminRole();
        User actorUser = requireRoleManagement(actor);
        Set<StaffPermission> permissions = Set.copyOf(request.permissions());
        requireDelegated(actorUser, permissionKeys(permissions));
        rejectCustomRoleControlPermissions(permissions);
        rejectSensitiveCustomRolePermissions(permissions);
        String roleKey = "CUSTOM_" + UUID.randomUUID().toString().replace("-", "").toUpperCase();
        Instant now = Instant.now();
        StaffRole role = new StaffRole(roleKey, request.displayName().trim(), request.description().trim(),
                false, permissions, now);
        StaffRole saved = staffRoleRepository.saveAndFlush(role);
        replaceDelegationScope(roleKey, permissions);
        auditLogService.record(actorUser, "STAFF_ROLE_CREATED", "STAFF_ROLE", null, request.reason(),
                correlationId, Map.of(
                        "schemaVersion", 1,
                        "roleKey", roleKey,
                        "permissions", permissionKeys(permissions),
                        "correlationId", correlationId == null ? "" : correlationId));
        return toResponse(saved);
    }

    @Transactional
    public StaffRoleResponse updateRole(String roleKey, BingoUserPrincipal actor, StaffRoleUpdateRequest request,
            String correlationId) {
        lockSystemAdminRole();
        StaffRole role = staffRoleRepository.findByRoleKeyForUpdate(roleKey)
                .orElseThrow(() -> new NotFoundException("STAFF_ROLE_NOT_FOUND", "Staff role not found"));
        User actorUser = requireRoleManagement(actor);
        rejectRetiredFinanceRole(roleKey);
        if (role.isSystemProtected()) {
            throw new ConflictException("SYSTEM_STAFF_ROLE_PROTECTED",
                    "Protected system roles can only be changed through a reviewed database migration");
        }
        if (request.expectedVersion() != role.getVersion()) {
            throw new ConflictException("STAFF_ROLE_VERSION_CONFLICT",
                    "The role changed while it was being edited. Refresh and try again.");
        }
        Set<StaffPermission> nextPermissions = Set.copyOf(request.permissions());
        Set<StaffPermission> previousPermissions = role.getPermissions();
        boolean permissionSetChanged = !previousPermissions.equals(nextPermissions);
        Set<StaffPermission> additions = new LinkedHashSet<>(nextPermissions);
        additions.removeAll(previousPermissions);
        requireDelegated(actorUser, permissionKeys(additions));
        rejectCustomRoleControlPermissions(additions);
        Set<StaffPermission> sensitiveAdditions = additions.stream()
                .filter(StaffPermission::sensitive)
                .collect(Collectors.toSet());
        if (!sensitiveAdditions.isEmpty()) {
            throw new ConflictException("SENSITIVE_CUSTOM_ROLE_FORBIDDEN",
                    "Sensitive permissions must be granted through an independently approved staff-role assignment");
        }
        if (permissionSetChanged && !additions.isEmpty() && staffRoleRepository.countAnyAssignees(roleKey) > 0) {
            throw new ConflictException("ASSIGNED_ROLE_PERMISSION_EXPANSION_FORBIDDEN",
                    "Remove all assignments before expanding a custom role's permissions");
        }
        role.update(request.displayName().trim(), request.description().trim(), nextPermissions, Instant.now());
        StaffRole saved = staffRoleRepository.saveAndFlush(role);
        if (permissionSetChanged) {
            replaceDelegationScope(roleKey, nextPermissions);
            int revokedTokens = jdbc.update("""
                    update users
                    set security_token_version=security_token_version+1
                    where id in (select user_id from user_staff_roles where role_key=?)
                    """, roleKey);
            auditLogService.record(actorUser, "STAFF_ROLE_UPDATED", "STAFF_ROLE", null, request.reason(),
                    correlationId, Map.of(
                            "schemaVersion", 1,
                            "roleKey", roleKey,
                            "previousPermissions", permissionKeys(previousPermissions),
                            "newPermissions", permissionKeys(nextPermissions),
                            "version", saved.getVersion(),
                            "affectedUserTokenVersionsIncremented", revokedTokens,
                            "correlationId", correlationId == null ? "" : correlationId));
        } else {
            auditLogService.record(actorUser, "STAFF_ROLE_UPDATED", "STAFF_ROLE", null, request.reason(),
                    correlationId, Map.of(
                            "schemaVersion", 1,
                            "roleKey", roleKey,
                            "previousPermissions", permissionKeys(previousPermissions),
                            "newPermissions", permissionKeys(nextPermissions),
                            "version", saved.getVersion(),
                            "correlationId", correlationId == null ? "" : correlationId));
        }
        return toResponse(saved);
    }

    @Transactional
    public StaffRoleResponse deactivateRole(String roleKey, BingoUserPrincipal actor, String reason,
            String correlationId) {
        lockSystemAdminRole();
        StaffRole role = staffRoleRepository.findByRoleKeyForUpdate(roleKey)
                .orElseThrow(() -> new NotFoundException("STAFF_ROLE_NOT_FOUND", "Staff role not found"));
        User actorUser = requireRoleManagement(actor);
        rejectRetiredFinanceRole(roleKey);
        if (role.isSystemProtected()) {
            throw new ConflictException("SYSTEM_STAFF_ROLE_PROTECTED", "Protected system roles cannot be deactivated");
        }
        if (staffRoleRepository.countAnyAssignees(roleKey) > 0) {
            throw new ConflictException("STAFF_ROLE_ASSIGNED",
                    "Remove all staff assignments before deactivating this role");
        }
        role.deactivate(Instant.now());
        StaffRole saved = staffRoleRepository.saveAndFlush(role);
        auditLogService.record(actorUser, "STAFF_ROLE_DEACTIVATED", "STAFF_ROLE", null, reason,
                correlationId, Map.of(
                        "schemaVersion", 1,
                        "roleKey", roleKey,
                        "version", saved.getVersion(),
                        "correlationId", correlationId == null ? "" : correlationId));
        return toResponse(saved);
    }

    @Transactional
    public StaffRoleAssignmentResponse assignRoles(Long userId, BingoUserPrincipal actor,
            StaffRoleAssignmentRequest request, String correlationId) {
        StaffRole systemAdminRole = staffRoleRepository.findByRoleKeyForUpdate(SYSTEM_ADMIN)
                .orElseThrow(() -> new IllegalStateException("SYSTEM_ADMIN role is missing from the RBAC migration"));
        List<StaffRole> matchingRoles = request.roleKeys().isEmpty()
                ? List.of()
                : staffRoleRepository.findAllByRoleKeyForUpdate(request.roleKeys());
        User actorUser;
        User target;
        if (actor.getUser().getId() < userId) {
            actorUser = userRepository.findByIdForUpdate(actor.getUser().getId())
                    .orElseThrow(() -> new NotFoundException("USER_NOT_FOUND", "Staff account not found"));
            target = userRepository.findByIdForUpdate(userId)
                    .orElseThrow(() -> new NotFoundException("USER_NOT_FOUND", "Staff account not found"));
        } else {
            target = userRepository.findByIdForUpdate(userId)
                    .orElseThrow(() -> new NotFoundException("USER_NOT_FOUND", "Staff account not found"));
            actorUser = userRepository.findByIdForUpdate(actor.getUser().getId())
                    .orElseThrow(() -> new NotFoundException("USER_NOT_FOUND", "Staff account not found"));
        }
        requireActiveStaff(actorUser);
        if ((target.getStatus() != AccountStatus.ACTIVE && target.getStatus() != AccountStatus.PENDING)
                || !target.isStaffIdentity()) {
            throw new ConflictException("PROVISIONABLE_STAFF_ACCOUNT_REQUIRED",
                    "Roles can only be assigned to a pending or active staff account");
        }
        if (actorUser.getId().equals(target.getId())) {
            throw new ConflictException("SELF_ROLE_ASSIGNMENT_FORBIDDEN",
                    "You cannot change your own staff roles");
        }
        if (request.expectedSecurityTokenVersion() != target.getSecurityTokenVersion()) {
            throw new ConflictException("STAFF_ROLE_ASSIGNMENT_VERSION_CONFLICT",
                    "The account authorization changed while it was being edited. Refresh and try again.");
        }
        Set<String> previousRoleKeys = target.getStaffRoleKeys();
        if (request.roleKeys().stream().anyMatch(StaffRoleService::isRetiredRoleKey)) {
            throw new ConflictException("RETIRED_STAFF_ROLE",
                    "Retired finance roles are preserved for historical review and cannot be assigned");
        }
        if (!actorUser.getEffectiveStaffPermissions().contains(ROLE_ASSIGN)) {
            throw new AccessDeniedException("Staff role assignment permission is required");
        }

        if (matchingRoles.size() != request.roleKeys().size()) {
            throw new NotFoundException("STAFF_ROLE_NOT_FOUND", "One or more requested staff roles do not exist");
        }
        if (matchingRoles.stream().anyMatch(role -> !role.isActive())) {
            throw new ConflictException("INACTIVE_STAFF_ROLE", "Inactive staff roles cannot be assigned");
        }
        requireDirectLedgerGrantEligibility(target, request.roleKeys());
        Set<StaffPermission> requestedPermissions = matchingRoles.stream()
                .flatMap(role -> role.getPermissions().stream())
                .collect(Collectors.toUnmodifiableSet());
        Set<StaffPermission> previousPermissions = target.getEffectiveStaffPermissions().stream()
                .map(StaffPermission::valueOf)
                .collect(Collectors.toSet());
        Set<StaffPermission> requestedEffectivePermissions = new LinkedHashSet<>(requestedPermissions);
        requestedEffectivePermissions.addAll(target.getDirectStaffPermissions());
        Set<StaffPermission> newPermissions = new LinkedHashSet<>(requestedEffectivePermissions);
        newPermissions.removeAll(previousPermissions);
        Set<String> delegationScope = staffRoleRepository.findDelegatedPermissionKeysForUser(actorUser.getId());
        if (!delegationScope.containsAll(permissionKeys(newPermissions))) {
            throw new AccessDeniedException("The requested permissions exceed the actor's explicit delegation scope");
        }

        Set<StaffPermission> sensitiveAdditions = newPermissions.stream()
                .filter(StaffPermission::sensitive)
                .collect(Collectors.toSet());
        boolean systemAdminAdded = !previousRoleKeys.contains(SYSTEM_ADMIN)
                && request.roleKeys().contains(SYSTEM_ADMIN);
        Set<String> sensitiveRoleAdditions = matchingRoles.stream()
                .filter(role -> !previousRoleKeys.contains(role.getRoleKey())
                        && role.getPermissions().stream().anyMatch(StaffPermission::sensitive))
                .map(StaffRole::getRoleKey)
                .collect(Collectors.toSet());
        boolean approvalRequired = systemAdminAdded
                || !sensitiveAdditions.isEmpty()
                || !sensitiveRoleAdditions.isEmpty();

        if (previousRoleKeys.contains(SYSTEM_ADMIN) && !request.roleKeys().contains(SYSTEM_ADMIN)) {
            if (systemAdminRole.isActive()
                    && staffRoleRepository.countOtherActiveAssignees(SYSTEM_ADMIN, target.getId()) == 0) {
                throw new ConflictException("LAST_SYSTEM_ADMIN_REQUIRED",
                        "The last active system administrator cannot be removed");
            }
        }

        List<StaffRole> immediateRoles = matchingRoles.stream()
                .filter(role -> previousRoleKeys.contains(role.getRoleKey())
                        || (!SYSTEM_ADMIN.equals(role.getRoleKey())
                                && !sensitiveRoleAdditions.contains(role.getRoleKey())))
                .toList();
        Set<String> immediateRoleKeys = immediateRoles.stream()
                .map(StaffRole::getRoleKey)
                .collect(Collectors.toSet());
        boolean immediateChange = !previousRoleKeys.equals(immediateRoleKeys);
        target.replaceStaffRoles(new LinkedHashSet<>(immediateRoles));
        User saved = immediateChange ? userRepository.saveAndFlush(target) : target;
        if (immediateChange) {
            accessRequestService.stalePendingRequests(saved, actorUser, saved.getStaffRoleKeys(),
                    saved.getEffectiveStaffPermissions(), "Target roles changed before approval", correlationId);
            auditLogService.record(actorUser, "STAFF_ROLES_ASSIGNED", "USER", saved.getId(), request.reason(),
                    correlationId, Map.of(
                            "schemaVersion", 1,
                            "outcome", approvalRequired
                                    ? "SAFE_ROLE_CHANGES_APPLIED_PENDING_SENSITIVE_APPROVAL"
                                    : "APPLIED",
                            "previousRoleKeys", previousRoleKeys.stream().sorted().toList(),
                            "newRoleKeys", saved.getStaffRoleKeys().stream().sorted().toList(),
                            "effectivePermissions", saved.getEffectiveStaffPermissions().stream().sorted().toList(),
                            "securityTokenVersion", saved.getSecurityTokenVersion(),
                            "correlationId", correlationId == null ? "" : correlationId));
        }

        if (!approvalRequired) {
            onboardingService.issueActivationIfReady(saved);
            return assignmentResponse(saved, null, null);
        }

        Map<String, Long> roleVersions = new HashMap<>();
        matchingRoles.forEach(role -> roleVersions.put(role.getRoleKey(), role.getVersion()));
        StaffRoleAccessRequestResponse accessRequest = accessRequestService.submitAssignment(
                actorUser,
                saved,
                previousRoleKeys,
                saved.getStaffRoleKeys(),
                request.roleKeys(),
                permissionKeys(previousPermissions),
                permissionKeys(saved.getEffectiveStaffPermissions().stream()
                        .map(StaffPermission::valueOf).collect(Collectors.toSet())),
                permissionKeys(requestedEffectivePermissions),
                roleVersions,
                request.reason().trim(),
                correlationId);
        onboardingService.issueActivationIfReady(saved);
        return assignmentResponse(saved, accessRequest.id(), accessRequest.status());
    }

    @Transactional
    public StaffRoleAccessRequestResponse requestLedgerPermissions(
            Long userId, BingoUserPrincipal principal, StaffLedgerPermissionRequest request,
            String correlationId) {
        lockSystemAdminRole();
        User actorUser;
        User target;
        if (principal.getUser().getId() < userId) {
            actorUser = userRepository.findByIdForUpdate(principal.getUser().getId())
                    .orElseThrow(() -> new NotFoundException("USER_NOT_FOUND", "Staff account not found"));
            target = userRepository.findByIdForUpdate(userId)
                    .orElseThrow(() -> new NotFoundException("USER_NOT_FOUND", "Staff account not found"));
        } else {
            target = userRepository.findByIdForUpdate(userId)
                    .orElseThrow(() -> new NotFoundException("USER_NOT_FOUND", "Staff account not found"));
            actorUser = userRepository.findByIdForUpdate(principal.getUser().getId())
                    .orElseThrow(() -> new NotFoundException("USER_NOT_FOUND", "Staff account not found"));
        }
        requireActiveStaff(actorUser);
        if (actorUser.getId().equals(target.getId())) {
            throw new ConflictException("SELF_ROLE_ASSIGNMENT_FORBIDDEN",
                    "You cannot request exceptional ledger access for your own account");
        }
        if ((target.getStatus() != AccountStatus.ACTIVE && target.getStatus() != AccountStatus.PENDING)
                || !target.isStaffIdentity()) {
            throw new ConflictException("PROVISIONABLE_STAFF_ACCOUNT_REQUIRED",
                    "Exceptional ledger access can only be requested for a pending or active staff account");
        }
        if (request.expectedSecurityTokenVersion() != target.getSecurityTokenVersion()) {
            throw new ConflictException("STAFF_ROLE_ASSIGNMENT_VERSION_CONFLICT",
                    "The account authorization changed while it was being edited. Refresh and try again.");
        }
        if (!actorUser.getEffectiveStaffPermissions().contains(ROLE_ASSIGN)) {
            throw new AccessDeniedException("Staff role assignment permission is required");
        }
        Set<String> allowedPermissions = Set.of(
                StaffPermission.FINANCE_LEDGER_BACKFILL_PREVIEW.name(),
                StaffPermission.FINANCE_LEDGER_BACKFILL_PREPARE.name(),
                StaffPermission.FINANCE_LEDGER_BACKFILL_APPROVE.name(),
                StaffPermission.FINANCE_LEDGER_BACKFILL_EXECUTE.name());
        Set<String> requestedPermissions = Set.copyOf(request.permissions());
        if (requestedPermissions.isEmpty() || !allowedPermissions.containsAll(requestedPermissions)) {
            throw new ConflictException("INVALID_LEDGER_PERMISSION_REQUEST",
                    "Only explicitly scoped ledger backfill permissions can be requested");
        }
        if (requestedPermissions.stream().anyMatch(target.getDirectStaffPermissionKeys()::contains)) {
            throw new ConflictException("STAFF_LEDGER_PERMISSION_ALREADY_GRANTED",
                    "One or more requested ledger permissions are already active");
        }
        requireDirectLedgerPermissionEligibility(target, target.getStaffRoleKeys(), requestedPermissions);
        requireDelegated(actorUser, requestedPermissions.stream().sorted().toList());

        Set<String> currentPermissions = target.getEffectiveStaffPermissions();
        Set<String> proposedPermissions = new LinkedHashSet<>(currentPermissions);
        proposedPermissions.addAll(requestedPermissions);
        Map<String, Long> roleVersions = target.getStaffRoles().stream()
                .collect(Collectors.toMap(StaffRole::getRoleKey, StaffRole::getVersion));
        return accessRequestService.submitDirectPermissionRequest(
                actorUser,
                target,
                target.getStaffRoleKeys(),
                currentPermissions,
                proposedPermissions,
                roleVersions,
                requestedPermissions,
                request.reason().trim(),
                correlationId);
    }

    @Transactional
    public StaffRoleAssignmentResponse revokeLedgerPermission(
            Long userId, String permissionKey, BingoUserPrincipal principal,
            StaffLedgerPermissionRevokeRequest request, String correlationId) {
        lockSystemAdminRole();
        User actorUser;
        User target;
        if (principal.getUser().getId() < userId) {
            actorUser = userRepository.findByIdForUpdate(principal.getUser().getId())
                    .orElseThrow(() -> new NotFoundException("USER_NOT_FOUND", "Staff account not found"));
            target = userRepository.findByIdForUpdate(userId)
                    .orElseThrow(() -> new NotFoundException("USER_NOT_FOUND", "Staff account not found"));
        } else {
            target = userRepository.findByIdForUpdate(userId)
                    .orElseThrow(() -> new NotFoundException("USER_NOT_FOUND", "Staff account not found"));
            actorUser = userRepository.findByIdForUpdate(principal.getUser().getId())
                    .orElseThrow(() -> new NotFoundException("USER_NOT_FOUND", "Staff account not found"));
        }
        requireActiveStaff(actorUser);
        if (actorUser.getId().equals(target.getId())) {
            throw new ConflictException("SELF_ROLE_ASSIGNMENT_FORBIDDEN",
                    "You cannot revoke exceptional ledger access from your own account");
        }
        if (!actorUser.getEffectiveStaffPermissions().contains(ROLE_ASSIGN)
                || !actorUser.getEffectiveStaffPermissions().contains("ADMIN_ROLE_ASSIGN_SENSITIVE")) {
            throw new AccessDeniedException("Sensitive staff-role assignment permission is required");
        }
        if ((target.getStatus() != AccountStatus.ACTIVE && target.getStatus() != AccountStatus.PENDING)
                || !target.isStaffIdentity()) {
            throw new ConflictException("PROVISIONABLE_STAFF_ACCOUNT_REQUIRED",
                    "Ledger access can only be revoked for a pending or active staff account");
        }
        if (request.expectedSecurityTokenVersion() != target.getSecurityTokenVersion()) {
            throw new ConflictException("STAFF_ROLE_ASSIGNMENT_VERSION_CONFLICT",
                    "The account authorization changed while it was being edited. Refresh and try again.");
        }
        Set<String> allowedPermissions = Set.of(
                StaffPermission.FINANCE_LEDGER_VIEW.name(),
                StaffPermission.FINANCE_LEDGER_BACKFILL_PREVIEW.name(),
                StaffPermission.FINANCE_LEDGER_BACKFILL_PREPARE.name(),
                StaffPermission.FINANCE_LEDGER_BACKFILL_APPROVE.name(),
                StaffPermission.FINANCE_LEDGER_BACKFILL_EXECUTE.name());
        if (!allowedPermissions.contains(permissionKey)) {
            throw new ConflictException("INVALID_LEDGER_PERMISSION",
                    "Only direct ledger permissions can be revoked");
        }
        StaffPermission permission = StaffPermission.valueOf(permissionKey);
        if (!target.revokeDirectLedgerPermission(permission)) {
            throw new ConflictException("STAFF_LEDGER_PERMISSION_NOT_GRANTED",
                    "The requested direct ledger permission is not active");
        }
        User saved = userRepository.saveAndFlush(target);
        accessRequestService.stalePendingRequests(saved, actorUser, saved.getStaffRoleKeys(),
                saved.getEffectiveStaffPermissions(), "The target's direct ledger access changed", correlationId);
        auditLogService.record(actorUser, "STAFF_LEDGER_PERMISSION_REVOKED", "USER", saved.getId(),
                request.reason().trim(), correlationId, Map.of(
                        "schemaVersion", 1,
                        "permission", permissionKey,
                        "securityTokenVersion", saved.getSecurityTokenVersion()));
        return assignmentResponse(saved, null, null);
    }

    private StaffRole findRole(String roleKey) {
        return staffRoleRepository.findById(roleKey)
                .orElseThrow(() -> new NotFoundException("STAFF_ROLE_NOT_FOUND", "Staff role not found"));
    }

    private static void rejectRetiredFinanceRole(String roleKey) {
        if (isRetiredRoleKey(roleKey)) {
            throw new ConflictException("RETIRED_STAFF_ROLE",
                    "Retired finance roles are preserved for historical review and cannot be changed");
        }
    }

    static boolean isRetiredRoleKey(String roleKey) {
        return RETIRED_FINANCE_ROLE_KEYS.contains(roleKey);
    }

    private StaffRole lockSystemAdminRole() {
        return staffRoleRepository.findByRoleKeyForUpdate(SYSTEM_ADMIN)
                .orElseThrow(() -> new IllegalStateException("SYSTEM_ADMIN role is missing from the RBAC migration"));
    }

    private static StaffRoleResponse toResponse(StaffRole role) {
        return new StaffRoleResponse(role.getRoleKey(), role.getDisplayName(), role.getDescription(),
                role.isSystemProtected(), role.isActive(), role.getVersion(), role.getCreatedAt(),
                role.getUpdatedAt(), role.getPermissions());
    }

    private static List<String> permissionKeys(Set<StaffPermission> permissions) {
        return permissions.stream().map(StaffPermission::name).sorted().toList();
    }

    private static StaffRoleAssignmentResponse assignmentResponse(
            User user, Long accessRequestId, String accessRequestStatus) {
        return new StaffRoleAssignmentResponse(user.getId(), user.getStaffRoleKeys(),
                user.getEffectiveStaffPermissions(), user.getSecurityTokenVersion(),
                accessRequestId, accessRequestStatus);
    }

    private User requireRoleManagement(BingoUserPrincipal principal) {
        User actor = userRepository.findByIdForUpdate(principal.getUser().getId())
                .orElseThrow(() -> new NotFoundException("USER_NOT_FOUND", "Staff account not found"));
        requireActiveStaff(actor);
        if (!actor.getEffectiveStaffPermissions().contains(ROLE_MANAGE)) {
            throw new AccessDeniedException("Staff role management permission is required");
        }
        return actor;
    }

    private void requireDelegated(User actor, List<String> permissionKeys) {
        Set<String> delegationScope = staffRoleRepository.findDelegatedPermissionKeysForUser(actor.getId());
        if (!delegationScope.containsAll(permissionKeys)) {
            throw new AccessDeniedException("The requested permissions exceed the actor's explicit delegation scope");
        }
    }

    private static void rejectCustomRoleControlPermissions(Set<StaffPermission> permissions) {
        if (permissions.stream().map(StaffPermission::name).anyMatch(ROLE_CONTROL_PERMISSIONS::contains)) {
            throw new ConflictException("CUSTOM_ROLE_MANAGEMENT_PERMISSION_FORBIDDEN",
                    "Role management and assignment permissions can only be granted by protected system roles");
        }
    }

    private static void rejectSensitiveCustomRolePermissions(Set<StaffPermission> permissions) {
        if (permissions.stream().anyMatch(StaffPermission::sensitive)) {
            throw new ConflictException("SENSITIVE_CUSTOM_ROLE_FORBIDDEN",
                    "Sensitive permissions must be granted through an independently approved staff-role assignment");
        }
    }

    private void replaceDelegationScope(String roleKey, Set<StaffPermission> permissions) {
        jdbc.update("delete from staff_role_delegation_permissions where role_key=?", roleKey);
        List<Object[]> rows = permissions.stream()
                .filter(permission -> !ROLE_CONTROL_PERMISSIONS.contains(permission.name()))
                .sorted(Comparator.comparing(Enum::name))
                .map(permission -> new Object[] { roleKey, permission.name(), Instant.now() })
                .toList();
        if (!rows.isEmpty()) {
            jdbc.batchUpdate("""
                    insert into staff_role_delegation_permissions (role_key, permission_key, created_at)
                    values (?, ?, ?)
                    """, rows);
        }
    }

    private static void requireActiveStaff(User user) {
        if (!user.isActive() || user.getStatus() != AccountStatus.ACTIVE || !user.isStaffIdentity()) {
            throw new AccessDeniedException("Active staff account required");
        }
    }

    private static void requireDirectLedgerGrantEligibility(User target, Set<String> roleKeys) {
        requireDirectLedgerPermissionEligibility(target, roleKeys, target.getDirectStaffPermissionKeys());
    }

    private static void requireDirectLedgerPermissionEligibility(
            User target, Set<String> roleKeys, Set<String> permissions) {
        boolean hasFinanceOfficer = roleKeys.contains("FINANCE_OFFICER");
        boolean hasFinanceManager = roleKeys.contains("FINANCE_MANAGER");
        Set<String> officerPermissions = Set.of(
                StaffPermission.FINANCE_LEDGER_BACKFILL_PREVIEW.name(),
                StaffPermission.FINANCE_LEDGER_BACKFILL_PREPARE.name(),
                StaffPermission.FINANCE_LEDGER_BACKFILL_EXECUTE.name());
        boolean invalidOfficerGrant = !hasFinanceOfficer
                && permissions.stream().anyMatch(officerPermissions::contains);
        boolean invalidManagerGrant = !hasFinanceManager
                && permissions.contains(StaffPermission.FINANCE_LEDGER_BACKFILL_APPROVE.name());
        if (invalidOfficerGrant || invalidManagerGrant) {
            throw new ConflictException("LEDGER_PERMISSION_REQUIRES_ELIGIBLE_FINANCE_ROLE",
                    "Revoke exceptional ledger access before removing its eligible Finance role");
        }
    }
}
