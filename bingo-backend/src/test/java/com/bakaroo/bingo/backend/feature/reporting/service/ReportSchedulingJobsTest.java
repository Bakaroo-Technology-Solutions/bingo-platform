package com.bakaroo.bingo.backend.feature.reporting.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.bakaroo.bingo.backend.feature.admin.service.ScheduledProcessControlService;
import com.bakaroo.bingo.backend.feature.admin.service.ScheduledProcessHealthRegistry;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

class ReportSchedulingJobsTest {
    @Test
    void disabledCleanupLeavesExpiredArtifactsForLaterRecovery() {
        ReportManagementService management = mock(ReportManagementService.class);
        ScheduledProcessControlService controls = mock(ScheduledProcessControlService.class);
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        ScheduledProcessHealthRegistry health = new ScheduledProcessHealthRegistry();
        ThreadPoolTaskExecutor executor = executor();
        when(controls.isEnabled(ScheduledProcessControlService.REPORT_ARTIFACT_CLEANUP)).thenReturn(false);
        when(jdbc.queryForObject(org.mockito.ArgumentMatchers.anyString(), org.mockito.ArgumentMatchers.eq(Long.class)))
                .thenReturn(4L);
        try {
            ReportSchedulingJobs jobs = new ReportSchedulingJobs(management, executor, health, controls, jdbc);
            jobs.expireArtifacts();

            verify(management, never()).expireFiles(any());
            var heartbeat = health.heartbeat("report-artifact-cleanup");
            assertThat(heartbeat.lastSucceededAt()).isNotNull();
            assertThat(heartbeat.recordsProcessed()).isZero();
            assertThat(heartbeat.backlog()).isEqualTo(4L);
        } finally {
            executor.shutdown();
        }
    }

    @Test
    void cleanupFailureIsReportedAndPropagated() {
        ReportManagementService management = mock(ReportManagementService.class);
        ScheduledProcessControlService controls = mock(ScheduledProcessControlService.class);
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        ScheduledProcessHealthRegistry health = new ScheduledProcessHealthRegistry();
        ThreadPoolTaskExecutor executor = executor();
        when(controls.isEnabled(ScheduledProcessControlService.REPORT_ARTIFACT_CLEANUP)).thenReturn(true);
        when(management.expireFiles(any())).thenThrow(new IllegalStateException("cleanup failed"));
        try {
            ReportSchedulingJobs jobs = new ReportSchedulingJobs(management, executor, health, controls, jdbc);

            assertThatThrownBy(jobs::expireArtifacts)
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessage("cleanup failed");
            assertThat(health.heartbeat("report-artifact-cleanup").consecutiveFailures()).isEqualTo(1);
            assertThat(health.heartbeat("report-artifact-cleanup").lastFailure())
                    .isEqualTo("IllegalStateException");
        } finally {
            executor.shutdown();
        }
    }

    private ThreadPoolTaskExecutor executor() {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(1);
        executor.setMaxPoolSize(1);
        executor.setQueueCapacity(1);
        executor.initialize();
        return executor;
    }
}
