package com.bakaroo.bingo.backend.feature.reporting.service;

import java.util.concurrent.ThreadPoolExecutor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

@Configuration
public class ReportSchedulingConfiguration {
    @Bean(name="reportingExecutor")
    public ThreadPoolTaskExecutor reportingExecutor(@Value("${app.reporting.executor-core-size:1}") int coreSize,
            @Value("${app.reporting.executor-max-size:2}") int maxSize,
            @Value("${app.reporting.executor-queue-capacity:10}") int queueCapacity) {
        ThreadPoolTaskExecutor executor=new ThreadPoolTaskExecutor();
        if(coreSize<1 || maxSize<coreSize || queueCapacity<1) throw new IllegalArgumentException("Reporting executor limits are invalid");
        executor.setCorePoolSize(coreSize);
        executor.setMaxPoolSize(maxSize);
        executor.setQueueCapacity(queueCapacity);
        executor.setThreadNamePrefix("report-export-");
        executor.setRejectedExecutionHandler(new ThreadPoolExecutor.AbortPolicy());
        executor.setWaitForTasksToCompleteOnShutdown(true);
        executor.setAwaitTerminationSeconds(20);
        return executor;
    }
}
