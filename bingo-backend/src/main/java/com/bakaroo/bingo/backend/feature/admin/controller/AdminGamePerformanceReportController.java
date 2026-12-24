package com.bakaroo.bingo.backend.feature.admin.controller;

import com.bakaroo.bingo.backend.common.validation.ReportRangeValidator;
import com.bakaroo.bingo.backend.feature.admin.dto.AdminGamePerformanceReportResponse;
import com.bakaroo.bingo.backend.feature.admin.service.AdminGamePerformanceReportService;
import com.bakaroo.bingo.backend.feature.game.entity.GameSessionState;
import java.time.Instant;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/admin/reports/game-performance")
@PreAuthorize("denyAll()")
public class AdminGamePerformanceReportController {
    private final AdminGamePerformanceReportService reportService;

    public AdminGamePerformanceReportController(AdminGamePerformanceReportService reportService) {
        this.reportService = reportService;
    }

    @GetMapping
        @PreAuthorize("hasAuthority('REPORT_VIEW')")
    public AdminGamePerformanceReportResponse report(
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant from,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant to,
            @RequestParam(required = false) String query,
            @RequestParam(required = false) String currency,
            @RequestParam(required = false) GameSessionState state,
            @PageableDefault(size = 100) Pageable pageable) {
        ReportRangeValidator.validate(from, to);
        return reportService.report(from, to, query, currency, state, pageable);
    }
}
