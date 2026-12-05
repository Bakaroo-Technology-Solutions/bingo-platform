package com.bakaroo.bingo.backend.feature.game.entity;

public enum WinClaimStatus {
    PENDING_REVIEW,
    APPROVED,
    REJECTED,
    FAILED_SERVER_VALIDATION,
    EXPIRED,
    VOID;

    public boolean isTerminal() {
        return this == APPROVED || this == REJECTED || this == EXPIRED || this == VOID;
    }

    public boolean isReviewable() {
        return this == PENDING_REVIEW || this == FAILED_SERVER_VALIDATION;
    }
}
