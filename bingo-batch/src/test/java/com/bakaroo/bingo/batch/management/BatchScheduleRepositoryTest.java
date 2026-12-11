package com.bakaroo.bingo.batch.management;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;

class BatchScheduleRepositoryTest {

    private static final Instant NOW = Instant.parse("2026-01-01T00:00:00Z");
    private final JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
    private final BatchScheduleRepository repository = new BatchScheduleRepository(jdbcTemplate);

    @Test
    void mapsScheduleRowsForFindAndFindAll() throws Exception {
        when(jdbcTemplate.queryForObject(
                anyString(), org.mockito.ArgumentMatchers.<RowMapper<BatchJobSchedule>>any(), any(Object[].class)))
                .thenAnswer(invocation -> mapSchedule(invocation.getArgument(1)));
        when(jdbcTemplate.query(
                anyString(), org.mockito.ArgumentMatchers.<RowMapper<BatchJobSchedule>>any()))
                .thenAnswer(invocation -> List.of(mapSchedule(invocation.getArgument(1))));

        assertEquals(600, repository.find("unclaimed").intervalSeconds());
        assertEquals(NOW, repository.findAll().getFirst().nextRunAt());
    }

    @Test
    void findConvertsMissingScheduleIntoIllegalArgumentException() {
        when(jdbcTemplate.queryForObject(
                anyString(), org.mockito.ArgumentMatchers.<RowMapper<BatchJobSchedule>>any(), any(Object[].class)))
                .thenThrow(new EmptyResultDataAccessException(1));

        assertThrows(IllegalArgumentException.class, () -> repository.find("missing"));
    }

    @Test
    void preparesDueScheduleButLeavesActiveDisabledAndFutureSchedulesAlone() {
        when(jdbcTemplate.queryForObject(
                anyString(), org.mockito.ArgumentMatchers.<RowMapper<BatchJobSchedule>>any(), any(Object[].class)))
                .thenReturn(schedule(true, NOW.minusSeconds(1), NOW.minusSeconds(2), NOW, null));
        assertTrue(repository.prepareOrFindActiveRun("job", NOW).isPresent());
        verify(jdbcTemplate, never()).update(anyString(), any(Object[].class));

        when(jdbcTemplate.queryForObject(
                anyString(), org.mockito.ArgumentMatchers.<RowMapper<BatchJobSchedule>>any(), any(Object[].class)))
                .thenReturn(schedule(false, NOW, null, null, null));
        assertTrue(repository.prepareOrFindActiveRun("job", NOW).isEmpty());

        when(jdbcTemplate.queryForObject(
                anyString(), org.mockito.ArgumentMatchers.<RowMapper<BatchJobSchedule>>any(), any(Object[].class)))
                .thenReturn(schedule(true, NOW.plusSeconds(5), null, null, null));
        assertTrue(repository.prepareOrFindActiveRun("job", NOW).isEmpty());
    }

    @Test
    void dueScheduleIsReservedAndReadBack() {
        var due = schedule(true, NOW.minusSeconds(1), null, null, null);
        var reserved = schedule(true, NOW.minusSeconds(1), NOW.minusSeconds(1), NOW, null);
        when(jdbcTemplate.queryForObject(
                anyString(), org.mockito.ArgumentMatchers.<RowMapper<BatchJobSchedule>>any(), any(Object[].class)))
                .thenReturn(due, reserved);

        Optional<BatchJobSchedule> result = repository.prepareOrFindActiveRun("job", NOW);

        assertEquals(reserved, result.orElseThrow());
        verify(jdbcTemplate).update(
                org.mockito.ArgumentMatchers.contains("active_scheduled_at = next_run_at"),
                org.mockito.ArgumentMatchers.eq(Timestamp.from(NOW)),
                org.mockito.ArgumentMatchers.eq("job"));
    }

    @Test
    void mutatesScheduleStateAndAvoidsRedundantEnabledWrite() {
        var old = schedule(false, NOW, null, null, null);
        when(jdbcTemplate.queryForObject(
                anyString(), org.mockito.ArgumentMatchers.<RowMapper<BatchJobSchedule>>any(), any(Object[].class)))
                .thenReturn(old);

        assertEquals(old, repository.updateSchedule("job", 900, "UTC"));
        assertFalse(repository.updateEnabled("job", false).enabled());
        assertFalse(repository.updateEnabled("job", true).enabled());
        verify(jdbcTemplate).update(
                org.mockito.ArgumentMatchers.contains("SET enabled = TRUE"),
                org.mockito.ArgumentMatchers.eq("job"));

        repository.recordExecution("job", NOW, 41L);
        repository.finishRun("job", NOW);
        verify(jdbcTemplate).update(
                org.mockito.ArgumentMatchers.contains("SET active_execution_id = ?"),
                org.mockito.ArgumentMatchers.eq(41L),
                org.mockito.ArgumentMatchers.eq("job"),
                org.mockito.ArgumentMatchers.eq(Timestamp.from(NOW)),
                org.mockito.ArgumentMatchers.eq(41L));
    }

    private static BatchJobSchedule schedule(
            boolean enabled, Instant nextRun, Instant activeScheduled, Instant activeExecution, Long executionId) {
        return new BatchJobSchedule("job", 600, "UTC", enabled, nextRun, activeScheduled, activeExecution, executionId);
    }

    private static BatchJobSchedule mapSchedule(RowMapper<BatchJobSchedule> mapper) throws Exception {
        var row = mock(java.sql.ResultSet.class);
        when(row.getString("job_name")).thenReturn("job");
        when(row.getLong("interval_seconds")).thenReturn(600L);
        when(row.getString("time_zone")).thenReturn("UTC");
        when(row.getBoolean("enabled")).thenReturn(true);
        when(row.getTimestamp("next_run_at")).thenReturn(Timestamp.from(NOW));
        when(row.getTimestamp("active_scheduled_at")).thenReturn(null);
        when(row.getTimestamp("active_execution_at")).thenReturn(null);
        when(row.getLong("active_execution_id")).thenReturn(0L);
        when(row.wasNull()).thenReturn(true);
        return mapper.mapRow(row, 0);
    }
}
