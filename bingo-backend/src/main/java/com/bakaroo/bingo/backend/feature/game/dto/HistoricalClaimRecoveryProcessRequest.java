package com.bakaroo.bingo.backend.feature.game.dto;

import jakarta.validation.constraints.NotBlank;

public record HistoricalClaimRecoveryProcessRequest(@NotBlank String reportSha256) {
}
