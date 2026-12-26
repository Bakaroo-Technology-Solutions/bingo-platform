package com.bakaroo.bingo.backend.feature.game.dto;

import java.time.Instant;

public record GameDrawPolicyVersionResponse(
        long version,
        int standardIntervalSeconds,
        boolean periodicPauseEnabled,
        int callsBetweenPauses,
        int periodicPauseIntervalSeconds,
        int claimWindowSeconds,
        Instant effectiveAt,
        String status,
        String reason,
        Long createdByUserId,
        String createdByDisplayName,
        Instant createdAt,
        Long activatedByUserId,
        String activatedByDisplayName,
        Instant activatedAt,
        Long statusChangedByUserId,
        String statusChangedByDisplayName,
        Instant statusChangedAt) {
}
