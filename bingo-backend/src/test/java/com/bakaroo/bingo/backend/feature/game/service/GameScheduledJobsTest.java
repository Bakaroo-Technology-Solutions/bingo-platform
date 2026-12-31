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
    void disabledStateChangingJobsDoNotStartSessionsDrawClaimsOrReportSweeps() {
        BingoGameService bingoGameService = mock(BingoGameService.class);
        GameLiveDrawService liveDrawService = mock(GameLiveDrawService.class);
        GameDrawPolicyService drawPolicyService = mock(GameDrawPolicyService.class);
        ScheduledProcessHealthRegistry processHealth = new ScheduledProcessHealthRegistry();
        GameScheduledJobs jobs = new GameScheduledJobs(
                bingoGameService, liveDrawService, drawPolicyService, processHealth,
                false, false, false, false, false);

        jobs.runLiveDrawSweep();
        jobs.runAutomaticClaimSweep();
        jobs.reportOverdueUnclaimedWins();

        verify(bingoGameService, org.mockito.Mockito.never()).startDueScheduledSessions(any());
        verify(bingoGameService, org.mockito.Mockito.never()).processAutomaticWinClaimsForSweep();
        verify(bingoGameService, org.mockito.Mockito.never()).countOverdueUnclaimedWinsForSweep();
        verify(liveDrawService, org.mockito.Mockito.never()).advanceDueDraws(any());
        verify(drawPolicyService, org.mockito.Mockito.never()).activateDuePolicies(any());
    }

    @Test
    void scheduledSessionStartCanRunWithoutPolicyActivationOrLiveDraw() {
        BingoGameService bingoGameService = mock(BingoGameService.class);
        GameLiveDrawService liveDrawService = mock(GameLiveDrawService.class);
        GameDrawPolicyService drawPolicyService = mock(GameDrawPolicyService.class);
        ScheduledProcessHealthRegistry processHealth = new ScheduledProcessHealthRegistry();
        GameScheduledJobs jobs = new GameScheduledJobs(
                bingoGameService, liveDrawService, drawPolicyService, processHealth,
                false, true, false, false, false);

        jobs.runLiveDrawSweep();

        verify(bingoGameService).startDueScheduledSessions(any());
        verify(liveDrawService, org.mockito.Mockito.never()).advanceDueDraws(any());
        verify(drawPolicyService, org.mockito.Mockito.never()).activateDuePolicies(any());
    }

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
        verify(bingoGameService, org.mockito.Mockito.never()).processAutomaticWinClaimsForSweep();
    }

    @Test
    void partialSessionFailuresDegradeClaimProcessingWithoutBlockingDrawSweep() {
        BingoGameService bingoGameService = mock(BingoGameService.class);
        GameLiveDrawService liveDrawService = mock(GameLiveDrawService.class);
        ScheduledProcessHealthRegistry processHealth = new ScheduledProcessHealthRegistry();
        when(liveDrawService.advanceDueDraws(any())).thenReturn(List.of());
        when(bingoGameService.processAutomaticWinClaimsForSweep()).thenReturn(result(3, 2, 1));
        GameScheduledJobs jobs = new GameScheduledJobs(
                bingoGameService, liveDrawService, mock(GameDrawPolicyService.class), processHealth);

        jobs.runLiveDrawSweep();
        jobs.runAutomaticClaimSweep();

        assertThat(processHealth.heartbeat(ScheduledProcessHealthRegistry.GAME_DRAW_SWEEP).lastSucceededAt()).isNotNull();
        assertThat(processHealth.heartbeat(ScheduledProcessHealthRegistry.AUTOMATIC_CLAIM_SWEEP).lastFailure())
                .isEqualTo(ScheduledProcessHealthRegistry.AUTOMATIC_CLAIM_SESSION_FAILURES);
        assertThat(processHealth.automaticClaimSweep().status()).isEqualTo("DEGRADED");
        assertThat(processHealth.automaticClaimSweep().sessionsEvaluated()).isEqualTo(3);
    }

    @Test
    void successfulClaimSweepPublishesMetricsOnItsOwnProcessHeartbeat() {
        BingoGameService bingoGameService = mock(BingoGameService.class);
        ScheduledProcessHealthRegistry processHealth = new ScheduledProcessHealthRegistry();
        when(bingoGameService.processAutomaticWinClaimsForSweep()).thenReturn(result(4, 4, 0));
        new GameScheduledJobs(bingoGameService, mock(GameLiveDrawService.class),
                mock(GameDrawPolicyService.class), processHealth).runAutomaticClaimSweep();

        assertThat(processHealth.heartbeat(ScheduledProcessHealthRegistry.AUTOMATIC_CLAIM_SWEEP)
                .lastSucceededAt()).isNotNull();
        assertThat(processHealth.automaticClaimSweep().sessionsEvaluated()).isEqualTo(4);
        assertThat(processHealth.automaticClaimSweep().status()).isEqualTo("HEALTHY");
    }

    @Test
    void allFailedSessionEvaluationsFailTheClaimCycle() {
        BingoGameService bingoGameService = mock(BingoGameService.class);
        GameLiveDrawService liveDrawService = mock(GameLiveDrawService.class);
        ScheduledProcessHealthRegistry processHealth = new ScheduledProcessHealthRegistry();
        when(liveDrawService.advanceDueDraws(any())).thenReturn(List.of());
        when(bingoGameService.processAutomaticWinClaimsForSweep()).thenReturn(result(2, 0, 2));
        new GameScheduledJobs(bingoGameService, liveDrawService, mock(GameDrawPolicyService.class), processHealth)
                .runAutomaticClaimSweep();

        assertThat(processHealth.heartbeat(ScheduledProcessHealthRegistry.AUTOMATIC_CLAIM_SWEEP).lastSucceededAt()).isNull();
        assertThat(processHealth.heartbeat(ScheduledProcessHealthRegistry.AUTOMATIC_CLAIM_SWEEP).lastFailure())
                .isEqualTo(ScheduledProcessHealthRegistry.AUTOMATIC_CLAIM_SWEEP_FAILED);
        assertThat(processHealth.automaticClaimSweep().status()).isEqualTo("FAILED");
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
        when(bingoGameService.processAutomaticWinClaimsForSweep())
                .thenThrow(new IllegalStateException("temporary claim sweep failure"))
                .thenReturn(result(1, 1, 0));
        GameScheduledJobs jobs = new GameScheduledJobs(
                bingoGameService, liveDrawService, mock(GameDrawPolicyService.class), processHealth);

        assertThatThrownBy(jobs::runAutomaticClaimSweep)
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("temporary claim sweep failure");
        jobs.runAutomaticClaimSweep();

        verify(bingoGameService, times(2)).processAutomaticWinClaimsForSweep();
        var heartbeat = processHealth.heartbeat(ScheduledProcessHealthRegistry.AUTOMATIC_CLAIM_SWEEP);
        assertThat(heartbeat.lastSucceededAt()).isNotNull();
        assertThat(heartbeat.consecutiveFailures()).isZero();
    }

    private BingoGameService.AutomaticClaimSweepResult result(int total, int succeeded, int failed) {
        return new BingoGameService.AutomaticClaimSweepResult(total, succeeded, failed, 0, 0L, 0L, 0, 0, 12,
                java.time.Instant.now());
    }
}
