package com.bakaroo.bingo.backend.feature.wallet.dto;

import java.time.Instant;

public record PaymentGatewayProcessingRunResponse(
        Long id,
        String processKey,
        String triggerType,
        String status,
        Long triggeredByUserId,
        Instant startedAt,
        Instant completedAt,
        int recoveredOutboxCount,
        int processedEventCount,
        int retryableFailureCount,
        int unrecoveredFailureCount,
        Long backlogCount,
        Instant oldestBacklogAt,
        String errorCode) {
}
