package com.bakaroo.bingo.backend.feature.game.dto;

import java.time.Instant;

public record PrizeCreditControlResponse(
        boolean creditingEnabled,
        long version,
        Long updatedBy,
        Instant updatedAt,
        String updateReason) {
}
