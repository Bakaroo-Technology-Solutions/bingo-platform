package com.bakaroo.bingo.backend.feature.game.dto;

import com.bakaroo.bingo.backend.feature.game.entity.GameSessionState;
import jakarta.validation.constraints.NotNull;

public record GameSessionStateUpdateRequest(@NotNull GameSessionState state, @NotNull Long version) {
    public GameSessionStateUpdateRequest(GameSessionState state) {
        this(state, null);
    }
}
