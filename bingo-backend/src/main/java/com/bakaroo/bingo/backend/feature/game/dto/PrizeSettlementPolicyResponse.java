package com.bakaroo.bingo.backend.feature.game.dto;

import java.time.Instant;

public record PrizeSettlementPolicyResponse(
        boolean environmentEnabled,
        boolean adminEnabled,
        boolean settlementEnabled,
        boolean productionApprovalRequired,
        boolean resumePending,
        String reason,
        Long changedByUserId,
        Instant changedAt,
        String resumeRequestId,
        Long resumeRequestedByUserId,
        String resumeReason,
        Instant resumeRequestedAt,
        boolean canPause,
        boolean canResume,
        boolean canRequestResume,
        boolean canApproveResume) {
}
