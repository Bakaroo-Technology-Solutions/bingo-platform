package com.bakaroo.bingo.backend.feature.admin.dto;

import java.time.Instant;

public record DashboardSystemHealthIndicator(String id, DashboardSystemHealthCategory category, String state,
        Long count, Instant lastObservedAt, String href) { }
