package com.bakaroo.bingo.backend.feature.wallet.entity;

public enum WithdrawalRejectionReason {
    INVALID_RECIPIENT_DETAILS,
    RECIPIENT_NAME_MISMATCH,
    TRANSFER_NOT_RECEIVED,
    DUPLICATE_REQUEST,
    PLAYER_REQUESTED_CANCELLATION,
    OTHER
}
