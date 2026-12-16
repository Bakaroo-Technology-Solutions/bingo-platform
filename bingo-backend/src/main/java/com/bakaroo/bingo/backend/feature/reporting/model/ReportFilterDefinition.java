package com.bakaroo.bingo.backend.feature.reporting.model;

import java.util.List;

public record ReportFilterDefinition(
        String key,
        String label,
        ReportDataType dataType,
        boolean required,
        List<String> allowedValues) {
    public ReportFilterDefinition {
        allowedValues = allowedValues == null ? List.of() : List.copyOf(allowedValues);
    }
}
