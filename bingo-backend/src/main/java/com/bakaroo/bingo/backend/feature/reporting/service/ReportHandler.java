package com.bakaroo.bingo.backend.feature.reporting.service;

import com.bakaroo.bingo.backend.feature.reporting.api.ReportExecutionRequest;
import java.util.List;
import java.util.Map;
import java.util.Collections;
import java.util.LinkedHashMap;

public interface ReportHandler {
    String reportId();

    ReportPage execute(ReportExecutionRequest request);

    record ReportPage(List<Map<String, Object>> rows, long totalRows, Map<String, Object> summary) {
        public ReportPage {
            rows = rows.stream().map(row -> Collections.unmodifiableMap(new LinkedHashMap<>(row))).toList();
            summary = Map.copyOf(summary);
        }
    }
}
