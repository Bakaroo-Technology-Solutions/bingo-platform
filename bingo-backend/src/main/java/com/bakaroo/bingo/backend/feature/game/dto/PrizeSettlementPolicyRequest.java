package com.bakaroo.bingo.backend.feature.game.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record PrizeSettlementPolicyRequest(
        boolean enabled,
        @NotBlank @Size(max = 500) String reason) {
}
