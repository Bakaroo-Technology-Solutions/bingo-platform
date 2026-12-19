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
            @Value("${app.notifications.executor.max-size:2}") int maxSize,
            @Value("${app.notifications.executor.queue-capacity:100}") int queueCapacity) {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(coreSize);
        executor.setMaxPoolSize(maxSize);
        executor.setQueueCapacity(queueCapacity);
        executor.setThreadNamePrefix("bingo-notification-");
        executor.setWaitForTasksToCompleteOnShutdown(true);
        executor.setAwaitTerminationSeconds(15);
        return executor;
    }
}
