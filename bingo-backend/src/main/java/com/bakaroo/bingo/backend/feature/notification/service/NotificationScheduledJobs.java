package com.bakaroo.bingo.backend.feature.notification.service;

import com.bakaroo.bingo.backend.feature.notification.entity.NotificationDelivery;
import com.bakaroo.bingo.backend.feature.notification.entity.NotificationEvent;
import com.bakaroo.bingo.backend.feature.notification.repository.NotificationEventRepository;
import java.util.List;
import java.util.concurrent.ThreadPoolExecutor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.stereotype.Component;

/** Durable notification pollers execute work on an isolated bounded pool, separate from game sweeps. */
@Component
@ConditionalOnProperty(prefix = "app.notifications", name = "scheduled-dispatch-enabled", havingValue = "true", matchIfMissing = true)
public class NotificationScheduledJobs {
    private static final Logger log = LoggerFactory.getLogger(NotificationScheduledJobs.class);
    private final NotificationEventRepository events;
    private final NotificationOutboxWorker outboxWorker;
    private final NotificationDeliveryWorker deliveryWorker;
    private final ThreadPoolTaskExecutor executor;
    private final int batchSize;
    private final int leaseSeconds;
    private final int maxAttempts;

    public NotificationScheduledJobs(NotificationEventRepository events, NotificationOutboxWorker outboxWorker,
            NotificationDeliveryWorker deliveryWorker,
            @Qualifier("notificationExecutor") ThreadPoolTaskExecutor executor,
            @Value("${app.notifications.batch-size:20}") int batchSize,
            @Value("${app.notifications.lease-seconds:60}") int leaseSeconds,
            @Value("${app.notifications.max-attempts:6}") int maxAttempts) {
        this.events = events;
        this.outboxWorker = outboxWorker;
        this.deliveryWorker = deliveryWorker;
        this.executor = executor;
        this.batchSize = batchSize;
        this.leaseSeconds = leaseSeconds;
        this.maxAttempts = maxAttempts;
    }

    @Scheduled(fixedDelayString = "${app.notifications.poll-delay:1000}",
            initialDelayString = "${app.notifications.initial-delay:1000}")
    public void dispatchEvents() {
        int capacity = availableCapacity();
        if (capacity <= 0) return;
        List<NotificationEvent> claimed = events.claim(Math.min(batchSize, capacity), maxAttempts, leaseSeconds);
        for (NotificationEvent event : claimed) {
            try {
                executor.execute(() -> {
                    try {
                        outboxWorker.dispatch(event);
                    } catch (RuntimeException failure) {
                        events.markFailure(event.id(), event.attemptCount(), maxAttempts, "OUTBOX_DISPATCH_ERROR");
                        log.warn("Notification outbox event {} failed; retry scheduled", event.id());
                    }
                });
            } catch (RuntimeException rejected) {
                events.markFailure(event.id(), event.attemptCount(), maxAttempts, "WORKER_REJECTED");
                log.warn("Notification outbox event {} could not be queued; retry scheduled", event.id());
            }
        }
    }

    @Scheduled(fixedDelayString = "${app.notifications.delivery-poll-delay:1000}",
            initialDelayString = "${app.notifications.delivery-initial-delay:1500}")
    public void dispatchDeliveries() {
        int capacity = availableCapacity();
        if (capacity <= 0) return;
        List<NotificationDelivery> claimed = deliveryWorker.claim(Math.min(batchSize, capacity), leaseSeconds);
        for (NotificationDelivery delivery : claimed) {
            try {
                executor.execute(() -> deliveryWorker.deliver(delivery));
            } catch (RuntimeException rejected) {
                log.warn("Notification delivery {} could not be queued; lease will be recovered", delivery.id());
            }
        }
    }

    private int availableCapacity() {
        ThreadPoolExecutor pool = executor.getThreadPoolExecutor();
        return Math.max(0, Math.min(batchSize,
                pool.getMaximumPoolSize() - pool.getActiveCount() + pool.getQueue().remainingCapacity()));
    }
}
