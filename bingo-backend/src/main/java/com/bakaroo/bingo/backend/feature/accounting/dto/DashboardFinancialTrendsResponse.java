package com.bakaroo.bingo.backend.feature.accounting.dto;

import java.time.Instant;
import java.util.List;

public record DashboardFinancialTrendsResponse(Instant generatedAt, String businessTimezone,
        String currency, int days, List<DashboardFinancialTrendDay> daily) { }
