package com.bakaroo.bingo.backend.feature.admin.dto;

import com.bakaroo.bingo.backend.feature.game.entity.GameSessionState;
import java.math.BigDecimal;
import java.time.Instant;

public record DashboardGameSessionResponse(
        Long id,
        String sessionName,
        String roomName,
        GameSessionState state,
        Instant scheduledStartAt,
        Instant startedAt,
        BigDecimal ticketPrice,
        String currency,
        long ticketCount,
        int sessionCapacity,
        long drawCount,
        String ticketSalesStatus) {
}
