package com.bakaroo.bingo.batch.management;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.time.ZoneOffset;
import org.junit.jupiter.api.Test;

class BatchSchedulerConfigurationTest {

    @Test
    void providesUtcClock() {
        assertEquals(ZoneOffset.UTC, new BatchSchedulerConfiguration().batchClock().getZone());
    }
}
