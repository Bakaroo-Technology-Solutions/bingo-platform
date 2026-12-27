package com.bakaroo.bingo.backend.feature.wallet.service;

import com.bakaroo.bingo.backend.common.exception.ConflictException;
import com.bakaroo.bingo.backend.feature.audit.service.AuditLogService;
import com.bakaroo.bingo.backend.feature.auth.permission.StaffPermission;
import com.bakaroo.bingo.backend.feature.user.entity.User;
import com.bakaroo.bingo.backend.feature.wallet.dto.DepositAutomationControlRequest;
import com.bakaroo.bingo.backend.feature.wallet.dto.DepositAutomationControlResponse;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class DepositAutomationControlService {
    private final JdbcTemplate jdbc;
    private final AuditLogService auditLogService;

    public DepositAutomationControlService(JdbcTemplate jdbc, AuditLogService auditLogService) {
        this.jdbc = jdbc;
        this.auditLogService = auditLogService;
    }

    @Transactional(readOnly = true)
    public DepositAutomationControlResponse current() {
        return jdbc.queryForObject("""
                select paused, version, updated_by_user_id, updated_at, update_reason
                from deposit_automation_control where id=1
                """, (rs, row) -> response(rs.getBoolean("paused"), rs.getLong("version"),
                nullableLong(rs.getObject("updated_by_user_id")), rs.getTimestamp("updated_at").toInstant(),
                rs.getString("update_reason")));
    }

    @Transactional
    public DepositAutomationControlResponse update(User actor, DepositAutomationControlRequest request) {
        if (actor == null || !actor.isActive()
                || !actor.hasStaffPermission(StaffPermission.FINANCE_DEPOSIT_POLICY_MANAGE)) {
            throw new ConflictException("DEPOSIT_AUTOMATION_ADMIN_REQUIRED",
                    "An active staff account with deposit-policy permission is required");
        }
        DepositAutomationControlResponse current = jdbc.queryForObject("""
                select paused, version, updated_by_user_id, updated_at, update_reason
                from deposit_automation_control where id=1 for update
                """, (rs, row) -> response(rs.getBoolean("paused"), rs.getLong("version"),
                nullableLong(rs.getObject("updated_by_user_id")), rs.getTimestamp("updated_at").toInstant(),
                rs.getString("update_reason")));
        boolean paused = request.paused();
        if (current.paused() == paused) {
            return current;
        }
        Instant now = Instant.now().truncatedTo(ChronoUnit.MICROS);
        long version = current.version() + 1;
        String reason = request.reason().trim();
        jdbc.update("""
                update deposit_automation_control
                set paused=?, version=?, updated_by_user_id=?, updated_at=?, update_reason=?
                where id=1
                """, paused, version, actor.getId(), Timestamp.from(now), reason);
        auditLogService.record(actor, "UPDATE_DEPOSIT_AUTOMATION_CONTROL", "DEPOSIT_AUTOMATION_CONTROL", 1L,
                reason, null, Map.of("paused", paused, "previouslyPaused", current.paused(),
                        "version", version, "automaticApprovalAvailable", false));
        return response(paused, version, actor.getId(), now, reason);
    }

    private DepositAutomationControlResponse response(
            boolean paused, long version, Long updatedBy, Instant updatedAt, String reason) {
        return new DepositAutomationControlResponse(paused, false, version, updatedBy, updatedAt, reason);
    }

    private Long nullableLong(Object value) {
        return value == null ? null : ((Number) value).longValue();
    }
}
