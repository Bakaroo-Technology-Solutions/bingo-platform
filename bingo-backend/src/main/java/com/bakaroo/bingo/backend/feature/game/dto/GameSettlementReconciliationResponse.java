package com.bakaroo.bingo.backend.feature.game.dto;

import java.util.Map;

public record GameSettlementReconciliationResponse(
        Long sessionId,
        boolean reconciled,
        Map<String, Long> exceptions) {
}
