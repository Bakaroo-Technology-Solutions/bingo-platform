package com.bakaroo.bingo.backend.feature.game.dto;

import com.bakaroo.bingo.backend.feature.game.entity.BingoPatternType;
import java.util.List;

public record SessionWinnerResponse(Long playerId, String displayName, List<BingoPatternType> patterns) {
}
