package com.bakaroo.bingo.backend.feature.game.service;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;

/** Keeps claim reconciliation off the latency-sensitive game draw scheduler. */
@Configuration
@ConditionalOnProperty(
        name = { "app.jobs.enabled", "spring.task.scheduling.enabled" },
        havingValue = "true",
        matchIfMissing = true)
public class AutomaticClaimSchedulerConfiguration {

    @Bean("taskScheduler")
    public ThreadPoolTaskScheduler taskScheduler() {
        ThreadPoolTaskScheduler scheduler = new ThreadPoolTaskScheduler();
        scheduler.setPoolSize(1);
        scheduler.setThreadNamePrefix("scheduled-process-");
        return scheduler;
    }

    @Bean("automaticClaimTaskScheduler")
    public ThreadPoolTaskScheduler automaticClaimTaskScheduler() {
        ThreadPoolTaskScheduler scheduler = new ThreadPoolTaskScheduler();
        scheduler.setPoolSize(1);
        scheduler.setThreadNamePrefix("automatic-claim-");
        scheduler.setWaitForTasksToCompleteOnShutdown(true);
        scheduler.setAwaitTerminationSeconds(30);
        return scheduler;
    }
}
