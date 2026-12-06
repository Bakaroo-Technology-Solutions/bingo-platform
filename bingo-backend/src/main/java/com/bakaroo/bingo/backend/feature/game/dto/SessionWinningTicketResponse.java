package com.bakaroo.bingo.backend.feature.game.dto;

import com.bakaroo.bingo.backend.feature.game.entity.BingoPatternType;
import java.math.BigDecimal;

public record SessionWinningTicketResponse(
        Long ticketId,
        String ticketCode,
        String playerName,
        BingoPatternType prizeType,
        BigDecimal prizeAmount,
        String currency) {
}
