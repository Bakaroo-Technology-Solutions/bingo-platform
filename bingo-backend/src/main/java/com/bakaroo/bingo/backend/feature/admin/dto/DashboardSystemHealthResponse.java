package com.bakaroo.bingo.backend.feature.admin.dto;

import java.time.Instant;
import java.util.List;

public record DashboardSystemHealthResponse(Instant generatedAt, List<DashboardSystemHealthIndicator> indicators) { }
