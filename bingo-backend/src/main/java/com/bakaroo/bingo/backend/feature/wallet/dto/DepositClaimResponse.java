package com.bakaroo.bingo.backend.feature.wallet.dto;

import java.math.BigDecimal;
import java.time.Instant;

public record DepositClaimResponse(
        Long id,
        String operationId,
        Long playerId,
        Long receivingBankAccountId,
        String playerDisplayName,
        String playerPhoneNumber,
        BigDecimal submittedCashAmount,
        String currency,
        BigDecimal conversionRateSnapshot,
        BigDecimal calculatedCreditAmount,
        String normalizedTelebirrReference,
        String status,
        String verificationMode,
        Instant submittedAt,
        Long reviewedBy,
        Instant reviewedAt,
        String reviewNote,
        Long verifiedBy,
        Instant verifiedAt,
        Long statementRecordedByUserId,
        boolean sufficientVerificationEvidence,
        PaymentInstructionsResponse paymentInstructions,
        String approvalPaymentReference,
        String approvalReason,
        Long approvalMakerUserId,
        Instant approvalSubmittedAt,
        String paymentProgress,
        String submissionMethod,
        String recipientAccountSuffix,
        Instant playerTransactionAt,
        String paymentProvider,
        String paymentReference) {
}
