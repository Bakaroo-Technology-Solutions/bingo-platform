package com.bakaroo.bingo.backend.feature.notification.service;

import com.bakaroo.bingo.backend.feature.notification.entity.NotificationChannel;
import com.bakaroo.bingo.backend.feature.notification.entity.NotificationDelivery;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class NotificationDeliveryWorker {
    private final JdbcTemplate jdbc;
    private final List<NotificationDeliverySender> senders;
    private final boolean externalEnabled;
    private final int maxAttempts;

    public NotificationDeliveryWorker(JdbcTemplate jdbc, List<NotificationDeliverySender> senders,
            @Value("${app.notifications.external-delivery-enabled:false}") boolean externalEnabled,
            @Value("${app.notifications.max-attempts:6}") int maxAttempts) {
        this.jdbc = jdbc;
        this.senders = senders;
        this.externalEnabled = externalEnabled;
        this.maxAttempts = maxAttempts;
    }

    @Transactional
    public List<NotificationDelivery> claim(int limit, int leaseSeconds) {
        Instant now = Instant.now();
        jdbc.update("""
                update notification_deliveries d join notification_recipients r on r.id = d.recipient_id
                join notifications n on n.id = r.notification_id
                set d.status = 'EXPIRED', d.locked_by = null, d.locked_until = null
                where d.status in ('PENDING', 'PROCESSING') and n.expires_at is not null
                    and n.expires_at <= ? and (d.locked_until is null or d.locked_until < ?)
                """, Timestamp.from(now), Timestamp.from(now));
        jdbc.update("""
                update notification_deliveries set status = 'FAILED', locked_by = null, locked_until = null,
                    last_error_code = 'MAX_ATTEMPTS', last_error_at = ?
                where status = 'PROCESSING' and locked_until < ? and attempt_count >= ?
                """, Timestamp.from(now), Timestamp.from(now), maxAttempts);
        List<Long> ids = jdbc.query("""
                select id from notification_deliveries
                where channel in ('PUSH', 'EMAIL') and attempt_count < ? and (
                    (status = 'PENDING' and available_at <= ?)
                    or (status = 'PROCESSING' and locked_until < ?))
                order by available_at, id limit ? for update skip locked
                """, (rs, row) -> rs.getLong(1), maxAttempts, Timestamp.from(now), Timestamp.from(now), limit);
        if (ids.isEmpty()) return List.of();
        String worker = "notification-delivery-" + UUID.randomUUID();
        for (Long id : ids) {
            jdbc.update("""
                    update notification_deliveries set status = 'PROCESSING', attempt_count = attempt_count + 1,
                        locked_by = ?, locked_until = ? where id = ?
                    """, worker, Timestamp.from(now.plusSeconds(leaseSeconds)), id);
        }
        String placeholders = ids.stream().map(_ -> "?").collect(java.util.stream.Collectors.joining(","));
        return jdbc.query("""
                select d.id, d.recipient_id, d.channel, d.status, d.attempt_count, d.available_at, d.last_error_code
                from notification_deliveries d where d.locked_by = ? and d.id in (%s) order by d.id
                """.formatted(placeholders), (rs, row) -> new NotificationDelivery(
                        rs.getLong("id"), rs.getLong("recipient_id"), NotificationChannel.valueOf(rs.getString("channel")),
                        com.bakaroo.bingo.backend.feature.notification.entity.NotificationDeliveryStatus.valueOf(rs.getString("status")),
                        rs.getInt("attempt_count"), rs.getTimestamp("available_at").toInstant(), rs.getString("last_error_code")),
                java.util.stream.Stream.concat(java.util.stream.Stream.of(worker), ids.stream()).toArray());
    }

    public void deliver(NotificationDelivery delivery) {
        NotificationDeliverySender sender = senders.stream()
                .filter(candidate -> candidate.channel() == delivery.channel()).findFirst().orElse(null);
        if (!externalEnabled || sender == null || !sender.isAvailable()) {
            complete(delivery.id(), "SKIPPED", "CHANNEL_UNAVAILABLE");
            return;
        }
        Boolean expired = jdbc.queryForObject("""
                select n.expires_at is not null and n.expires_at <= current_timestamp(6)
                from notification_deliveries d join notification_recipients nr on nr.id = d.recipient_id
                join notifications n on n.id = nr.notification_id where d.id = ?
                """, Boolean.class, delivery.id());
        if (Boolean.TRUE.equals(expired)) {
            complete(delivery.id(), "EXPIRED", null);
            return;
        }
        long[] context = jdbc.queryForObject("""
                select n.id, nr.user_id from notification_deliveries d
                join notification_recipients nr on nr.id = d.recipient_id
                join notifications n on n.id = nr.notification_id where d.id = ?
                """, (rs, row) -> new long[] {rs.getLong(1), rs.getLong(2)}, delivery.id());
        try {
            if (delivery.channel() != NotificationChannel.IN_APP) {
                Instant deferUntil = optionalDeliveryTime(context[0], context[1], delivery.channel(), Instant.now());
                if (deferUntil != null) throw new NotificationDeliveryDeferredException(deferUntil);
            }
            sender.send(context[0], context[1]);
            complete(delivery.id(), "SENT", null);
        } catch (NotificationDeliveryDeferredException deferred) {
            defer(delivery.id(), deferred.availableAt());
        } catch (PermanentNotificationDeliveryException failure) {
            complete(delivery.id(), "FAILED", safeCode(failure.getMessage()));
        } catch (NotificationDeliverySkippedException failure) {
            complete(delivery.id(), "SKIPPED", safeCode(failure.getMessage()));
        } catch (TransientNotificationDeliveryException failure) {
            retry(delivery, safeCode(failure.getMessage()));
        } catch (RuntimeException failure) {
            retry(delivery, "PROVIDER_ERROR");
        }
    }

    private Instant optionalDeliveryTime(long notificationId, long userId, NotificationChannel channel, Instant now) {
        var prefs = jdbc.query("""
                select s.quiet_hours_enabled,s.quiet_start,s.quiet_end,s.timezone,s.frequency_limit_hours,
                       n.priority,n.expires_at
                from player_notification_settings s join notifications n on n.id=? where s.user_id=?
                """, (rs, n) -> new Object[] { rs.getBoolean(1), rs.getTime(2) == null ? null : rs.getTime(2).toLocalTime(),
                    rs.getTime(3) == null ? null : rs.getTime(3).toLocalTime(), rs.getString(4), rs.getInt(5),
                    rs.getString(6), rs.getTimestamp(7) == null ? null : rs.getTimestamp(7).toInstant() }, notificationId, userId);
        if (prefs.isEmpty()) return null;
        Object[] p = prefs.getFirst();
        if ("CRITICAL".equals(p[5])) return null;
        Instant due = null;
        if (Boolean.TRUE.equals(p[0]) && p[1] != null && p[2] != null
                && GameReminderPolicy.isQuietNow(true, (java.time.LocalTime) p[1], (java.time.LocalTime) p[2], (String) p[3], now)) {
            java.time.ZonedDateTime local = now.atZone(java.time.ZoneId.of((String) p[3]));
            java.time.LocalTime end = (java.time.LocalTime) p[2];
            java.time.LocalDate date = local.toLocalTime().isBefore(end) ? local.toLocalDate() : local.toLocalDate().plusDays(1);
            due = date.atTime(end).atZone(local.getZone()).toInstant();
        }
        int limitHours = (int) p[4];
        if (limitHours > 0) {
            var latest = jdbc.query("""
                    select max(d.sent_at) from notification_deliveries d
                    join notification_recipients r on r.id=d.recipient_id
                    where r.user_id=? and d.channel=? and d.status='SENT' and d.sent_at is not null
                    """, rs -> rs.next() ? rs.getTimestamp(1) : null, userId, channel.name());
            if (latest != null && !latest.toInstant().isBefore(now.minusSeconds(limitHours * 3600L))) {
                Instant frequencyDue = latest.toInstant().plusSeconds(limitHours * 3600L);
                if (due == null || frequencyDue.isAfter(due)) due = frequencyDue;
            }
        }
        if (due != null && p[6] instanceof Instant expiresAt && !due.isBefore(expiresAt)) return now;
        return due;
    }

    private void defer(long id, Instant availableAt) {
        Instant now = Instant.now();
        if (!availableAt.isAfter(now)) { complete(id, "EXPIRED", "PREFERENCE_WINDOW_EXPIRED"); return; }
        jdbc.update("""
                update notification_deliveries set status='PENDING',available_at=?,locked_by=null,locked_until=null,
                    last_error_code='PLAYER_QUIET_HOURS',last_error_at=? where id=?
                """, Timestamp.from(availableAt), Timestamp.from(now), id);
    }

    private void retry(NotificationDelivery delivery, String code) {
        if (delivery.attemptCount() >= maxAttempts) {
            complete(delivery.id(), "FAILED", code);
            return;
        }
        long delay = Math.min(3600L, 5L << Math.min(10, Math.max(0, delivery.attemptCount() - 1)));
        jdbc.update("""
                update notification_deliveries set status = 'PENDING', available_at = ?, locked_by = null,
                    locked_until = null, last_error_code = ?, last_error_at = ? where id = ?
                """, Timestamp.from(Instant.now().plusSeconds(delay)), code, Timestamp.from(Instant.now()), delivery.id());
    }

    private void complete(long id, String status, String code) {
        Instant now = Instant.now();
        jdbc.update("""
                update notification_deliveries set status = ?, sent_at = ?, last_error_code = ?,
                    last_error_at = ?, locked_by = null, locked_until = null where id = ?
                """, status, status.equals("SENT") ? Timestamp.from(now) : null, code,
                code == null ? null : Timestamp.from(now), id);
    }

    private static String safeCode(String code) {
        return code == null || !code.matches("[A-Z0-9_]{1,80}") ? "PROVIDER_ERROR" : code;
    }
}
