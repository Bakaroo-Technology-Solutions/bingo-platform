package com.bakaroo.bingo.backend.feature.reporting.api;

import java.time.Instant;
import java.util.List;

public record ReportScheduleResponse(String id, String name, String reportId, String preferredFormat,
        String frequency, String localExecutionTime, String timezone, Integer dayOfWeek, Integer dayOfMonth,
        String relativePeriod, boolean enabled, Instant nextExecutionAt, Instant lastExecutionAt,
        ReportExecutionRequest configuration,List<String> visibleColumns) {}
