package com.bakaroo.bingo.backend.feature.game.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;
import java.time.Instant;

public record GameDrawPolicyRequest(
        @NotNull Integer standardIntervalSeconds,
        @NotNull Boolean periodicPauseEnabled,
        @NotNull Integer callsBetweenPauses,
        @NotNull Integer periodicPauseIntervalSeconds,
        @NotNull @Min(1) @Max(86400) Integer claimWindowSeconds,
        @NotNull Instant effectiveAt,
        @NotBlank @Size(max = 500) String reason) {
}
