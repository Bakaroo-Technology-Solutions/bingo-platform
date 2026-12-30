package com.bakaroo.bingo.backend.feature.game.dto;

import com.bakaroo.bingo.backend.feature.game.entity.BingoPatternType;
import com.bakaroo.bingo.backend.feature.game.entity.GameSessionState;
import com.bakaroo.bingo.backend.feature.game.model.BingoPrizeConfig;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

public record GameSessionResponse(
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
        boolean ticketSalesCloseOnSessionStart,
        boolean allowMultipleWinnersPerPrize,
        List<BingoPatternType> configuredPatterns,
        List<BingoPrizeConfig> configuredPrizes,
        long ticketCount,
        long drawCount,
        Instant createdAt,
        Instant updatedAt,
        List<BingoPrizeConfig> actualPrizePools,
        Integer minimumHouseMarginBps,
        Long claimWindowSeconds,
        boolean payoutsEnabled,
        com.bakaroo.bingo.backend.feature.game.service.GameFundingService.FundingSummary funding,
        long version,
        long drawPolicyVersion,
        int drawIntervalSeconds,
        boolean periodicPauseEnabled,
        int callsBetweenPauses,
        int periodicPauseIntervalSeconds) {
}
