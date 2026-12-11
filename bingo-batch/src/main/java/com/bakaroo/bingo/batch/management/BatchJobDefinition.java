package com.bakaroo.bingo.batch.management;

import java.util.List;

public record BatchJobDefinition(
        String name,
        String description,
        boolean canPause,
        boolean canEditSchedule,
        boolean canEditTimeZone,
        boolean canRunNow,
        boolean canRestart) {

    public static final String LIVE_DRAW_SWEEP = "liveDrawSweepJob";
    public static final String UNCLAIMED_WIN_REPORT = "unclaimedWinReportJob";

    private static final List<BatchJobDefinition> ALL = List.of(
            new BatchJobDefinition(
                    LIVE_DRAW_SWEEP,
                    "Starts due sessions and advances due game draws using the backend game rules.",
                    true,
                    false,
                    false,
                    true,
                    true),
            new BatchJobDefinition(
                    UNCLAIMED_WIN_REPORT,
                    "Reports overdue unclaimed wins and sessions requiring staff review; it does not expire claims.",
                    true,
                    true,
                    false,
                    true,
                    true));

    public static List<BatchJobDefinition> all() {
        return ALL;
    }

    public static BatchJobDefinition require(String name) {
        return ALL.stream()
                .filter(definition -> definition.name().equals(name))
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException("Unknown batch job"));
    }
}
