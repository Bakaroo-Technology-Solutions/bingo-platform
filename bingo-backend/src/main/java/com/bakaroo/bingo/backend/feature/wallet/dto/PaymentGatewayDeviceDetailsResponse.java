package com.bakaroo.bingo.backend.feature.wallet.dto;

import java.util.List;

public record PaymentGatewayDeviceDetailsResponse(
        PaymentGatewayDeviceResponse device,
        ActivitySummary activity,
        List<PaymentGatewayOperationalAlertResponse> alerts) {

    public record ActivitySummary(
            long receivedPaymentEvents,
            long matchedPayments,
            long unmatchedPayments,
            long pendingVerification,
            long verificationExceptions,
            long failedPaymentProcessing) {
    }
}
