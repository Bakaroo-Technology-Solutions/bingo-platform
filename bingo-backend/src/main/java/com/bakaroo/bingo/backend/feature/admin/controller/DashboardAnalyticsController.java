package com.bakaroo.bingo.backend.feature.admin.controller;

import com.bakaroo.bingo.backend.feature.admin.dto.DashboardAnalyticsResponse;
import com.bakaroo.bingo.backend.feature.admin.service.DashboardAnalyticsService;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/admin/dashboard/analytics")
@PreAuthorize("denyAll()")
public class DashboardAnalyticsController {
    private final DashboardAnalyticsService analytics;

    public DashboardAnalyticsController(DashboardAnalyticsService analytics) { this.analytics = analytics; }

    @GetMapping
    @PreAuthorize("hasAuthority('DASHBOARD_VIEW')")
    public DashboardAnalyticsResponse get(@RequestParam(defaultValue = "7") int days) {
        return analytics.get(days);
    }
}
