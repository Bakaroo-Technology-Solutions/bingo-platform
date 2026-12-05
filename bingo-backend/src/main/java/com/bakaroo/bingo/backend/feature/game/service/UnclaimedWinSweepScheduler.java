package com.bakaroo.bingo.backend.feature.game.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Reports overdue CLOSED-session liabilities for staff action; it never creates claims or dispositions. */
@Component
public class UnclaimedWinSweepScheduler {
    private static final Logger log = LoggerFactory.getLogger(UnclaimedWinSweepScheduler.class);
    private final BingoGameService bingoGameService;

    public UnclaimedWinSweepScheduler(BingoGameService bingoGameService) {
        this.bingoGameService = bingoGameService;
    }

    @Scheduled(fixedDelayString = "${game.unclaimed-win-sweep-delay-ms:300000}")
    public void reportOverdueUnclaimedWins() {
        UnclaimedWinSweepCounts counts = bingoGameService.countOverdueUnclaimedWinsForSweep();
        if (counts.overdueWins() > 0 || counts.stuckClosedSessions() > 0) {
            log.warn("Closed bingo sessions require staff review; overdueWins={}, stuckSessions={}",
                    counts.overdueWins(), counts.stuckClosedSessions());
        }
    }
}
