package com.bakaroo.bingo.batch.management;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;

import com.bakaroo.bingo.batch.api.BatchApiDtos.JobExecutionSummaryResponse;
import com.bakaroo.bingo.batch.api.BatchApiDtos.ScheduleUpdateRequest;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentMatchers;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.batch.core.BatchStatus;
import org.springframework.batch.core.job.Job;
import org.springframework.batch.core.job.JobExecution;
import org.springframework.batch.core.job.JobInstance;
import org.springframework.batch.core.launch.JobOperator;
import org.springframework.batch.core.job.parameters.JobParametersBuilder;
import org.springframework.batch.core.repository.JobRepository;
import org.springframework.batch.core.step.StepExecution;
import org.springframework.batch.infrastructure.item.ExecutionContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.http.HttpStatus;

@ExtendWith(MockitoExtension.class)
class BatchJobManagementServiceTest {

    @Mock
    private JobRepository jobRepository;
    @Mock
    private JobOperator jobOperator;
    @Mock
    private BatchScheduleRepository schedules;
    @Mock
    private BatchActionRequestRepository actionRequests;
    @Mock
    private JdbcTemplate jdbcTemplate;

    private Job job;
    private BatchJobManagementService service;

    @BeforeEach
    void setUp() {
        job = mock(Job.class);
        service = new BatchJobManagementService(
                Map.of(
                        BatchJobDefinition.LIVE_DRAW_SWEEP, job,
                        BatchJobDefinition.UNCLAIMED_WIN_REPORT, job),
                jobRepository,
                jobOperator,
                schedules,
                actionRequests,
                jdbcTemplate,
                Clock.fixed(Instant.parse("2026-01-01T00:00:00Z"), ZoneOffset.UTC));
    }

    @Test
    void repeatingCompletedScheduleChangeDoesNotRescheduleTheJob() {
        String requestId = UUID.randomUUID().toString();
        BatchJobSchedule current = schedule(600, true);
        when(schedules.find(BatchJobDefinition.UNCLAIMED_WIN_REPORT)).thenReturn(current);
        when(actionRequests.getOrCreate(
                ArgumentMatchers.eq(requestId),
                ArgumentMatchers.eq(BatchJobDefinition.UNCLAIMED_WIN_REPORT),
                ArgumentMatchers.eq("SCHEDULE"),
                ArgumentMatchers.isNull(),
                ArgumentMatchers.eq(Instant.parse("2026-01-01T00:00:00Z")),
                ArgumentMatchers.anyString()))
                .thenReturn(new BatchActionRequestRepository.ActionRequest(
                        requestId,
                        BatchJobDefinition.UNCLAIMED_WIN_REPORT,
                        "SCHEDULE",
                        null,
                        null,
                        Instant.parse("2026-01-01T00:00:00Z"),
                        "COMPLETED",
                        "payload-hash"));

        var result = service.updateSchedule(
                BatchJobDefinition.UNCLAIMED_WIN_REPORT,
                new ScheduleUpdateRequest(600, "UTC", requestId));

        assertEquals(600, result.intervalSeconds());
        assertEquals(current.nextRunAt(), result.nextScheduledRun());
        verify(schedules, never()).updateSchedule(
                BatchJobDefinition.UNCLAIMED_WIN_REPORT,
                600,
                "UTC");
    }

    @Test
    void timezoneDependentSchedulesAreRejectedBeforePersistence() {
        String requestId = UUID.randomUUID().toString();

        assertThrows(
                BatchManagementException.class,
                () -> service.updateSchedule(
                        BatchJobDefinition.UNCLAIMED_WIN_REPORT,
                        new ScheduleUpdateRequest(600, "Africa/Addis_Ababa", requestId)));

        verify(actionRequests, never()).getOrCreate(
                ArgumentMatchers.anyString(),
                ArgumentMatchers.anyString(),
                ArgumentMatchers.anyString(),
                ArgumentMatchers.isNull(),
                ArgumentMatchers.any(Instant.class),
                ArgumentMatchers.anyString());
    }

