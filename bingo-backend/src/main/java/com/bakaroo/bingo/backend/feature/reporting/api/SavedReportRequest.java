package com.bakaroo.bingo.backend.feature.reporting.api;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.util.List;

public record SavedReportRequest(
        @NotBlank @Size(max = 120) String name,
        @NotBlank @Size(max = 100) String reportId,
        @Valid ReportExecutionRequest configuration,
        @NotBlank @Size(max = 10) String preferredFormat,
        boolean favorite,
        List<String> visibleColumns) {}
