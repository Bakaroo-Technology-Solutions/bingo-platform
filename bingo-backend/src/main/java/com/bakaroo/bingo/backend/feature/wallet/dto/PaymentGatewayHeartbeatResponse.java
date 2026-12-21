package com.bakaroo.bingo.backend.feature.wallet.dto;

public record PaymentGatewayHeartbeatResponse(
        int assignmentVersion,
        String paymentProvider,
        Long receivingBankAccountId,
        Long receivingSubscriptionId,
        boolean singleSimAuthorized) {
}
