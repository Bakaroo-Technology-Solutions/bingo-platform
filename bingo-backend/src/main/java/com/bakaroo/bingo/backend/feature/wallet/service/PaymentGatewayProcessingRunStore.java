package com.bakaroo.bingo.backend.feature.wallet.service;

import com.bakaroo.bingo.backend.feature.wallet.dto.PaymentGatewayProcessingRunResponse;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class PaymentGatewayProcessingRunStore {
    private final JdbcTemplate jdbc;

    public PaymentGatewayProcessingRunStore(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Transactional
    public Long start(String processKey, String ownerToken, String triggerType, Long actorId, int leaseSeconds) {
        int acquired = jdbc.update("""
                update payment_gateway_job_leases
                set owner_token=?, lease_expires_at=timestampadd(SECOND, ?, utc_timestamp(6)),
                    updated_at=utc_timestamp(6)
                where process_key=?
                  and (owner_token is null or lease_expires_at <= utc_timestamp(6))
                """, ownerToken, leaseSeconds, processKey);
        if (acquired != 1) {
            return null;
        }
        jdbc.update("""
                update payment_gateway_processing_runs
                set status='FAILED', completed_at=utc_timestamp(6),
                    unrecovered_failure_count=unrecovered_failure_count + 1,
                    error_code='RUN_INTERRUPTED'
                where process_key=? and status='RUNNING'
                """, processKey);
        jdbc.update("""
                insert into payment_gateway_processing_runs
                    (process_key, trigger_type, status, triggered_by_user_id, started_at, created_at)
                values (?, ?, 'RUNNING', ?, utc_timestamp(6), utc_timestamp(6))
                """, processKey, triggerType, actorId);
        return jdbc.queryForObject("select last_insert_id()", Long.class);
    }

    public boolean renew(String processKey, String ownerToken, int leaseSeconds) {
        return jdbc.update("""
                update payment_gateway_job_leases
                set lease_expires_at=timestampadd(SECOND, ?, utc_timestamp(6)),
                    updated_at=utc_timestamp(6)
                where process_key=? and owner_token=?
                """, leaseSeconds, processKey, ownerToken) == 1;
    }

    @Transactional
    public void finish(String processKey, String ownerToken, long runId, String status,
            int recoveredOutboxCount, int processedCount, int retryableFailureCount,
            int unrecoveredFailureCount, Long backlogCount, Instant oldestBacklogAt, String errorCode) {
        jdbc.update("""
                update payment_gateway_processing_runs
                set status=?, completed_at=utc_timestamp(6), recovered_outbox_count=?,
                    processed_event_count=?, retryable_failure_count=?, unrecovered_failure_count=?,
                    backlog_count=?, oldest_backlog_at=?, error_code=?
                where id=? and process_key=? and status='RUNNING'
                """, status, recoveredOutboxCount, processedCount, retryableFailureCount,
                unrecoveredFailureCount, backlogCount,
                oldestBacklogAt == null ? null : Timestamp.from(oldestBacklogAt), errorCode, runId, processKey);
        jdbc.update("""
                update payment_gateway_job_leases
                set owner_token=null, lease_expires_at=null, updated_at=utc_timestamp(6)
                where process_key=? and owner_token=?
                """, processKey, ownerToken);
    }

    @Transactional(readOnly = true)
    public List<PaymentGatewayProcessingRunResponse> recentRuns(String processKey, int requestedLimit) {
        int limit = Math.max(1, Math.min(100, requestedLimit));
        String query = """
                select id, process_key, trigger_type, status, triggered_by_user_id,
                       started_at, completed_at, recovered_outbox_count, processed_event_count,
                       retryable_failure_count, unrecovered_failure_count, backlog_count,
                       oldest_backlog_at, error_code
                from payment_gateway_processing_runs
                """ + (processKey == null ? "" : "where process_key=? ")
                + "order by started_at desc, id desc limit ?";
        if (processKey == null) {
            return jdbc.query(query, PaymentGatewayProcessingRunStore::map, limit);
        }
        return jdbc.query(query, PaymentGatewayProcessingRunStore::map, processKey, limit);
    }

    @Transactional(readOnly = true)
    public PaymentGatewayProcessingRunResponse find(long runId) {
        return jdbc.query("""
                select id, process_key, trigger_type, status, triggered_by_user_id,
                       started_at, completed_at, recovered_outbox_count, processed_event_count,
                       retryable_failure_count, unrecovered_failure_count, backlog_count,
                       oldest_backlog_at, error_code
                from payment_gateway_processing_runs where id=?
                """, result -> result.next() ? map(result, 0) : null, runId);
    }

    private static PaymentGatewayProcessingRunResponse map(java.sql.ResultSet row, int index)
            throws java.sql.SQLException {
        return new PaymentGatewayProcessingRunResponse(
                row.getLong("id"), row.getString("process_key"), row.getString("trigger_type"),
                row.getString("status"), nullableLong(row, "triggered_by_user_id"),
                instant(row.getTimestamp("started_at")), instant(row.getTimestamp("completed_at")),
                row.getInt("recovered_outbox_count"), row.getInt("processed_event_count"),
                row.getInt("retryable_failure_count"), row.getInt("unrecovered_failure_count"),
                nullableLong(row, "backlog_count"), instant(row.getTimestamp("oldest_backlog_at")),
                row.getString("error_code"));
    }

    private static Long nullableLong(java.sql.ResultSet row, String column) throws java.sql.SQLException {
        long value = row.getLong(column);
        return row.wasNull() ? null : value;
    }

    private static Instant instant(Timestamp value) {
        return value == null ? null : value.toInstant();
    }
}
