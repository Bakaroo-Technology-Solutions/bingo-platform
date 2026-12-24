package com.bakaroo.bingo.backend.feature.wallet.dto;

import java.time.Instant;
import java.util.List;

public record ReceivingAccountManagementResponse(
        Long id,
        String paymentProviderCode,
        String providerName,
        String integrationStatus,
        boolean providerDepositsAvailable,
        boolean providerGatewayEnrollmentSupported,
        String accountType,
        String accountHolderName,
        String maskedAccountNumber,
        String currency,
        String internalDescription,
        boolean active,
        boolean playerDepositsEnabled,
        boolean gatewayAssignmentEnabled,
        int configurationVersion,
        int assignedDeviceCount,
        long paymentEventCount,
        long unmatchedPaymentEventCount,
        long depositClaimCount,
        Instant lastPaymentEventAt,
        Instant createdAt,
        Instant updatedAt,
        List<ReceivingAccountAuditEntryResponse> auditHistory) {
}
