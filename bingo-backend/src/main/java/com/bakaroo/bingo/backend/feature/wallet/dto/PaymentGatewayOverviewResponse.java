package com.bakaroo.bingo.backend.feature.wallet.dto;

import java.time.Instant;

public record PaymentGatewayOverviewResponse(
        long registeredDevices,
        long onlineDevices,
        long offlineDevices,
        long staleDevices,
        long suspendedDevices,
        long revokedDevices,
        long paymentsReceivedToday,
        long matchedPayments,
        long verifiedPayments,
        long automaticallyApprovedDeposits,
        long pendingVerification,
        long unmatchedPayments,
        long duplicatePaymentDeliveries,
        long conflictingPaymentDeliveries,
        long verificationExceptions,
        long processingBacklog,
        Instant lastSuccessfulSynchronizationAt) {
}
