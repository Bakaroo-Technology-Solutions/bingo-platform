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
    private final int leaseSeconds;
    private final NotificationEligibilityPolicy eligibility;
    @Value("${app.notifications.retry-base-delay-seconds:5}") private int retryBaseDelaySeconds = 5;
    @Value("${app.notifications.retry-max-delay-seconds:3600}") private int retryMaxDelaySeconds = 3600;

    public NotificationDeliveryWorker(JdbcTemplate jdbc, List<NotificationDeliverySender> senders,
            @Value("${app.notifications.external-delivery-enabled:false}") boolean externalEnabled,
            @Value("${app.notifications.max-attempts:6}") int maxAttempts,
            @Value("${app.notifications.lease-seconds:60}") int leaseSeconds) {
        this.jdbc = jdbc;
        this.eligibility = new NotificationEligibilityPolicy(jdbc);
        this.senders = senders;
        this.externalEnabled = externalEnabled;
        this.maxAttempts = maxAttempts;
        this.leaseSeconds = leaseSeconds;
    }

    @Transactional
    public List<NotificationDelivery> claim(int limit, int leaseSeconds) {
        Instant now = Instant.now();
        jdbc.update("""
                update notification_deliveries d join notification_recipients r on r.id = d.recipient_id
                join notifications n on n.id = r.notification_id
                set d.status = 'EXPIRED', d.locked_by = null, d.locked_until = null, d.claim_token = null
                where d.status in ('PENDING','DEFERRED','RETRYING') and n.expires_at is not null
                    and n.expires_at <= ?
                """, Timestamp.from(now));
        jdbc.update("""
                update notification_deliveries d join notification_recipients r on r.id=d.recipient_id
                join notifications n on n.id=r.notification_id
                set d.status='EXPIRED',d.locked_by=null,d.locked_until=null,d.claim_token=null
                where d.status='PROCESSING' and d.locked_until < ? and n.expires_at is not null and n.expires_at <= ?
                """, Timestamp.from(now), Timestamp.from(now));
        jdbc.update("""
                update notification_deliveries set status='FAILED',locked_by=null,locked_until=null,claim_token=null,
                    last_error_code='MAX_ATTEMPTS',last_error_at=?
                where (status in ('PENDING','DEFERRED','RETRYING') or (status='PROCESSING' and locked_until < ?))
                    and provider_attempt_count-retry_attempt_baseline >= ?
                """, Timestamp.from(now), Timestamp.from(now), maxAttempts);
        List<Long> ids = jdbc.query("""
                select id from notification_deliveries
                where channel in ('PUSH', 'EMAIL') and provider_attempt_count-retry_attempt_baseline < ? and (
                    (status in ('PENDING','DEFERRED','RETRYING') and available_at <= ?)
                    or (status = 'PROCESSING' and locked_until < ?))
                order by available_at, id limit ? for update skip locked
                """, (rs, row) -> rs.getLong(1), maxAttempts, Timestamp.from(now), Timestamp.from(now), limit);
        if (ids.isEmpty()) return List.of();
        String worker = "notification-delivery-" + UUID.randomUUID();
        for (Long id : ids) {
            String token = UUID.randomUUID().toString();
            jdbc.update("""
                    update notification_deliveries set status = 'PROCESSING', processing_claim_count = processing_claim_count + 1,
                        locked_by = ?, locked_until = ?, claim_token = ?, claim_generation = claim_generation + 1
                    where id=? and ((status in ('PENDING','DEFERRED','RETRYING') and available_at <= ?)
                        or (status='PROCESSING' and locked_until < ?))
                    """, worker, Timestamp.from(now.plusSeconds(leaseSeconds)), token, id,
                    Timestamp.from(now), Timestamp.from(now));
        }
        String placeholders = ids.stream().map(_ -> "?").collect(java.util.stream.Collectors.joining(","));
        return jdbc.query("""
                select d.id, d.recipient_id, d.channel, d.status,
                    d.provider_attempt_count-d.retry_attempt_baseline retry_attempt_count,
                    d.available_at, d.last_error_code, d.claim_token
                from notification_deliveries d where d.locked_by = ? and d.id in (%s) order by d.id
                """.formatted(placeholders), (rs, row) -> new NotificationDelivery(
                        rs.getLong("id"), rs.getLong("recipient_id"), NotificationChannel.valueOf(rs.getString("channel")),
                        com.bakaroo.bingo.backend.feature.notification.entity.NotificationDeliveryStatus.valueOf(rs.getString("status")),
                        rs.getInt("retry_attempt_count"), rs.getTimestamp("available_at").toInstant(), rs.getString("last_error_code"),
                        rs.getString("claim_token")),
                java.util.stream.Stream.concat(java.util.stream.Stream.of(worker), ids.stream()).toArray());
    }

    public void deliver(NotificationDelivery delivery) {
        if (!owns(delivery)) return;
        NotificationDeliverySender sender = senders.stream()
                .filter(candidate -> candidate.channel() == delivery.channel()).findFirst().orElse(null);
        if (!externalEnabled || sender == null || !sender.isAvailable()) {
            complete(delivery, "SKIPPED", "CHANNEL_UNAVAILABLE");
            return;
        }
        Boolean expired = jdbc.queryForObject("""
                select n.expires_at is not null and n.expires_at <= current_timestamp(6)
                from notification_deliveries d join notification_recipients nr on nr.id = d.recipient_id
                join notifications n on n.id = nr.notification_id where d.id = ?
                """, Boolean.class, delivery.id());
        if (Boolean.TRUE.equals(expired)) {
            complete(delivery, "EXPIRED", null);
            return;
        }
        long[] context = jdbc.queryForObject("""
                select n.id, nr.user_id from notification_deliveries d
                join notification_recipients nr on nr.id = d.recipient_id
                join notifications n on n.id = nr.notification_id where d.id = ?
                """, (rs, row) -> new long[] {rs.getLong(1), rs.getLong(2)}, delivery.id());
        var policyContext = jdbc.query("""
                select n.category,e.event_type from notification_deliveries d
                join notification_recipients nr on nr.id=d.recipient_id
                join notifications n on n.id=nr.notification_id
                left join notification_events e on e.id=n.event_id where d.id=?
                """, (rs, row) -> new String[] {rs.getString(1), rs.getString(2)}, delivery.id())
                .stream().findFirst().orElse(null);
        if (delivery.channel() != NotificationChannel.IN_APP) {
            if (policyContext == null || !eligibility.externalNotification(context[0], context[1],
                    com.bakaroo.bingo.backend.feature.notification.entity.NotificationCategory.valueOf(policyContext[0]),
                    policyContext[1], delivery.channel(), externalEnabled)) {
                complete(delivery, "SKIPPED", "CHANNEL_DISABLED");
                return;
            }
        }
        java.util.concurrent.atomic.AtomicInteger providerAttemptsStarted = new java.util.concurrent.atomic.AtomicInteger();
        try {
            if (delivery.channel() != NotificationChannel.IN_APP) {
                PreferenceDeferral preferenceDeferral = optionalDeliveryTime(context[0], context[1], delivery.channel(),
                        com.bakaroo.bingo.backend.feature.notification.entity.NotificationCategory.valueOf(policyContext[0]),
                        policyContext[1], Instant.now());
                if (preferenceDeferral != null) {
                    defer(delivery, preferenceDeferral.availableAt(), preferenceDeferral.reason());
                    return;
                }
            }
            if (!renew(delivery)) return;
            // A timeout can mean the provider accepted the message and its response was lost.
            // Retrying is at-least-once; FCM does not provide exactly-once delivery here.
            Runnable beforeProviderAttempt = () -> {
                if (!recordProviderAttempt(delivery)) {
                    expireIfDue(delivery);
                    throw new LostDeliveryLeaseException();
                }
                providerAttemptsStarted.incrementAndGet();
            };
            sender.send(context[0], context[1], beforeProviderAttempt);
            complete(delivery, "SENT", null);
        } catch (PermanentNotificationDeliveryException failure) {
            complete(delivery, "FAILED", safeCode(failure.getMessage()), providerAttemptsStarted.get() > 0);
        } catch (NotificationDeliverySkippedException failure) {
            complete(delivery, "SKIPPED", safeCode(failure.getMessage()));
        } catch (TransientNotificationDeliveryException failure) {
            if ("FCM_CAPACITY".equals(failure.getMessage()))
                defer(delivery, Instant.now().plusSeconds(Math.max(1, retryBaseDelaySeconds)), "EXECUTOR_REJECTED");
            else retry(delivery, safeCode(failure.getMessage()), providerAttemptsStarted.get());
        } catch (RuntimeException failure) {
            if (!(failure instanceof LostDeliveryLeaseException))
                retry(delivery, "PROVIDER_ERROR", providerAttemptsStarted.get());
        }
    }

    private PreferenceDeferral optionalDeliveryTime(long notificationId, long userId, NotificationChannel channel,
            com.bakaroo.bingo.backend.feature.notification.entity.NotificationCategory category,
            String eventType, Instant now) {
        var prefs = jdbc.query("""
                select s.quiet_hours_enabled,s.quiet_start,s.quiet_end,s.timezone,s.frequency_limit_hours,
                       n.priority,n.expires_at
                from player_notification_settings s join notifications n on n.id=? where s.user_id=?
                """, (rs, n) -> new Object[] { rs.getBoolean(1), rs.getTime(2) == null ? null : rs.getTime(2).toLocalTime(),
                    rs.getTime(3) == null ? null : rs.getTime(3).toLocalTime(), rs.getString(4), rs.getInt(5),
                    rs.getString(6), rs.getTimestamp(7) == null ? null : rs.getTimestamp(7).toInstant() }, notificationId, userId);
        if (prefs.isEmpty()) return null;
        Object[] p = prefs.getFirst();
        var timing = NotificationTimingPolicy.timing(category, eventType,
                com.bakaroo.bingo.backend.feature.notification.entity.NotificationPriority.valueOf((String) p[5]));
        if (timing == NotificationTimingPolicy.Timing.IMMEDIATE) return null;
        Instant due = null;
        String reason = null;
        java.time.ZoneId zone;
        try { zone = java.time.ZoneId.of((String) p[3]); } catch (RuntimeException invalidZone) { zone = java.time.ZoneId.of("UTC"); }
        if (Boolean.TRUE.equals(p[0]) && p[1] != null && p[2] != null) {
            java.time.LocalTime localTime = now.atZone(zone).toLocalTime();
            java.time.LocalTime quietStart = (java.time.LocalTime) p[1];
            java.time.LocalTime quietEnd = (java.time.LocalTime) p[2];
            boolean quietNow = quietStart.isBefore(quietEnd)
                    ? !localTime.isBefore(quietStart) && localTime.isBefore(quietEnd)
                    : !localTime.isBefore(quietStart) || localTime.isBefore(quietEnd);
            if (quietNow) {
                java.time.ZonedDateTime local = now.atZone(zone);
                java.time.LocalTime end = (java.time.LocalTime) p[2];
                java.time.LocalDate date = local.toLocalTime().isBefore(end)
                        ? local.toLocalDate() : local.toLocalDate().plusDays(1);
                due = date.atTime(end).atZone(local.getZone()).toInstant();
                reason = "PLAYER_QUIET_HOURS";
            }
        }
        int limitHours = (int) p[4];
        if (timing == NotificationTimingPolicy.Timing.FREQUENCY_LIMITED && limitHours > 0) {
            var latest = jdbc.query("""
                    select max(d.sent_at) from notification_deliveries d
                    join notification_recipients r on r.id=d.recipient_id
                    join notifications previous on previous.id=r.notification_id
                    where r.user_id=? and d.channel=? and d.status='SENT' and d.sent_at is not null
                        and previous.category=?
                    """, rs -> rs.next() ? rs.getTimestamp(1) : null,
                    userId, channel.name(), NotificationTimingPolicy.frequencyBucket(category));
            if (latest != null && !latest.toInstant().isBefore(now.minusSeconds(limitHours * 3600L))) {
                Instant frequencyDue = latest.toInstant().plusSeconds(limitHours * 3600L);
                if (due == null || frequencyDue.isAfter(due)) { due = frequencyDue; reason = "FREQUENCY_LIMIT"; }
            }
        }
        if (timing != NotificationTimingPolicy.Timing.IMMEDIATE && "GAME_UPCOMING_REMINDER".equals(eventType) && category ==
                com.bakaroo.bingo.backend.feature.notification.entity.NotificationCategory.GAME) {
            PreferenceDeferral adminDeferral = gameReminderAdminDeferral(userId, channel, now);
            if (adminDeferral != null && (due == null || adminDeferral.availableAt().isAfter(due))) {
                due = adminDeferral.availableAt();
                reason = adminDeferral.reason();
            }
        }
        if (due != null && p[6] instanceof Instant expiresAt && !due.isBefore(expiresAt))
            return new PreferenceDeferral(expiresAt, reason);
        return due == null ? null : new PreferenceDeferral(due, reason);
    }

    private PreferenceDeferral gameReminderAdminDeferral(long userId, NotificationChannel channel, Instant now) {
        var rows = jdbc.query("""
                select quiet_hours_enabled,quiet_start,quiet_end,quiet_timezone,frequency_limit_hours
                from game_reminder_settings where id=1
                """, (rs, n) -> new Object[] {rs.getBoolean(1), rs.getTime(2) == null ? null : rs.getTime(2).toLocalTime(),
                    rs.getTime(3) == null ? null : rs.getTime(3).toLocalTime(), rs.getString(4), rs.getInt(5)});
        if (rows.isEmpty()) return null;
        Object[] settings = rows.getFirst();
        java.time.ZoneId zone;
        try { zone = java.time.ZoneId.of((String) settings[3]); } catch (RuntimeException invalidZone) { zone = java.time.ZoneId.of("UTC"); }
        Instant due = null;
        String reason = null;
        if (Boolean.TRUE.equals(settings[0]) && settings[1] != null && settings[2] != null) {
            java.time.LocalTime current = now.atZone(zone).toLocalTime();
            java.time.LocalTime start = (java.time.LocalTime) settings[1];
            java.time.LocalTime end = (java.time.LocalTime) settings[2];
            boolean quiet = start.isBefore(end) ? !current.isBefore(start) && current.isBefore(end)
                    : !current.isBefore(start) || current.isBefore(end);
            if (quiet) {
                var local = now.atZone(zone);
                java.time.LocalDate date = current.isBefore(end) ? local.toLocalDate() : local.toLocalDate().plusDays(1);
                due = date.atTime(end).atZone(zone).toInstant();
                reason = "ADMIN_QUIET_HOURS";
            }
        }
        int frequencyHours = (int) settings[4];
        if (frequencyHours > 0) {
            var latest = jdbc.query("""
                    select max(d.sent_at) from notification_deliveries d
                    join notification_recipients r on r.id=d.recipient_id
                    join notifications n on n.id=r.notification_id
                    join notification_events e on e.id=n.event_id
                    where r.user_id=? and d.channel=? and d.status='SENT' and d.sent_at is not null
                        and n.category='GAME' and e.event_type='GAME_UPCOMING_REMINDER'
                    """, rs -> rs.next() ? rs.getTimestamp(1) : null, userId, channel.name());
            if (latest != null && !latest.toInstant().isBefore(now.minusSeconds(frequencyHours * 3600L))) {
                Instant frequencyDue = latest.toInstant().plusSeconds(frequencyHours * 3600L);
                if (due == null || frequencyDue.isAfter(due)) { due = frequencyDue; reason = "ADMIN_FREQUENCY_LIMIT"; }
            }
        }
        return due == null ? null : new PreferenceDeferral(due, reason);
    }

    private void defer(NotificationDelivery delivery, Instant availableAt, String reason) {
        Instant now = Instant.now();
        if (!availableAt.isAfter(now)) { complete(delivery, "EXPIRED", "PREFERENCE_WINDOW_EXPIRED"); return; }
        jdbc.update("""
                update notification_deliveries set status='DEFERRED',available_at=?,locked_by=null,locked_until=null,
                    claim_token=null,deferral_count=deferral_count+1,last_error_code=?,last_error_at=?
                where id=? and status='PROCESSING' and claim_token=? and locked_until > current_timestamp(6)
                """, Timestamp.from(availableAt), reason, Timestamp.from(now), delivery.id(), delivery.claimToken());
    }

    private void retry(NotificationDelivery delivery, String code, int providerAttemptsStarted) {
        int attempt = delivery.attemptCount() + providerAttemptsStarted;
        if (providerAttemptsStarted == 0) {
            defer(delivery, Instant.now().plusSeconds(Math.max(1, retryBaseDelaySeconds)), "PROCESSING_RETRY");
            return;
        }
        long baseDelay = Math.max(1, retryBaseDelaySeconds);
        long maxDelay = Math.max(baseDelay, retryMaxDelaySeconds);
        long delay = Math.min(maxDelay, baseDelay << Math.min(20, Math.max(0, attempt - 1)));
        if (attempt >= maxAttempts) {
            complete(delivery, "FAILED", code, true);
            return;
        }
        jdbc.update("""
                update notification_deliveries set status = 'RETRYING', available_at = ?, locked_by = null,
                    locked_until = null, claim_token=null,provider_failure_count=provider_failure_count+1,
                    last_error_code = ?, last_error_at = ?
                where id=? and status='PROCESSING' and claim_token=? and locked_until > current_timestamp(6)
                """, Timestamp.from(Instant.now().plusSeconds(delay)), code, Timestamp.from(Instant.now()),
                delivery.id(), delivery.claimToken());
    }

    private void complete(NotificationDelivery delivery, String status, String code) {
        complete(delivery, status, code, false);
    }

    private void complete(NotificationDelivery delivery, String status, String code, boolean providerFailure) {
        Instant now = Instant.now();
        jdbc.update("""
                update notification_deliveries set status = ?, sent_at = ?, last_error_code = ?,
                    last_error_at = ?, locked_by = null, locked_until = null, claim_token=null,
                    provider_failure_count=provider_failure_count+?
                where id=? and status='PROCESSING' and claim_token=? and locked_until > current_timestamp(6)
                """, status, status.equals("SENT") ? Timestamp.from(now) : null, code,
                code == null ? null : Timestamp.from(now), providerFailure ? 1 : 0, delivery.id(), delivery.claimToken());
    }

    private boolean recordProviderAttempt(NotificationDelivery delivery) {
        return jdbc.update("""
                update notification_deliveries d
                join notification_recipients r on r.id=d.recipient_id
                join notifications n on n.id=r.notification_id
                set d.provider_attempt_count=d.provider_attempt_count+1
                where d.id=? and d.status='PROCESSING' and d.claim_token=? and d.locked_until>current_timestamp(6)
                    and (n.expires_at is null or n.expires_at>current_timestamp(6))
                    and d.provider_attempt_count-d.retry_attempt_baseline < ?
                """, delivery.id(), delivery.claimToken(), maxAttempts) == 1;
    }

    private void expireIfDue(NotificationDelivery delivery) {
        jdbc.update("""
                update notification_deliveries d
                join notification_recipients r on r.id=d.recipient_id
                join notifications n on n.id=r.notification_id
                set d.status='EXPIRED',d.locked_by=null,d.locked_until=null,d.claim_token=null,
                    d.last_error_code='PREFERENCE_WINDOW_EXPIRED',d.last_error_at=current_timestamp(6)
                where d.id=? and d.status='PROCESSING' and d.claim_token=?
                    and d.locked_until>current_timestamp(6) and n.expires_at is not null
                    and n.expires_at<=current_timestamp(6)
                """, delivery.id(), delivery.claimToken());
    }

    private record PreferenceDeferral(Instant availableAt, String reason) { }
    private static final class LostDeliveryLeaseException extends RuntimeException { }

    private boolean owns(NotificationDelivery delivery) {
        if (delivery.claimToken() == null) return false;
        return !jdbc.query("""
                select id from notification_deliveries where id=? and status='PROCESSING'
                    and claim_token=? and locked_until > current_timestamp(6)
                """, (rs, row) -> rs.getLong(1), delivery.id(), delivery.claimToken()).isEmpty();
    }

    private boolean renew(NotificationDelivery delivery) {
        return jdbc.update("""
                update notification_deliveries set locked_until=date_add(current_timestamp(6), interval ? second)
                where id=? and status='PROCESSING' and claim_token=? and locked_until > current_timestamp(6)
                """, leaseSeconds, delivery.id(), delivery.claimToken()) == 1;
    }

    private static String safeCode(String code) {
        return code == null || !code.matches("[A-Z0-9_]{1,80}") ? "PROVIDER_ERROR" : code;
    }
}