    @Test
    void listsJobsAndSummarizesSchedulesWithoutExecutionHistory() {
        when(schedules.find(anyString())).thenAnswer(invocation ->
                schedule(600, true));

        var jobs = service.listJobs();

        assertEquals(2, jobs.size());
        assertEquals("NEVER", jobs.getFirst().lastExecutionStatus());
        assertEquals(600, jobs.getFirst().intervalSeconds());
        assertEquals(Instant.parse("2026-01-01T00:10:00Z"), jobs.getFirst().nextScheduledRun());
        assertTrue(jobs.getFirst().canRunNow());
    }

    @Test
    void rejectsUnknownJobsAndUnregisteredJobsAsNotFound() {
        var unknown = assertThrows(
                BatchManagementException.class,
                () -> service.job("missingJob"));
        assertEquals(HttpStatus.NOT_FOUND, unknown.status());

        var unregistered = new BatchJobManagementService(
                Map.of(),
                jobRepository,
                jobOperator,
                schedules,
                actionRequests,
                jdbcTemplate,
                Clock.fixed(Instant.parse("2026-01-01T00:00:00Z"), ZoneOffset.UTC));
        var missing = assertThrows(
                BatchManagementException.class,
                () -> unregistered.job(BatchJobDefinition.UNCLAIMED_WIN_REPORT));
        assertEquals("BATCH_JOB_NOT_FOUND", missing.code());
    }

    @Test
    void executionPageMapsRowsAndClampsTheRequestedSize() throws Exception {
        when(jdbcTemplate.queryForObject(anyString(), eq(Long.class), eq(BatchJobDefinition.UNCLAIMED_WIN_REPORT)))
                .thenReturn(21L);
        when(jdbcTemplate.query(
                anyString(),
                ArgumentMatchers.<RowMapper<JobExecutionSummaryResponse>>any(),
                any(Object[].class)))
                .thenAnswer(invocation -> {
                    RowMapper<JobExecutionSummaryResponse> mapper = invocation.getArgument(1);
                    var row = mock(java.sql.ResultSet.class);
                    when(row.getTimestamp("START_TIME"))
                            .thenReturn(Timestamp.from(Instant.parse("2026-01-01T00:00:00Z")));
                    when(row.getTimestamp("END_TIME"))
                            .thenReturn(Timestamp.from(Instant.parse("2026-01-01T00:00:02Z")));
                    when(row.getString("STATUS")).thenReturn("FAILED");
                    when(row.getLong("JOB_EXECUTION_ID")).thenReturn(99L);
                    return List.of(mapper.mapRow(row, 0));
                });

        var page = service.executions(BatchJobDefinition.UNCLAIMED_WIN_REPORT, 0, 1000);

        assertEquals(100, page.size());
        assertEquals(21, page.totalElements());
        assertEquals(1, page.totalPages());
        assertTrue(page.first());
        assertTrue(page.last());
        assertEquals(99, page.content().getFirst().executionId());
        assertEquals(2000L, page.content().getFirst().durationMillis());
        assertEquals("Execution failed. Review step status and application logs.",
                page.content().getFirst().failureSummary());
    }

    @Test
    void executionPageRejectsInvalidPageAndUsesDefaultSize() {
        var invalid = assertThrows(
                BatchManagementException.class,
                () -> service.executions(BatchJobDefinition.UNCLAIMED_WIN_REPORT, -1, 0));
        assertEquals("INVALID_PAGE", invalid.code());
        verify(jdbcTemplate, never()).queryForObject(anyString(), eq(Long.class), any(Object[].class));
    }

