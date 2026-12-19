package com.bakaroo.bingo.backend.feature.notification.service;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;

import com.bakaroo.bingo.backend.feature.notification.repository.NotificationEventRepository;
import com.bakaroo.bingo.backend.feature.admin.service.ScheduledProcessHealthRegistry;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.jdbc.core.JdbcTemplate;

class NotificationScheduledJobsTest {
    @Test
    void fullExecutorAndQueuePreventClaimingMoreLeasedWork() throws Exception {
        var executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(1);
        executor.setMaxPoolSize(1);
        executor.setQueueCapacity(1);
        executor.initialize();
        var occupyingTask = new CountDownLatch(1);
        var started = new CountDownLatch(1);
        try {
            executor.execute(() -> {
                started.countDown();
                try { occupyingTask.await(); }
                catch (InterruptedException interrupted) { Thread.currentThread().interrupt(); }
            });
            org.assertj.core.api.Assertions.assertThat(started.await(2, TimeUnit.SECONDS)).isTrue();
            executor.execute(() -> { }); // Fill its only queue slot.

            NotificationEventRepository events = mock(NotificationEventRepository.class);
            NotificationOutboxWorker outbox = mock(NotificationOutboxWorker.class);
            NotificationDeliveryWorker deliveries = mock(NotificationDeliveryWorker.class);
            JdbcTemplate jdbc = mock(JdbcTemplate.class);
            when(jdbc.queryForObject(anyString(), eq(Long.class))).thenReturn(0L);
            var jobs = new NotificationScheduledJobs(events, outbox, deliveries, executor,
                    new ScheduledProcessHealthRegistry(), jdbc, 20, 60, 6);
            jobs.dispatchEvents();
            jobs.dispatchDeliveries();

            verifyNoInteractions(events, deliveries);
        } finally {
            occupyingTask.countDown();
            executor.shutdown();
        }
    }
}
