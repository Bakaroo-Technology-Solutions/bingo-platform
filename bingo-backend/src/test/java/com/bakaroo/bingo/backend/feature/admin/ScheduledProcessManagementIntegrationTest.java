package com.bakaroo.bingo.backend.feature.admin;

import com.bakaroo.bingo.backend.feature.user.entity.UserIdentityType;

import com.bakaroo.bingo.backend.feature.auth.permission.StaffRoleTemplate;

import static org.assertj.core.api.Assertions.assertThat;

import com.bakaroo.bingo.backend.MySqlIntegrationTest;
import com.bakaroo.bingo.backend.feature.admin.service.ScheduledProcessControlService;
import com.bakaroo.bingo.backend.feature.reporting.service.ReportManagementService;
import com.bakaroo.bingo.backend.feature.reporting.service.ReportSchedulingJobs;
import com.bakaroo.bingo.backend.feature.user.entity.AccountStatus;
import com.bakaroo.bingo.backend.feature.user.entity.User;
import com.bakaroo.bingo.backend.feature.user.entity.UserRole;
import com.bakaroo.bingo.backend.feature.user.repository.UserRepository;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import java.time.Instant;
import java.sql.Timestamp;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest(properties = {
        "spring.task.scheduling.enabled=true",
        "app.reporting.schedules-enabled=true",
        "app.reporting.poll-delay=86400000",
        "app.reporting.initial-delay=86400000",
        "app.reporting.cleanup-delay=86400000"
})
@ActiveProfiles("test")
@Transactional
class ScheduledProcessManagementIntegrationTest extends MySqlIntegrationTest {
    @Autowired private ScheduledProcessControlService controls;
    @Autowired private UserRepository users;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private ReportManagementService reports;
    @Autowired private ReportSchedulingJobs reportJobs;
    @PersistenceContext private EntityManager entityManager;

    @Test
    void persistsAuditedMaintenanceControlChangesAndSkipsNoOpUpdates() {
        User admin = users.saveAndFlush(User.create(
                "2519" + UUID.randomUUID().toString().replace("-", "").substring(0, 9),
                "Scheduled process admin", "unused", AccountStatus.ACTIVE,                UserIdentityType.STAFF,
                Set.of(), Instant.now()));
        var current = controls.current();
        boolean nextEnabled = !current.enabled();

        var updated = controls.setEnabled(admin,
                ScheduledProcessControlService.REPORT_ARTIFACT_CLEANUP, nextEnabled, "Maintenance window");
        entityManager.flush();
        long auditRowsAfterChange = jdbc.queryForObject("""
                select count(*) from audit_log_entries
                where actor_user_id=? and action='UPDATE_SCHEDULED_PROCESS_CONTROL'
                  and target_type='SCHEDULED_PROCESS' and reason='Maintenance window'
                """, Long.class, admin.getId());
        var unchanged = controls.setEnabled(admin,
                ScheduledProcessControlService.REPORT_ARTIFACT_CLEANUP, nextEnabled, "Repeat request");
        entityManager.flush();

        assertThat(updated.enabled()).isEqualTo(nextEnabled);
        assertThat(updated.version()).isEqualTo(current.version() + 1);
        assertThat(unchanged.version()).isEqualTo(updated.version());
        assertThat(jdbc.queryForObject("""
                select enabled from scheduled_process_controls where process_key=?
                """, Boolean.class, ScheduledProcessControlService.REPORT_ARTIFACT_CLEANUP))
                .isEqualTo(nextEnabled);
        assertThat(auditRowsAfterChange).isEqualTo(1);
        assertThat(jdbc.queryForObject("""
                select count(*) from audit_log_entries
                where actor_user_id=? and action='UPDATE_SCHEDULED_PROCESS_CONTROL'
                  and target_type='SCHEDULED_PROCESS'
                """, Long.class, admin.getId())).isEqualTo(1);
    }

