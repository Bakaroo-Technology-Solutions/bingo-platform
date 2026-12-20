package com.bakaroo.bingo.backend.feature.game.dto;

import com.bakaroo.bingo.backend.feature.game.entity.HistoricalClaimRecoveryStatus;
import java.time.Instant;

public record HistoricalClaimRecoveryAssessmentSummary(
        Long assessmentId,
        Long sessionId,
        HistoricalClaimRecoveryStatus status,
        String reportSha256,
        long eligibleWins,
        long missingClaims,
        long inconsistentRecords,
        Instant assessedAt) {
}
