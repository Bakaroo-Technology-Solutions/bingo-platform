package com.bakaroo.bingo.backend.feature.game.service;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Instant;
import org.junit.jupiter.api.Test;

class ClaimDeadlinePolicyTest {
    private static final Instant DEADLINE = Instant.parse("2026-12-03T12:00:00Z");

    @Test
    void deadlineIsOpenBeforeTheInstantAndExpiredAtOrAfterIt() {
        assertFalse(ClaimDeadlinePolicy.isExpired(DEADLINE, DEADLINE.minusNanos(1)));
        assertTrue(ClaimDeadlinePolicy.isExpired(DEADLINE, DEADLINE));
        assertTrue(ClaimDeadlinePolicy.isExpired(DEADLINE, DEADLINE.plusNanos(1)));
    }
}
