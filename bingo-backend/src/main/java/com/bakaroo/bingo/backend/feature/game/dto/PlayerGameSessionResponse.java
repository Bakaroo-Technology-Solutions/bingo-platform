package com.bakaroo.bingo.backend.feature.game.dto;

import com.bakaroo.bingo.backend.feature.game.entity.BingoPatternType;
import com.bakaroo.bingo.backend.feature.game.entity.GameSessionState;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

public record PlayerGameSessionResponse(
        Long id,
        Long roomId,
        String roomName,
        String sessionName,
        GameSessionState state,
        Instant scheduledStartAt,
        Instant ticketSalesCutoffAt,
        Instant startedAt,
        Instant endedAt,
        BigDecimal ticketPrice,
        BigDecimal prizePercentage,
        String currency,
        int sessionCapacity,
        int maxTicketsPerPlayer,
        List<BingoPatternType> configuredPatterns,
        long ticketCount,
        long drawCount,
        Instant createdAt,
        Instant updatedAt,
        Long claimWindowSeconds,
        List<com.bakaroo.bingo.backend.feature.game.model.BingoPrizeConfig> configuredPrizes,
        boolean payoutsEnabled,
        long drawPolicyVersion,
        int drawIntervalSeconds,
        boolean periodicPauseEnabled,
        int callsBetweenPauses,
        int periodicPauseIntervalSeconds,
        Instant finalClaimDeadline,
        boolean privateGame) {
}
