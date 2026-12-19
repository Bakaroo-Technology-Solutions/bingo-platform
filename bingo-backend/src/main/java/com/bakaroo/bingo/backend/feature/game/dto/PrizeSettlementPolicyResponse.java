package com.bakaroo.bingo.backend.feature.game.dto;

import java.time.Instant;

public record PrizeSettlementPolicyResponse(
        boolean enabled,
        long version,
        Long updatedBy,
        Instant updatedAt,
        String updateReason) {
}
