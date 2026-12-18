package com.bakaroo.bingo.backend.feature.game.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record ScheduledSessionStartPolicyRequest(
        @NotNull @Min(1) @Max(1440) Integer gracePeriodMinutes,
        @NotBlank @Size(max = 500) String reason,
        @NotNull @Min(0) Long version) {
}
