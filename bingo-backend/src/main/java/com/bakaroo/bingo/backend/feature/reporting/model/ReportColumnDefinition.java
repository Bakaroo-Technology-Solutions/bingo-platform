package com.bakaroo.bingo.backend.feature.reporting.model;

public record ReportColumnDefinition(
        String key,
        String label,
        ReportDataType dataType,
        String format,
        boolean sensitive,
        String currencyField) {
}
