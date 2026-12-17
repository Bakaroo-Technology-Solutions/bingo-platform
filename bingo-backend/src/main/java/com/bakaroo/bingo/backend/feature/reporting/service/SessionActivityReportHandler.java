package com.bakaroo.bingo.backend.feature.reporting.service;

import com.bakaroo.bingo.backend.common.exception.BadRequestException;
import com.bakaroo.bingo.backend.feature.admin.dto.AdminSessionSummaryResponse;
import com.bakaroo.bingo.backend.feature.admin.service.AdminReadService;
import com.bakaroo.bingo.backend.feature.game.entity.GameSessionState;
import com.bakaroo.bingo.backend.feature.reporting.api.ReportExecutionRequest;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.Map;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Component;

@Component
public class SessionActivityReportHandler implements ReportHandler {
    public static final String ID = "game-session-activity";
    private static final TypeReference<Map<String, Object>> ROW_TYPE = new TypeReference<>() { };
    private final AdminReadService adminReadService;
    private final ObjectMapper objectMapper;

    public SessionActivityReportHandler(AdminReadService adminReadService, ObjectMapper objectMapper) {
        this.adminReadService = adminReadService;
        this.objectMapper = objectMapper;
    }

    @Override
    public String reportId() {
        return ID;
    }

    @Override
    public ReportPage execute(ReportExecutionRequest request) {
        Map<String, String> filters = request.filters();
        GameSessionState state = null;
        if (filters.containsKey("state") && !filters.get("state").isBlank()) {
            try {
                state = GameSessionState.valueOf(filters.get("state").trim().toUpperCase(java.util.Locale.ROOT));
            } catch (IllegalArgumentException exception) {
                throw new BadRequestException("INVALID_REPORT_FILTER", "Unsupported game session state");
            }
        }
        int pageNumber = request.page() == null ? 0 : request.page();
        int pageSize = request.pageSize() == null ? 50 : request.pageSize();
        Sort sort = Sort.unsorted();
        if (request.sortBy() != null && !request.sortBy().isBlank()) {
            Sort.Direction direction;
            try {
                direction = Sort.Direction.fromString(request.sortDirection() == null ? "ASC" : request.sortDirection());
            } catch (IllegalArgumentException exception) {
                throw new BadRequestException("INVALID_REPORT_SORT", "Sort direction must be ASC or DESC");
            }
            sort = Sort.by(direction, request.sortBy());
        }
        Page<AdminSessionSummaryResponse> result = adminReadService.sessionsReport(
                request.from(), request.to(), filters.get("query"), state, PageRequest.of(pageNumber, pageSize, sort));
        return new ReportPage(
                result.getContent().stream().map(row -> objectMapper.convertValue(row, ROW_TYPE)).toList(),
                result.getTotalElements(),
                Map.of("rowCount", result.getTotalElements()));
    }
}
