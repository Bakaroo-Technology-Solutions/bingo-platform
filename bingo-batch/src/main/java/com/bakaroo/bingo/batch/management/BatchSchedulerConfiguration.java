package com.bakaroo.bingo.batch.management;

import java.time.Clock;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

@Configuration
@EnableScheduling
public class BatchSchedulerConfiguration {

    @Bean
    Clock batchClock() {
        return Clock.systemUTC();
    }
}
