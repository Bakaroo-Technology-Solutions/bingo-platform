package com.bakaroo.bingo.backend.feature.wallet.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;

public record PaymentGatewayHealthSettingsRequest(
        @Min(45) @Max(240) long staleAfterMinutes,
        @Min(46) @Max(1440) long offlineAfterMinutes,
        @Min(47) @Max(10080) long extendedOfflineAfterMinutes,
        @Min(15) @Max(1440) long uploadStalledAfterMinutes,
        @NotBlank @Size(max = 500) String reason,
        @Min(1) int expectedConfigurationVersion,
        @NotNull Boolean automaticMatchingEnabled,
        @Min(1) @Max(3600) long matchingRetryBaseSeconds,
        @Min(1) @Max(20) int matchingMaxAttempts,
        @Min(1) @Max(100000) long processingBacklogThreshold,
        @Min(1) @Max(604800) long processingBacklogAgeSeconds,
        @Min(1) @Max(100000) long queuedEventAlertThreshold) {
}