    @Test
    void disabledCleanupPreservesArtifactsAndReenabledCleanupProcessesThem() {
        User admin = createAdmin();
        String scheduleId = insertSchedule(admin);
        String executionId = UUID.randomUUID().toString();
        jdbc.update("""
                insert into scheduled_report_executions(
                    id,schedule_id,report_id,execution_source,status,scheduled_for,reporting_timezone,
                    configuration_snapshot_json,format_snapshot,visible_columns_snapshot_json,
                    generated_file_content,file_expires_at,created_at)
                values(?,?,'test-report','SCHEDULED','COMPLETED',?,'UTC',cast('{}' as json),'CSV',
                    cast('[]' as json),?, ?, ?)
                """, executionId, scheduleId, Timestamp.from(Instant.now().minusSeconds(3600)),
                new byte[] { 1, 2, 3 }, Timestamp.from(Instant.now().minusSeconds(60)),
                Timestamp.from(Instant.now().minusSeconds(7200)));

        controls.setEnabled(admin, ScheduledProcessControlService.REPORT_ARTIFACT_CLEANUP, false,
                "Pause during verification");
        reportJobs.expireArtifacts();
        assertThat(jdbc.queryForObject(
                "select status from scheduled_report_executions where id=?", String.class, executionId))
                .isEqualTo("COMPLETED");
        assertThat(jdbc.queryForObject(
                "select generated_file_content is not null from scheduled_report_executions where id=?",
                Boolean.class, executionId)).isTrue();

        controls.setEnabled(admin, ScheduledProcessControlService.REPORT_ARTIFACT_CLEANUP, true,
                "Resume after verification");
        reportJobs.expireArtifacts();
        assertThat(jdbc.queryForObject(
                "select status from scheduled_report_executions where id=?", String.class, executionId))
                .isEqualTo("EXPIRED");
        assertThat(jdbc.queryForObject(
                "select generated_file_content is null from scheduled_report_executions where id=?",
                Boolean.class, executionId)).isTrue();
    }

    @Test
    void recoversAnInterruptedReportExecutionForRetryAfterRestart() {
        User admin = createAdmin();
        String scheduleId = insertSchedule(admin);
        String executionId = UUID.randomUUID().toString();
        Instant staleStart = Instant.now().minusSeconds(3600);
        jdbc.update("""
                insert into scheduled_report_executions(
                    id,schedule_id,report_id,execution_source,status,scheduled_for,started_at,
                    reporting_timezone,configuration_snapshot_json,format_snapshot,
                    visible_columns_snapshot_json,created_at)
                values(?,?,'test-report','SCHEDULED','RUNNING',? ,?,'UTC',
                    cast('{}' as json),'CSV',cast('[]' as json),?)
                """, executionId, scheduleId, Timestamp.from(staleStart), Timestamp.from(staleStart),
                Timestamp.from(staleStart));

        reports.recoverRuns(Instant.now().minusSeconds(1800));

        assertThat(jdbc.queryForObject(
                "select status from scheduled_report_executions where id=?", String.class, executionId))
                .isEqualTo("PENDING");
        assertThat(jdbc.queryForObject(
                "select failure_code from scheduled_report_executions where id=?", String.class, executionId))
                .isEqualTo("INTERRUPTED");
    }

    private User createAdmin() {
        return users.saveAndFlush(User.create(
                "2519" + UUID.randomUUID().toString().replace("-", "").substring(0, 9),
                "Scheduled process admin", "unused", AccountStatus.ACTIVE,                UserIdentityType.STAFF,
                Set.of(), Instant.now()));
    }

    private String insertSchedule(User owner) {
        String scheduleId = UUID.randomUUID().toString();
        Instant now = Instant.now();
        jdbc.update("""
                insert into scheduled_report_configurations(
                    id,owner_user_id,name,report_id,configuration_json,preferred_format,frequency,
                    local_execution_time,timezone,relative_period,enabled,deleted,visible_columns_json,
                    created_at,updated_at)
                values(?,?,'Process test','test-report',cast('{}' as json),'CSV','DAILY',
                    '00:00:00','UTC','PREVIOUS_DAY',false,false,cast('[]' as json),?,?)
                """, scheduleId, owner.getId(), Timestamp.from(now), Timestamp.from(now));
        return scheduleId;
    }
}
