package com.bakaroo.bingo.backend.feature.wallet.dto;

import java.time.Instant;
import java.util.List;

public record PaymentGatewayOverviewResponse(
        Instant generatedAt,
        String businessTimezone,
        long registeredDevices,
        long activeDevices,
        long pendingDevices,
        long onlineDevices,
        long offlineDevices,
        long staleDevices,
        long suspendedDevices,
        long revokedDevices,
        long paymentsReceivedToday,
        long paymentsMatchedToday,
        long paymentsVerifiedToday,
        long automaticallyApprovedAndPostedDepositsToday,
        long matchedPayments,
        long verifiedPayments,
        long automaticallyApprovedDeposits,
        long pendingVerification,
        long processingDeposits,
        long unmatchedPayments,
        long duplicatePaymentDeliveries,
        long conflictingPaymentDeliveries,
        long verificationExceptions,
        long processingBacklog,
        long scheduledProcessingRetries,
        long dueProcessingBacklog,
        long overdueProcessingBacklog,
        long failedProcessingEvents,
        long parserFailuresLastHour,
        long smsPermissionUnavailableDevices,
        long smsPermissionUnknownDevices,
        long deliveryStalledDevices,
        Instant lastDeviceHeartbeatAt,
        Instant lastSuccessfulEventDeliveryAt,
        Instant lastAcceptedPaymentEventReceivedAt,
        String overallStatus,
        String overallState,
        List<HealthIndicator> healthIndicators,
        List<OperationalAlertSummary> openOperationalAlerts) {

    public record HealthIndicator(
            String id,
            String category,
            String state,
            Long count,
            Instant lastObservedAt,
            String href) { }

    public record OperationalAlertSummary(
            String alertType,
            long count,
            Instant firstSeenAt,
            Instant lastSeenAt) { }
}
