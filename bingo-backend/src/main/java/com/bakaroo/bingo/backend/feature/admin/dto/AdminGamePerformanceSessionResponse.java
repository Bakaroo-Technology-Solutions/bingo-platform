package com.bakaroo.bingo.backend.feature.admin.dto;

import java.time.Instant;

public record AdminGamePerformanceSessionResponse(
        Long sessionId,
        String roomName,
        String sessionName,
        String state,
        Instant startedAt,
        String currency,
        long netTicketCount,
        String netTicketSales,
        String settledPrizes,
        String requiredPlatformRetention) {
}
