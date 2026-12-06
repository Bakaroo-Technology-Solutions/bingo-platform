package com.bakaroo.bingo.backend.feature.batch.controller;

import com.bakaroo.bingo.backend.feature.batch.service.BatchJobsProxyService;
import com.fasterxml.jackson.databind.JsonNode;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/admin/batch-jobs")
@Validated
@PreAuthorize("hasAnyRole('ADMIN','SUPPORT')")
public class AdminBatchJobsController {

    private final BatchJobsProxyService batchJobs;

    public AdminBatchJobsController(BatchJobsProxyService batchJobs) {
        this.batchJobs = batchJobs;
    }

    @GetMapping
    public JsonNode jobs() {
        return batchJobs.jobs();
    }

    @GetMapping("/{jobName}")
    public JsonNode job(@PathVariable String jobName) {
        return batchJobs.job(jobName);
    }

    @GetMapping("/{jobName}/executions")
    public JsonNode executions(
            @PathVariable String jobName,
            @RequestParam(defaultValue = "0") @Min(0) @Max(100_000) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return batchJobs.executions(jobName, page, size);
    }

    @GetMapping("/{jobName}/executions/{executionId}")
    public JsonNode execution(@PathVariable String jobName, @PathVariable long executionId) {
        return batchJobs.execution(jobName, executionId);
    }

    @PostMapping("/{jobName}/schedule-preview")
    @PreAuthorize("hasRole('ADMIN')")
    public JsonNode previewSchedule(@PathVariable String jobName, @Valid @RequestBody JsonNode request) {
        return batchJobs.previewSchedule(jobName, request);
    }

    @PutMapping("/{jobName}/schedule")
    @PreAuthorize("hasRole('ADMIN')")
    public JsonNode updateSchedule(@PathVariable String jobName, @Valid @RequestBody JsonNode request) {
        return batchJobs.updateSchedule(jobName, request);
    }

    @PutMapping("/{jobName}/enabled")
    @PreAuthorize("hasRole('ADMIN')")
    public JsonNode updateEnabled(@PathVariable String jobName, @Valid @RequestBody JsonNode request) {
        return batchJobs.updateEnabled(jobName, request);
    }

    @PostMapping("/{jobName}/run")
    @PreAuthorize("hasRole('ADMIN')")
    public JsonNode startJob(@PathVariable String jobName, @Valid @RequestBody JsonNode request) {
        return batchJobs.startJob(jobName, request);
    }

    @PostMapping("/executions/{executionId}/restart")
    @PreAuthorize("hasRole('ADMIN')")
    public JsonNode restartJob(@PathVariable long executionId, @Valid @RequestBody JsonNode request) {
        return batchJobs.restartJob(executionId, request);
    }
}
