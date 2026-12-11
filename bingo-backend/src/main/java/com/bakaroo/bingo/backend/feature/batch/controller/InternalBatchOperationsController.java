package com.bakaroo.bingo.backend.feature.batch.controller;

import com.bakaroo.bingo.backend.feature.batch.dto.BatchOperationDtos.LiveDrawSweepRequest;
import com.bakaroo.bingo.backend.feature.batch.dto.BatchOperationDtos.LiveDrawSweepResponse;
import com.bakaroo.bingo.backend.feature.batch.dto.BatchOperationDtos.UnclaimedWinReportResponse;
import com.bakaroo.bingo.backend.feature.game.service.BingoGameService;
import com.bakaroo.bingo.backend.feature.game.websocket.GameLiveDrawService;
import jakarta.validation.Valid;
import java.time.Instant;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/internal/batch/game")
public class InternalBatchOperationsController {

    private final BingoGameService bingoGameService;
    private final GameLiveDrawService liveDrawService;

    public InternalBatchOperationsController(
            BingoGameService bingoGameService,
            GameLiveDrawService liveDrawService) {
        this.bingoGameService = bingoGameService;
        this.liveDrawService = liveDrawService;
    }

    @PostMapping("/live-draw-sweep")
    public LiveDrawSweepResponse runLiveDrawSweep(@Valid @RequestBody LiveDrawSweepRequest request) {
        Instant executionAt = request.executionAt();
        int started = bingoGameService.startDueScheduledSessions(executionAt);
        int drawsAdvanced = liveDrawService.advanceDueDraws(executionAt).size();
        bingoGameService.submitAutomaticWinClaimsForSweep();
        return new LiveDrawSweepResponse(started, drawsAdvanced);
    }

    @PostMapping("/unclaimed-win-report")
    public UnclaimedWinReportResponse reportOverdueUnclaimedWins() {
        var counts = bingoGameService.countOverdueUnclaimedWinsForSweep();
        return new UnclaimedWinReportResponse(counts.overdueWins(), counts.stuckClosedSessions());
    }
}
