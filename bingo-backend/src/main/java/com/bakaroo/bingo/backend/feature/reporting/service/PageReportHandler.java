package com.bakaroo.bingo.backend.feature.reporting.service;

import com.bakaroo.bingo.backend.feature.reporting.api.ReportExecutionRequest;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import org.springframework.data.domain.Page;

public class PageReportHandler<T> implements ReportHandler {
    private static final TypeReference<Map<String, Object>> ROW_TYPE = new TypeReference<>() { };
    private final String reportId;
    private final Function<ReportExecutionRequest, Page<T>> report;
    private final ObjectMapper objectMapper;

    public PageReportHandler(String reportId, Function<ReportExecutionRequest, Page<T>> report,
            ObjectMapper objectMapper) {
        this.reportId = reportId;
        this.report = report;
        this.objectMapper = objectMapper;
    }

    @Override
    public String reportId() {
        return reportId;
    }

    @Override
    public ReportPage execute(ReportExecutionRequest request) {
        Page<T> result = report.apply(request);
        List<Map<String, Object>> rows = result.getContent().stream()
                .map(row -> objectMapper.convertValue(row, ROW_TYPE)).toList();
        return new ReportPage(rows, result.getTotalElements(), Map.of("rowCount", result.getTotalElements()));
    }
}
