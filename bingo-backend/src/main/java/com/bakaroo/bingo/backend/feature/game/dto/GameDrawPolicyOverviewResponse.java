package com.bakaroo.bingo.backend.feature.game.dto;

public record GameDrawPolicyOverviewResponse(
        GameDrawPolicyVersionResponse current,
        GameDrawPolicyVersionResponse scheduled) {
}
