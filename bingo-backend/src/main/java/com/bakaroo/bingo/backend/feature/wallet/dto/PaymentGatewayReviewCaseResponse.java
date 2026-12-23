package com.bakaroo.bingo.backend.feature.wallet.dto;

import java.math.BigDecimal;
import java.time.Instant;

public record PaymentGatewayReviewCaseResponse(
        String caseType,
        Long caseId,
        Long paymentEventId,
        Long depositClaimId,
        String reasonCode,
        String status,
        String maskedTransactionReference,
        BigDecimal eventAmount,
        BigDecimal contestedAmount,
        String currency,
        Long receivingBankAccountId,
        Instant openedAt) {
}
