package com.bakaroo.bingo.backend.feature.wallet.dto;

public record PaymentGatewayEnrollmentResponse(
        String deviceIdentifier,
        String credentialKeyId,
        String paymentProvider,
        Long receivingBankAccountId,
        int assignmentVersion,
        Long receivingSubscriptionId,
        boolean singleSimAuthorized,
        String status) {
}
