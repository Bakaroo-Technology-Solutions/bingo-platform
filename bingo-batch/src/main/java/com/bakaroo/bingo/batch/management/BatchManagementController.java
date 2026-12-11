package com.bakaroo.bingo.batch.management;

import com.bakaroo.bingo.batch.api.BatchApiDtos.ActionAcceptedResponse;
import com.bakaroo.bingo.batch.api.BatchApiDtos.EnabledStateRequest;
import com.bakaroo.bingo.batch.api.BatchApiDtos.EnabledStateResponse;
import com.bakaroo.bingo.batch.api.BatchApiDtos.JobExecutionDetailResponse;
import com.bakaroo.bingo.batch.api.BatchApiDtos.JobExecutionPageResponse;
import com.bakaroo.bingo.batch.api.BatchApiDtos.JobSummaryResponse;
import com.bakaroo.bingo.batch.api.BatchApiDtos.LaunchRequest;
import com.bakaroo.bingo.batch.api.BatchApiDtos.ScheduleChangeResponse;
import com.bakaroo.bingo.batch.api.BatchApiDtos.SchedulePreviewResponse;
import com.bakaroo.bingo.batch.api.BatchApiDtos.ScheduleUpdateRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import java.util.List;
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
@RequestMapping("/internal/management")
@Validated
public class BatchManagementController {

    private final BatchJobManagementService management;

    public BatchManagementController(BatchJobManagementService management) {
        this.management = management;
    }

    @GetMapping("/jobs")
    public List<JobSummaryResponse> jobs() {
        return management.listJobs();
    }

    @GetMapping("/jobs/{jobName}")
    public JobSummaryResponse job(@PathVariable String jobName) {
        return management.job(jobName);
    }

    @GetMapping("/jobs/{jobName}/executions")
    public JobExecutionPageResponse executions(
            @PathVariable String jobName,
            @RequestParam(defaultValue = "0") @Min(0) @Max(100_000) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return management.executions(jobName, page, size);
    }

    @GetMapping("/jobs/{jobName}/executions/{executionId}")
    public JobExecutionDetailResponse execution(
            @PathVariable String jobName,
            @PathVariable long executionId) {
        return management.execution(jobName, executionId);
    }

    @PostMapping("/jobs/{jobName}/schedule-preview")
    public SchedulePreviewResponse previewSchedule(
            @PathVariable String jobName,
            @Valid @RequestBody ScheduleUpdateRequest request) {
        return management.previewSchedule(jobName, request);
    }

    @PutMapping("/jobs/{jobName}/schedule")
    public ScheduleChangeResponse updateSchedule(
            @PathVariable String jobName,
            @Valid @RequestBody ScheduleUpdateRequest request) {
        return management.updateSchedule(jobName, request);
    }

    @PutMapping("/jobs/{jobName}/enabled")
    public EnabledStateResponse updateEnabled(
            @PathVariable String jobName,
            @Valid @RequestBody EnabledStateRequest request) {
        return management.updateEnabled(jobName, request.enabled(), request.requestId());
    }

    @PostMapping("/jobs/{jobName}/run")
    public ActionAcceptedResponse run(
            @PathVariable String jobName,
            @Valid @RequestBody LaunchRequest request) {
        return management.startJob(jobName, request.requestId());
    }

    @PostMapping("/executions/{executionId}/restart")
    public ActionAcceptedResponse restart(
            @PathVariable long executionId,
            @Valid @RequestBody LaunchRequest request) {
        return management.restartExecution(executionId, request.requestId());
    }
}
