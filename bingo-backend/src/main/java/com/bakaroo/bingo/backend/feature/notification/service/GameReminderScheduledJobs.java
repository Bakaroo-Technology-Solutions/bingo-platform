package com.bakaroo.bingo.backend.feature.notification.service;

import com.bakaroo.bingo.backend.feature.admin.service.ScheduledProcessHealthRegistry;
import java.time.Instant;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(
        name = { "app.jobs.enabled", "spring.task.scheduling.enabled",
                "app.notifications.game-reminders-enabled" },
        havingValue = "true",
        matchIfMissing = true)
public class GameReminderScheduledJobs {
    private static final Logger log=LoggerFactory.getLogger(GameReminderScheduledJobs.class);
    private final GameReminderScheduler scheduler;
    private final ScheduledProcessHealthRegistry health;
    private final ThreadPoolTaskExecutor executor;

    public GameReminderScheduledJobs(GameReminderScheduler scheduler,ScheduledProcessHealthRegistry health,
            @Qualifier("gameReminderExecutor") ThreadPoolTaskExecutor executor) {
        this.scheduler=scheduler; this.health=health; this.executor=executor;
    }

    @Scheduled(fixedDelayString="${app.notifications.game-reminder-poll-delay:30000}",
            initialDelayString="${app.notifications.game-reminder-initial-delay:15000}")
    public void dispatch() {
        try { executor.execute(this::runCycle); }
        catch(RuntimeException rejected) { health.failed(GameReminderScheduler.HEALTH_KEY,Instant.now());
            log.warn("Game reminder cycle could not be queued; the next poll will recover it"); }
    }

    private void runCycle() {
        Instant started=Instant.now(); health.started(GameReminderScheduler.HEALTH_KEY,started);
        try {
            scheduler.materialize();
            int processed = scheduler.dispatchDue();
            health.succeeded(GameReminderScheduler.HEALTH_KEY,Instant.now(),(long)processed,null);
        }
        catch(RuntimeException failure) { health.failed(GameReminderScheduler.HEALTH_KEY,Instant.now(),failure);
            log.error("Game reminder cycle failed; persistent schedules will be retried",failure); }
    }
}
