package com.bakaroo.bingo.backend.feature.admin.dto;

import java.util.List;

public record AdminGamePerformanceReportResponse(
        List<AdminGamePerformanceSessionResponse> content,
        int page,
        int size,
        long totalElements,
        int totalPages,
        boolean first,
        boolean last,
        List<AdminGamePerformanceCurrencyTotals> currencyTotals) {
}
