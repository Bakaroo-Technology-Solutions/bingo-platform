package com.bakaroo.bingo.backend.feature.admin.service;

import com.bakaroo.bingo.backend.common.exception.BadRequestException;
import com.bakaroo.bingo.backend.common.exception.NotFoundException;
import com.bakaroo.bingo.backend.feature.admin.dto.ScheduledProcessControlResponse;
import com.bakaroo.bingo.backend.feature.audit.service.AuditLogService;
import com.bakaroo.bingo.backend.feature.user.entity.User;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Map;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ScheduledProcessControlService {
    public static final String REPORT_ARTIFACT_CLEANUP = "report-artifact-cleanup";
    private final JdbcTemplate jdbc;
    private final AuditLogService audit;
    private final Environment environment;

    public ScheduledProcessControlService(JdbcTemplate jdbc, AuditLogService audit, Environment environment) {
        this.jdbc = jdbc;
        this.audit = audit;
        this.environment = environment;
    }

    @Transactional(readOnly = true)
    public ScheduledProcessControlResponse current() {
        return readCurrent(false);
    }

    @Transactional(readOnly = true)
    public boolean isEnabled(String processId) {
        requireControllable(processId);
        return readCurrent(false).enabled();
    }

    @Transactional
    public ScheduledProcessControlResponse setEnabled(User actor, String processId, boolean enabled, String reason) {
        requireControllable(processId);
        if (!environment.getProperty("spring.task.scheduling.enabled", Boolean.class, true)
                || !environment.getProperty("app.reporting.schedules-enabled", Boolean.class, true)) {
            throw new BadRequestException("SCHEDULED_PROCESS_DISABLED_BY_BACKEND_CONFIGURATION",
                    "This process is disabled by backend configuration");
        }
        if (reason == null || reason.isBlank() || reason.trim().length() > 500) {
            throw new BadRequestException("INVALID_SCHEDULE_CONTROL_REASON",
                    "A reason of 1 to 500 characters is required");
        }
        ScheduledProcessControlResponse current = readCurrent(true);
        if (current.enabled() == enabled) {
            return current;
        }
        Instant updatedAt = Instant.now().truncatedTo(ChronoUnit.MICROS);
        String normalizedReason = reason.trim();
        long version = current.version() + 1;
        jdbc.update("""
                update scheduled_process_controls
                set enabled=?,version=?,updated_by_user_id=?,updated_at=?,update_reason=?
                where process_key=?
                """, enabled, version, actor.getId(), Timestamp.from(updatedAt), normalizedReason, processId);
        audit.record(actor, "UPDATE_SCHEDULED_PROCESS_CONTROL", "SCHEDULED_PROCESS", null, normalizedReason, null,
                Map.of("processId", processId, "enabled", enabled, "previousEnabled", current.enabled(),
                        "version", version));
        return new ScheduledProcessControlResponse(processId, enabled, version, actor.getId(), updatedAt,
                normalizedReason);
    }

    private ScheduledProcessControlResponse readCurrent(boolean forUpdate) {
        String query = """
                select process_key,enabled,version,updated_by_user_id,updated_at,update_reason
                from scheduled_process_controls where process_key=?
                """ + (forUpdate ? " for update" : "");
        return jdbc.query(query, rs -> {
            if (!rs.next()) {
                throw new NotFoundException("SCHEDULED_PROCESS_CONTROL_NOT_FOUND",
                        "Scheduled process control was not initialized");
            }
            Object actor = rs.getObject("updated_by_user_id");
            return new ScheduledProcessControlResponse(rs.getString("process_key"), rs.getBoolean("enabled"),
                    rs.getLong("version"), actor == null ? null : ((Number) actor).longValue(),
                    rs.getTimestamp("updated_at").toInstant(), rs.getString("update_reason"));
        }, REPORT_ARTIFACT_CLEANUP);
    }

    private void requireControllable(String processId) {
        if (!REPORT_ARTIFACT_CLEANUP.equals(processId)) {
            throw new BadRequestException("SCHEDULED_PROCESS_NOT_CONTROLLABLE",
                    "This scheduled process cannot be controlled from the Admin UI");
        }
    }
}
