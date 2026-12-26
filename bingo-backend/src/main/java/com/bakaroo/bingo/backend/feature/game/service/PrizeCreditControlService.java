package com.bakaroo.bingo.backend.feature.game.service;

import com.bakaroo.bingo.backend.feature.audit.service.AuditLogService;
import com.bakaroo.bingo.backend.feature.game.dto.PrizeCreditControlRequest;
import com.bakaroo.bingo.backend.feature.game.dto.PrizeCreditControlResponse;
import com.bakaroo.bingo.backend.feature.auth.permission.StaffPermission;
import com.bakaroo.bingo.backend.feature.user.entity.User;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class PrizeCreditControlService {
    public record LockedControl(boolean creditingEnabled) {
    }

    private final JdbcTemplate jdbc;
    private final AuditLogService auditLogService;

    public PrizeCreditControlService(JdbcTemplate jdbc, AuditLogService auditLogService) {
        this.jdbc = jdbc;
        this.auditLogService = auditLogService;
    }

    @Transactional(readOnly = true)
    public PrizeCreditControlResponse current() {
        return jdbc.queryForObject("""
                select enabled, version, updated_by_user_id, updated_at, update_reason
                from prize_settlement_control where id = 1
                """, (row, index) -> response(row.getBoolean("enabled"), row.getLong("version"),
                nullableLong(row.getObject("updated_by_user_id")),
                row.getTimestamp("updated_at").toInstant(), row.getString("update_reason")));
    }

    @Transactional
    public PrizeCreditControlResponse update(User actor, PrizeCreditControlRequest request) {
        if (actor == null || !actor.isActive()
                || !actor.hasStaffPermission(StaffPermission.FINANCE_PRIZE_CREDIT_CONTROL)) {
            throw new AccessDeniedException("An active staff account with prize-credit-control permission is required");
        }
        PrizeCreditControlResponse current = jdbc.queryForObject("""
                select enabled, version, updated_by_user_id, updated_at, update_reason
                from prize_settlement_control where id = 1 for update
                """, (row, index) -> response(row.getBoolean("enabled"), row.getLong("version"),
                nullableLong(row.getObject("updated_by_user_id")),
                row.getTimestamp("updated_at").toInstant(), row.getString("update_reason")));
        if (current.creditingEnabled() == request.creditingEnabled()) {
            return current;
        }
        Instant now = Instant.now().truncatedTo(ChronoUnit.MICROS);
        jdbc.update("""
                update prize_settlement_control
                set enabled = ?, version = version + 1, updated_by_user_id = ?, updated_at = ?, update_reason = ?
                where id = 1
                """, request.creditingEnabled(), actor.getId(), Timestamp.from(now), request.reason().trim());
        auditLogService.record(actor, "UPDATE_PRIZE_CREDIT_CONTROL", "PRIZE_CREDIT_CONTROL", 1L,
                request.reason().trim(), null, Map.of(
                        "creditingEnabled", request.creditingEnabled(),
                        "previousCreditingEnabled", current.creditingEnabled(),
                        "version", current.version() + 1));
        return new PrizeCreditControlResponse(request.creditingEnabled(), current.version() + 1, actor.getId(), now,
                request.reason().trim());
    }

    @Transactional
    public LockedControl lockCurrent() {
        return jdbc.queryForObject(
                "select enabled from prize_settlement_control where id = 1 for update",
                (row, index) -> new LockedControl(row.getBoolean("enabled")));
    }

    @Transactional(readOnly = true)
    public boolean isEnabled() {
        Boolean enabled = jdbc.queryForObject(
                "select enabled from prize_settlement_control where id = 1", Boolean.class);
        return Boolean.TRUE.equals(enabled);
    }

    private static PrizeCreditControlResponse response(boolean creditingEnabled, long version, Long updatedBy,
            Instant updatedAt, String reason) {
        return new PrizeCreditControlResponse(creditingEnabled, version, updatedBy, updatedAt, reason);
    }

    private static Long nullableLong(Object value) {
        return value == null ? null : ((Number) value).longValue();
    }
}
