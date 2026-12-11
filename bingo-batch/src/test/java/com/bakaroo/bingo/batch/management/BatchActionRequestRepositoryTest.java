package com.bakaroo.bingo.batch.management;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;

class BatchActionRequestRepositoryTest {

    private static final Instant NOW = Instant.parse("2026-01-01T00:00:00Z");
    private final JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
    private final BatchActionRequestRepository repository = new BatchActionRequestRepository(jdbcTemplate);

    @Test
    void createsOrReturnsMatchingIdempotentRequest() throws Exception {
        when(jdbcTemplate.query(
                anyString(),
                org.mockito.ArgumentMatchers.<RowMapper<BatchActionRequestRepository.ActionRequest>>any(),
                any(Object[].class)))
                .thenAnswer(invocation -> List.of(mapRequest(invocation.getArgument(1), "job", "hash")));

        var result = repository.getOrCreate("request", "job", "RUN", null, NOW, "hash");

        assertEquals("request", result.requestId());
        assertEquals("REQUESTED", result.status());
        assertEquals(NOW, result.executionAt());
        assertEquals(null, result.targetExecutionId());
        assertEquals(
                "request",
                repository.getOrCreate("request", "job", "RUN", null, NOW, "hash").requestId());
    }

    @Test
    void rejectsRequestIdReuseWithDifferentActionIdentity() throws Exception {
        when(jdbcTemplate.update(anyString(), any(Object[].class)))
                .thenThrow(new DuplicateKeyException("duplicate request"));
        when(jdbcTemplate.query(
                anyString(),
                org.mockito.ArgumentMatchers.<RowMapper<BatchActionRequestRepository.ActionRequest>>any(),
                any(Object[].class)))
                .thenAnswer(invocation -> List.of(mapRequest(invocation.getArgument(1), "another-job", "hash")));

        var exception = assertThrows(
                BatchManagementException.class,
                () -> repository.getOrCreate("request", "job", "RUN", null, NOW, "hash"));

        assertEquals(HttpStatus.CONFLICT, exception.status());
        assertEquals("BATCH_REQUEST_ID_REUSED", exception.code());
    }

    @Test
    void findReturnsEmptyWhenRequestDoesNotExistAndSupportsStatusUpdates() {
        when(jdbcTemplate.query(
                anyString(),
                org.mockito.ArgumentMatchers.<RowMapper<BatchActionRequestRepository.ActionRequest>>any(),
                any(Object[].class)))
                .thenReturn(List.of());

        assertFalse(repository.find("missing").isPresent());
        repository.updateExecution("request", 4L, "STARTED");
        repository.updateStatus("request", "COMPLETED");
    }

    private static BatchActionRequestRepository.ActionRequest mapRequest(
            RowMapper<BatchActionRequestRepository.ActionRequest> mapper, String jobName, String payloadHash)
            throws Exception {
        var row = mock(java.sql.ResultSet.class);
        when(row.getString("request_id")).thenReturn("request");
        when(row.getString("job_name")).thenReturn(jobName);
        when(row.getString("action_name")).thenReturn("RUN");
        when(row.getLong("target_execution_id")).thenReturn(0L);
        when(row.getLong("execution_id")).thenReturn(8L);
        when(row.wasNull()).thenReturn(true, false);
        when(row.getTimestamp("execution_at")).thenReturn(Timestamp.from(NOW));
        when(row.getString("status")).thenReturn("REQUESTED");
        when(row.getString("payload_hash")).thenReturn(payloadHash);
        return mapper.mapRow(row, 0);
    }
}
