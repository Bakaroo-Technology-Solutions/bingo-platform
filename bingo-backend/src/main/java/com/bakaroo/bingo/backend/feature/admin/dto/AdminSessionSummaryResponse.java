package com.bakaroo.bingo.backend.feature.admin.dto;

import com.bakaroo.bingo.backend.feature.game.entity.GameSessionState;
import com.bakaroo.bingo.backend.feature.game.model.BingoPrizeConfig;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

public record AdminSessionSummaryResponse(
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
        long ticketCount,
        long drawCount,
        boolean payoutsEnabled,
        long winClaimCount,
        long supportTicketCount,
        List<BingoPrizeConfig> configuredPrizes,
        long version) {

    public AdminSessionSummaryResponse(Long id, Long roomId, String roomName, String sessionName,
            GameSessionState state, Instant scheduledStartAt, Instant startedAt, Instant endedAt,
            BigDecimal ticketPrice, String currency, int sessionCapacity, long ticketCount, long drawCount,
            long winClaimCount, long supportTicketCount) {
        this(id, roomId, roomName, sessionName, state, scheduledStartAt, null, startedAt, endedAt, ticketPrice,
                BigDecimal.ZERO, currency, sessionCapacity, ticketCount, drawCount, false, winClaimCount,
                supportTicketCount, List.of(), 0);
    }

    public AdminSessionSummaryResponse(Long id, Long roomId, String roomName, String sessionName,
            GameSessionState state, Instant scheduledStartAt, Instant startedAt, Instant endedAt,
            BigDecimal ticketPrice, String currency, int sessionCapacity, long ticketCount, long drawCount,
            long winClaimCount, long supportTicketCount, long version) {
        this(id, roomId, roomName, sessionName, state, scheduledStartAt, null, startedAt, endedAt, ticketPrice,
                BigDecimal.ZERO, currency, sessionCapacity, ticketCount, drawCount, false, winClaimCount,
                supportTicketCount, List.of(), version);
    }

    public AdminSessionSummaryResponse(Long id, Long roomId, String roomName, String sessionName,
            GameSessionState state, Instant scheduledStartAt, Instant startedAt, Instant endedAt,
            BigDecimal ticketPrice, BigDecimal prizePercentage, String currency, int sessionCapacity,
            long ticketCount, long drawCount, long winClaimCount, long supportTicketCount, long version) {
        this(id, roomId, roomName, sessionName, state, scheduledStartAt, null, startedAt, endedAt, ticketPrice,
                prizePercentage, currency, sessionCapacity, ticketCount, drawCount, false, winClaimCount,
                supportTicketCount, List.of(), version);
    }
}
