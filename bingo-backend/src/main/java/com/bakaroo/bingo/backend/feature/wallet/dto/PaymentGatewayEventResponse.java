package com.bakaroo.bingo.backend.feature.wallet.dto;

import java.math.BigDecimal;
import java.time.Instant;

public record PaymentGatewayEventResponse(
        long id,
        String eventIdentifier,
        String provider,
        String transactionReference,
        String payerPhoneMasked,
        Long receivingAccountId,
        String receivingAccountName,
        BigDecimal amount,
        String currency,
        Instant paymentAt,
        Instant receivedAt,
        String deviceIdentifier,
        String matchingStatus,
        String verificationStatus,
        String settlementStatus,
        Long depositId,
        String depositOperationId,
        String depositStatus,
        String parserStatus,
        Instant smsReceivedAt,
        String parserVersion,
        int providerConfigurationVersion,
        int assignmentVersion,
        String matchingProcessingStatus,
        long duplicateDeliveryCount,
        long conflictingDeliveryCount) {
}
