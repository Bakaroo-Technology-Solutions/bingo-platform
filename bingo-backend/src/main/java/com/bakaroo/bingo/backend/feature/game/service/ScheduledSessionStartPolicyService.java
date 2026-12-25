package com.bakaroo.bingo.backend.feature.game.service;

import com.bakaroo.bingo.backend.common.exception.ConflictException;
import com.bakaroo.bingo.backend.common.exception.NotFoundException;
import com.bakaroo.bingo.backend.common.idempotency.IdempotentResult;
import com.bakaroo.bingo.backend.common.idempotency.IdempotencyService;
import com.bakaroo.bingo.backend.common.request.RequestHashService;
import com.bakaroo.bingo.backend.feature.audit.service.AuditLogService;
import com.bakaroo.bingo.backend.feature.auth.service.BingoUserPrincipal;
import com.bakaroo.bingo.backend.feature.auth.service.TransactionalStaffAuthorizationService;
import com.bakaroo.bingo.backend.feature.game.dto.ScheduledSessionStartPolicyRequest;
import com.bakaroo.bingo.backend.feature.game.dto.ScheduledSessionStartPolicyResponse;
import com.bakaroo.bingo.backend.feature.user.entity.User;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ScheduledSessionStartPolicyService {
    private static final long POLICY_ID = 1L;
    private static final String POLICY_PATH = "/api/v1/admin/game-policy/scheduled-start";

    private final JdbcTemplate jdbc;
    private final IdempotencyService idempotency;
    private final RequestHashService hashes;
    private final AuditLogService audit;
    private final TransactionalStaffAuthorizationService staffAuthorization;

    public ScheduledSessionStartPolicyService(JdbcTemplate jdbc, IdempotencyService idempotency,
            RequestHashService hashes, AuditLogService audit,
            TransactionalStaffAuthorizationService staffAuthorization) {
        this.jdbc = jdbc;
        this.idempotency = idempotency;
        this.hashes = hashes;
        this.audit = audit;
        this.staffAuthorization = staffAuthorization;
    }

    @Transactional(readOnly = true)
    public int gracePeriodMinutes() {
        Integer minutes = jdbc.query(
                "select grace_period_minutes from scheduled_session_start_policy where id=?",
                resultSet -> resultSet.next() ? resultSet.getInt(1) : null,
                POLICY_ID);
        if (minutes == null) {
            throw new NotFoundException("SCHEDULED_SESSION_START_POLICY_MISSING",
                    "Scheduled session start policy is not initialized");
        }
        return minutes;
    }

    @Transactional(readOnly = true)
    public int minimumTicketSalesPercentage() {
        Integer percentage = jdbc.query(
                "select minimum_ticket_sales_percentage from scheduled_session_start_policy where id=?",
                resultSet -> resultSet.next() ? resultSet.getInt(1) : null,
                POLICY_ID);
        if (percentage == null) {
            throw new NotFoundException("SCHEDULED_SESSION_START_POLICY_MISSING",
                    "Scheduled session start policy is not initialized");
        }
        return percentage;
    }

    @Transactional(readOnly = true)
    public ScheduledSessionStartPolicyResponse current() {
        return toResponse(readPolicy(false));
    }

    @Transactional
    public IdempotentResult<ScheduledSessionStartPolicyResponse> update(BingoUserPrincipal principal,
            ScheduledSessionStartPolicyRequest request, String idempotencyKey) {
        User actor = requireGamePolicyPermission(principal);
        String operationId = UUID.randomUUID().toString();
        return idempotency.execute(actor.getId(), idempotencyKey, hashes.hash("PUT", POLICY_PATH, request),
                operationId, HttpStatus.OK.value(), ScheduledSessionStartPolicyResponse.class, () -> {
                    PolicyState before = readPolicy(true);
                    if (request.version() != before.version()) {
                        throw new ConflictException("SCHEDULED_SESSION_START_POLICY_VERSION_CONFLICT",
                                "The scheduled start policy changed; reload it before saving again");
                    }

                    String reason = request.reason().trim();
                    int minimumTicketSalesPercentage = request.minimumTicketSalesPercentage() == null
                            ? before.minimumTicketSalesPercentage()
                            : request.minimumTicketSalesPercentage();
                    int updated = jdbc.update("""
                            update scheduled_session_start_policy
                            set grace_period_minutes=?, minimum_ticket_sales_percentage=?,
                                version=version+1, reason=?, changed_by_user_id=?, changed_at=?
                            where id=? and version=?
                            """, request.gracePeriodMinutes(), minimumTicketSalesPercentage,
                            reason, actor.getId(),
                            Timestamp.from(Instant.now()), POLICY_ID, before.version());
                    if (updated != 1) {
                        throw new ConflictException("SCHEDULED_SESSION_START_POLICY_VERSION_CONFLICT",
                                "The scheduled start policy changed; reload it before saving again");
                    }

                    audit.record(actor, "UPDATE_SCHEDULED_SESSION_START_POLICY",
                            "SCHEDULED_SESSION_START_POLICY", POLICY_ID, reason, operationId,
                            Map.of("previousGracePeriodMinutes", before.gracePeriodMinutes(),
                                    "newGracePeriodMinutes", request.gracePeriodMinutes(),
                                    "previousMinimumTicketSalesPercentage",
                                    before.minimumTicketSalesPercentage(),
                                    "newMinimumTicketSalesPercentage",
                                    minimumTicketSalesPercentage,
                                    "previousVersion", before.version(),
                                    "newVersion", before.version() + 1));
                    return current();
                });
    }

    private PolicyState readPolicy(boolean forUpdate) {
        String sql = """
                select grace_period_minutes, minimum_ticket_sales_percentage, version, reason,
                       changed_by_user_id, changed_at
                from scheduled_session_start_policy where id=?
                """ + (forUpdate ? " for update" : "");
        return jdbc.query(sql, resultSet -> {
            if (!resultSet.next()) {
                throw new NotFoundException("SCHEDULED_SESSION_START_POLICY_MISSING",
                        "Scheduled session start policy is not initialized");
            }
            long actorId = resultSet.getLong("changed_by_user_id");
            Long changedByUserId = resultSet.wasNull() ? null : actorId;
            Timestamp changedAt = resultSet.getTimestamp("changed_at");
            if (changedAt == null) {
                throw new IllegalStateException("Scheduled session start policy has no change timestamp");
            }
            return new PolicyState(resultSet.getInt("grace_period_minutes"),
                    resultSet.getInt("minimum_ticket_sales_percentage"), resultSet.getLong("version"),
                    resultSet.getString("reason"), changedByUserId, changedAt.toInstant());
        }, POLICY_ID);
    }

    private ScheduledSessionStartPolicyResponse toResponse(PolicyState state) {
        return new ScheduledSessionStartPolicyResponse(state.gracePeriodMinutes(),
                state.minimumTicketSalesPercentage(), state.version(), state.reason(), state.changedByUserId(),
                state.changedAt());
    }

    private User requireGamePolicyPermission(BingoUserPrincipal principal) {
        User actor = principal == null ? null : principal.getUser();
        if (actor == null || principal == null || !principal.isEnabled()) {
            throw new org.springframework.security.access.AccessDeniedException("Active staff account required");
        }
        principal.requirePermission("GAME_POLICY_MANAGE");
        staffAuthorization.requireCurrentPermission(principal, "GAME_POLICY_MANAGE");
        return actor;
    }

    private record PolicyState(int gracePeriodMinutes, int minimumTicketSalesPercentage, long version,
            String reason, Long changedByUserId, Instant changedAt) {
    }
}