    @Test
    void executionDetailMapsStepMetricsAndFailureTypes() {
        var execution = execution(101L, BatchStatus.FAILED);
        var instance = mock(JobInstance.class);
        when(instance.getJobName()).thenReturn(BatchJobDefinition.UNCLAIMED_WIN_REPORT);
        when(execution.getJobInstance()).thenReturn(instance);
        when(execution.getStartTime()).thenReturn(LocalDateTime.parse("2026-01-01T00:00:00"));
        when(execution.getEndTime()).thenReturn(LocalDateTime.parse("2026-01-01T00:00:01"));
        var step = mock(StepExecution.class);
        var context = new ExecutionContext();
        context.putInt("sessionsStarted", 3);
        when(step.getExecutionContext()).thenReturn(context);
        when(step.getId()).thenReturn(1L);
        when(step.getStepName()).thenReturn("sweep");
        when(step.getStatus()).thenReturn(BatchStatus.COMPLETED);
        when(step.getStartTime()).thenReturn(LocalDateTime.parse("2026-01-01T00:00:00"));
        when(step.getEndTime()).thenReturn(LocalDateTime.parse("2026-01-01T00:00:01"));
        when(step.getReadCount()).thenReturn(2L);
        when(step.getWriteCount()).thenReturn(3L);
        when(step.getFilterCount()).thenReturn(1L);
        when(step.getCommitCount()).thenReturn(1L);
        when(step.getRollbackCount()).thenReturn(0L);
        when(step.getSkipCount()).thenReturn(0L);
        var laterStep = mock(StepExecution.class);
        when(laterStep.getId()).thenReturn(2L);
        when(laterStep.getStepName()).thenReturn("later");
        when(laterStep.getStatus()).thenReturn(BatchStatus.COMPLETED);
        when(laterStep.getExecutionContext()).thenReturn(new ExecutionContext());
        when(execution.getStepExecutions()).thenReturn(Set.of(laterStep, step));
        when(execution.getAllFailureExceptions()).thenReturn(List.of(new IllegalArgumentException()));
        when(jobRepository.getJobExecution(101L)).thenReturn(execution);

        var detail = service.execution(BatchJobDefinition.UNCLAIMED_WIN_REPORT, 101L);

        assertEquals(101L, detail.executionId());
        assertEquals("Execution failed (IllegalArgumentException). Review application logs.", detail.failureSummary());
        assertEquals(3, detail.steps().getFirst().sessionsStarted());
        assertNull(detail.steps().getFirst().drawsAdvanced());
        assertEquals(1000L, detail.steps().getFirst().durationMillis());
    }

    @Test
    void executionDetailReturnsNotFoundForMissingOrMismatchedJob() {
        when(jobRepository.getJobExecution(5L)).thenReturn(null);
        var missing = assertThrows(
                BatchManagementException.class,
                () -> service.execution(BatchJobDefinition.UNCLAIMED_WIN_REPORT, 5L));
        assertEquals("BATCH_EXECUTION_NOT_FOUND", missing.code());

        var otherJobExecution = mock(JobExecution.class);
        var otherJobInstance = mock(JobInstance.class);
        when(otherJobInstance.getJobName()).thenReturn(BatchJobDefinition.LIVE_DRAW_SWEEP);
        when(otherJobExecution.getJobInstance()).thenReturn(otherJobInstance);
        when(jobRepository.getJobExecution(6L)).thenReturn(otherJobExecution);
        assertThrows(
                BatchManagementException.class,
                () -> service.execution(BatchJobDefinition.UNCLAIMED_WIN_REPORT, 6L));
    }

    @Test
    void previewsUtcScheduleAndRejectsUnsupportedScheduleEdits() {
        var preview = service.previewSchedule(
                BatchJobDefinition.UNCLAIMED_WIN_REPORT,
                new ScheduleUpdateRequest(600, "utc", UUID.randomUUID().toString()));

        assertEquals("PT10M", preview.schedule());
        assertEquals("UTC", preview.timeZone());
        assertEquals(Instant.parse("2026-01-01T00:10:00Z"), preview.nextScheduledRun());
        assertEquals(
                "BATCH_SCHEDULE_EDIT_DENIED",
                assertThrows(
                        BatchManagementException.class,
                        () -> service.previewSchedule(
                                BatchJobDefinition.LIVE_DRAW_SWEEP,
                                new ScheduleUpdateRequest(600, "UTC", UUID.randomUUID().toString())))
                        .code());
        assertEquals(
                "INVALID_BATCH_SCHEDULE",
                assertThrows(
                        BatchManagementException.class,
                        () -> service.previewSchedule(
                                BatchJobDefinition.UNCLAIMED_WIN_REPORT,
                                new ScheduleUpdateRequest(9, "UTC", UUID.randomUUID().toString())))
                        .code());
    }

