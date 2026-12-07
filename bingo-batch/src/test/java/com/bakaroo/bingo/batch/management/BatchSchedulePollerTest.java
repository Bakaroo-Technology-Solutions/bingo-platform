package com.bakaroo.bingo.batch.management;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.batch.core.BatchStatus;
import org.springframework.batch.core.job.Job;
import org.springframework.batch.core.job.JobExecution;
import org.springframework.batch.core.job.parameters.JobParameters;
import org.springframework.batch.core.launch.JobOperator;
import org.springframework.batch.core.repository.JobRepository;

@ExtendWith(MockitoExtension.class)
class BatchSchedulePollerTest {

    private static final Instant NOW = Instant.parse("2026-01-01T00:00:00Z");

    @Mock
    private BatchScheduleRepository schedules;
    @Mock
    private JobRepository jobRepository;
    @Mock
    private JobOperator jobOperator;

    private Job job;
    private BatchSchedulePoller poller;

    @BeforeEach
    void setUp() {
        job = mock(Job.class);
        poller = new BatchSchedulePoller(
                schedules,
                jobRepository,
                jobOperator,
                Map.of(BatchJobDefinition.UNCLAIMED_WIN_REPORT, job),
                Clock.fixed(NOW, ZoneOffset.UTC));
        when(schedules.prepareOrFindActiveRun(anyString(), eq(NOW))).thenReturn(Optional.empty());
    }

    @Test
    void launchesDueScheduleAndRecordsAcceptedExecution() throws Exception {
        var due = activeRun(null);
        when(schedules.prepareOrFindActiveRun(BatchJobDefinition.UNCLAIMED_WIN_REPORT, NOW))
                .thenReturn(Optional.of(due));
        when(jobRepository.getLastJobExecution(eq(BatchJobDefinition.UNCLAIMED_WIN_REPORT), any(JobParameters.class)))
                .thenReturn(null);
        var execution = mock(JobExecution.class);
        when(execution.getId()).thenReturn(51L);
        when(jobOperator.run(eq(job), any(JobParameters.class))).thenReturn(execution);

        poller.poll();

        verify(schedules).recordExecution(
                BatchJobDefinition.UNCLAIMED_WIN_REPORT, due.activeScheduledAt(), 51L);
    }

    @Test
    void runningPreviousExecutionIsRecordedWithoutLaunchingAgain() throws Exception {
        var due = activeRun(41L);
        when(schedules.prepareOrFindActiveRun(BatchJobDefinition.UNCLAIMED_WIN_REPORT, NOW))
                .thenReturn(Optional.of(due));
        var previous = mock(JobExecution.class);
        when(previous.getStatus()).thenReturn(BatchStatus.STARTED);
        when(jobRepository.getJobExecution(41L)).thenReturn(previous);

        poller.poll();

        verify(schedules).recordExecution(
                BatchJobDefinition.UNCLAIMED_WIN_REPORT, due.activeScheduledAt(), previous.getId());
        verify(jobOperator, never()).run(any(), any(JobParameters.class));
    }

    @Test
    void completedAndAbandonedPreviousExecutionsFinishTheirSchedule() {
        for (var status : new BatchStatus[] {BatchStatus.COMPLETED, BatchStatus.ABANDONED}) {
            var due = activeRun(42L);
            when(schedules.prepareOrFindActiveRun(BatchJobDefinition.UNCLAIMED_WIN_REPORT, NOW))
                    .thenReturn(Optional.of(due));
            var previous = mock(JobExecution.class);
            when(previous.getStatus()).thenReturn(status);
            when(jobRepository.getJobExecution(42L)).thenReturn(previous);

            poller.poll();
        }
        verify(schedules, times(2))
                .finishRun(BatchJobDefinition.UNCLAIMED_WIN_REPORT, NOW.minusSeconds(600));
    }

    @Test
    void adoptsRunningExecutionWhenLauncherReportsAnAlreadyRunningJob() throws Exception {
        var due = activeRun(null);
        when(schedules.prepareOrFindActiveRun(BatchJobDefinition.UNCLAIMED_WIN_REPORT, NOW))
                .thenReturn(Optional.of(due));
        when(jobOperator.run(eq(job), any(JobParameters.class)))
                .thenThrow(mock(org.springframework.batch.core.launch.JobExecutionAlreadyRunningException.class));
        var running = mock(JobExecution.class);
        when(running.getId()).thenReturn(77L);
        when(jobRepository.getLastJobExecution(eq(BatchJobDefinition.UNCLAIMED_WIN_REPORT), any(JobParameters.class)))
                .thenReturn(null, running);

        poller.poll();

        verify(schedules).recordExecution(
                BatchJobDefinition.UNCLAIMED_WIN_REPORT, due.activeScheduledAt(), 77L);
    }

    @Test
    void invalidActiveRunAndMissingJobAreContainedByThePollLoop() throws Exception {
        var incomplete = new BatchJobSchedule(
                BatchJobDefinition.UNCLAIMED_WIN_REPORT,
                600,
                "UTC",
                true,
                NOW,
                NOW,
                null,
                null);
        when(schedules.prepareOrFindActiveRun(BatchJobDefinition.UNCLAIMED_WIN_REPORT, NOW))
                .thenReturn(Optional.of(incomplete));

        poller.poll();

        verify(jobOperator, never()).run(any(), any(JobParameters.class));
    }

    private static BatchJobSchedule activeRun(Long executionId) {
        return new BatchJobSchedule(
                BatchJobDefinition.UNCLAIMED_WIN_REPORT,
                600,
                "UTC",
                true,
                NOW,
                NOW.minusSeconds(600),
                NOW,
                executionId);
    }
}
