package com.bakaroo.bingo.backend.feature.reporting.api;

import java.time.Instant;
import java.util.List;

public record SavedReportResponse(String id, String name, String reportId, String preferredFormat,
        boolean favorite, ReportExecutionRequest configuration, Instant createdAt, Instant updatedAt,
        List<String> visibleColumns) {}
