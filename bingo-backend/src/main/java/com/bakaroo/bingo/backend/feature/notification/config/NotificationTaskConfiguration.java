package com.bakaroo.bingo.backend.feature.notification.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

@Configuration(proxyBeanMethods = false)
public class NotificationTaskConfiguration {
    @Bean(name = "notificationExecutor")
    ThreadPoolTaskExecutor notificationExecutor(
            @Value("${app.notifications.executor.core-size:2}") int coreSize,
            @Value("${app.notifications.executor.max-size:2}") int maxSize) {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(coreSize);
        executor.setMaxPoolSize(maxSize);
        // Notification leases begin when rows are claimed. A synchronous handoff ensures
        // claimed tasks start immediately instead of spending their lease in an executor queue.
        executor.setQueueCapacity(0);
        executor.setThreadNamePrefix("bingo-notification-");
        executor.setWaitForTasksToCompleteOnShutdown(true);
        executor.setAwaitTerminationSeconds(15);
        return executor;
    }

    @Bean(name = "gameReminderExecutor")
    ThreadPoolTaskExecutor gameReminderExecutor(
            @Value("${app.notifications.game-reminder.executor.core-size:1}") int coreSize,
            @Value("${app.notifications.game-reminder.executor.max-size:1}") int maxSize) {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(coreSize);
        executor.setMaxPoolSize(maxSize);
        executor.setQueueCapacity(0);
        executor.setThreadNamePrefix("bingo-game-reminder-");
        executor.setWaitForTasksToCompleteOnShutdown(true);
        executor.setAwaitTerminationSeconds(15);
        return executor;
    }
}
