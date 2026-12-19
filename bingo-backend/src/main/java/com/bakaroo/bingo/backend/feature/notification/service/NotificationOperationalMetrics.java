package com.bakaroo.bingo.backend.feature.notification.service;

import io.micrometer.core.instrument.MeterRegistry;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.atomic.AtomicLong;
import java.time.Instant;
import com.bakaroo.bingo.backend.feature.admin.service.ScheduledProcessHealthRegistry;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.stereotype.Component;

/** Lightweight cached gauges; database work happens on a timer, not on metrics scrape threads. */
@Component
public class NotificationOperationalMetrics {
    private final JdbcTemplate jdbc;
    private final ScheduledProcessHealthRegistry processHealth;
    private final ThreadPoolTaskExecutor executor;
    private final ThreadPoolTaskExecutor reminderExecutor;
    private final AtomicLong pendingOutbox = gauge("bingo.notifications.outbox.pending");
    private final AtomicLong pendingDeliveries = gauge("bingo.notifications.deliveries.pending");
    private final AtomicLong oldestPendingAge = gauge("bingo.notifications.deliveries.oldest.pending.age.seconds");
    private final AtomicLong broadcastProgress = gauge("bingo.notifications.broadcast.progress.recipients");
    private final AtomicLong broadcastsActive = gauge("bingo.notifications.broadcasts.active");
    private final AtomicLong retries = gauge("bingo.notifications.delivery.retries");
    private final AtomicLong outboxRetries = gauge("bingo.notifications.outbox.retries");
    private final AtomicLong failed = gauge("bingo.notifications.deliveries.failed");
    private final AtomicLong expired = gauge("bingo.notifications.deliveries.expired");
    private final AtomicLong executorActive = gauge("bingo.notifications.executor.active");
    private final AtomicLong executorPool = gauge("bingo.notifications.executor.pool.size");
    private final AtomicLong executorQueue = gauge("bingo.notifications.executor.queue.size");
    private final AtomicLong reminderExecutorActive = gauge("bingo.notifications.game.reminder.executor.active");
    private final AtomicLong reminderExecutorPool = gauge("bingo.notifications.game.reminder.executor.pool.size");
    private final AtomicLong throughputMilli = new AtomicLong();
    private long priorCompleted;
    private long priorSampleNanos;

    public NotificationOperationalMetrics(JdbcTemplate jdbc, MeterRegistry registry,
            @Qualifier("notificationExecutor") ThreadPoolTaskExecutor executor,
            @Qualifier("gameReminderExecutor") ThreadPoolTaskExecutor reminderExecutor,
            ScheduledProcessHealthRegistry processHealth) {
        this.jdbc = jdbc;
        this.processHealth = processHealth;
        this.executor = executor;
        this.reminderExecutor = reminderExecutor;
        registry.gauge("bingo.notifications.processing.throughput.per.second", throughputMilli,
                value -> value.get() / 1_000d);
        bind(registry, "bingo.notifications.outbox.pending", pendingOutbox);
        bind(registry, "bingo.notifications.deliveries.pending", pendingDeliveries);
        bind(registry, "bingo.notifications.deliveries.oldest.pending.age.seconds", oldestPendingAge);
        bind(registry, "bingo.notifications.broadcast.progress.recipients", broadcastProgress);
        bind(registry, "bingo.notifications.broadcasts.active", broadcastsActive);
        bind(registry, "bingo.notifications.delivery.retries", retries);
        bind(registry, "bingo.notifications.outbox.retries", outboxRetries);
        bind(registry, "bingo.notifications.deliveries.failed", failed);
        bind(registry, "bingo.notifications.deliveries.expired", expired);
        bind(registry, "bingo.notifications.executor.active", executorActive);
        bind(registry, "bingo.notifications.executor.pool.size", executorPool);
        bind(registry, "bingo.notifications.executor.queue.size", executorQueue);
        bind(registry, "bingo.notifications.game.reminder.executor.active", reminderExecutorActive);
        bind(registry, "bingo.notifications.game.reminder.executor.pool.size", reminderExecutorPool);
    }

    @Scheduled(fixedDelayString = "${app.notifications.metrics-poll-delay:15000}")
    public void refresh() {
        Instant startedAt = Instant.now();
        processHealth.started("notification-operational-metrics", startedAt);
        try {
        var state = jdbc.queryForMap("""
                select
                  (select count(*) from notification_events where status='PENDING'
                     or (status='FAILED' and processing_claim_count<6)) pending_outbox,
                  (select count(*) from notification_deliveries where status in ('PENDING','DEFERRED','RETRYING')) pending_deliveries,
                  (select coalesce(timestampdiff(second,min(created_at),current_timestamp(6)),0)
                     from notification_deliveries where status in ('PENDING','DEFERRED','RETRYING')) oldest_age,
                  (select coalesce(sum(broadcast_progress_count),0) from notification_events) broadcast_progress,
                  (select count(*) from notification_events where status='PROCESSING' and broadcast_fanout_complete=0) active_broadcasts,
                  (select coalesce(sum(provider_failure_count),0) from notification_deliveries) retries,
                  (select coalesce(sum(greatest(processing_claim_count-1,0)),0) from notification_events) outbox_retries,
                  (select count(*) from notification_deliveries where status='FAILED') failed_deliveries,
                  (select count(*) from notification_deliveries where status='EXPIRED') expired_deliveries,
                  (select count(*) from notification_events where status='SENT') sent_events,
                  (select count(*) from notification_deliveries where status='SENT') sent_deliveries
                """);
        pendingOutbox.set(number(state, "pending_outbox"));
        pendingDeliveries.set(number(state, "pending_deliveries"));
        oldestPendingAge.set(number(state, "oldest_age"));
        broadcastProgress.set(number(state, "broadcast_progress"));
        broadcastsActive.set(number(state, "active_broadcasts"));
        retries.set(number(state, "retries"));
        outboxRetries.set(number(state, "outbox_retries"));
        failed.set(number(state, "failed_deliveries"));
        expired.set(number(state, "expired_deliveries"));
        ThreadPoolExecutor pool = executor.getThreadPoolExecutor();
        executorActive.set(pool.getActiveCount());
        executorPool.set(pool.getPoolSize());
        executorQueue.set(pool.getQueue().size());
        ThreadPoolExecutor reminderPool = reminderExecutor.getThreadPoolExecutor();
        reminderExecutorActive.set(reminderPool.getActiveCount());
        reminderExecutorPool.set(reminderPool.getPoolSize());
        long completed = number(state, "sent_events") + number(state, "sent_deliveries");
        long now = System.nanoTime();
        if (priorSampleNanos != 0 && now > priorSampleNanos) {
            throughputMilli.set(Math.round(Math.max(0d,
                    (completed - priorCompleted) * 1_000_000_000d / (now - priorSampleNanos)) * 1_000d));
        }
        priorCompleted = completed;
        priorSampleNanos = now;
        processHealth.succeeded("notification-operational-metrics", Instant.now(), 1L,
                number(state, "pending_outbox") + number(state, "pending_deliveries"));
        } catch (RuntimeException | Error failure) {
            processHealth.failed("notification-operational-metrics", Instant.now(), failure);
            throw failure;
        }
    }

    private AtomicLong gauge(String name) { return new AtomicLong(); }
    private static void bind(MeterRegistry registry, String name, AtomicLong value) {
        registry.gauge(name, value, AtomicLong::doubleValue);
    }
    private static long number(java.util.Map<String, Object> row, String key) {
        Object value = row.get(key);
        return value instanceof Number number ? number.longValue() : 0;
    }
}
