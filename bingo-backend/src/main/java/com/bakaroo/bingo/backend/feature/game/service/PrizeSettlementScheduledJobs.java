package com.bakaroo.bingo.backend.feature.game.service;

import com.bakaroo.bingo.backend.feature.admin.service.ScheduledProcessHealthRegistry;
import java.time.Instant;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(prefix = "app.game", name = "prize-settlement-scheduled-enabled",
        havingValue = "true", matchIfMissing = true)
public class PrizeSettlementScheduledJobs {
    private final BingoGameService games;
    private final ScheduledProcessHealthRegistry health;
    private final JdbcTemplate jdbc;

    public PrizeSettlementScheduledJobs(BingoGameService games, ScheduledProcessHealthRegistry health,
            JdbcTemplate jdbc) {
        this.games = games;
        this.health = health;
        this.jdbc = jdbc;
    }

    @Scheduled(fixedDelayString = "${app.game.prize-settlement-poll-interval:5000}")
    public void runCycle() {
        health.started("prize-settlement", Instant.now());
        try {
            int settled = games.processPendingPrizeSettlements();
            long backlog = jdbc.queryForObject(
                    "select count(*) from bingo_prize_entitlements where status='PENDING'", Long.class);
            health.succeeded("prize-settlement", Instant.now(), (long) settled, backlog);
        } catch (RuntimeException | Error failure) {
            health.failed("prize-settlement", Instant.now(), failure);
            throw failure;
        }
    }
}
