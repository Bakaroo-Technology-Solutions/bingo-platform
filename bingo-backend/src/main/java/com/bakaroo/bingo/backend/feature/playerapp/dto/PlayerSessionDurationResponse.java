package com.bakaroo.bingo.backend.feature.playerapp.dto;

import java.time.Instant;

public record PlayerSessionDurationResponse(int durationHours, Instant updatedAt) {
}
