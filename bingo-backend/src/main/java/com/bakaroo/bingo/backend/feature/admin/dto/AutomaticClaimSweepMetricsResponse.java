package com.bakaroo.bingo.backend.feature.admin.dto;

import java.time.Instant;
import java.util.List;

public record AutomaticClaimSweepMetricsResponse(
        String status,
        int sessionsEvaluated,
        int successfulSessionEvaluations,
        int failedSessionEvaluations,
        int automaticClaimsCreated,
        Long eligibleClaimsAwaitingCreation,
        long incompleteClosedSessionSweeps,
        Instant oldestOutstandingAutomaticClaimAt,
        Long oldestOutstandingAutomaticClaimAgeMillis,
        Instant lastSuccessfulProcessingAt,
        Long durationMillis,
        int lastEvaluatedDrawSequence,
        long pendingHistoricalClaimRecoveryCount,
        long failedSessionCount,
        long persistentFailureSessionCount,
        List<AutomaticClaimSessionFailureResponse> failedSessions) { }
