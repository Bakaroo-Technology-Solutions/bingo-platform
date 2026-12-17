package com.bakaroo.bingo.backend.feature.reporting.api;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.LocalTime;
import java.util.List;

public record ScheduledReportRequest(
        @NotBlank @Size(max = 120) String name,
        @NotBlank @Size(max = 100) String reportId,
        @Valid ReportExecutionRequest configuration,
        @NotBlank @Size(max = 10) String preferredFormat,
        @NotBlank String frequency,
        @NotNull LocalTime localExecutionTime,
        @NotBlank @Size(max = 64) String timezone,
        Integer dayOfWeek,
        Integer dayOfMonth,
        @NotBlank String relativePeriod,
        boolean enabled,
        List<String> visibleColumns) {}
