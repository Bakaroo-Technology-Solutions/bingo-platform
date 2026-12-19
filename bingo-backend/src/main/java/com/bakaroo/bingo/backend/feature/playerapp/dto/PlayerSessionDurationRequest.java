package com.bakaroo.bingo.backend.feature.playerapp.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;

public record PlayerSessionDurationRequest(
        @Min(1) @Max(720) int durationHours) {
}
