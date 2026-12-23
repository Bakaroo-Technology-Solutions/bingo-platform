package com.bakaroo.bingo.backend.feature.wallet.dto;

import java.time.Instant;

public record DepositAutomationControlResponse(
        boolean paused,
        boolean automaticApprovalAvailable,
        long version,
        Long updatedByUserId,
        Instant updatedAt,
        String updateReason) {
}
