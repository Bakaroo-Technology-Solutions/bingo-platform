package com.bakaroo.bingo.backend.feature.admin.controller;

import com.bakaroo.bingo.backend.feature.admin.dto.DashboardSystemHealthResponse;
import com.bakaroo.bingo.backend.feature.admin.service.DashboardSystemHealthService;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/admin/dashboard/system-health")
@PreAuthorize("hasAuthority('DASHBOARD_SYSTEM_HEALTH_VIEW')")
public class DashboardSystemHealthController {
    private final DashboardSystemHealthService health;

    public DashboardSystemHealthController(DashboardSystemHealthService health) {
        this.health = health;
    }

    @GetMapping
    public DashboardSystemHealthResponse get() {
        return health.get();
    }
}
