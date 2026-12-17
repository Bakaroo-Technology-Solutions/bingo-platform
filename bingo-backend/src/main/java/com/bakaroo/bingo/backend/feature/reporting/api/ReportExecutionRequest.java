package com.bakaroo.bingo.backend.feature.reporting.api;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.time.Instant;
import java.util.Map;

public record ReportExecutionRequest(
        @NotNull Instant from,
        @NotNull Instant to,
        String dateField,
        String timezone,
        Map<String, String> filters,
        @Min(0) Integer page,
        @Min(1) Integer pageSize,
        String sortBy,
        String sortDirection,
        String groupBy) {

    public ReportExecutionRequest {
        filters = filters == null ? Map.of() : Collections.unmodifiableMap(new LinkedHashMap<>(filters));
    }
}
