package com.bakaroo.bingo.batch.management;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.bakaroo.bingo.batch.api.BatchApiDtos.ScheduleUpdateRequest;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentMatchers;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.batch.core.job.Job;
import org.springframework.batch.core.launch.JobLauncher;
import org.springframework.batch.core.repository.explore.JobExplorer;
import org.springframework.jdbc.core.JdbcTemplate;

@ExtendWith(MockitoExtension.class)
class BatchJobManagementServiceTest {

    @Mock
    private JobExplorer jobExplorer;
    @Mock
    private JobLauncher jobLauncher;
    @Mock
    private BatchScheduleRepository schedules;
    @Mock
    private BatchActionRequestRepository actionRequests;
    @Mock
    private JdbcTemplate jdbcTemplate;

    private BatchJobManagementService service;

    @BeforeEach
    void setUp() {
        service = new BatchJobManagementService(
                Map.of(BatchJobDefinition.UNCLAIMED_WIN_REPORT, mock(Job.class)),
                jobExplorer,
                jobLauncher,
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
