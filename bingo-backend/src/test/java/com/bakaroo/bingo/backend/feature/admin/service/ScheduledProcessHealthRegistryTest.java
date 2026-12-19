package com.bakaroo.bingo.backend.feature.admin.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import org.junit.jupiter.api.Test;

class ScheduledProcessHealthRegistryTest {
    @Test
    void tracksDurationThroughputBacklogAndFailureHistory() {
        ScheduledProcessHealthRegistry registry = new ScheduledProcessHealthRegistry();
        Instant started = Instant.parse("2026-03-01T10:00:00Z");
        registry.started("test-job", started);
        registry.failed("test-job", started.plusSeconds(2), new IllegalStateException("private details"));

        var failed = registry.heartbeat("test-job");
        assertThat(failed.durationMillis()).isEqualTo(2_000);
        assertThat(failed.lastFailure()).isEqualTo("IllegalStateException");
        assertThat(failed.consecutiveFailures()).isEqualTo(1);

        registry.started("test-job", started.plusSeconds(3));
        registry.succeeded("test-job", started.plusSeconds(4), 7L, 3L);

        var succeeded = registry.heartbeat("test-job");
        assertThat(succeeded.durationMillis()).isEqualTo(1_000);
        assertThat(succeeded.recordsProcessed()).isEqualTo(7L);
        assertThat(succeeded.backlog()).isEqualTo(3L);
        assertThat(succeeded.consecutiveFailures()).isZero();
        assertThat(succeeded.lastFailedAt()).isEqualTo(started.plusSeconds(2));
        assertThat(succeeded.lastFailure()).isEqualTo("IllegalStateException");
    }
}
