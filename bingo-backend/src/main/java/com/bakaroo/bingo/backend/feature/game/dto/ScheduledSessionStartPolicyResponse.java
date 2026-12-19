package com.bakaroo.bingo.backend.feature.game.dto;

import java.time.Instant;

public record ScheduledSessionStartPolicyResponse(
        int gracePeriodMinutes,
        int minimumTicketSalesPercentage,
        long version,
        String reason,
        Long changedByUserId,
        Instant changedAt) {
}
