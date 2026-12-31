package com.bakaroo.bingo.backend.feature.game.service;

import com.bakaroo.bingo.backend.feature.admin.service.ScheduledProcessHealthRegistry;
import com.bakaroo.bingo.backend.feature.game.websocket.GameLiveDrawService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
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
    private final boolean liveDrawEnabled;
    private final boolean scheduledSessionStartEnabled;
    private final boolean policyActivationEnabled;
    private final boolean automaticClaimSweepEnabled;
    private final boolean overdueWinReportEnabled;

    @Autowired
    public GameScheduledJobs(BingoGameService bingoGameService, GameLiveDrawService liveDrawService,
            GameDrawPolicyService drawPolicyService, ScheduledProcessHealthRegistry processHealth,
            @Value("${app.jobs.live-draw-enabled:true}") boolean liveDrawEnabled,
            @Value("${app.jobs.scheduled-session-start-enabled:true}") boolean scheduledSessionStartEnabled,
            @Value("${app.jobs.policy-activation-enabled:true}") boolean policyActivationEnabled,
            @Value("${app.jobs.automatic-claim-sweep-enabled:true}") boolean automaticClaimSweepEnabled,
            @Value("${app.jobs.unclaimed-win-report-enabled:true}") boolean overdueWinReportEnabled) {
        this.bingoGameService = bingoGameService;
        this.liveDrawService = liveDrawService;
        this.drawPolicyService = drawPolicyService;
        this.processHealth = processHealth;
        this.liveDrawEnabled = liveDrawEnabled;
        this.scheduledSessionStartEnabled = scheduledSessionStartEnabled;
        this.policyActivationEnabled = policyActivationEnabled;
        this.automaticClaimSweepEnabled = automaticClaimSweepEnabled;
        this.overdueWinReportEnabled = overdueWinReportEnabled;
    }

    GameScheduledJobs(BingoGameService bingoGameService, GameLiveDrawService liveDrawService,
            GameDrawPolicyService drawPolicyService, ScheduledProcessHealthRegistry processHealth) {
        this(bingoGameService, liveDrawService, drawPolicyService, processHealth,
                true, true, true, true, true);
    }

    @Scheduled(
            fixedDelayString = "${app.jobs.live-draw-sweep-delay:1000}",
            initialDelayString = "${app.jobs.live-draw-sweep-initial-delay:0}")
    public void runLiveDrawSweep() {
        if (!liveDrawEnabled && !scheduledSessionStartEnabled && !policyActivationEnabled) return;
        Instant executionAt = Instant.now();
        processHealth.started(ScheduledProcessHealthRegistry.GAME_DRAW_SWEEP, executionAt);
        try {
            if (policyActivationEnabled) {
                drawPolicyService.activateDuePolicies(executionAt);
            }
            int sessionsStarted = scheduledSessionStartEnabled
                    ? bingoGameService.startDueScheduledSessions(executionAt) : 0;
            int drawsAdvanced = liveDrawEnabled
                    ? liveDrawService.advanceDueDraws(executionAt).size() : 0;
            Instant completedAt = Instant.now();
            if (sessionsStarted > 0 || drawsAdvanced > 0) {
                log.info(
                        "Completed live game sweep: sessionsStarted={}, drawsAdvanced={}",
                        sessionsStarted,
                        drawsAdvanced);
            }
            processHealth.succeeded(ScheduledProcessHealthRegistry.GAME_DRAW_SWEEP, completedAt,
                    (long) sessionsStarted + drawsAdvanced, null);
        } catch (RuntimeException | Error failure) {
            processHealth.failed(ScheduledProcessHealthRegistry.GAME_DRAW_SWEEP, Instant.now(), failure);
            throw failure;
        }
    }

    @Scheduled(
            fixedDelayString = "${app.jobs.automatic-claim-sweep-delay:1000}",
            initialDelayString = "${app.jobs.automatic-claim-sweep-initial-delay:1000}",
            scheduler = "automaticClaimTaskScheduler")
    public void runAutomaticClaimSweep() {
        if (!automaticClaimSweepEnabled) return;
        Instant startedAt = Instant.now();
        processHealth.started(ScheduledProcessHealthRegistry.AUTOMATIC_CLAIM_SWEEP, startedAt);
        try {
            BingoGameService.AutomaticClaimSweepResult result = bingoGameService.processAutomaticWinClaimsForSweep();
            Instant completedAt = Instant.now();
            int claimsCreated = result.automaticClaimsCreated();
            processHealth.recordAutomaticClaimSweep(
                    result.sessionsEvaluated(), result.successfulSessionEvaluations(),
                    result.failedSessionEvaluations(), claimsCreated, result.ticketsEvaluated(),
                    result.eligibleClaimsAwaitingCreation(),
                    result.incompleteClosedSessionSweeps(), result.lastEvaluatedDrawSequence(),
                    result.durationMillis(), completedAt, result.lastSuccessfulProcessingAt());
            if (result.failedSessionEvaluations() == 0) {
                processHealth.succeeded(ScheduledProcessHealthRegistry.AUTOMATIC_CLAIM_SWEEP, completedAt,
                        (long) claimsCreated, null);
            } else if (result.successfulSessionEvaluations() == 0) {
                processHealth.failed(ScheduledProcessHealthRegistry.AUTOMATIC_CLAIM_SWEEP, completedAt,
                        ScheduledProcessHealthRegistry.AUTOMATIC_CLAIM_SWEEP_FAILED);
            } else {
                processHealth.degraded(ScheduledProcessHealthRegistry.AUTOMATIC_CLAIM_SWEEP, completedAt,
                        ScheduledProcessHealthRegistry.AUTOMATIC_CLAIM_SESSION_FAILURES);
            }
        } catch (RuntimeException | Error failure) {
            processHealth.failed(ScheduledProcessHealthRegistry.AUTOMATIC_CLAIM_SWEEP, Instant.now(), failure);
            throw failure;
        }
    }


    @Scheduled(
            fixedDelayString = "${app.jobs.unclaimed-win-report-delay:300000}",
            initialDelayString = "${app.jobs.unclaimed-win-report-initial-delay:0}")
    public void reportOverdueUnclaimedWins() {
        if (!overdueWinReportEnabled) return;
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
