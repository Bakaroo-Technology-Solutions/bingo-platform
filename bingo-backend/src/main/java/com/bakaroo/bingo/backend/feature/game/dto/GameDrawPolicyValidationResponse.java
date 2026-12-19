package com.bakaroo.bingo.backend.feature.game.dto;

import java.util.List;

public record GameDrawPolicyValidationResponse(
        boolean valid,
        List<String> errors,
        long estimatedDurationSeconds) {
}
