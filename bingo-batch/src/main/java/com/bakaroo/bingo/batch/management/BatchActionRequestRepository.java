package com.bakaroo.bingo.batch.management;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.Optional;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

@Repository
public class BatchActionRequestRepository {

    private static final RowMapper<ActionRequest> ROW_MAPPER = (resultSet, rowNumber) ->
            new ActionRequest(
                    resultSet.getString("request_id"),
                    resultSet.getString("job_name"),
                    resultSet.getString("action_name"),
                    nullableLong(resultSet.getLong("target_execution_id"), resultSet.wasNull()),
                    nullableLong(resultSet.getLong("execution_id"), resultSet.wasNull()),
                    resultSet.getTimestamp("execution_at").toInstant(),
                    resultSet.getString("status"),
                    resultSet.getString("payload_hash"));

    private final JdbcTemplate jdbcTemplate;

    public BatchActionRequestRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public ActionRequest getOrCreate(
            String requestId,
            String jobName,
            String action,
            Long targetExecutionId,
            Instant executionAt,
            String payloadHash) {
        try {
            jdbcTemplate.update(
                    """
                    INSERT INTO bingo_batch_action_request
                        (request_id, job_name, action_name, target_execution_id, execution_at,
                         payload_hash, status, created_at, updated_at)
                    VALUES (?, ?, ?, ?, ?, ?, 'REQUESTED', UTC_TIMESTAMP(3), UTC_TIMESTAMP(3))
                    """,
                    requestId,
                    jobName,
                    action,
                    targetExecutionId,
                    Timestamp.from(executionAt),
                    payloadHash);
        } catch (DuplicateKeyException ignored) {
            // The existing request is returned below after validating its identity.
        }
        ActionRequest request = find(requestId)
                .orElseThrow(() -> new IllegalStateException("Batch action request was not persisted"));
        if (!request.jobName().equals(jobName)
                || !request.action().equals(action)
                || !java.util.Objects.equals(request.targetExecutionId(), targetExecutionId)
                || !java.util.Objects.equals(request.payloadHash(), payloadHash)) {
            throw new BatchManagementException(
                    HttpStatus.CONFLICT,
                    "BATCH_REQUEST_ID_REUSED",
                    "Request ID is already associated with a different batch action");
        }
        return request;
    }

    public Optional<ActionRequest> find(String requestId) {
        return jdbcTemplate.query(
                "SELECT * FROM bingo_batch_action_request WHERE request_id = ?",
                ROW_MAPPER,
                requestId).stream().findFirst();
    }

    public void updateExecution(String requestId, long executionId, String status) {
        jdbcTemplate.update(
                """
                UPDATE bingo_batch_action_request
                SET execution_id = ?, status = ?, updated_at = UTC_TIMESTAMP(3)
                WHERE request_id = ?
                """,
                executionId,
                status,
                requestId);
    }

    public void updateStatus(String requestId, String status) {
        jdbcTemplate.update(
                "UPDATE bingo_batch_action_request SET status = ?, updated_at = UTC_TIMESTAMP(3) WHERE request_id = ?",
                status,
                requestId);
    }

    private static Long nullableLong(long value, boolean wasNull) {
        return wasNull ? null : value;
    }

    public record ActionRequest(
            String requestId,
            String jobName,
            String action,
            Long targetExecutionId,
            Long executionId,
            Instant executionAt,
            String status,
            String payloadHash) {
    }
}
