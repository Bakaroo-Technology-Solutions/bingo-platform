package com.bakaroo.bingo.backend.feature.wallet.dto;

import java.time.Instant;

public record PaymentGatewayOverviewResponse(
        long registeredDevices,
        long onlineDevices,
        long offlineDevices,
        long suspendedDevices,
        long paymentsReceivedToday,
        long matchedPayments,
        long verifiedPayments,
        long automaticallyApprovedDeposits,
        long pendingVerification,
        long unmatchedPayments,
        Long duplicatePaymentEvents,
        long verificationExceptions,
        long processingBacklog,
        Instant lastSuccessfulSynchronizationAt) {
}
