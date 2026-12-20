package com.bakaroo.bingo.backend.feature.game.entity;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(name = "HistoricalClaimRecoveryStatus")
public enum HistoricalClaimRecoveryStatus {
    ASSESSMENT_REQUIRED,
    READY_FOR_RECOVERY,
    READY_FOR_COMPLETION,
    INVESTIGATION_REQUIRED,
    STALE,
    COMPLETED
}
