package com.bakaroo.bingo.backend.feature.batch.dto;

import jakarta.validation.constraints.NotNull;
import java.time.Instant;

public final class BatchOperationDtos {

    private BatchOperationDtos() {
    }

    public record LiveDrawSweepRequest(@NotNull Instant executionAt) {
    }

    public record LiveDrawSweepResponse(int sessionsStarted, int drawsAdvanced) {
    }

    public record UnclaimedWinReportResponse(int overdueWins, int stuckSessions) {
    }
}
