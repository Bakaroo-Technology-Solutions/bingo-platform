package com.bakaroo.bingo.batch.management;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

@Repository
public class BatchScheduleRepository {

    private static final RowMapper<BatchJobSchedule> SCHEDULE_ROW_MAPPER = (resultSet, rowNumber) ->
            new BatchJobSchedule(
                    resultSet.getString("job_name"),
                    resultSet.getLong("interval_seconds"),
                    resultSet.getString("time_zone"),
                    resultSet.getBoolean("enabled"),
                    toInstant(resultSet.getTimestamp("next_run_at")),
                    toInstant(resultSet.getTimestamp("active_scheduled_at")),
                    toInstant(resultSet.getTimestamp("active_execution_at")),
                    nullableLong(resultSet.getLong("active_execution_id"), resultSet.wasNull()));

    private final JdbcTemplate jdbcTemplate;

    public BatchScheduleRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public List<BatchJobSchedule> findAll() {
        return jdbcTemplate.query(
                "SELECT * FROM bingo_batch_job_schedule ORDER BY job_name",
                SCHEDULE_ROW_MAPPER);
    }

    public BatchJobSchedule find(String jobName) {
        try {
            return jdbcTemplate.queryForObject(
                    "SELECT * FROM bingo_batch_job_schedule WHERE job_name = ?",
                    SCHEDULE_ROW_MAPPER,
                    jobName);
        } catch (EmptyResultDataAccessException exception) {
            throw new IllegalArgumentException("No schedule is configured for this job", exception);
        }
    }

    @Transactional
    public Optional<BatchJobSchedule> prepareOrFindActiveRun(String jobName, Instant now) {
        BatchJobSchedule schedule = jdbcTemplate.queryForObject(
                "SELECT * FROM bingo_batch_job_schedule WHERE job_name = ? FOR UPDATE",
                SCHEDULE_ROW_MAPPER,
                jobName);
        if (schedule == null) {
            throw new IllegalArgumentException("No schedule is configured for this job");
        }
        if (schedule.hasActiveRun()) {
            return Optional.of(schedule);
        }
        if (!schedule.enabled() || schedule.nextRunAt().isAfter(now)) {
            return Optional.empty();
        }
        jdbcTemplate.update(
                """
                UPDATE bingo_batch_job_schedule
                SET active_scheduled_at = next_run_at,
                    active_execution_at = ?,
                    active_execution_id = NULL,
                    updated_at = UTC_TIMESTAMP(3),
                    version = version + 1
                WHERE job_name = ?
                """,
                Timestamp.from(now),
                jobName);
        return Optional.of(find(jobName));
    }

    public void recordExecution(String jobName, Instant scheduledAt, long executionId) {
        jdbcTemplate.update(
                """
                UPDATE bingo_batch_job_schedule
                SET active_execution_id = ?, updated_at = UTC_TIMESTAMP(3)
                WHERE job_name = ? AND active_scheduled_at = ?
                    AND (active_execution_id IS NULL OR active_execution_id = ?)
                """,
                executionId,
                jobName,
                Timestamp.from(scheduledAt),
                executionId);
    }

    public void finishRun(String jobName, Instant scheduledAt) {
        jdbcTemplate.update(
                """
                UPDATE bingo_batch_job_schedule
                SET next_run_at = DATE_ADD(UTC_TIMESTAMP(3), INTERVAL interval_seconds SECOND),
                    active_scheduled_at = NULL,
                    active_execution_at = NULL,
                    active_execution_id = NULL,
                    updated_at = UTC_TIMESTAMP(3),
                    version = version + 1
                WHERE job_name = ? AND active_scheduled_at = ?
                """,
                jobName,
                Timestamp.from(scheduledAt));
    }

    @Transactional
    public BatchJobSchedule updateSchedule(String jobName, long intervalSeconds, String timeZone) {
        BatchJobSchedule previous = lockSchedule(jobName);
        jdbcTemplate.update(
                """
                UPDATE bingo_batch_job_schedule
                SET interval_seconds = ?, time_zone = ?,
                    next_run_at = DATE_ADD(UTC_TIMESTAMP(3), INTERVAL ? SECOND),
                    updated_at = UTC_TIMESTAMP(3), version = version + 1
                WHERE job_name = ?
                """,
                intervalSeconds,
                timeZone,
                intervalSeconds,
                jobName);
        return previous;
    }

    @Transactional
    public BatchJobSchedule updateEnabled(String jobName, boolean enabled) {
        BatchJobSchedule previous = lockSchedule(jobName);
        if (previous.enabled() == enabled) {
            return previous;
        }
        if (enabled) {
            jdbcTemplate.update(
                    """
                    UPDATE bingo_batch_job_schedule
                    SET enabled = TRUE,
                        next_run_at = DATE_ADD(UTC_TIMESTAMP(3), INTERVAL interval_seconds SECOND),
                        updated_at = UTC_TIMESTAMP(3), version = version + 1
                    WHERE job_name = ?
                    """,
                    jobName);
        } else {
            jdbcTemplate.update(
                    """
                    UPDATE bingo_batch_job_schedule
                    SET enabled = FALSE, updated_at = UTC_TIMESTAMP(3), version = version + 1
                    WHERE job_name = ?
                    """,
                    jobName);
        }
        return previous;
    }

    private BatchJobSchedule lockSchedule(String jobName) {
        BatchJobSchedule schedule = jdbcTemplate.queryForObject(
                "SELECT * FROM bingo_batch_job_schedule WHERE job_name = ? FOR UPDATE",
                SCHEDULE_ROW_MAPPER,
                jobName);
        if (schedule == null) {
            throw new IllegalArgumentException("No schedule is configured for this job");
        }
        return schedule;
    }

    private static Instant toInstant(Timestamp timestamp) {
        return timestamp == null ? null : timestamp.toInstant();
    }

    private static Long nullableLong(long value, boolean wasNull) {
        return wasNull ? null : value;
    }
}
