package com.bakaroo.bingo.backend.feature.game.dto;

import com.bakaroo.bingo.backend.feature.game.entity.HistoricalClaimRecoveryStatus;
import com.bakaroo.bingo.backend.feature.game.service.HistoricalClaimReconciliationService;
import java.time.Instant;

public record HistoricalClaimRecoveryAssessmentResponse(
        Long assessmentId,
        Long sessionId,
        Long assessedBy,
        Instant assessedAt,
        HistoricalClaimRecoveryStatus status,
        String reportSha256,
        HistoricalClaimReconciliationService.Assessment report,
        Long processedBy,
        Instant processedAt,
        Integer claimsCreated,
        HistoricalClaimReconciliationService.Assessment finalReport) {
}