    @Test
    void updateSchedulePersistsChangeAndCompletesRequest() {
        String requestId = UUID.randomUUID().toString();
        var previous = schedule(600, true);
        var updated = schedule(900, true);
        when(actionRequests.getOrCreate(
                eq(requestId), eq(BatchJobDefinition.UNCLAIMED_WIN_REPORT), eq("SCHEDULE"),
                isNull(), any(Instant.class), anyString()))
                .thenReturn(action(requestId, "SCHEDULE", "REQUESTED", null, null));
        when(schedules.find(BatchJobDefinition.UNCLAIMED_WIN_REPORT)).thenReturn(previous, updated);
        when(schedules.updateSchedule(BatchJobDefinition.UNCLAIMED_WIN_REPORT, 900, "UTC")).thenReturn(previous);

        var response = service.updateSchedule(
                BatchJobDefinition.UNCLAIMED_WIN_REPORT,
                new ScheduleUpdateRequest(900, "UTC", requestId));

        assertEquals(600, response.previousIntervalSeconds());
        assertEquals(900, response.intervalSeconds());
        verify(actionRequests).updateStatus(requestId, "COMPLETED");
    }

    @Test
    void updateScheduleReturnsCurrentStateForCompletedIdempotentRequest() {
        String requestId = UUID.randomUUID().toString();
        when(actionRequests.getOrCreate(
                eq(requestId), eq(BatchJobDefinition.UNCLAIMED_WIN_REPORT), eq("SCHEDULE"),
                isNull(), any(Instant.class), anyString()))
                .thenReturn(action(requestId, "SCHEDULE", "COMPLETED", null, null));
        when(schedules.find(BatchJobDefinition.UNCLAIMED_WIN_REPORT)).thenReturn(schedule(900, true));

        var response = service.updateSchedule(
                BatchJobDefinition.UNCLAIMED_WIN_REPORT,
                new ScheduleUpdateRequest(600, "UTC", requestId));

        assertEquals(900, response.intervalSeconds());
        verify(schedules, never()).updateSchedule(anyString(), any(Long.class), anyString());
    }

    @Test
    void updateEnabledIsIdempotentAndRejectsUnsupportedJobsAndInvalidIds() {
        String requestId = UUID.randomUUID().toString();
        when(actionRequests.getOrCreate(
                eq(requestId), eq(BatchJobDefinition.UNCLAIMED_WIN_REPORT), eq("PAUSE"),
                isNull(), any(Instant.class), anyString()))
                .thenReturn(action(requestId, "PAUSE", "COMPLETED", null, null));
        when(schedules.find(BatchJobDefinition.UNCLAIMED_WIN_REPORT)).thenReturn(schedule(600, false));

        var result = service.updateEnabled(BatchJobDefinition.UNCLAIMED_WIN_REPORT, false, requestId);
        assertEquals(false, result.enabled());
        verify(schedules, never()).updateEnabled(anyString(), org.mockito.ArgumentMatchers.anyBoolean());

        assertEquals(
                "INVALID_BATCH_REQUEST_ID",
                assertThrows(
                        BatchManagementException.class,
                        () -> service.updateEnabled(BatchJobDefinition.UNCLAIMED_WIN_REPORT, true, "bad"))
                        .code());
    }

    @Test
    void startsManualJobAndReturnsAcceptedExecution() throws Exception {
        String requestId = UUID.randomUUID().toString();
        var execution = execution(123L, BatchStatus.STARTING);
        when(actionRequests.getOrCreate(
                eq(requestId), eq(BatchJobDefinition.UNCLAIMED_WIN_REPORT), eq("RUN"),
                isNull(), any(Instant.class), anyString()))
                .thenReturn(action(requestId, "RUN", "REQUESTED", null, null));
        when(jobRepository.getLastJobExecution(eq(BatchJobDefinition.UNCLAIMED_WIN_REPORT), any()))
                .thenReturn(null);
        when(jobRepository.findRunningJobExecutions(BatchJobDefinition.UNCLAIMED_WIN_REPORT)).thenReturn(Set.of());
        when(jobOperator.run(eq(job), any())).thenReturn(execution);
        when(actionRequests.find(requestId)).thenReturn(Optional.of(
                action(requestId, "RUN", "STARTING", 123L, null)));

        var result = service.startJob(BatchJobDefinition.UNCLAIMED_WIN_REPORT, requestId);

        assertEquals(requestId, result.requestId());
        assertEquals(123L, result.executionId());
        assertEquals("STARTING", result.status());
        verify(actionRequests).updateExecution(requestId, 123L, "STARTING");
    }

