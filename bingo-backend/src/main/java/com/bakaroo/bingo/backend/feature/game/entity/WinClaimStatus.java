package com.bakaroo.bingo.backend.feature.game.entity;

public enum WinClaimStatus {
    PENDING_REVIEW,
    APPROVED,
    REJECTED,
    FAILED_SERVER_VALIDATION,
    EXPIRED
}
