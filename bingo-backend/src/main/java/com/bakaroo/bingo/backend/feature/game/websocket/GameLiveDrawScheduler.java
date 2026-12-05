package com.bakaroo.bingo.backend.feature.game.websocket;

import com.bakaroo.bingo.backend.common.api.CorrelationIdFilter;
import java.time.Instant;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import com.bakaroo.bingo.backend.feature.game.service.BingoGameService;

@Component
@ConditionalOnProperty(name = "app.game.draw-scheduler-enabled", havingValue = "true", matchIfMissing = true)
public class GameLiveDrawScheduler {

    private static final Logger log = LoggerFactory.getLogger(GameLiveDrawScheduler.class);

    private final GameLiveDrawService liveDrawService;
    private final BingoGameService bingoGameService;

    public GameLiveDrawScheduler(GameLiveDrawService liveDrawService, BingoGameService bingoGameService) {
        this.liveDrawService = liveDrawService;
        this.bingoGameService = bingoGameService;
    }

    @Scheduled(fixedDelayString = "#{T(java.time.Duration).parse('${app.game.draw-check-interval:PT1S}').toMillis()}")
    public void runScheduledDraws() {
        runSweep("scheduled");
    }

    @EventListener(ApplicationReadyEvent.class)
    public void recoverOnStartup() {
        runSweep("startup_recovery");
    }

    private void runSweep(String jobName) {
        String previousCorrelationId = MDC.get(CorrelationIdFilter.MDC_KEY);
        MDC.put(CorrelationIdFilter.MDC_KEY, "job-" + UUID.randomUUID());
        long startedAt = System.nanoTime();
        try {
            Instant now = Instant.now();
            int started = bingoGameService.startDueScheduledSessions(now);
            var draws = liveDrawService.advanceDueDraws(now);
            if (started > 0 || !draws.isEmpty()) {
                log.atInfo()
                        .addKeyValue("operation", "game_live_draw_sweep")
                        .addKeyValue("outcome", "committed")
                        .addKeyValue("job", jobName)
                        .addKeyValue("startedSessionCount", started)
                        .addKeyValue("drawCount", draws.size())
                        .addKeyValue("durationMs", elapsedMillis(startedAt))
                        .log("Scheduled draw sweep completed");
            }
        } catch (RuntimeException exception) {
            log.atError()
                    .addKeyValue("operation", "game_live_draw_sweep")
                    .addKeyValue("outcome", "failed")
                    .addKeyValue("job", jobName)
                    .addKeyValue("durationMs", elapsedMillis(startedAt))
                    .addKeyValue("failureType", exception.getClass().getSimpleName())
                    .setCause(exception)
                    .log("Scheduled draw sweep failed");
        } finally {
            if (previousCorrelationId == null) {
                MDC.remove(CorrelationIdFilter.MDC_KEY);
            } else {
                MDC.put(CorrelationIdFilter.MDC_KEY, previousCorrelationId);
            }
        }
    }

    private static long elapsedMillis(long startedAt) {
        return Math.max(0, (System.nanoTime() - startedAt) / 1_000_000L);
    }
}
