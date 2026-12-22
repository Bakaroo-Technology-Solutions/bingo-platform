package com.bakaroo.bingo.backend.feature.wallet.dto;

import java.time.Instant;

public record PaymentGatewayDeviceResponse(
        String deviceIdentifier,
        String displayName,
        String paymentProvider,
        Long receivingBankAccountId,
        int assignmentVersion,
        Long receivingSubscriptionId,
        boolean singleSimAuthorized,
        String deviceStatus,
        String credentialStatus,
        String healthStatus,
        String applicationVersion,
        String reportedParserVersion,
        Instant lastHeartbeatAt,
        Instant lastSuccessfulEventDeliveryAt,
        int pendingEventCount,
        Boolean smsPermissionAvailable,
        boolean paymentUploadStalled,
        Instant registeredAt,
        Instant revokedAt) {
}