    @Test
    void startJobReturnsExistingRequestAndRejectsConcurrentExecution() {
        String requestId = UUID.randomUUID().toString();
        when(actionRequests.getOrCreate(
                eq(requestId), eq(BatchJobDefinition.UNCLAIMED_WIN_REPORT), eq("RUN"),
                isNull(), any(Instant.class), anyString()))
                .thenReturn(action(requestId, "RUN", "STARTED", 44L, null));
        var accepted = service.startJob(BatchJobDefinition.UNCLAIMED_WIN_REPORT, requestId);
        assertEquals(44L, accepted.executionId());

        String blockedId = UUID.randomUUID().toString();
        when(actionRequests.getOrCreate(
                eq(blockedId), eq(BatchJobDefinition.UNCLAIMED_WIN_REPORT), eq("RUN"),
                isNull(), any(Instant.class), anyString()))
                .thenReturn(action(blockedId, "RUN", "REQUESTED", null, null));
        when(jobRepository.getLastJobExecution(eq(BatchJobDefinition.UNCLAIMED_WIN_REPORT), any()))
                .thenReturn(null);
        when(jobRepository.findRunningJobExecutions(BatchJobDefinition.UNCLAIMED_WIN_REPORT))
                .thenReturn(Set.of(mock(JobExecution.class)));

        assertEquals(
                "BATCH_JOB_ALREADY_RUNNING",
                assertThrows(
                        BatchManagementException.class,
                        () -> service.startJob(BatchJobDefinition.UNCLAIMED_WIN_REPORT, blockedId))
                        .code());
        verify(actionRequests).updateStatus(blockedId, "REJECTED");
    }

    @Test
    void updateEnabledPersistsRequestedState() {
        String requestId = UUID.randomUUID().toString();
        var previous = schedule(600, false);
        var updated = schedule(600, true);
        when(actionRequests.getOrCreate(
                eq(requestId), eq(BatchJobDefinition.UNCLAIMED_WIN_REPORT), eq("ENABLE"),
                isNull(), any(Instant.class), anyString()))
                .thenReturn(action(requestId, "ENABLE", "REQUESTED", null, null));
        when(schedules.find(BatchJobDefinition.UNCLAIMED_WIN_REPORT)).thenReturn(previous, updated);
        when(schedules.updateEnabled(BatchJobDefinition.UNCLAIMED_WIN_REPORT, true)).thenReturn(previous);

        var result = service.updateEnabled(
                BatchJobDefinition.UNCLAIMED_WIN_REPORT,
                true,
                requestId);

        assertEquals(false, result.previousEnabled());
        assertEquals(true, result.enabled());
        assertEquals(updated.nextRunAt(), result.nextScheduledRun());
        verify(actionRequests).updateStatus(requestId, "COMPLETED");
    }

    @Test
    void startJobUsesAnExistingCompletedExecutionForIdempotentRequest() throws Exception {
        String requestId = UUID.randomUUID().toString();
        var existing = execution(88L, BatchStatus.COMPLETED);
        when(actionRequests.getOrCreate(
                eq(requestId), eq(BatchJobDefinition.UNCLAIMED_WIN_REPORT), eq("RUN"),
                isNull(), any(Instant.class), anyString()))
                .thenReturn(action(requestId, "RUN", "REQUESTED", null, null));
        when(jobRepository.getLastJobExecution(
                eq(BatchJobDefinition.UNCLAIMED_WIN_REPORT), any()))
                .thenReturn(existing);
        when(actionRequests.find(requestId)).thenReturn(Optional.of(
                action(requestId, "RUN", "COMPLETED", 88L, null)));

        var result = service.startJob(BatchJobDefinition.UNCLAIMED_WIN_REPORT, requestId);

        assertEquals(88L, result.executionId());
        assertEquals("COMPLETED", result.status());
        verify(jobOperator, never()).run(any(), any());
    }

