package com.bakaroo.bingo.backend.feature.game.service;

import com.bakaroo.bingo.backend.common.exception.BadRequestException;
import com.bakaroo.bingo.backend.common.exception.ConflictException;
import com.bakaroo.bingo.backend.common.exception.NotFoundException;
import com.bakaroo.bingo.backend.common.idempotency.IdempotentResult;
import com.bakaroo.bingo.backend.common.idempotency.IdempotencyService;
import com.bakaroo.bingo.backend.common.request.RequestHashService;
import com.bakaroo.bingo.backend.feature.audit.service.AuditLogService;
import com.bakaroo.bingo.backend.feature.audit.aspect.AuditLogExcluded;
import com.bakaroo.bingo.backend.feature.auth.service.BingoUserPrincipal;
import com.bakaroo.bingo.backend.feature.auth.service.TransactionalStaffAuthorizationService;
import com.bakaroo.bingo.backend.feature.game.config.GameDrawPolicyProperties;
import com.bakaroo.bingo.backend.feature.game.dto.GameDrawPolicyOverviewResponse;
import com.bakaroo.bingo.backend.feature.game.dto.GameDrawPolicyRequest;
import com.bakaroo.bingo.backend.feature.game.dto.GameDrawPolicyValidationResponse;
import com.bakaroo.bingo.backend.feature.game.dto.GameDrawPolicyVersionResponse;
import com.bakaroo.bingo.backend.feature.game.entity.GameSession;
import com.bakaroo.bingo.backend.feature.user.entity.User;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class GameDrawPolicyService {
    private static final String POLICY_PATH = "/api/v1/admin/game-policy/draw/versions";
    private static final String POLICY_SELECT = """
            select p.policy_version, p.standard_interval_seconds, p.periodic_pause_enabled,
                   p.calls_between_pauses, p.periodic_pause_interval_seconds, p.claim_window_seconds, p.effective_at,
                   p.status, p.reason, p.created_by_user_id, creator.display_name as created_by_display_name,
                   p.created_at, p.activated_by_user_id, activator.display_name as activated_by_display_name,
                   p.activated_at, p.status_changed_by_user_id,
                   changer.display_name as status_changed_by_display_name, p.status_changed_at
            from game_draw_policy_versions p
            left join users creator on creator.id=p.created_by_user_id
            left join users activator on activator.id=p.activated_by_user_id
            left join users changer on changer.id=p.status_changed_by_user_id
            """;

    private final JdbcTemplate jdbc;
    private final IdempotencyService idempotency;
    private final RequestHashService hashes;
    private final AuditLogService audit;
    private final GameDrawPolicyProperties validationBounds;
    private final TransactionalStaffAuthorizationService staffAuthorization;

    public GameDrawPolicyService(
            JdbcTemplate jdbc,
            IdempotencyService idempotency,
            RequestHashService hashes,
            AuditLogService audit,
            GameDrawPolicyProperties validationBounds,
            TransactionalStaffAuthorizationService staffAuthorization) {
        this.jdbc = jdbc;
        this.idempotency = idempotency;
        this.hashes = hashes;
        this.audit = audit;
        this.validationBounds = validationBounds;
        this.staffAuthorization = staffAuthorization;
    }

    @Transactional
    public GameDrawPolicyOverviewResponse current() {
        Instant now = Instant.now();
        lockPolicyControl();
        activateDuePoliciesLocked(now);
        return new GameDrawPolicyOverviewResponse(
                readByStatus("ACTIVE"),
                readByStatus("SCHEDULED"));
    }

    @Transactional
    public List<GameDrawPolicyVersionResponse> history() {
        Instant now = Instant.now();
        lockPolicyControl();
        activateDuePoliciesLocked(now);
        return jdbc.query(
                POLICY_SELECT + " order by p.policy_version desc",
                (resultSet, rowNumber) -> toResponse(resultSet));
    }

    public GameDrawPolicyValidationResponse validate(GameDrawPolicyRequest request) {
        List<String> errors = validateRequest(request, Instant.now());
        return new GameDrawPolicyValidationResponse(
                errors.isEmpty(),
                List.copyOf(errors),
                estimatedDurationSeconds(request));
    }

    @Transactional
    public IdempotentResult<GameDrawPolicyVersionResponse> createDraft(
            BingoUserPrincipal principal, GameDrawPolicyRequest request, String idempotencyKey) {
        User actor = requireGamePolicyPermission(principal);
        String operationId = UUID.randomUUID().toString();
        return idempotency.execute(
                actor.getId(),
                idempotencyKey,
                hashes.hash("POST", POLICY_PATH, request),
                operationId,
                HttpStatus.CREATED.value(),
                GameDrawPolicyVersionResponse.class,
                () -> {
                    List<String> errors = validateRequest(request, Instant.now());
                    if (!errors.isEmpty()) {
                        throw new BadRequestException("INVALID_GAME_DRAW_POLICY", String.join("; ", errors));
                    }
                    lockPolicyControl();
                    Long version = jdbc.queryForObject(
                            "select next_version from game_draw_policy_control where id=1",
                            Long.class);
                    if (version == null) {
                        throw new IllegalStateException("Game draw policy control row is missing");
                    }
                    jdbc.update(
                            "update game_draw_policy_control set next_version=? where id=1",
                            version + 1);
                    Instant now = Instant.now();
                    jdbc.update(
                            """
                            insert into game_draw_policy_versions (
                                policy_version, standard_interval_seconds, periodic_pause_enabled,
                                calls_between_pauses, periodic_pause_interval_seconds, claim_window_seconds, effective_at,
                                status, reason, created_by_user_id, created_at, status_changed_by_user_id,
                                status_changed_at
                            ) values (?, ?, ?, ?, ?, ?, ?, 'DRAFT', ?, ?, ?, ?, ?)
                            """,
                            version,
                            request.standardIntervalSeconds(),
                            request.periodicPauseEnabled(),
                            request.callsBetweenPauses(),
                            request.periodicPauseIntervalSeconds(),
                            request.claimWindowSeconds(),
                            Timestamp.from(request.effectiveAt()),
                            request.reason().trim(),
                            actor.getId(),
                            Timestamp.from(now),
                            actor.getId(),
                            Timestamp.from(now));
                    Map<String, Object> metadata = new HashMap<>();
                    metadata.put("policyVersion", version);
                    metadata.put("standardIntervalSeconds", request.standardIntervalSeconds());
                    metadata.put("periodicPauseEnabled", request.periodicPauseEnabled());
                    metadata.put("callsBetweenPauses", request.callsBetweenPauses());
                    metadata.put("periodicPauseIntervalSeconds", request.periodicPauseIntervalSeconds());
                    metadata.put("claimWindowSeconds", request.claimWindowSeconds());
                    metadata.put("effectiveAt", request.effectiveAt().toString());
                    metadata.put("status", "DRAFT");
                    audit.record(
                            actor,
                            "CREATE_GAME_DRAW_POLICY",
                            "GAME_DRAW_POLICY",
                            version,
                            request.reason().trim(),
                            operationId,
                            metadata);
                    return readVersion(version, false);
                });
    }

    @Transactional
    public IdempotentResult<GameDrawPolicyVersionResponse> activate(
            BingoUserPrincipal principal, long version, String idempotencyKey) {
        User actor = requireGamePolicyPermission(principal);
        String path = POLICY_PATH + "/" + version + "/activate";
        String operationId = UUID.randomUUID().toString();
        return idempotency.execute(
                actor.getId(),
                idempotencyKey,
                hashes.hash("POST", path, Map.of("policyVersion", version)),
                operationId,
                HttpStatus.OK.value(),
                GameDrawPolicyVersionResponse.class,
                () -> activateDraft(actor, version, operationId));
    }

    @Transactional
    @AuditLogExcluded
    public void activateDuePolicies(Instant now) {
        lockPolicyControl();
        activateDuePoliciesLocked(now);
    }

    @Transactional
    public void snapshotForSession(GameSession session, Instant startedAt) {
        lockPolicyControl();
        activateDuePoliciesLocked(Instant.now());
        GameDrawPolicyVersionResponse policy = readEffectiveAt(startedAt);
        session.setDrawPolicyVersion(policy.version());
        session.setDrawIntervalSeconds(policy.standardIntervalSeconds());
        session.setPeriodicPauseEnabled(policy.periodicPauseEnabled());
        session.setCallsBetweenPauses(policy.callsBetweenPauses());
        session.setPeriodicPauseIntervalSeconds(policy.periodicPauseIntervalSeconds());
        session.setClaimWindowSeconds((long) policy.claimWindowSeconds());
    }

    private GameDrawPolicyVersionResponse activateDraft(User actor, long version, String operationId) {
        lockPolicyControl();
        GameDrawPolicyVersionResponse draft = readVersion(version, true);
        if (!"DRAFT".equals(draft.status())) {
            throw new ConflictException(
                    "GAME_DRAW_POLICY_NOT_DRAFT", "Only draft game draw policies can be activated");
        }

        Instant now = Instant.now();
        if (draft.effectiveAt().isBefore(now)) {
            throw new ConflictException(
                    "GAME_DRAW_POLICY_EFFECTIVE_TIME_PASSED",
                    "The effective time has passed; create a policy with a future effective time");
        }
        GameDrawPolicyVersionResponse scheduled = readByStatus("SCHEDULED");
        if (scheduled != null) {
            throw new ConflictException(
                    "GAME_DRAW_POLICY_ALREADY_SCHEDULED",
                    "A draw policy is already scheduled; wait for it to take effect before scheduling another");
        }

        boolean isEffectiveNow = !draft.effectiveAt().isAfter(now);
        if (isEffectiveNow) {
            jdbc.update(
                    """
                    update game_draw_policy_versions
                    set status='INACTIVE', status_changed_by_user_id=?, status_changed_at=?
                    where status='ACTIVE'
                    """,
                    actor.getId(),
                    Timestamp.from(now));
        }
        int updated = jdbc.update(
                """
                update game_draw_policy_versions
                set status=?, activated_by_user_id=?, activated_at=?, status_changed_by_user_id=?,
                    status_changed_at=?
                where policy_version=? and status='DRAFT'
                """,
                isEffectiveNow ? "ACTIVE" : "SCHEDULED",
                actor.getId(),
                Timestamp.from(now),
                actor.getId(),
                Timestamp.from(now),
                version);
        if (updated != 1) {
            throw new ConflictException(
                    "GAME_DRAW_POLICY_STATUS_CONFLICT",
                    "The draw policy changed; reload the policy history and try again");
        }

        Map<String, Object> metadata = new HashMap<>();
        metadata.put("policyVersion", version);
        metadata.put("status", isEffectiveNow ? "ACTIVE" : "SCHEDULED");
        metadata.put("effectiveAt", draft.effectiveAt().toString());
        metadata.put("standardIntervalSeconds", draft.standardIntervalSeconds());
        metadata.put("periodicPauseEnabled", draft.periodicPauseEnabled());
        metadata.put("callsBetweenPauses", draft.callsBetweenPauses());
        metadata.put("periodicPauseIntervalSeconds", draft.periodicPauseIntervalSeconds());
        metadata.put("claimWindowSeconds", draft.claimWindowSeconds());
        audit.record(
                actor,
                "ACTIVATE_GAME_DRAW_POLICY",
                "GAME_DRAW_POLICY",
                version,
                draft.reason(),
                operationId,
                metadata);
        return readVersion(version, false);
    }

    private int activateDuePoliciesLocked(Instant now) {
        List<Long> dueVersions = jdbc.query(
                """
                select policy_version from game_draw_policy_versions
                where status='SCHEDULED' and effective_at<=?
                order by effective_at, policy_version
                for update
                """,
                (resultSet, rowNumber) -> resultSet.getLong(1),
                Timestamp.from(now));
        for (Long version : dueVersions) {
            jdbc.update(
                    """
                    update game_draw_policy_versions
                    set status='INACTIVE', status_changed_by_user_id=NULL, status_changed_at=?
                    where status='ACTIVE'
                    """,
                    Timestamp.from(now));
            int updated = jdbc.update(
                    """
                    update game_draw_policy_versions
                    set status='ACTIVE', status_changed_by_user_id=NULL, status_changed_at=?
                    where policy_version=? and status='SCHEDULED'
                    """,
                    Timestamp.from(now),
                    version);
            if (updated != 1) {
                throw new ConflictException(
                        "GAME_DRAW_POLICY_STATUS_CONFLICT",
                        "A scheduled draw policy changed while it was being activated");
            }
            audit.record(null, "ACTIVATE_DUE_POLICIES", "GAME_DRAW_POLICY", version, null, UUID.randomUUID().toString(),
                    Map.of("schemaVersion", 1, "outcome", "SUCCESS",
                            "service", "GameDrawPolicyService", "method", "activateDuePolicies",
                            "policyVersion", version, "trigger", "effective-time"));
        }
        return dueVersions.size();
    }

    private GameDrawPolicyVersionResponse readEffectiveAt(Instant effectiveAt) {
        List<GameDrawPolicyVersionResponse> versions = jdbc.query(
                POLICY_SELECT + """
                where p.activated_at is not null and p.effective_at<=?
                order by p.effective_at desc, p.policy_version desc
                limit 1
                """,
                (resultSet, rowNumber) -> toResponse(resultSet),
                Timestamp.from(effectiveAt));
        if (versions.isEmpty()) {
            throw new NotFoundException(
                    "GAME_DRAW_POLICY_NOT_FOUND", "No activated game draw policy applies at the session start time");
        }
        return versions.getFirst();
    }

    private GameDrawPolicyVersionResponse readByStatus(String status) {
        List<GameDrawPolicyVersionResponse> policies = jdbc.query(
                POLICY_SELECT + " where p.status=?",
                (resultSet, rowNumber) -> toResponse(resultSet),
                status);
        return policies.isEmpty() ? null : policies.getFirst();
    }

    private GameDrawPolicyVersionResponse readVersion(long version, boolean forUpdate) {
        List<GameDrawPolicyVersionResponse> policies = jdbc.query(
                POLICY_SELECT + " where p.policy_version=?" + (forUpdate ? " for update" : ""),
                (resultSet, rowNumber) -> toResponse(resultSet),
                version);
        if (policies.isEmpty()) {
            throw new NotFoundException("GAME_DRAW_POLICY_NOT_FOUND", "Game draw policy version was not found");
        }
        return policies.getFirst();
    }

    private void lockPolicyControl() {
        Long id = jdbc.query(
                "select id from game_draw_policy_control where id=1 for update",
                resultSet -> resultSet.next() ? resultSet.getLong(1) : null);
        if (id == null) {
            throw new IllegalStateException("Game draw policy control row is missing");
        }
    }

    private List<String> validateRequest(GameDrawPolicyRequest request, Instant now) {
        List<String> errors = new ArrayList<>();
        if (request.standardIntervalSeconds() == null
                || request.standardIntervalSeconds() < validationBounds.minimumStandardIntervalSeconds()
                || request.standardIntervalSeconds() > validationBounds.maximumStandardIntervalSeconds()) {
            errors.add("Standard interval must be between "
                    + validationBounds.minimumStandardIntervalSeconds() + " and "
                    + validationBounds.maximumStandardIntervalSeconds() + " seconds");
        }
        if (request.periodicPauseEnabled() == null) {
            errors.add("Periodic pause enabled must be specified");
        }
        if (request.callsBetweenPauses() == null
                || request.callsBetweenPauses() < validationBounds.minimumCallsBetweenPauses()
                || request.callsBetweenPauses() > validationBounds.maximumCallsBetweenPauses()) {
            errors.add("Calls between pauses must be between "
                    + validationBounds.minimumCallsBetweenPauses() + " and "
                    + validationBounds.maximumCallsBetweenPauses());
        }
        if (request.periodicPauseIntervalSeconds() == null
                || request.periodicPauseIntervalSeconds() < validationBounds.minimumPauseIntervalSeconds()
                || request.periodicPauseIntervalSeconds() > validationBounds.maximumPauseIntervalSeconds()) {
            errors.add("Periodic pause interval must be between "
                    + validationBounds.minimumPauseIntervalSeconds() + " and "
                    + validationBounds.maximumPauseIntervalSeconds() + " seconds");
        }
        if (request.claimWindowSeconds() == null
                || request.claimWindowSeconds() < validationBounds.minimumClaimWindowSeconds()
                || request.claimWindowSeconds() > validationBounds.maximumClaimWindowSeconds()) {
            errors.add("Final BINGO claim window must be between "
                    + validationBounds.minimumClaimWindowSeconds() + " and "
                    + validationBounds.maximumClaimWindowSeconds() + " seconds");
        }
        if (request.effectiveAt() == null || request.effectiveAt().isBefore(now)) {
            errors.add("Effective time must be now or in the future");
        }
        if (request.reason() == null || request.reason().isBlank() || request.reason().length() > 500) {
            errors.add("A change reason of 1 to 500 characters is required");
        }
        return errors;
    }

    private long estimatedDurationSeconds(GameDrawPolicyRequest request) {
        if (request.standardIntervalSeconds() == null
                || request.callsBetweenPauses() == null
                || request.periodicPauseIntervalSeconds() == null
                || !Boolean.TRUE.equals(request.periodicPauseEnabled())
                || request.callsBetweenPauses() <= 0) {
            return request.standardIntervalSeconds() == null
                    ? 0
                    : 74L * request.standardIntervalSeconds();
        }
        long pauseCount = 74L / request.callsBetweenPauses();
        return 74L * request.standardIntervalSeconds()
                + pauseCount * (request.periodicPauseIntervalSeconds() - request.standardIntervalSeconds());
    }

    private User requireGamePolicyPermission(BingoUserPrincipal principal) {
        if (principal == null || !principal.isEnabled() || principal.getUser() == null) {
            throw new org.springframework.security.access.AccessDeniedException(
                    "An active staff account is required to manage game draw policies");
        }
        principal.requirePermission("GAME_POLICY_MANAGE");
        staffAuthorization.requireCurrentPermission(principal, "GAME_POLICY_MANAGE");
        return principal.getUser();
    }

    private GameDrawPolicyVersionResponse toResponse(java.sql.ResultSet resultSet) throws java.sql.SQLException {
        return new GameDrawPolicyVersionResponse(
                resultSet.getLong("policy_version"),
                resultSet.getInt("standard_interval_seconds"),
                resultSet.getBoolean("periodic_pause_enabled"),
                resultSet.getInt("calls_between_pauses"),
                resultSet.getInt("periodic_pause_interval_seconds"),
                resultSet.getInt("claim_window_seconds"),
                resultSet.getTimestamp("effective_at").toInstant(),
                resultSet.getString("status"),
                resultSet.getString("reason"),
                nullableLong(resultSet, "created_by_user_id"),
                resultSet.getString("created_by_display_name"),
                resultSet.getTimestamp("created_at").toInstant(),
                nullableLong(resultSet, "activated_by_user_id"),
                resultSet.getString("activated_by_display_name"),
                nullableInstant(resultSet, "activated_at"),
                nullableLong(resultSet, "status_changed_by_user_id"),
                resultSet.getString("status_changed_by_display_name"),
                resultSet.getTimestamp("status_changed_at").toInstant());
    }

    private Long nullableLong(java.sql.ResultSet resultSet, String column) throws java.sql.SQLException {
        long value = resultSet.getLong(column);
        return resultSet.wasNull() ? null : value;
    }

    private Instant nullableInstant(java.sql.ResultSet resultSet, String column) throws java.sql.SQLException {
        Timestamp value = resultSet.getTimestamp(column);
        return value == null ? null : value.toInstant();
    }
}
