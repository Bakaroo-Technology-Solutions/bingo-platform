package com.bakaroo.bingo.backend.feature.game.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.bakaroo.bingo.backend.feature.admin.service.ScheduledProcessHealthRegistry;
import com.bakaroo.bingo.backend.feature.game.websocket.GameLiveDrawService;
import com.bakaroo.bingo.backend.feature.game.service.GameDrawPolicyService;
import java.util.List;
import org.junit.jupiter.api.Test;

class GameScheduledJobsTest {
    @Test
    void recordsSuccessfulDrawSweepHeartbeat() {
        BingoGameService bingoGameService = mock(BingoGameService.class);
        GameLiveDrawService liveDrawService = mock(GameLiveDrawService.class);
        ScheduledProcessHealthRegistry processHealth = new ScheduledProcessHealthRegistry();
        when(liveDrawService.advanceDueDraws(any())).thenReturn(List.of());
        GameScheduledJobs jobs = new GameScheduledJobs(
                bingoGameService, liveDrawService, mock(GameDrawPolicyService.class), processHealth);

        jobs.runLiveDrawSweep();

        var heartbeat = processHealth.heartbeat(ScheduledProcessHealthRegistry.GAME_DRAW_SWEEP);
        assertThat(heartbeat.lastSucceededAt()).isNotNull();
        assertThat(heartbeat.consecutiveFailures()).isZero();
    }

    @Test
    void recordsFailedDrawSweepAndPreservesTheScheduledFailure() {
        BingoGameService bingoGameService = mock(BingoGameService.class);
        GameLiveDrawService liveDrawService = mock(GameLiveDrawService.class);
        ScheduledProcessHealthRegistry processHealth = new ScheduledProcessHealthRegistry();
        when(bingoGameService.startDueScheduledSessions(any())).thenThrow(new IllegalStateException("draw failure"));
        GameScheduledJobs jobs = new GameScheduledJobs(
                bingoGameService, liveDrawService, mock(GameDrawPolicyService.class), processHealth);

        assertThatThrownBy(jobs::runLiveDrawSweep)
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("draw failure");

        var heartbeat = processHealth.heartbeat(ScheduledProcessHealthRegistry.GAME_DRAW_SWEEP);
        assertThat(heartbeat.completedAt()).isNotNull();
        assertThat(heartbeat.consecutiveFailures()).isEqualTo(1);
        assertThat(heartbeat.lastSucceededAt()).isNull();
    }

    @Test
    void laterScheduledRunRetriesAutomaticClaimsAfterASweepFailure() {
        BingoGameService bingoGameService = mock(BingoGameService.class);
        GameLiveDrawService liveDrawService = mock(GameLiveDrawService.class);
        ScheduledProcessHealthRegistry processHealth = new ScheduledProcessHealthRegistry();
        when(liveDrawService.advanceDueDraws(any())).thenReturn(List.of());
        when(bingoGameService.submitAutomaticWinClaimsForSweep())
                .thenThrow(new IllegalStateException("temporary claim sweep failure"))
                .thenReturn(1);
        GameScheduledJobs jobs = new GameScheduledJobs(
                bingoGameService, liveDrawService, mock(GameDrawPolicyService.class), processHealth);

        assertThatThrownBy(jobs::runLiveDrawSweep)
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("temporary claim sweep failure");
        jobs.runLiveDrawSweep();

        verify(bingoGameService, times(2)).submitAutomaticWinClaimsForSweep();
        var heartbeat = processHealth.heartbeat(ScheduledProcessHealthRegistry.GAME_DRAW_SWEEP);
        assertThat(heartbeat.lastSucceededAt()).isNotNull();
        assertThat(heartbeat.consecutiveFailures()).isZero();
    }
}
