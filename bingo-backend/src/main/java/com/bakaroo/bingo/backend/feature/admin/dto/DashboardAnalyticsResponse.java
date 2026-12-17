package com.bakaroo.bingo.backend.feature.admin.dto;

import java.time.Instant;
import java.util.List;

public record DashboardAnalyticsResponse(Instant generatedAt, String businessTimezone, int days,
        long totalRegisteredPlayers, long activePlayerAccounts, long suspendedPlayerAccounts,
        long newRegistrationsToday, long participatingPlayersToday,
        List<DashboardAnalyticsDay> daily) { }