    @Test
    void restartExecutionLaunchesFailedExecutionWithStableParameters() throws Exception {
        long executionId = 51L;
        String requestId = UUID.randomUUID().toString();
        JobInstance instance = mock(JobInstance.class);
        when(instance.getJobName()).thenReturn(BatchJobDefinition.UNCLAIMED_WIN_REPORT);
        JobExecution failed = executionWithStatus(BatchStatus.FAILED);
        when(failed.getJobInstance()).thenReturn(instance);
        var parameters = new JobParametersBuilder()
                .addLong("executionAt", 1234L, false)
                .toJobParameters();
        when(failed.getJobParameters()).thenReturn(parameters);
        when(jobRepository.getJobExecution(executionId)).thenReturn(failed);
        when(jobRepository.getLastJobExecution(instance)).thenReturn(null);
        when(jobRepository.findRunningJobExecutions(BatchJobDefinition.UNCLAIMED_WIN_REPORT))
                .thenReturn(Set.of());
        when(actionRequests.getOrCreate(
                eq(requestId),
                eq(BatchJobDefinition.UNCLAIMED_WIN_REPORT),
                eq("RESTART"),
                eq(executionId),
                eq(Instant.ofEpochMilli(1234L)),
                anyString()))
                .thenReturn(action(requestId, "RESTART", "REQUESTED", null, executionId));
        var restarted = execution(52L, BatchStatus.STARTING);
        when(jobOperator.run(eq(job), eq(parameters))).thenReturn(restarted);
        when(actionRequests.find(requestId)).thenReturn(Optional.of(
                action(requestId, "RESTART", "STARTING", 52L, executionId)));

        var result = service.restartExecution(executionId, requestId);

        assertEquals(52L, result.executionId());
        assertEquals("STARTING", result.status());
        verify(actionRequests).updateExecution(requestId, 52L, "STARTING");
    }

    @Test
    void restartExecutionReusesRunningExecutionAndRejectsCompletedInstance() throws Exception {
        long executionId = 61L;
        String requestId = UUID.randomUUID().toString();
        JobInstance instance = mock(JobInstance.class);
        when(instance.getJobName()).thenReturn(BatchJobDefinition.UNCLAIMED_WIN_REPORT);
        JobExecution failed = executionWithStatus(BatchStatus.STOPPED);
        when(failed.getJobInstance()).thenReturn(instance);
        when(failed.getJobParameters()).thenReturn(new JobParametersBuilder().toJobParameters());
        when(jobRepository.getJobExecution(executionId)).thenReturn(failed);
        var running = execution(62L, BatchStatus.STARTED);
        when(jobRepository.getLastJobExecution(instance)).thenReturn(running);
        when(actionRequests.getOrCreate(
                eq(requestId), eq(BatchJobDefinition.UNCLAIMED_WIN_REPORT), eq("RESTART"),
                eq(executionId), any(Instant.class), anyString()))
                .thenReturn(action(requestId, "RESTART", "REQUESTED", null, executionId));
        when(actionRequests.find(requestId)).thenReturn(Optional.of(
                action(requestId, "RESTART", "STARTED", 62L, executionId)));

        var result = service.restartExecution(executionId, requestId);

        assertEquals(62L, result.executionId());
        verify(actionRequests).updateExecution(requestId, 62L, "STARTED");
        verify(jobOperator, never()).run(any(), any());

        var completed = executionWithStatus(BatchStatus.COMPLETED);
        when(jobRepository.getLastJobExecution(instance)).thenReturn(completed);
        var conflict = assertThrows(
                BatchManagementException.class,
                () -> service.restartExecution(executionId, requestId));
        assertEquals("BATCH_EXECUTION_NOT_RESTARTABLE", conflict.code());
    }

    private static JobExecution execution(long id, BatchStatus status) {
        JobExecution execution = mock(JobExecution.class);
        when(execution.getId()).thenReturn(id);
        when(execution.getStatus()).thenReturn(status);
        return execution;
    }

    private static JobExecution executionWithStatus(BatchStatus status) {
        JobExecution execution = mock(JobExecution.class);
        when(execution.getStatus()).thenReturn(status);
        return execution;
    }

    private static BatchActionRequestRepository.ActionRequest action(
            String requestId, String name, String status, Long executionId, Long targetExecutionId) {
        return new BatchActionRequestRepository.ActionRequest(
                requestId,
                BatchJobDefinition.UNCLAIMED_WIN_REPORT,
                name,
                targetExecutionId,
                executionId,
                Instant.parse("2026-01-01T00:00:00Z"),
                status,
                "payload-hash");
    }

    private static BatchJobSchedule schedule(long intervalSeconds, boolean enabled) {
        return new BatchJobSchedule(
                BatchJobDefinition.UNCLAIMED_WIN_REPORT,
                intervalSeconds,
                "UTC",
                enabled,
                Instant.parse("2026-01-01T00:10:00Z"),
                null,
                null,
                null);
    }
}
