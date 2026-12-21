package com.bakaroo.bingo.backend.feature.wallet.dto;

import java.time.Instant;
import java.util.List;

public record PaymentGatewayProviderSettingsResponse(
        String providerName,
        boolean enabled,
        List<String> authorizedSmsSenderIdentifiers,
        String currency,
        String providerTimezone,
        String supportedParserVersion,
        int configurationVersion,
        Long updatedByUserId,
        Instant updatedAt) {
}
