package com.bakaroo.bingo.backend.feature.wallet.dto;

import java.math.BigDecimal;
import java.time.Instant;

public record DepositPaymentEvidenceResponse(
        Long paymentEventId,
        String eventIdentifier,
        String paymentProvider,
        String eventKind,
        String transactionDirection,
        BigDecimal amount,
        String currency,
        String matchingResult,
        String matchingFailureReason,
        Instant matchedAt,
        Instant providerTransactionAt,
        Instant smsReceivedAt,
        Instant backendReceivedAt,
        String matchingStatus,
        String verificationStatus,
        String settlementStatus,
        String transactionReference,
        Long receivingAccountId,
        String payerPhoneMasked,
        String payerValidationStatus,
        String receivingAccountValidationStatus,
        String timestampValidationStatus) {
}
