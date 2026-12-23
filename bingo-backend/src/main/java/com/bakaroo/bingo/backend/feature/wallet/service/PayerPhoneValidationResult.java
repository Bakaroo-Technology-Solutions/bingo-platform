package com.bakaroo.bingo.backend.feature.wallet.service;

public enum PayerPhoneValidationResult {
    FULL_NUMBER_MATCH,
    MASKED_NUMBER_CONSISTENT,
    NUMBER_MISMATCH,
    NUMBER_UNAVAILABLE,
    INVALID_MASKED_NUMBER
}
