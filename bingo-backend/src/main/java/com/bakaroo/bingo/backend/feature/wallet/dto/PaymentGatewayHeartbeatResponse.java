package com.bakaroo.bingo.backend.feature.wallet.dto;

import java.util.List;

public record PaymentGatewayHeartbeatResponse(
        int assignmentVersion,
        String paymentProvider,
        Long receivingBankAccountId,
        Long receivingSubscriptionId,
        boolean singleSimAuthorized,
        boolean providerEnabled,
        List<String> authorizedSmsSenderIdentifiers,
        String currency,
        String providerTimezone,
        String supportedParserVersion,
        int providerConfigurationVersion,
        List<String> supportedParserVersions,
        List<String> deprecatedParserVersions) {
}
