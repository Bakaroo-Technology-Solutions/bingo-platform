package com.bakaroo.bingo.backend.feature.wallet.dto;

import java.time.Instant;

public record PaymentGatewayHealthSettingsResponse(long staleAfterMinutes, long offlineAfterMinutes,
        long extendedOfflineAfterMinutes, long uploadStalledAfterMinutes, int configurationVersion,
        Long updatedByUserId, Instant updatedAt, boolean automaticMatchingEnabled,
        long matchingRetryBaseSeconds, int matchingMaxAttempts, long processingBacklogThreshold,
        long processingBacklogAgeSeconds, long queuedEventAlertThreshold, int heartbeatIntervalMinutes) { }
