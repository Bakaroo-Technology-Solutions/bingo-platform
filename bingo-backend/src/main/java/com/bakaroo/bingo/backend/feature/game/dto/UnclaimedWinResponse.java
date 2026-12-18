package com.bakaroo.bingo.backend.feature.game.dto;

import com.bakaroo.bingo.backend.feature.game.entity.BingoPatternType;
import com.bakaroo.bingo.backend.feature.game.entity.GameSessionState;
import java.math.BigDecimal;
import java.time.Instant;

public record UnclaimedWinResponse(Long sessionId, String sessionName, Long ticketId, String ticketCode,
        Long playerId, String playerName, BingoPatternType pattern, BigDecimal prizeAmount, String currency,
        Instant claimDeadline, GameSessionState sessionState, ResultStatus resultStatus) {
    public enum ResultStatus { PROVISIONAL, ACTIONABLE, BLOCKED }
}
