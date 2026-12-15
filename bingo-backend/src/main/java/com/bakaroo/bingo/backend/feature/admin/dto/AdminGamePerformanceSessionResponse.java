package com.bakaroo.bingo.backend.feature.admin.dto;

import java.math.BigDecimal;
import java.time.Instant;

public record AdminGamePerformanceSessionResponse(
        Long sessionId,
        String roomName,
        String sessionName,
        String state,
        Instant startedAt,
        String currency,
        long netTicketCount,
        BigDecimal netTicketSales,
        BigDecimal settledPrizes,
        BigDecimal requiredPlatformRetention) {
}
