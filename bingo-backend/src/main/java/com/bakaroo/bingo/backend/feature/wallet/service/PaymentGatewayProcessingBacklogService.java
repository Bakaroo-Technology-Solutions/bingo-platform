package com.bakaroo.bingo.backend.feature.wallet.service;

import java.sql.Timestamp;
import java.time.Instant;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class PaymentGatewayProcessingBacklogService {
    private final JdbcTemplate jdbc;

    public PaymentGatewayProcessingBacklogService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Transactional(readOnly = true)
    public Snapshot snapshot(long overdueAfterSeconds) {
        return jdbc.queryForObject("""
                select
                  sum(case when status in ('PENDING','RETRY') then 1 else 0 end) as pending_count,
                  sum(case when status in ('PENDING','RETRY')
                                and available_at>utc_timestamp(6) then 1 else 0 end) as scheduled_count,
                  sum(case when status in ('PENDING','RETRY')
                                and available_at<=utc_timestamp(6) then 1 else 0 end) as due_count,
                  sum(case when status in ('PENDING','RETRY')
                                and available_at<=timestampadd(SECOND, ?, utc_timestamp(6))
                           then 1 else 0 end) as overdue_count,
                  sum(case when status='FAILED' then 1 else 0 end) as failed_count,
                  min(case when status in ('PENDING','RETRY')
                                and available_at<=utc_timestamp(6) then available_at end) as oldest_due_at
                from payment_gateway_matching_outbox
                """, (row, index) -> new Snapshot(
                row.getLong("pending_count"), row.getLong("scheduled_count"), row.getLong("due_count"),
                row.getLong("overdue_count"), row.getLong("failed_count"),
                row.getTimestamp("oldest_due_at") == null ? null : row.getTimestamp("oldest_due_at").toInstant()),
                -overdueAfterSeconds);
    }

    public record Snapshot(long pendingCount, long scheduledCount, long dueCount, long overdueCount,
            long failedCount, Instant oldestDueAt) {
    }
}
