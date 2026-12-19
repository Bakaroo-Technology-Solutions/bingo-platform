package com.bakaroo.bingo.backend.feature.game.service;

import com.bakaroo.bingo.backend.feature.audit.service.AuditLogService;
import com.bakaroo.bingo.backend.feature.game.dto.PrizeSettlementPolicyRequest;
import com.bakaroo.bingo.backend.feature.game.dto.PrizeSettlementPolicyResponse;
import com.bakaroo.bingo.backend.feature.user.entity.User;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class PrizeSettlementPolicyService {
    public record LockedPolicy(boolean enabled) {
    }

    private final JdbcTemplate jdbc;
    private final AuditLogService auditLogService;

    public PrizeSettlementPolicyService(JdbcTemplate jdbc, AuditLogService auditLogService) {
        this.jdbc = jdbc;
        this.auditLogService = auditLogService;
    }

    @Transactional(readOnly = true)
    public PrizeSettlementPolicyResponse current() {
        return jdbc.queryForObject("""
                select enabled, version, updated_by_user_id, updated_at, update_reason
                from prize_settlement_control where id = 1
                """, (row, index) -> response(row.getBoolean("enabled"), row.getLong("version"),
                nullableLong(row.getObject("updated_by_user_id")),
                row.getTimestamp("updated_at").toInstant(), row.getString("update_reason")));
    }

    @Transactional
    public PrizeSettlementPolicyResponse update(User actor, PrizeSettlementPolicyRequest request) {
        PrizeSettlementPolicyResponse current = jdbc.queryForObject("""
                select enabled, version, updated_by_user_id, updated_at, update_reason
                from prize_settlement_control where id = 1 for update
                """, (row, index) -> response(row.getBoolean("enabled"), row.getLong("version"),
                nullableLong(row.getObject("updated_by_user_id")),
                row.getTimestamp("updated_at").toInstant(), row.getString("update_reason")));
        if (current.enabled() == request.enabled()) {
            return current;
        }
        Instant now = Instant.now().truncatedTo(ChronoUnit.MICROS);
        jdbc.update("""
                update prize_settlement_control
                set enabled = ?, version = version + 1, updated_by_user_id = ?, updated_at = ?, update_reason = ?
                where id = 1
                """, request.enabled(), actor.getId(), Timestamp.from(now), request.reason().trim());
        auditLogService.record(actor, "UPDATE_PRIZE_SETTLEMENT_POLICY", "PRIZE_SETTLEMENT_POLICY", 1L,
                request.reason().trim(), null, Map.of(
                        "enabled", request.enabled(),
                        "previousEnabled", current.enabled(),
                        "version", current.version() + 1));
        return new PrizeSettlementPolicyResponse(request.enabled(), current.version() + 1, actor.getId(), now,
                request.reason().trim());
    }

    @Transactional
    public LockedPolicy lockCurrent() {
        return jdbc.queryForObject(
                "select enabled from prize_settlement_control where id = 1 for update",
                (row, index) -> new LockedPolicy(row.getBoolean("enabled")));
    }

    @Transactional(readOnly = true)
    public boolean isEnabled() {
        Boolean enabled = jdbc.queryForObject(
                "select enabled from prize_settlement_control where id = 1", Boolean.class);
        return Boolean.TRUE.equals(enabled);
    }

    private static PrizeSettlementPolicyResponse response(boolean enabled, long version, Long updatedBy,
            Instant updatedAt, String reason) {
        return new PrizeSettlementPolicyResponse(enabled, version, updatedBy, updatedAt, reason);
    }

    private static Long nullableLong(Object value) {
        return value == null ? null : ((Number) value).longValue();
    }
}
