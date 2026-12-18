package com.bakaroo.bingo.backend.feature.wallet.entity;

public enum DepositRejectionReason {
    PAYMENT_REFERENCE_NOT_FOUND,
    PAYMENT_REFERENCE_MISMATCH,
    SENDER_PHONE_MISMATCH,
    AMOUNT_MISMATCH,
    PAYMENT_NOT_SETTLED,
    DUPLICATE_OR_ALREADY_USED,
    OTHER
}
