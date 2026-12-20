package com.bakaroo.bingo.backend.feature.game.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record PrizeCreditRecoveryRequest(@NotBlank @Size(max = 500) String reason) {
}
