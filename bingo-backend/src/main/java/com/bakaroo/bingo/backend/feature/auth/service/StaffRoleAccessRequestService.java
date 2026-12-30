package com.bakaroo.bingo.backend.feature.auth.service;

import com.bakaroo.bingo.backend.common.exception.ConflictException;
import com.bakaroo.bingo.backend.common.exception.NotFoundException;
import com.bakaroo.bingo.backend.feature.audit.service.AuditLogService;
import com.bakaroo.bingo.backend.feature.auth.StaffRoleAssignmentReason;
import com.bakaroo.bingo.backend.feature.auth.dto.StaffRoleAccessRequestResponse;
import com.bakaroo.bingo.backend.feature.auth.permission.StaffRole;
import com.bakaroo.bingo.backend.feature.auth.permission.StaffRoleRepository;
import com.bakaroo.bingo.backend.feature.user.entity.AccountStatus;
import com.bakaroo.bingo.backend.feature.user.entity.User;
import com.bakaroo.bingo.backend.feature.user.repository.UserRepository;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class StaffRoleAccessRequestService {
    private static final String SYSTEM_ADMIN = "SYSTEM_ADMIN";
    private static final String ROLE_ASSIGN = "ADMIN_ROLE_ASSIGN";
    private static final String SENSITIVE_ASSIGN = "ADMIN_ROLE_ASSIGN_SENSITIVE";
    private static final TypeReference<List<String>> STRING_LIST = new TypeReference<>() { };
    private static final TypeReference<Map<String, Long>> ROLE_VERSION_MAP = new TypeReference<>() { };

    private final JdbcTemplate jdbc;
    private final UserRepository users;
    private final StaffRoleRepository roles;
    private final AuditLogService audit;
    private final ObjectMapper objectMapper;
    private final StaffAccountOnboardingService onboardingService;

    public StaffRoleAccessRequestService(JdbcTemplate jdbc, UserRepository users, StaffRoleRepository roles,
            AuditLogService audit, ObjectMapper objectMapper, StaffAccountOnboardingService onboardingService) {
        this.jdbc = jdbc;
        this.users = users;
        this.roles = roles;
        this.audit = audit;
        this.objectMapper = objectMapper;
        this.onboardingService = onboardingService;
    }

    @Transactional
    public StaffRoleAccessRequestResponse submitAssignment(
            User requester,
            User target,
            Collection<Long> previouslyStaledRequestIds,
            Collection<String> previousRoleKeys,
            Collection<String> expectedRoleKeys,
            Collection<String> proposedRoleKeys,
            Collection<String> previousPermissions,
            Collection<String> expectedPermissions,
            Collection<String> proposedPermissions,
            Map<String, Long> roleVersions,
            StaffRoleAssignmentReason assignmentReason,
            String reasonDetails,
            String reason,
            String correlationId) {
        return submitRequest(requester, target, previousRoleKeys, expectedRoleKeys, proposedRoleKeys,
                previousPermissions, expectedPermissions, proposedPermissions, roleVersions,
                previouslyStaledRequestIds, assignmentReason, reasonDetails, reason, correlationId);
    }

    private StaffRoleAccessRequestResponse submitRequest(
            User requester,
            User target,
            Collection<String> previousRoleKeys,
            Collection<String> expectedRoleKeys,
            Collection<String> proposedRoleKeys,
            Collection<String> previousPermissions,
            Collection<String> expectedPermissions,
            Collection<String> proposedPermissions,
            Map<String, Long> roleVersions,
            Collection<Long> previouslyStaledRequestIds,
            StaffRoleAssignmentReason assignmentReason,
            String reasonDetails,
            String reason,
            String correlationId) {
        List<Long> supersededRequestIds = new ArrayList<>(previouslyStaledRequestIds);
        supersededRequestIds.addAll(stalePendingRequests(target, requester, expectedRoleKeys, expectedPermissions,
                "Superseded by a newer role assignment request", correlationId));
        supersededRequestIds = supersededRequestIds.stream().distinct().toList();
        Instant now = Instant.now();
        KeyHolder keyHolder = new GeneratedKeyHolder();
        jdbc.update(connection -> {
            PreparedStatement statement = connection.prepareStatement("""
                    insert into staff_role_access_requests
                        (target_user_id, requester_user_id, status, request_version,
                         expected_security_token_version, previous_role_keys, expected_role_keys,
                         proposed_role_keys, previous_permissions, expected_permissions,
                         proposed_permissions, role_versions, reason, reason_code, reason_details, submitted_at)
                    values (?, ?, 'PENDING', 0, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                    """, Statement.RETURN_GENERATED_KEYS);
            statement.setLong(1, target.getId());
            statement.setLong(2, requester.getId());
            statement.setLong(3, target.getSecurityTokenVersion());
            statement.setString(4, json(sorted(previousRoleKeys)));
            statement.setString(5, json(sorted(expectedRoleKeys)));
            statement.setString(6, json(sorted(proposedRoleKeys)));
            statement.setString(7, json(sorted(previousPermissions)));
            statement.setString(8, json(sorted(expectedPermissions)));
            statement.setString(9, json(sorted(proposedPermissions)));
            statement.setString(10, json(new TreeMap<>(roleVersions)));
            statement.setString(11, reason);
            statement.setString(12, assignmentReason.name());
            statement.setString(13, reasonDetails);
            statement.setTimestamp(14, Timestamp.from(now));
            return statement;
        }, keyHolder);
        Number generatedId = keyHolder.getKey();
        if (generatedId == null) {
            throw new IllegalStateException("MySQL did not return an ID for the staff role access request");
        }
        Long requestId = generatedId.longValue();
        for (Long supersededRequestId : supersededRequestIds) {
            int linked = jdbc.update("""
                    update staff_role_access_requests
                    set superseded_by_request_id=?
                    where id=? and target_user_id=? and status='STALE'
                    """, requestId, supersededRequestId, target.getId());
            if (linked != 1) {
                throw new ConflictException("STAFF_ROLE_ACCESS_REQUEST_LINK_CONFLICT",
                        "A superseded access request could not be linked to its replacement");
            }
        }
        Map<String, Object> auditMetadata = new LinkedHashMap<>(assignmentReason.auditMetadata(reasonDetails));
        auditMetadata.putAll(Map.of(
                "schemaVersion", 1,
                "requestId", requestId,
                "targetUserId", target.getId(),
                "previousRoleKeys", sorted(previousRoleKeys),
                "expectedRoleKeys", sorted(expectedRoleKeys),
                "proposedRoleKeys", sorted(proposedRoleKeys),
                "proposedPermissions", sorted(proposedPermissions),
                "reason", reason));
        auditMetadata.put("supersedesRequestIds", supersededRequestIds);
        audit.record(requester, "STAFF_ROLE_ACCESS_REQUESTED", "STAFF_ROLE_ACCESS_REQUEST", requestId, reason,
                correlationId, auditMetadata);
        return findResponse(requestId);
    }

    @Transactional(readOnly = true)
    public List<StaffRoleAccessRequestResponse> list(BingoUserPrincipal principal) {
        User actor = requireCurrentStaff(principal, false);
        requirePermission(actor, ROLE_ASSIGN);
        boolean reviewer = actor.getEffectiveStaffPermissions().contains(SENSITIVE_ASSIGN);
        String requesterFilter = reviewer ? "" : " and request.requester_user_id=?";
        String sql = responseSelect() + " where request.request_type='ROLE_ASSIGNMENT'" + requesterFilter
                + " order by request.submitted_at desc, request.id desc limit 200";
        return reviewer
                ? jdbc.query(sql, this::mapResponse)
                : jdbc.query(sql, this::mapResponse, actor.getId());
    }

    @Transactional
    public StaffRoleAccessRequestResponse approve(
            Long requestId, BingoUserPrincipal principal, Long expectedRequestVersion,
            String decisionReason, String correlationId) {
        RequestSnapshot preview = findRequest(requestId, false);
        lockSystemAdminRole();
        Map<Long, User> lockedUsers = lockUsers(List.of(
                preview.targetUserId(), preview.requesterUserId(), principal.getUser().getId()));
        RequestSnapshot request = findRequest(requestId, true);
        requireRoleAssignmentRequest(request);
        User approver = lockedUsers.get(principal.getUser().getId());
        User target = lockedUsers.get(request.targetUserId());
        User requester = lockedUsers.get(request.requesterUserId());
        requireCurrentStaff(approver);
        requirePermission(approver, ROLE_ASSIGN);
        requirePermission(approver, SENSITIVE_ASSIGN);
        requireIndependentReviewer(request, approver);

        if ("APPROVED".equals(request.status())) {
            return findResponse(requestId);
        }
        requirePending(request, expectedRequestVersion);

        String staleReason = validateForApproval(request, requester, target, approver);
        if (staleReason != null) {
            finishStale(request, approver, target, staleReason, decisionReason, correlationId);
            onboardingService.issueActivationIfReady(target);
            return findResponse(requestId);
        }

        StaffRole systemAdminRole = roles.findByRoleKeyForUpdate(SYSTEM_ADMIN)
                .orElseThrow(() -> new IllegalStateException("SYSTEM_ADMIN role is missing from RBAC"));
        Set<String> proposedRoleKeys = Set.copyOf(request.proposedRoleKeys());
        if (target.getStaffRoleKeys().contains(SYSTEM_ADMIN)
                && !proposedRoleKeys.contains(SYSTEM_ADMIN)
                && systemAdminRole.isActive()
                && roles.countOtherActiveAssignees(SYSTEM_ADMIN, target.getId()) == 0) {
            throw new ConflictException("LAST_SYSTEM_ADMIN_REQUIRED",
                    "The last active system administrator cannot be removed");
        }

        List<StaffRole> matchingRoles = roles.findAllById(proposedRoleKeys);
        if (matchingRoles.size() != proposedRoleKeys.size()) {
            finishStale(request, approver, target, "REQUESTED_ROLE_REMOVED", decisionReason, correlationId);
            onboardingService.issueActivationIfReady(target);
            return findResponse(requestId);
        }
        target.replaceStaffRoles(Set.copyOf(matchingRoles));
        User saved = users.saveAndFlush(target);
        List<String> finalRoleKeys = List.copyOf(sorted(saved.getStaffRoleKeys()));
        List<String> finalPermissions = List.copyOf(sorted(saved.getEffectiveStaffPermissions()));
        Instant now = Instant.now();
        int updated = jdbc.update("""
                update staff_role_access_requests
                set status='APPROVED', approver_user_id=?, request_version=request_version+1,
                    decision_reason=?, decided_at=?, final_role_keys=?, final_permissions=?, outcome='APPLIED'
                where id=? and status='PENDING' and request_version=?
                """, approver.getId(), decisionReason.trim(), Timestamp.from(now),
                json(finalRoleKeys), json(finalPermissions), requestId, request.requestVersion());
        if (updated != 1) {
            throw new ConflictException("STAFF_ROLE_ACCESS_REQUEST_VERSION_CONFLICT",
                    "The access request changed while it was being approved. Refresh and try again.");
        }
        Map<String, Object> assignmentAuditMetadata = new LinkedHashMap<>(reasonMetadata(request));
        assignmentAuditMetadata.putAll(Map.of(
                "schemaVersion", 1,
                "accessRequestId", requestId,
                "previousRoleKeys", request.previousRoleKeys(),
                "newRoleKeys", finalRoleKeys,
                "permissionsAdded", difference(finalPermissions, request.previousPermissions()),
                "permissionsRemoved", difference(request.previousPermissions(), finalPermissions),
                "effectivePermissions", finalPermissions,
                "securityTokenVersion", saved.getSecurityTokenVersion()));
        audit.record(approver, "STAFF_ROLES_ASSIGNED", "USER", saved.getId(), request.reason(), correlationId,
                assignmentAuditMetadata);
        audit.record(approver, "STAFF_ROLE_ACCESS_APPROVED", "STAFF_ROLE_ACCESS_REQUEST", requestId,
                decisionReason.trim(), correlationId, Map.of(
                        "schemaVersion", 1,
                        "requesterUserId", requester.getId(),
                        "approverUserId", approver.getId(),
                        "targetUserId", saved.getId(),
                        "previousRoleKeys", request.previousRoleKeys(),
                        "proposedRoleKeys", request.proposedRoleKeys(),
                        "finalRoleKeys", finalRoleKeys,
                        "finalPermissions", finalPermissions,
                        "securityTokenVersion", saved.getSecurityTokenVersion()));
        onboardingService.issueActivationIfReady(saved);
        return findResponse(requestId);
    }

    @Transactional
    public StaffRoleAccessRequestResponse reject(
            Long requestId, BingoUserPrincipal principal, Long expectedRequestVersion,
            String decisionReason, String correlationId) {
        RequestSnapshot preview = findRequest(requestId, false);
        lockSystemAdminRole();
        Map<Long, User> lockedUsers = lockUsers(List.of(
                preview.targetUserId(), preview.requesterUserId(), principal.getUser().getId()));
        RequestSnapshot request = findRequest(requestId, true);
        requireRoleAssignmentRequest(request);
        User approver = lockedUsers.get(principal.getUser().getId());
        User target = lockedUsers.get(request.targetUserId());
        requireCurrentStaff(approver);
        requirePermission(approver, ROLE_ASSIGN);
        requirePermission(approver, SENSITIVE_ASSIGN);
        requireIndependentReviewer(request, approver);
        requirePending(request, expectedRequestVersion);

        Instant now = Instant.now();
        int updated = jdbc.update("""
                update staff_role_access_requests
                set status='REJECTED', approver_user_id=?, request_version=request_version+1,
                    decision_reason=?, decided_at=?, final_role_keys=?, final_permissions=?, outcome='REJECTED'
                where id=? and status='PENDING' and request_version=?
                """, approver.getId(), decisionReason.trim(), Timestamp.from(now),
                json(request.expectedRoleKeys()), json(request.expectedPermissions()),
                requestId, request.requestVersion());
        if (updated != 1) {
            throw new ConflictException("STAFF_ROLE_ACCESS_REQUEST_VERSION_CONFLICT",
                    "The access request changed while it was being rejected. Refresh and try again.");
        }
        audit.record(approver, "STAFF_ROLE_ACCESS_REJECTED", "STAFF_ROLE_ACCESS_REQUEST", requestId,
                decisionReason.trim(), correlationId, Map.of(
                        "schemaVersion", 1,
                        "requesterUserId", request.requesterUserId(),
                        "approverUserId", approver.getId(),
                        "targetUserId", request.targetUserId(),
                        "previousRoleKeys", request.previousRoleKeys(),
                        "proposedRoleKeys", request.proposedRoleKeys()));
        onboardingService.issueActivationIfReady(target);
        return findResponse(requestId);
    }

    @Transactional
    public StaffRoleAccessRequestResponse cancel(
            Long requestId, BingoUserPrincipal principal, Long expectedRequestVersion,
            String reason, String correlationId) {
        RequestSnapshot preview = findRequest(requestId, false);
        Map<Long, User> lockedUsers = lockUsers(List.of(
                preview.targetUserId(), preview.requesterUserId(), principal.getUser().getId()));
        RequestSnapshot request = findRequest(requestId, true);
        requireRoleAssignmentRequest(request);
        User actor = lockedUsers.get(principal.getUser().getId());
        User target = lockedUsers.get(request.targetUserId());
        requireCurrentStaff(actor);
        boolean isRequester = actor.getId().equals(request.requesterUserId());
        if (!isRequester) {
            requirePermission(actor, ROLE_ASSIGN);
            requirePermission(actor, SENSITIVE_ASSIGN);
            requireIndependentReviewer(request, actor);
        } else {
            requirePermission(actor, ROLE_ASSIGN);
        }
        requirePending(request, expectedRequestVersion);
        Instant now = Instant.now();
        String outcome = isRequester ? "CANCELLED_BY_REQUESTER" : "CANCELLED_BY_REVIEWER";
        int updated = jdbc.update("""
                update staff_role_access_requests
                set status='CANCELLED', approver_user_id=?, request_version=request_version+1,
                    decision_reason=?, decided_at=?, final_role_keys=?, final_permissions=?, outcome=?
                where id=? and status='PENDING' and request_version=?
                """, isRequester ? null : actor.getId(), reason.trim(), Timestamp.from(now),
                json(sorted(target.getStaffRoleKeys())), json(sorted(target.getEffectiveStaffPermissions())),
                outcome, requestId, request.requestVersion());
        if (updated != 1) {
            throw new ConflictException("STAFF_ROLE_ACCESS_REQUEST_VERSION_CONFLICT",
                    "The access request changed while it was being cancelled. Refresh and try again.");
        }
        audit.record(actor, "STAFF_ROLE_ACCESS_CANCELLED", "STAFF_ROLE_ACCESS_REQUEST", requestId,
                reason.trim(), correlationId, Map.of(
                        "schemaVersion", 1,
                        "requesterUserId", request.requesterUserId(),
                        "actorUserId", actor.getId(),
                        "targetUserId", target.getId(),
                        "proposedRoleKeys", request.proposedRoleKeys(),
                        "outcome", outcome));
        onboardingService.issueActivationIfReady(target);
        return findResponse(requestId);
    }

    @Transactional
    public List<Long> stalePendingRequests(User target, User actor, Collection<String> finalRoleKeys,
            Collection<String> finalPermissions, String reason, String correlationId) {
        List<RequestSnapshot> pending = jdbc.query("""
                select id, target_user_id, requester_user_id, status, request_version,
                       approver_user_id, expected_security_token_version, previous_role_keys, expected_role_keys,
                       proposed_role_keys, request_type,
                       previous_permissions, expected_permissions, proposed_permissions,
                       role_versions, reason, reason_code, reason_details, submitted_at, decided_at,
                       decision_reason, final_role_keys,
                       final_permissions, outcome
                from staff_role_access_requests
                where target_user_id=? and status='PENDING'
                for update
                """, this::mapRequest, target.getId());
        List<Long> staleRequestIds = new ArrayList<>();
        for (RequestSnapshot request : pending) {
            int updated = jdbc.update("""
                    update staff_role_access_requests
                    set status='STALE', request_version=request_version+1, decision_reason=?,
                        decided_at=?, final_role_keys=?, final_permissions=?, outcome='TARGET_STATE_CHANGED'
                    where id=? and status='PENDING' and request_version=?
                    """, reason, Timestamp.from(Instant.now()), json(sorted(finalRoleKeys)),
                    json(sorted(finalPermissions)), request.id(), request.requestVersion());
            if (updated != 1) {
                throw new ConflictException("STAFF_ROLE_ACCESS_REQUEST_VERSION_CONFLICT",
                        "A pending access request changed while the target assignment was being updated");
            }
            audit.record(actor, "STAFF_ROLE_ACCESS_STALE", "STAFF_ROLE_ACCESS_REQUEST", request.id(),
                    reason, correlationId, Map.of(
                            "schemaVersion", 1,
                            "targetUserId", target.getId(),
                            "requesterUserId", request.requesterUserId(),
                            "proposedRoleKeys", request.proposedRoleKeys(),
                            "finalRoleKeys", sorted(finalRoleKeys)));
            staleRequestIds.add(request.id());
        }
        return staleRequestIds;
    }

    private String validateForApproval(RequestSnapshot request, User requester, User target, User approver) {
        if (request.proposedRoleKeys().stream().anyMatch(StaffRoleService::isRetiredRoleKey)) {
            return "REQUESTED_ROLE_RETIRED";
        }
        if (!isActiveStaff(requester) || !requester.getEffectiveStaffPermissions().contains(ROLE_ASSIGN)) {
            return "REQUESTER_AUTHORITY_REVOKED";
        }
        Set<String> addedPermissions = difference(request.proposedPermissions(), request.previousPermissions());
        Set<String> requesterScope = roles.findDelegatedPermissionKeysForUser(requester.getId());
        Set<String> approverScope = roles.findDelegatedPermissionKeysForUser(approver.getId());
        if (!requesterScope.containsAll(addedPermissions)) {
            return "REQUESTER_DELEGATION_SCOPE_CHANGED";
        }
        if (!approverScope.containsAll(addedPermissions)) {
            return "APPROVER_DELEGATION_SCOPE_MISMATCH";
        }
        if ((!isActiveStaff(target) && target.getStatus() != AccountStatus.PENDING)
                || !target.isStaffIdentity() || !target.getId().equals(request.targetUserId())) {
            return "TARGET_NO_LONGER_PROVISIONABLE_STAFF";
        }
        if (target.getSecurityTokenVersion() != request.expectedSecurityTokenVersion()
                || !target.getStaffRoleKeys().equals(Set.copyOf(request.expectedRoleKeys()))
                || !target.getEffectiveStaffPermissions().equals(Set.copyOf(request.expectedPermissions()))) {
            return "TARGET_AUTHORIZATION_STATE_CHANGED";
        }

        Set<String> roleKeysToValidate = new TreeSet<>(request.expectedRoleKeys());
        roleKeysToValidate.addAll(request.proposedRoleKeys());
        List<StaffRole> currentRoles = roles.findAllById(roleKeysToValidate);
        if (currentRoles.size() != roleKeysToValidate.size()
                || currentRoles.stream().anyMatch(role -> !role.isActive())) {
            return "REQUESTED_ROLE_NO_LONGER_ACTIVE";
        }
        Map<String, Long> currentVersions = currentRoles.stream()
                .collect(Collectors.toMap(StaffRole::getRoleKey, StaffRole::getVersion));
        if (!currentVersions.equals(request.roleVersions())) {
            return "REQUESTED_ROLE_VERSION_CHANGED";
        }
        Set<String> currentProposedPermissions = currentRoles.stream()
                .filter(role -> request.proposedRoleKeys().contains(role.getRoleKey()))
                .flatMap(role -> role.getPermissions().stream())
                .map(Enum::name)
                .collect(Collectors.toSet());
        if (!currentProposedPermissions.equals(Set.copyOf(request.proposedPermissions()))) {
            return "REQUESTED_AUTHORIZATION_CHANGED";
        }
        return null;
    }

    private void finishStale(RequestSnapshot request, User actor, User target, String outcome,
            String decisionReason, String correlationId) {
        Instant now = Instant.now();
        List<String> finalRoleKeys = List.copyOf(sorted(target.getStaffRoleKeys()));
        List<String> finalPermissions = List.copyOf(sorted(target.getEffectiveStaffPermissions()));
        int updated = jdbc.update("""
                update staff_role_access_requests
                set status='STALE', approver_user_id=?, request_version=request_version+1,
                    decision_reason=?, decided_at=?, final_role_keys=?, final_permissions=?, outcome=?
                where id=? and status='PENDING' and request_version=?
                """, actor.getId(), decisionReason.trim(), Timestamp.from(now),
                json(finalRoleKeys), json(finalPermissions), outcome, request.id(), request.requestVersion());
        if (updated != 1) {
            throw new ConflictException("STAFF_ROLE_ACCESS_REQUEST_VERSION_CONFLICT",
                    "The access request changed while it was being reviewed. Refresh and try again.");
        }
        audit.record(actor, "STAFF_ROLE_ACCESS_STALE", "STAFF_ROLE_ACCESS_REQUEST", request.id(),
                decisionReason.trim(), correlationId, Map.of(
                        "schemaVersion", 1,
                        "requesterUserId", request.requesterUserId(),
                        "approverUserId", actor.getId(),
                        "targetUserId", target.getId(),
                        "outcome", outcome,
                        "expectedRoleKeys", request.expectedRoleKeys(),
                        "finalRoleKeys", finalRoleKeys));
    }

    private Map<Long, User> lockUsers(Collection<Long> ids) {
        Map<Long, User> locked = new LinkedHashMap<>();
        ids.stream().filter(id -> id != null).distinct().sorted().forEach(id -> locked.put(id,
                users.findByIdForUpdate(id).orElseThrow(
                        () -> new NotFoundException("USER_NOT_FOUND", "Staff account not found"))));
        return locked;
    }

    private void lockSystemAdminRole() {
        roles.findByRoleKeyForUpdate(SYSTEM_ADMIN)
                .orElseThrow(() -> new IllegalStateException("SYSTEM_ADMIN role is missing from RBAC"));
    }

    private static void requireIndependentReviewer(RequestSnapshot request, User approver) {
        if (approver.getId().equals(request.requesterUserId())
                || approver.getId().equals(request.targetUserId())) {
            throw new ConflictException("STAFF_ROLE_ACCESS_INDEPENDENT_APPROVAL_REQUIRED",
                    "The requester and target cannot approve this sensitive role change");
        }
    }

    private static void requirePending(RequestSnapshot request, Long expectedVersion) {
        if (!"PENDING".equals(request.status())) {
            throw new ConflictException("STAFF_ROLE_ACCESS_REQUEST_NOT_PENDING",
                    "Only pending sensitive access requests can be reviewed");
        }
        if (expectedVersion == null || request.requestVersion() != expectedVersion) {
            throw new ConflictException("STAFF_ROLE_ACCESS_REQUEST_VERSION_CONFLICT",
                    "The request changed while it was being reviewed. Refresh and try again.");
        }
    }

    private User requireCurrentStaff(BingoUserPrincipal principal, boolean lock) {
        Long actorId = principal.getUser().getId();
        User actor = lock
                ? users.findByIdForUpdate(actorId)
                        .orElseThrow(() -> new NotFoundException("USER_NOT_FOUND", "Staff account not found"))
                : users.findById(actorId)
                        .orElseThrow(() -> new NotFoundException("USER_NOT_FOUND", "Staff account not found"));
        requireCurrentStaff(actor);
        return actor;
    }

    private static void requireCurrentStaff(User user) {
        if (!isActiveStaff(user)) {
            throw new AccessDeniedException("Active staff account required");
        }
    }

    private static boolean isActiveStaff(User user) {
        return user != null && user.isActive() && user.getStatus() == AccountStatus.ACTIVE && user.isStaffIdentity();
    }

    private static void requirePermission(User actor, String permission) {
        if (!actor.getEffectiveStaffPermissions().contains(permission)) {
            throw new AccessDeniedException("Staff permission is required: " + permission);
        }
    }

    private StaffRoleAccessRequestResponse findResponse(Long requestId) {
        return jdbc.query(responseSelect() + " where request.id=?",
                this::mapResponse, requestId).stream().findFirst()
                .orElseThrow(() -> new NotFoundException(
                        "STAFF_ROLE_ACCESS_REQUEST_NOT_FOUND", "Sensitive role access request not found"));
    }

    private static void requireRoleAssignmentRequest(RequestSnapshot request) {
        if (!"ROLE_ASSIGNMENT".equals(request.requestType())) {
            throw new NotFoundException(
                    "STAFF_ROLE_ACCESS_REQUEST_NOT_FOUND", "Sensitive role access request not found");
        }
    }

    private RequestSnapshot findRequest(Long requestId, boolean forUpdate) {
        String sql = """
                select id, target_user_id, requester_user_id, approver_user_id, status, request_version,
                       expected_security_token_version, previous_role_keys, expected_role_keys,
                       proposed_role_keys, request_type,
                       previous_permissions, expected_permissions, proposed_permissions,
                       role_versions, reason, reason_code, reason_details, submitted_at, decided_at,
                       decision_reason, final_role_keys,
                       final_permissions, outcome
                from staff_role_access_requests
                where id=?
                """ + (forUpdate ? " for update" : "");
        return jdbc.query(sql, this::mapRequest, requestId).stream().findFirst()
                .orElseThrow(() -> new NotFoundException(
                        "STAFF_ROLE_ACCESS_REQUEST_NOT_FOUND", "Sensitive role access request not found"));
    }

    private RequestSnapshot mapRequest(ResultSet row, int rowNum) throws SQLException {
        return new RequestSnapshot(
                row.getLong("id"),
                row.getLong("target_user_id"),
                row.getLong("requester_user_id"),
                nullableLong(row, "approver_user_id"),
                row.getString("status"),
                row.getLong("request_version"),
                row.getLong("expected_security_token_version"),
                parseStringList(row.getString("previous_role_keys")),
                parseStringList(row.getString("expected_role_keys")),
                parseStringList(row.getString("proposed_role_keys")),
                row.getString("request_type"),
                parseStringList(row.getString("previous_permissions")),
                parseStringList(row.getString("expected_permissions")),
                parseStringList(row.getString("proposed_permissions")),
                parseRoleVersions(row.getString("role_versions")),
                row.getString("reason"),
                row.getString("reason_code"),
                row.getString("reason_details"),
                row.getTimestamp("submitted_at").toInstant(),
                nullableInstant(row, "decided_at"),
                row.getString("decision_reason"),
                parseNullableStringList(row.getString("final_role_keys")),
                parseNullableStringList(row.getString("final_permissions")),
                row.getString("outcome"));
    }

    private StaffRoleAccessRequestResponse mapResponse(ResultSet row, int rowNum) throws SQLException {
        return new StaffRoleAccessRequestResponse(
                row.getLong("id"),
                row.getLong("request_version"),
                row.getLong("target_user_id"),
                row.getString("target_display_name"),
                row.getString("target_email"),
                parseStringList(row.getString("previous_role_keys")),
                parseStringList(row.getString("expected_role_keys")),
                parseStringList(row.getString("proposed_role_keys")),
                parseStringList(row.getString("previous_permissions")),
                parseStringList(row.getString("proposed_permissions")),
                row.getLong("requester_user_id"),
                row.getString("requester_display_name"),
                nullableLong(row, "approver_user_id"),
                row.getString("approver_display_name"),
                row.getString("reason"),
                row.getString("reason_code"),
                row.getString("reason_details"),
                row.getString("status"),
                row.getTimestamp("submitted_at").toInstant(),
                nullableInstant(row, "decided_at"),
                row.getString("decision_reason"),
                parseNullableStringList(row.getString("final_role_keys")),
                parseNullableStringList(row.getString("final_permissions")),
                row.getString("outcome"),
                nullableLong(row, "superseded_by_request_id"));
    }

    private static String responseSelect() {
        return """
                select request.id, request.request_version, request.target_user_id,
                       target.display_name target_display_name, target.email target_email,
                       request.previous_role_keys, request.expected_role_keys, request.proposed_role_keys,
                       request.previous_permissions, request.proposed_permissions,
                       request.requester_user_id, requester.display_name requester_display_name,
                       request.approver_user_id, approver.display_name approver_display_name,
                       request.reason, request.reason_code, request.reason_details,
                       request.status, request.submitted_at, request.decided_at,
                       request.decision_reason, request.final_role_keys, request.final_permissions,
                       request.outcome, request.superseded_by_request_id
                from staff_role_access_requests request
                join users target on target.id=request.target_user_id
                join users requester on requester.id=request.requester_user_id
                left join users approver on approver.id=request.approver_user_id
                """;
    }

    private String json(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Unable to serialize staff role access request audit data", exception);
        }
    }

    private List<String> parseStringList(String json) {
        if (json == null || json.isBlank()) {
            return List.of();
        }
        try {
            List<String> values = objectMapper.readValue(json, STRING_LIST);
            return values == null ? List.of() : values;
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Unable to read stored staff role access request data", exception);
        }
    }

    private List<String> parseNullableStringList(String json) {
        return json == null ? null : parseStringList(json);
    }

    private Map<String, Long> parseRoleVersions(String json) {
        try {
            return objectMapper.readValue(json, ROLE_VERSION_MAP);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Unable to read stored staff role versions", exception);
        }
    }

    private static Set<String> sorted(Collection<String> values) {
        return new TreeSet<>(values);
    }

    private static Set<String> difference(Collection<String> left, Collection<String> right) {
        Set<String> result = new TreeSet<>(left);
        result.removeAll(right);
        return result;
    }

    private static Map<String, Object> reasonMetadata(RequestSnapshot request) {
        if (request.reasonCode() == null) {
            return Map.of();
        }
        return StaffRoleAssignmentReason.fromCode(request.reasonCode())
                .auditMetadata(request.reasonDetails());
    }

    private static Long nullableLong(ResultSet row, String column) throws SQLException {
        long value = row.getLong(column);
        return row.wasNull() ? null : value;
    }

    private static Instant nullableInstant(ResultSet row, String column) throws SQLException {
        Timestamp value = row.getTimestamp(column);
        return value == null ? null : value.toInstant();
    }

    private record RequestSnapshot(
            Long id,
            Long targetUserId,
            Long requesterUserId,
            Long approverUserId,
            String status,
            long requestVersion,
            long expectedSecurityTokenVersion,
            List<String> previousRoleKeys,
            List<String> expectedRoleKeys,
            List<String> proposedRoleKeys,
            String requestType,
            List<String> previousPermissions,
            List<String> expectedPermissions,
            List<String> proposedPermissions,
            Map<String, Long> roleVersions,
            String reason,
            String reasonCode,
            String reasonDetails,
            Instant submittedAt,
            Instant decidedAt,
            String decisionReason,
            List<String> finalRoleKeys,
            List<String> finalPermissions,
            String outcome) {
    }
}
