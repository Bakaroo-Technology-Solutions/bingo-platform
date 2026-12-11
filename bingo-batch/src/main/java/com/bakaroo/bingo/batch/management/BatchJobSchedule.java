package com.bakaroo.bingo.batch.management;

import java.time.Instant;

public record BatchJobSchedule(
        String jobName,
        long intervalSeconds,
        String timeZone,
        boolean enabled,
        Instant nextRunAt,
        Instant activeScheduledAt,
        Instant activeExecutionAt,
        Long activeExecutionId) {

    public boolean hasActiveRun() {
        return activeScheduledAt != null;
    }
}
