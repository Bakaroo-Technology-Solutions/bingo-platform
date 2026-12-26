package com.bakaroo.bingo.backend.feature.reporting.model;

import com.bakaroo.bingo.backend.feature.auth.permission.StaffPermission;
import java.time.Duration;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

public record ReportDefinition(
        String id,
        String name,
        String description,
        ReportCategory category,
        List<ReportColumnDefinition> columns,
        List<ReportFilterDefinition> filters,
        Set<String> supportedDateFields,
        List<ReportMetricDefinition> summaryMetrics,
        Set<String> visualizations,
        Set<String> sortableColumns,
        Set<String> groupableColumns,
        Set<String> exportFormats,
        Set<StaffPermission> requiredPermissions,
        Set<String> sensitiveFields,
        String drillDownTemplate,
        String legacyEndpoint,
        boolean executable,
        int maximumPeriodDays,
        int maximumPageSize,
        Duration timeout) {

    public ReportDefinition {
        columns = List.copyOf(columns);
        filters = List.copyOf(filters);
        supportedDateFields = orderedSet(supportedDateFields);
        summaryMetrics = List.copyOf(summaryMetrics);
        visualizations = orderedSet(visualizations);
        sortableColumns = orderedSet(sortableColumns);
        groupableColumns = orderedSet(groupableColumns);
        exportFormats = orderedSet(exportFormats);
        requiredPermissions = requiredPermissions.isEmpty()
                ? Set.of()
                : Collections.unmodifiableSet(new LinkedHashSet<>(requiredPermissions));
        sensitiveFields = orderedSet(sensitiveFields);
    }

    private static Set<String> orderedSet(Set<String> values) {
        return Collections.unmodifiableSet(new LinkedHashSet<>(values));
    }
}
