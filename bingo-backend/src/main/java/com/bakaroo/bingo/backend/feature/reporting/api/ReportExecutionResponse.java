package com.bakaroo.bingo.backend.feature.reporting.api;

import java.time.Instant;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public record ReportExecutionResponse(
        String reportId,
        Instant generatedAt,
        String reportingTimezone,
        int page,
        int pageSize,
        long totalRows,
        long executionTimeMillis,
        Map<String, Object> summary,
        List<Map<String, Object>> rows) {
    public ReportExecutionResponse {
        summary = Collections.unmodifiableMap(new LinkedHashMap<>(summary));
        rows = rows.stream().map(row -> Collections.unmodifiableMap(new LinkedHashMap<>(row))).toList();
    }
}
