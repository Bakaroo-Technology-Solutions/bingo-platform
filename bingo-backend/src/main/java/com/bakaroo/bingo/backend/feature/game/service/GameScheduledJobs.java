package com.bakaroo.bingo.backend.feature.game.service;

import com.bakaroo.bingo.backend.feature.admin.service.ScheduledProcessHealthRegistry;
import com.bakaroo.bingo.backend.feature.game.websocket.GameLiveDrawService;
import java.time.Instant;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/** Periodic game maintenance owned by the backend that owns the game state. */
@Component
@ConditionalOnProperty(prefix = "app.jobs", name = "enabled", havingValue = "true", matchIfMissing = true)
public class GameScheduledJobs {

    private static final Logger log = LoggerFactory.getLogger(GameScheduledJobs.class);

    private final BingoGameService bingoGameService;
    private final GameLiveDrawService liveDrawService;
    private final GameDrawPolicyService drawPolicyService;
    private final ScheduledProcessHealthRegistry processHealth;

    public GameScheduledJobs(BingoGameService bingoGameService, GameLiveDrawService liveDrawService,
            GameDrawPolicyService drawPolicyService, ScheduledProcessHealthRegistry processHealth) {
        this.bingoGameService = bingoGameService;
        this.liveDrawService = liveDrawService;
        this.drawPolicyService = drawPolicyService;
        this.processHealth = processHealth;
    }

    @Scheduled(
            fixedDelayString = "${app.jobs.live-draw-sweep-delay:1000}",
            initialDelayString = "${app.jobs.live-draw-sweep-initial-delay:0}")
    public void runLiveDrawSweep() {
        Instant executionAt = Instant.now();
        processHealth.started(ScheduledProcessHealthRegistry.GAME_DRAW_SWEEP, executionAt);
        try {
            drawPolicyService.activateDuePolicies(executionAt);
            int sessionsStarted = bingoGameService.startDueScheduledSessions(executionAt);
            int drawsAdvanced = liveDrawService.advanceDueDraws(executionAt).size();
            int automaticClaims = bingoGameService.submitAutomaticWinClaimsForSweep();
            if (sessionsStarted > 0 || drawsAdvanced > 0 || automaticClaims > 0) {
                log.info(
                        "Completed live game sweep: sessionsStarted={}, drawsAdvanced={}, automaticClaims={}",
                        sessionsStarted,
                        drawsAdvanced,
                        automaticClaims);
            }
            processHealth.succeeded(ScheduledProcessHealthRegistry.GAME_DRAW_SWEEP, Instant.now(),
                    (long) sessionsStarted + drawsAdvanced + automaticClaims, null);
        } catch (RuntimeException | Error failure) {
            processHealth.failed(ScheduledProcessHealthRegistry.GAME_DRAW_SWEEP, Instant.now(), failure);
            throw failure;
        }
    }

    @Scheduled(
            fixedDelayString = "${app.jobs.unclaimed-win-report-delay:300000}",
            initialDelayString = "${app.jobs.unclaimed-win-report-initial-delay:0}")
    public void reportOverdueUnclaimedWins() {
        Instant startedAt = Instant.now();
        processHealth.started(ScheduledProcessHealthRegistry.OVERDUE_WIN_SWEEP, startedAt);
        try {
            var counts = bingoGameService.countOverdueUnclaimedWinsForSweep();
            Instant observedAt = Instant.now();
            processHealth.recordOverdueWins(counts.overdueWins(), counts.stuckClosedSessions(), observedAt);
            processHealth.succeeded(ScheduledProcessHealthRegistry.OVERDUE_WIN_SWEEP, observedAt,
                    (long) counts.overdueWins() + counts.stuckClosedSessions(), null);
            log.info(
                    "Overdue unclaimed win report: overdueWins={}, stuckClosedSessions={}",
                    counts.overdueWins(),
                    counts.stuckClosedSessions());
        } catch (RuntimeException | Error failure) {
            processHealth.failed(ScheduledProcessHealthRegistry.OVERDUE_WIN_SWEEP, Instant.now(), failure);
            throw failure;
        }
    }
}
