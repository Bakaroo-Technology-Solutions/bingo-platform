package com.bakaroo.bingo.backend.feature.auth.service;

import com.bakaroo.bingo.backend.common.exception.ConflictException;
import com.bakaroo.bingo.backend.common.exception.NotFoundException;
import com.bakaroo.bingo.backend.feature.audit.service.AuditLogService;
import com.bakaroo.bingo.backend.feature.auth.dto.StaffPermissionResponse;
import com.bakaroo.bingo.backend.feature.auth.dto.StaffRoleAssignmentRequest;
import com.bakaroo.bingo.backend.feature.auth.dto.StaffRoleAssignmentResponse;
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
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class StaffRoleService {
    private static final String SYSTEM_ADMIN = "SYSTEM_ADMIN";
    private static final String ROLE_MANAGE = "ADMIN_ROLE_MANAGE";
    private static final String ROLE_ASSIGN = "ADMIN_ROLE_ASSIGN";
    private static final String SENSITIVE_ASSIGN = "ADMIN_ROLE_ASSIGN_SENSITIVE";

    private final StaffRoleRepository staffRoleRepository;
    private final UserRepository userRepository;
    private final AuditLogService auditLogService;

    public StaffRoleService(StaffRoleRepository staffRoleRepository, UserRepository userRepository,
            AuditLogService auditLogService) {
        this.staffRoleRepository = staffRoleRepository;
        this.userRepository = userRepository;
        this.auditLogService = auditLogService;
    }

    @Transactional(readOnly = true)
    public List<StaffRoleResponse> listRoles() {
        return staffRoleRepository.findAllByOrderByDisplayNameAsc().stream()
                .map(StaffRoleService::toResponse)
                .toList();
    }

    @Transactional(readOnly = true)
    public StaffRoleResponse getRole(String roleKey) {
        return toResponse(findRole(roleKey));
    }

    @Transactional(readOnly = true)
    public List<StaffPermissionResponse> listPermissions() {
        return Arrays.stream(StaffPermission.values())
                .map(permission -> new StaffPermissionResponse(
                        permission.name(), permission.domain(), permission.description(), permission.sensitive()))
                .sorted(Comparator.comparing(StaffPermissionResponse::domain)
                        .thenComparing(StaffPermissionResponse::key))
                .toList();
    }

    @Transactional
    public StaffRoleResponse createRole(BingoUserPrincipal actor, StaffRoleCreateRequest request,
            String correlationId) {
        requireRoleManagement(actor);
        Set<StaffPermission> permissions = Set.copyOf(request.permissions());
        requireSensitivePermissionAssignment(actor, permissions);
        String roleKey = "CUSTOM_" + UUID.randomUUID().toString().replace("-", "").toUpperCase();
        Instant now = Instant.now();
        StaffRole role = new StaffRole(roleKey, request.displayName().trim(), request.description().trim(),
                false, permissions, now);
        StaffRole saved = staffRoleRepository.saveAndFlush(role);
        auditLogService.record(actor.getUser(), "STAFF_ROLE_CREATED", "STAFF_ROLE", null, request.reason(),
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
        requireRoleManagement(actor);
        StaffRole role = staffRoleRepository.findByRoleKeyForUpdate(roleKey)
                .orElseThrow(() -> new NotFoundException("STAFF_ROLE_NOT_FOUND", "Staff role not found"));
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
        if (permissionSetChanged && staffRoleRepository.countActiveAssignees(roleKey) > 0) {
            requireSensitiveAssignmentAuthority(actor);
        }
        requireSensitivePermissionAssignment(actor, nextPermissions);
        role.update(request.displayName().trim(), request.description().trim(), nextPermissions, Instant.now());
        StaffRole saved = staffRoleRepository.saveAndFlush(role);
        auditLogService.record(actor.getUser(), "STAFF_ROLE_UPDATED", "STAFF_ROLE", null, request.reason(),
                correlationId, Map.of(
                        "schemaVersion", 1,
                        "roleKey", roleKey,
                        "previousPermissions", permissionKeys(previousPermissions),
                        "newPermissions", permissionKeys(nextPermissions),
                        "version", saved.getVersion(),
                        "correlationId", correlationId == null ? "" : correlationId));
        return toResponse(saved);
    }

    @Transactional
    public StaffRoleResponse deactivateRole(String roleKey, BingoUserPrincipal actor, String reason,
            String correlationId) {
        requireRoleManagement(actor);
        StaffRole role = staffRoleRepository.findByRoleKeyForUpdate(roleKey)
                .orElseThrow(() -> new NotFoundException("STAFF_ROLE_NOT_FOUND", "Staff role not found"));
        if (role.isSystemProtected()) {
            throw new ConflictException("SYSTEM_STAFF_ROLE_PROTECTED", "Protected system roles cannot be deactivated");
        }
        if (staffRoleRepository.countAnyAssignees(roleKey) > 0) {
            throw new ConflictException("STAFF_ROLE_ASSIGNED",
                    "Remove all staff assignments before deactivating this role");
        }
        role.deactivate(Instant.now());
        StaffRole saved = staffRoleRepository.saveAndFlush(role);
        auditLogService.record(actor.getUser(), "STAFF_ROLE_DEACTIVATED", "STAFF_ROLE", null, reason,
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
        requireActiveStaff(actor);
        StaffRole systemAdminRole = staffRoleRepository.findByRoleKeyForUpdate(SYSTEM_ADMIN)
                .orElseThrow(() -> new IllegalStateException("SYSTEM_ADMIN role is missing from the RBAC migration"));
        User target = userRepository.findByIdForUpdate(userId)
                .orElseThrow(() -> new NotFoundException("USER_NOT_FOUND", "Staff account not found"));
        if (!target.isActive() || target.getStatus() != AccountStatus.ACTIVE || !target.isStaffIdentity()) {
            throw new ConflictException("ACTIVE_STAFF_ACCOUNT_REQUIRED",
                    "Roles can only be assigned to an active staff account");
        }
        if (actor.getUser().getId().equals(target.getId())) {
            throw new ConflictException("SELF_ROLE_ASSIGNMENT_FORBIDDEN",
                    "You cannot change your own staff roles");
        }
        if (request.expectedSecurityTokenVersion() != target.getSecurityTokenVersion()) {
            throw new ConflictException("STAFF_ROLE_ASSIGNMENT_VERSION_CONFLICT",
                    "The account authorization changed while it was being edited. Refresh and try again.");
        }
        Set<String> previousRoleKeys = target.getStaffRoleKeys();
        if (!actor.hasPermission(ROLE_ASSIGN)) {
            throw new AccessDeniedException("Staff role assignment permission is required");
        }

        List<StaffRole> matchingRoles = staffRoleRepository.findAllById(request.roleKeys());
        if (matchingRoles.size() != request.roleKeys().size()) {
            throw new NotFoundException("STAFF_ROLE_NOT_FOUND", "One or more requested staff roles do not exist");
        }
        if (matchingRoles.stream().anyMatch(role -> !role.isActive())) {
            throw new ConflictException("INACTIVE_STAFF_ROLE", "Inactive staff roles cannot be assigned");
        }
        Set<StaffPermission> requestedPermissions = matchingRoles.stream()
                .flatMap(role -> role.getPermissions().stream())
                .collect(Collectors.toUnmodifiableSet());
        if (hasSensitivePermissions(requestedPermissions)) {
            requireSensitiveAssignmentAuthority(actor);
        }

        if (previousRoleKeys.contains(SYSTEM_ADMIN) && !request.roleKeys().contains(SYSTEM_ADMIN)) {
            if (systemAdminRole.isActive()
                    && staffRoleRepository.countOtherActiveAssignees(SYSTEM_ADMIN, target.getId()) == 0) {
                throw new ConflictException("LAST_SYSTEM_ADMIN_REQUIRED",
                        "The last active system administrator cannot be removed");
            }
        }
        target.replaceStaffRoles(new LinkedHashSet<>(matchingRoles));
        User saved = userRepository.saveAndFlush(target);
        auditLogService.record(actor.getUser(), "STAFF_ROLES_ASSIGNED", "USER", saved.getId(), request.reason(),
                correlationId, Map.of(
                        "schemaVersion", 1,
                        "previousRoleKeys", previousRoleKeys.stream().sorted().toList(),
                        "newRoleKeys", saved.getStaffRoleKeys().stream().sorted().toList(),
                        "effectivePermissions", saved.getEffectiveStaffPermissions().stream().sorted().toList(),
                        "securityTokenVersion", saved.getSecurityTokenVersion(),
                        "correlationId", correlationId == null ? "" : correlationId));
        return new StaffRoleAssignmentResponse(saved.getId(), saved.getStaffRoleKeys(),
                saved.getEffectiveStaffPermissions(), saved.getSecurityTokenVersion());
    }

    private StaffRole findRole(String roleKey) {
        return staffRoleRepository.findById(roleKey)
                .orElseThrow(() -> new NotFoundException("STAFF_ROLE_NOT_FOUND", "Staff role not found"));
    }

    private static StaffRoleResponse toResponse(StaffRole role) {
        return new StaffRoleResponse(role.getRoleKey(), role.getDisplayName(), role.getDescription(),
                role.isSystemProtected(), role.isActive(), role.getVersion(), role.getCreatedAt(),
                role.getUpdatedAt(), role.getPermissions());
    }

    private static List<String> permissionKeys(Set<StaffPermission> permissions) {
        return permissions.stream().map(StaffPermission::name).sorted().toList();
    }

    private static boolean hasSensitivePermissions(Set<StaffPermission> permissions) {
        return permissions.stream().anyMatch(StaffPermission::sensitive);
    }

    private static void requireRoleManagement(BingoUserPrincipal actor) {
        requireActiveStaff(actor);
        if (!actor.hasPermission(ROLE_MANAGE)) {
            throw new AccessDeniedException("Staff role management permission is required");
        }
    }

    private static void requireSensitivePermissionAssignment(BingoUserPrincipal actor,
            Set<StaffPermission> permissions) {
        if (hasSensitivePermissions(permissions)) {
            requireSensitiveAssignmentAuthority(actor);
        }
    }

    private static void requireSensitiveAssignmentAuthority(BingoUserPrincipal actor) {
        if (!actor.hasPermission(SENSITIVE_ASSIGN)) {
            throw new AccessDeniedException("Sensitive staff permission assignment requires independent authorization");
        }
    }

    private static void requireActiveStaff(BingoUserPrincipal actor) {
        User user = actor.getUser();
        if (!user.isActive() || !user.isStaffIdentity()) {
            throw new AccessDeniedException("Active staff account required");
        }
    }
}
