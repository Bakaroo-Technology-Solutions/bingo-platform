package com.bakaroo.bingo.backend.feature.reporting.model;

public record ReportMetricDefinition(String key, String label, String description, ReportDataType dataType) {
}
