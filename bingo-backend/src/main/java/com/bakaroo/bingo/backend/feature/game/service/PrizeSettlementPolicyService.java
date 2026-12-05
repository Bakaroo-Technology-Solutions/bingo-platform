package com.bakaroo.bingo.backend.feature.game.service;

import com.bakaroo.bingo.backend.common.exception.ConflictException;
import com.bakaroo.bingo.backend.common.exception.NotFoundException;
import com.bakaroo.bingo.backend.common.idempotency.IdempotentResult;
import com.bakaroo.bingo.backend.common.idempotency.IdempotencyService;
import com.bakaroo.bingo.backend.common.request.RequestHashService;
import com.bakaroo.bingo.backend.feature.audit.service.AuditLogService;
import com.bakaroo.bingo.backend.feature.auth.service.BingoUserPrincipal;
import com.bakaroo.bingo.backend.feature.game.dto.PrizeSettlementPolicyRequest;
import com.bakaroo.bingo.backend.feature.game.dto.PrizeSettlementPolicyResponse;
import com.bakaroo.bingo.backend.feature.user.entity.User;
import com.bakaroo.bingo.backend.feature.user.entity.UserRole;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class PrizeSettlementPolicyService {
    private final JdbcTemplate jdbc;
    private final boolean environmentEnabled;
    private final boolean productionApprovalRequired;
    private final IdempotencyService idempotency;
    private final RequestHashService hashes;
    private final AuditLogService audit;

    public PrizeSettlementPolicyService(JdbcTemplate jdbc,
            @Value("${app.game.policy.payouts-enabled:false}") boolean environmentEnabled,
            @Value("${DEPLOY_ENVIRONMENT:prod}") String deploymentEnvironment,
            IdempotencyService idempotency, RequestHashService hashes, AuditLogService audit) {
        this.jdbc = jdbc;
        this.environmentEnabled = environmentEnabled;
        this.productionApprovalRequired = "prod".equalsIgnoreCase(deploymentEnvironment);
        this.idempotency = idempotency;
        this.hashes = hashes;
        this.audit = audit;
    }

    @Transactional(readOnly = true)
    public boolean isSettlementEnabled() {
        return environmentEnabled && Boolean.TRUE.equals(jdbc.queryForObject(
                "select enabled from prize_settlement_policy where id=1", Boolean.class));
    }

    @Transactional
    public boolean settlementEnabledForUpdate() {
        Boolean adminEnabled = jdbc.query("select enabled from prize_settlement_policy where id=1 for update",
                rs -> rs.next() ? rs.getBoolean(1) : null);
        if (adminEnabled == null) throw new NotFoundException("PRIZE_SETTLEMENT_POLICY_MISSING", "Prize settlement policy is not initialized");
        return environmentEnabled && adminEnabled;
    }

    @Transactional(readOnly = true)
    public PrizeSettlementPolicyResponse current(BingoUserPrincipal principal) {
        User actor = principal == null ? null : principal.getUser();
        Map<String, Object> row = jdbc.queryForMap("select * from prize_settlement_policy where id=1");
        boolean enabled = (Boolean) row.get("enabled");
        String requestId = (String) row.get("resume_request_id");
        Long requestActor = (Long) row.get("resume_requested_by_user_id");
        boolean admin = actor != null && actor.isActive() && actor.hasRole(UserRole.ADMIN);
        boolean pending = requestId != null;
        return new PrizeSettlementPolicyResponse(environmentEnabled, enabled, environmentEnabled && enabled,
                productionApprovalRequired, pending, (String) row.get("reason"), (Long) row.get("changed_by_user_id"),
                toInstant(row.get("changed_at")), requestId, requestActor,
                (String) row.get("resume_reason"), row.get("resume_requested_at") == null ? null
                        : toInstant(row.get("resume_requested_at")),
                admin && (enabled || pending), admin && environmentEnabled && !enabled && !pending && !productionApprovalRequired,
                admin && environmentEnabled && !enabled && !pending && productionApprovalRequired,
                admin && environmentEnabled && pending && requestActor != null && !requestActor.equals(actor.getId()));
    }

    private Instant toInstant(Object value) {
        if (value instanceof java.sql.Timestamp timestamp) return timestamp.toInstant();
        if (value instanceof LocalDateTime localDateTime) return localDateTime.toInstant(ZoneOffset.UTC);
        if (value instanceof Instant instant) return instant;
        throw new IllegalStateException("Unsupported prize settlement policy timestamp type: "
                + (value == null ? "null" : value.getClass().getName()));
    }

    @Transactional
    public IdempotentResult<PrizeSettlementPolicyResponse> pause(BingoUserPrincipal principal,
            PrizeSettlementPolicyRequest request, String key) {
        User actor = requireAdmin(principal);
        return idempotency.execute(actor.getId(), key,
                hashes.hash("POST", "/api/v1/admin/wallet/prize-settlement-policy/pause", request),
                UUID.randomUUID().toString(), HttpStatus.OK.value(), PrizeSettlementPolicyResponse.class, () -> {
                    Map<String, Object> before = lockPolicy();
                    jdbc.update("update prize_settlement_policy set enabled=false, version=version+1, reason=?, changed_by_user_id=?, changed_at=?, resume_request_id=null, resume_requested_by_user_id=null, resume_reason=null, resume_requested_at=null where id=1",
                            request.reason().trim(), actor.getId(), java.sql.Timestamp.from(Instant.now()));
                    record(actor, "PAUSE_PRIZE_SETTLEMENT", request.reason().trim(), before, false, null);
                    return current(principal);
                });
    }

    @Transactional
    public IdempotentResult<PrizeSettlementPolicyResponse> resume(BingoUserPrincipal principal,
            PrizeSettlementPolicyRequest request, String key) {
        User actor = requireAdmin(principal);
        return idempotency.execute(actor.getId(), key,
                hashes.hash("POST", "/api/v1/admin/wallet/prize-settlement-policy/resume", request),
                UUID.randomUUID().toString(), HttpStatus.OK.value(), PrizeSettlementPolicyResponse.class, () -> {
                    requireEnvironmentGate();
                    Map<String, Object> before = lockPolicy();
                    if ((Boolean) before.get("enabled")) throw new ConflictException("PRIZE_SETTLEMENT_ALREADY_ENABLED", "Prize settlement is already enabled");
                    String requestId = UUID.randomUUID().toString();
                    if (productionApprovalRequired) {
                        jdbc.update("update prize_settlement_policy set version=version+1, resume_request_id=?, resume_requested_by_user_id=?, resume_reason=?, resume_requested_at=? where id=1",
                                requestId, actor.getId(), request.reason().trim(), java.sql.Timestamp.from(Instant.now()));
                        record(actor, "REQUEST_PRIZE_SETTLEMENT_RESUME", request.reason().trim(), before, false, requestId);
                    } else {
                        jdbc.update("update prize_settlement_policy set enabled=true, version=version+1, reason=?, changed_by_user_id=?, changed_at=?, resume_request_id=null, resume_requested_by_user_id=null, resume_reason=null, resume_requested_at=null where id=1",
                                request.reason().trim(), actor.getId(), java.sql.Timestamp.from(Instant.now()));
                        record(actor, "RESUME_PRIZE_SETTLEMENT", request.reason().trim(), before, true, null);
                    }
                    return current(principal);
                });
    }

    @Transactional
    public IdempotentResult<PrizeSettlementPolicyResponse> approveResume(BingoUserPrincipal principal,
            String requestId, PrizeSettlementPolicyRequest request, String key) {
        User actor = requireAdmin(principal);
        return idempotency.execute(actor.getId(), key,
                hashes.hash("POST", "/api/v1/admin/wallet/prize-settlement-policy/resume/" + requestId + "/approve", request),
                UUID.randomUUID().toString(), HttpStatus.OK.value(), PrizeSettlementPolicyResponse.class, () -> {
                    requireEnvironmentGate();
                    Map<String, Object> before = lockPolicy();
                    if (!requestId.equals(before.get("resume_request_id"))) throw new ConflictException("PRIZE_SETTLEMENT_RESUME_STALE", "This resume request is no longer current");
                    if (actor.getId().equals(before.get("resume_requested_by_user_id"))) throw new ConflictException("PRIZE_SETTLEMENT_SELF_APPROVAL", "A different admin must approve the resume request");
                    if ((Boolean) before.get("enabled")) throw new ConflictException("PRIZE_SETTLEMENT_ALREADY_ENABLED", "Prize settlement is already enabled");
                    jdbc.update("update prize_settlement_policy set enabled=true, version=version+1, reason=?, changed_by_user_id=?, changed_at=?, resume_request_id=null, resume_requested_by_user_id=null, resume_reason=null, resume_requested_at=null where id=1 and resume_request_id=?",
                            request.reason().trim(), actor.getId(), java.sql.Timestamp.from(Instant.now()), requestId);
                    record(actor, "APPROVE_PRIZE_SETTLEMENT_RESUME", request.reason().trim(), before, true, requestId);
                    return current(principal);
                });
    }

    private Map<String, Object> lockPolicy() {
        return jdbc.query("select * from prize_settlement_policy where id=1 for update",
                rs -> { if (!rs.next()) throw new NotFoundException("PRIZE_SETTLEMENT_POLICY_MISSING", "Prize settlement policy is not initialized");
                    Map<String, Object> row = new LinkedHashMap<>();
                    for (String name : new String[] {"enabled", "version", "reason", "changed_by_user_id", "changed_at", "resume_request_id", "resume_requested_by_user_id", "resume_reason", "resume_requested_at"}) row.put(name, rs.getObject(name));
                    return row;
                });
    }

    private void record(User actor, String action, String reason, Map<String, Object> before, boolean next, String requestId) {
        Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.put("previousEnabled", before.get("enabled")); metadata.put("newEnabled", next);
        metadata.put("previousVersion", before.get("version")); metadata.put("resumeRequestId", requestId);
        metadata.put("previousResumeRequestId", before.get("resume_request_id"));
        metadata.put("previousReason", before.get("reason")); metadata.put("changedAt", Instant.now().toString());
        audit.record(actor, action, "PRIZE_SETTLEMENT_POLICY", 1L, reason, UUID.randomUUID().toString(), metadata);
    }

    private void requireEnvironmentGate() {
        if (!environmentEnabled) throw new ConflictException("PRIZE_SETTLEMENT_ENVIRONMENT_BLOCKED", "The environment-level prize settlement gate is disabled");
    }

    private User requireAdmin(BingoUserPrincipal principal) {
        User actor = principal == null ? null : principal.getUser();
        if (actor == null || !actor.isActive() || !actor.hasRole(UserRole.ADMIN)) throw new org.springframework.security.access.AccessDeniedException("Active admin account required");
        return actor;
    }
}
