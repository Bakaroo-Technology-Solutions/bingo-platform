package com.bakaroo.bingo.backend.feature.admin.controller;

import com.bakaroo.bingo.backend.feature.admin.dto.DashboardGameOperationsResponse;
import com.bakaroo.bingo.backend.feature.admin.service.DashboardGameOperationsService;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/admin/dashboard")
@PreAuthorize("denyAll()")
public class DashboardGameOperationsController {
    private final DashboardGameOperationsService service;

    public DashboardGameOperationsController(DashboardGameOperationsService service) {
        this.service = service;
    }

    @GetMapping("/game-operations")
    @PreAuthorize("hasAuthority('DASHBOARD_VIEW')")
    public DashboardGameOperationsResponse gameOperations() {
        return service.get();
    }
}
