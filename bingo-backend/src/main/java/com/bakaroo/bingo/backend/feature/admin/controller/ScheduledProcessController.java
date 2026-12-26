package com.bakaroo.bingo.backend.feature.admin.controller;

import com.bakaroo.bingo.backend.feature.admin.dto.ScheduledProcessControlRequest;
import com.bakaroo.bingo.backend.feature.admin.dto.ScheduledProcessControlResponse;
import com.bakaroo.bingo.backend.feature.admin.dto.ScheduledProcessesResponse;
import com.bakaroo.bingo.backend.feature.admin.service.ScheduledProcessControlService;
import com.bakaroo.bingo.backend.feature.admin.service.ScheduledProcessMonitoringService;
import com.bakaroo.bingo.backend.feature.auth.service.BingoUserPrincipal;
import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/admin/scheduled-processes")
@PreAuthorize("denyAll()")
public class ScheduledProcessController {
    private final ScheduledProcessMonitoringService monitoring;
    private final ScheduledProcessControlService controls;

    public ScheduledProcessController(ScheduledProcessMonitoringService monitoring,
            ScheduledProcessControlService controls) {
        this.monitoring = monitoring;
        this.controls = controls;
    }

    @GetMapping
    @PreAuthorize("hasAuthority('ADMIN_SCHEDULER_MANAGE')")
    public ScheduledProcessesResponse get() {
        return monitoring.get();
    }

    @PatchMapping("/{processId}")
    @PreAuthorize("hasAuthority('ADMIN_SCHEDULER_MANAGE')")
    public ScheduledProcessControlResponse update(@PathVariable String processId,
            @Valid @RequestBody ScheduledProcessControlRequest request,
            @AuthenticationPrincipal BingoUserPrincipal principal) {
        return controls.setEnabled(principal.getUser(), processId, request.enabled(), request.reason());
    }
}
