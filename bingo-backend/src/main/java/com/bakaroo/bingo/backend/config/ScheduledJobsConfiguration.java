package com.bakaroo.bingo.backend.config;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

@Configuration(proxyBeanMethods = false)
@EnableScheduling
@ConditionalOnProperty(
        name = { "app.jobs.enabled", "spring.task.scheduling.enabled" },
        havingValue = "true",
        matchIfMissing = true)
public class ScheduledJobsConfiguration {
}
