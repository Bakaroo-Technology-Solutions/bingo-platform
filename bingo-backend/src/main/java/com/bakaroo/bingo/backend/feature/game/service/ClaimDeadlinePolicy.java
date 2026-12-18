package com.bakaroo.bingo.backend.feature.game.service;

import java.time.Instant;

final class ClaimDeadlinePolicy {
    private ClaimDeadlinePolicy() {}

    static boolean isExpired(Instant deadline, Instant now) {
        return !now.isBefore(deadline);
    }
}
