package com.bakaroo.bingo.backend.feature.notification.repository;

import com.bakaroo.bingo.backend.feature.notification.entity.NotificationCategory;
import com.bakaroo.bingo.backend.feature.notification.entity.NotificationEvent;
import com.bakaroo.bingo.backend.feature.notification.entity.NotificationEventStatus;
import com.bakaroo.bingo.backend.feature.notification.entity.NotificationPriority;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

@Repository
public class NotificationEventRepository {
    private final JdbcTemplate jdbc;

    public NotificationEventRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public long insert(String eventKey, String eventType, NotificationCategory category,
            NotificationPriority priority, String payload, Instant now) {
        jdbc.update("""
                insert into notification_events(event_key, event_type, category, priority, payload_json,
                    status, attempt_count, available_at, occurred_at)
                values (?, ?, ?, ?, cast(? as json), 'PENDING', 0, ?, ?)
                """, eventKey, eventType, category.name(), priority.name(), payload,
                Timestamp.from(now), Timestamp.from(now));
        return jdbc.queryForObject("select id from notification_events where event_key = ?", Long.class, eventKey);
    }

    public long findId(String eventKey) {
        return jdbc.queryForObject("select id from notification_events where event_key = ?", Long.class, eventKey);
    }

    @Transactional
    public List<NotificationEvent> claim(int limit, int maxAttempts, int leaseSeconds) {
        Instant now = Instant.now();
        jdbc.update("""
                update notification_events set status = 'FAILED', locked_by = null, locked_until = null,
                    processed_at = ?, last_error_code = 'MAX_ATTEMPTS'
                where status = 'PROCESSING' and locked_until < ? and attempt_count >= ?
                """, Timestamp.from(now), Timestamp.from(now), maxAttempts);
        List<Long> ids = jdbc.query("""
                select id from notification_events
                where attempt_count < ? and (
                    (status in ('PENDING', 'FAILED') and available_at <= ?)
                    or (status = 'PROCESSING' and locked_until < ?))
                order by available_at, id limit ? for update skip locked
                """, (rs, row) -> rs.getLong(1), maxAttempts, Timestamp.from(now), Timestamp.from(now), limit);
        if (ids.isEmpty()) return List.of();
        String worker = "notification-" + UUID.randomUUID();
        for (Long id : ids) {
            jdbc.update("""
                    update notification_events set status = 'PROCESSING', attempt_count = attempt_count + 1,
                        locked_by = ?, locked_until = ? where id = ?
                    """, worker, Timestamp.from(now.plusSeconds(leaseSeconds)), id);
        }
        return jdbc.query("""
                select id, event_key, event_type, category, priority, status, attempt_count, available_at, occurred_at
                from notification_events where locked_by = ? and id in (%s) order by id
                """.formatted(ids.stream().map(_ -> "?").collect(java.util.stream.Collectors.joining(","))),
                (rs, row) -> new NotificationEvent(rs.getLong("id"), rs.getString("event_key"),
                        rs.getString("event_type"), NotificationCategory.valueOf(rs.getString("category")),
                        NotificationPriority.valueOf(rs.getString("priority")),
                        NotificationEventStatus.valueOf(rs.getString("status")), rs.getInt("attempt_count"),
                        rs.getTimestamp("available_at").toInstant(), rs.getTimestamp("occurred_at").toInstant()),
                java.util.stream.Stream.concat(java.util.stream.Stream.of(worker), ids.stream()).toArray());
    }

    public void markSent(long id) {
        jdbc.update("update notification_events set status = 'SENT', processed_at = ?, locked_by = null, locked_until = null, last_error_code = null where id = ?",
                Timestamp.from(Instant.now()), id);
    }

    public void markSkipped(long id) {
        jdbc.update("update notification_events set status = 'SKIPPED', processed_at = ?, locked_by = null, locked_until = null where id = ?",
                Timestamp.from(Instant.now()), id);
    }

    public void markExpired(long id) {
        jdbc.update("update notification_events set status = 'EXPIRED', processed_at = ?, locked_by = null, locked_until = null where id = ?",
                Timestamp.from(Instant.now()), id);
    }

    public void markFailure(long id, int attempts, int maxAttempts, String code) {
        Instant now = Instant.now();
        long delay = Math.min(3600L, 5L << Math.min(10, Math.max(0, attempts - 1)));
        jdbc.update("""
                update notification_events set status = 'FAILED', available_at = ?, locked_by = null,
                    locked_until = null, last_error_code = ?, processed_at = ? where id = ?
                """, Timestamp.from(now.plusSeconds(delay)), code,
                attempts >= maxAttempts ? Timestamp.from(now) : null, id);
    }
}
