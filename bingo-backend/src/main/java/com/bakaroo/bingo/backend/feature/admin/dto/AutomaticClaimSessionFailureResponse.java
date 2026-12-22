package com.bakaroo.bingo.backend.feature.admin.dto;

import java.time.Instant;

public record AutomaticClaimSessionFailureResponse(
        long sessionId,
        int consecutiveFailures,
        Instant firstFailedAt,
        Instant lastFailedAt,
        Integer lastDrawSequence,
        Long eligibleClaimsAwaitingCreation,
        String errorCode,
        String description,
        long durationMillis) { }
