package com.bakaroo.bingo.backend.feature.game.service;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

/** Stores only sanitized, actionable automatic-claim sweep failures. */
@Service
public class AutomaticClaimSweepFailureStore {
    public static final int PERSISTENT_FAILURE_THRESHOLD = 3;
    private static final int MAX_FAILURES = 20;

    private final JdbcTemplate jdbc;

    public AutomaticClaimSweepFailureStore(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public int recordFailure(long sessionId, Integer drawSequence, Long eligibleClaimsAwaitingCreation,
            String errorCode, String description, long durationMillis) {
        jdbc.update("""
                insert into bingo_automatic_claim_sweep_failures (
                    session_id, consecutive_failures, first_failed_at, last_failed_at, last_draw_sequence,
                    eligible_claims_awaiting_creation, error_code, error_description, last_duration_millis,
                    resolved_at, updated_at)
                values (?, 1, utc_timestamp(6), utc_timestamp(6), ?, ?, ?, ?, ?, null, utc_timestamp(6))
                on duplicate key update
                    consecutive_failures = if(resolved_at is null, consecutive_failures + 1, 1),
                    first_failed_at = if(resolved_at is null, first_failed_at, utc_timestamp(6)),
                    last_failed_at = utc_timestamp(6),
                    last_draw_sequence = values(last_draw_sequence),
                    eligible_claims_awaiting_creation = values(eligible_claims_awaiting_creation),
                    error_code = values(error_code),
                    error_description = values(error_description),
                    last_duration_millis = values(last_duration_millis),
                    resolved_at = null,
                    updated_at = utc_timestamp(6)
                """, sessionId, drawSequence, eligibleClaimsAwaitingCreation, errorCode,
                description, Math.max(0, durationMillis));
        return jdbc.queryForObject("""
                select consecutive_failures from bingo_automatic_claim_sweep_failures where session_id = ?
                """, Integer.class, sessionId);
    }

    public void recordSuccess(long sessionId) {
        jdbc.update("""
                update bingo_automatic_claim_sweep_failures
                set consecutive_failures = 0, resolved_at = utc_timestamp(6), updated_at = utc_timestamp(6)
                where session_id = ? and resolved_at is null
                """, sessionId);
    }

    public Snapshot snapshot() {
        Summary summary = jdbc.queryForObject("""
                select
                    (select count(*) from bingo_automatic_claim_sweep_failures where resolved_at is null)
                        as failed_sessions,
                    (select count(*) from bingo_automatic_claim_sweep_failures
                        where resolved_at is null and consecutive_failures >= ?) as persistent_failures,
                    (select case when sum(eligible_claims_awaiting_creation is null) > 0 then null
                        else coalesce(sum(eligible_claims_awaiting_creation), 0) end
                        from bingo_automatic_claim_sweep_failures where resolved_at is null)
                        as eligible_claims_awaiting_creation,
                    (select min(first_failed_at) from bingo_automatic_claim_sweep_failures
                        where resolved_at is null) as oldest_outstanding_at,
                    (select count(*) from bingo_sessions
                        where state = 'CLOSED' and automatic_claim_sweep_completed_at is null
                          and not exists (
                              select 1 from bingo_historical_claim_recovery_sessions recovery
                              where recovery.session_id = bingo_sessions.id and recovery.status <> 'COMPLETED'))
                        as incomplete_closed_sweeps,
                    (select count(*) from bingo_historical_claim_recovery_sessions
                        where status <> 'COMPLETED') as pending_historical_recoveries
                """, (rs, rowNum) -> new Summary(
                rs.getLong("failed_sessions"),
                rs.getLong("persistent_failures"),
                nullableLong(rs, "eligible_claims_awaiting_creation"),
                nullableInstant(rs, "oldest_outstanding_at"),
                rs.getLong("incomplete_closed_sweeps"),
                rs.getLong("pending_historical_recoveries")), PERSISTENT_FAILURE_THRESHOLD);

        List<SessionFailure> failures = jdbc.query("""
                select session_id, consecutive_failures, first_failed_at, last_failed_at, last_draw_sequence,
                       eligible_claims_awaiting_creation, error_code, error_description, last_duration_millis
                from bingo_automatic_claim_sweep_failures
                where resolved_at is null
                order by first_failed_at, session_id
                limit ?
                """, (rs, rowNum) -> new SessionFailure(
                rs.getLong("session_id"),
                rs.getInt("consecutive_failures"),
                rs.getTimestamp("first_failed_at").toInstant(),
                rs.getTimestamp("last_failed_at").toInstant(),
                (Integer) rs.getObject("last_draw_sequence"),
                nullableLong(rs, "eligible_claims_awaiting_creation"),
                rs.getString("error_code"),
                rs.getString("error_description"),
                rs.getLong("last_duration_millis")), MAX_FAILURES);

        return new Snapshot(summary.failedSessions(), summary.persistentFailures(),
                summary.eligibleClaimsAwaitingCreation(), summary.oldestOutstandingAt(),
                summary.incompleteClosedSweeps(), summary.pendingHistoricalRecoveries(), List.copyOf(failures));
    }

    private static Long nullableLong(java.sql.ResultSet rs, String column) throws java.sql.SQLException {
        long value = rs.getLong(column);
        return rs.wasNull() ? null : value;
    }

    private static Instant nullableInstant(java.sql.ResultSet rs, String column) throws java.sql.SQLException {
        Timestamp value = rs.getTimestamp(column);
        return value == null ? null : value.toInstant();
    }

    private record Summary(long failedSessions, long persistentFailures, Long eligibleClaimsAwaitingCreation,
            Instant oldestOutstandingAt, long incompleteClosedSweeps, long pendingHistoricalRecoveries) { }

    public record Snapshot(long failedSessions, long persistentFailures, Long eligibleClaimsAwaitingCreation,
            Instant oldestOutstandingAt, long incompleteClosedSweeps, long pendingHistoricalRecoveries,
            List<SessionFailure> failedSessionDetails) { }

    public record SessionFailure(long sessionId, int consecutiveFailures, Instant firstFailedAt, Instant lastFailedAt,
            Integer lastDrawSequence, Long eligibleClaimsAwaitingCreation, String errorCode,
            String description, long durationMillis) { }
}
