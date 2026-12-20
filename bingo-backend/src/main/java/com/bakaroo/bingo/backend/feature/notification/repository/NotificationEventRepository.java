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
                    claim_token = null, processed_at = ?, last_error_code = 'MAX_ATTEMPTS'
                where status = 'PROCESSING' and locked_until < ? and processing_claim_count >= ?
                """, Timestamp.from(now), Timestamp.from(now), maxAttempts);
        List<Long> ids = jdbc.query("""
                select id from notification_events
                where processing_claim_count < ? and (
                    (status in ('PENDING', 'FAILED') and available_at <= ?)
                    or (status = 'PROCESSING' and locked_until < ?))
                order by available_at, id limit ? for update skip locked
                """, (rs, row) -> rs.getLong(1), maxAttempts, Timestamp.from(now), Timestamp.from(now), limit);
        if (ids.isEmpty()) return List.of();
        String worker = "notification-" + UUID.randomUUID();
        for (Long id : ids) {
            String token = UUID.randomUUID().toString();
            jdbc.update("""
                    update notification_events set status = 'PROCESSING', processing_claim_count = processing_claim_count + 1,
                        locked_by = ?, locked_until = ?, claim_token = ?, claim_generation = claim_generation + 1
                    where id = ? and ((status in ('PENDING','FAILED') and available_at <= ?)
                        or (status = 'PROCESSING' and locked_until < ?))
                    """, worker, Timestamp.from(now.plusSeconds(leaseSeconds)), token, id,
                    Timestamp.from(now), Timestamp.from(now));
        }
        return jdbc.query("""
                select id, event_key, event_type, category, priority, status, processing_claim_count, available_at, occurred_at, claim_token
                from notification_events where locked_by = ? and id in (%s) order by id
                """.formatted(ids.stream().map(_ -> "?").collect(java.util.stream.Collectors.joining(","))),
                (rs, row) -> new NotificationEvent(rs.getLong("id"), rs.getString("event_key"),
                        rs.getString("event_type"), NotificationCategory.valueOf(rs.getString("category")),
                        NotificationPriority.valueOf(rs.getString("priority")),
                        NotificationEventStatus.valueOf(rs.getString("status")), rs.getInt("processing_claim_count"),
                        rs.getTimestamp("available_at").toInstant(), rs.getTimestamp("occurred_at").toInstant(),
                        rs.getString("claim_token")),
                java.util.stream.Stream.concat(java.util.stream.Stream.of(worker), ids.stream()).toArray());
    }

    public boolean lockOwnedEvent(long id, String token) {
        return !jdbc.query("""
                select id from notification_events where id=? and status='PROCESSING'
                    and claim_token=? and locked_until > current_timestamp(6) for update
                """, (rs, row) -> rs.getLong(1), id, token).isEmpty();
    }

    public boolean renew(long id, String token, int leaseSeconds) {
        return jdbc.update("""
                update notification_events set locked_until=date_add(current_timestamp(6), interval ? second)
                where id=? and status='PROCESSING' and claim_token=? and locked_until > current_timestamp(6)
                """, leaseSeconds, id, token) == 1;
    }

    public boolean markSent(long id, String token) {
        return transition(id, token, "SENT", null, true);
    }

    public boolean markSkipped(long id, String token) {
        return transition(id, token, "SKIPPED", null, true);
    }

    public boolean markExpired(long id, String token) {
        return transition(id, token, "EXPIRED", null, true);
    }

    public boolean markFailure(long id, String token, int attempts, int maxAttempts, String code) {
        Instant now = Instant.now();
        long delay = Math.min(3600L, 5L << Math.min(10, Math.max(0, attempts - 1)));
        return jdbc.update("""
                update notification_events set status = 'FAILED', available_at = ?, locked_by = null,
                    locked_until = null, claim_token = null, last_error_code = ?, processed_at = ?
                where id=? and status='PROCESSING' and claim_token=? and locked_until > current_timestamp(6)
                """, Timestamp.from(now.plusSeconds(delay)), code,
                attempts >= maxAttempts ? Timestamp.from(now) : null, id, token) == 1;
    }

    private boolean transition(long id, String token, String status, String code, boolean processed) {
        Instant now = Instant.now();
        return jdbc.update("""
                update notification_events set status=?, processed_at=?, locked_by=null, locked_until=null,
                    claim_token=null, last_error_code=?
                where id=? and status='PROCESSING' and claim_token=? and locked_until > current_timestamp(6)
                """, status, processed ? Timestamp.from(now) : null, code, id, token) == 1;
    }
}
