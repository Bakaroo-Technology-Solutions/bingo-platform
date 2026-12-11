package com.bakaroo.bingo.batch.management;

import com.bakaroo.bingo.batch.api.BatchApiDtos.ActionAcceptedResponse;
import com.bakaroo.bingo.batch.api.BatchApiDtos.EnabledStateResponse;
import com.bakaroo.bingo.batch.api.BatchApiDtos.JobExecutionDetailResponse;
import com.bakaroo.bingo.batch.api.BatchApiDtos.JobExecutionPageResponse;
import com.bakaroo.bingo.batch.api.BatchApiDtos.JobExecutionSummaryResponse;
import com.bakaroo.bingo.batch.api.BatchApiDtos.JobSummaryResponse;
import com.bakaroo.bingo.batch.api.BatchApiDtos.ScheduleChangeResponse;
import com.bakaroo.bingo.batch.api.BatchApiDtos.SchedulePreviewResponse;
import com.bakaroo.bingo.batch.api.BatchApiDtos.ScheduleUpdateRequest;
import com.bakaroo.bingo.batch.api.BatchApiDtos.StepExecutionResponse;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.springframework.batch.core.BatchStatus;
import org.springframework.batch.core.job.Job;
import org.springframework.batch.core.job.JobExecution;
import org.springframework.batch.core.job.JobInstance;
import org.springframework.batch.core.job.parameters.JobParameters;
import org.springframework.batch.core.job.parameters.JobParametersBuilder;
import org.springframework.batch.core.launch.JobExecutionAlreadyRunningException;
import org.springframework.batch.core.launch.JobInstanceAlreadyCompleteException;
import org.springframework.batch.core.launch.JobOperator;
import org.springframework.batch.core.launch.JobRestartException;
import org.springframework.batch.core.repository.JobRepository;
import org.springframework.batch.core.step.StepExecution;
import org.springframework.batch.infrastructure.item.ExecutionContext;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class BatchJobManagementService {

    private static final int DEFAULT_PAGE_SIZE = 20;
    private static final int MAX_PAGE_SIZE = 100;

    private final Map<String, Job> jobs;
    private final JobRepository jobRepository;
    private final JobOperator jobOperator;
    private final BatchScheduleRepository schedules;
    private final BatchActionRequestRepository actionRequests;
    private final JdbcTemplate jdbcTemplate;
    private final Clock clock;

    public BatchJobManagementService(
            Map<String, Job> jobs,
            JobRepository jobRepository,
            JobOperator jobOperator,
            BatchScheduleRepository schedules,
            BatchActionRequestRepository actionRequests,
            JdbcTemplate jdbcTemplate,
            Clock clock) {
        this.jobs = jobs;
        this.jobRepository = jobRepository;
        this.jobOperator = jobOperator;
        this.schedules = schedules;
        this.actionRequests = actionRequests;
        this.jdbcTemplate = jdbcTemplate;
        this.clock = clock;
    }

    public List<JobSummaryResponse> listJobs() {
        return BatchJobDefinition.all().stream()
                .map(this::jobSummary)
                .toList();
    }

    public JobSummaryResponse job(String jobName) {
        return jobSummary(requireDefinition(jobName));
    }

    public JobExecutionPageResponse executions(String jobName, int page, int requestedSize) {
        requireDefinition(jobName);
        int size = requestedSize < 1 ? DEFAULT_PAGE_SIZE : Math.min(requestedSize, MAX_PAGE_SIZE);
        if (page < 0 || page > 100_000) {
            throw badRequest("INVALID_PAGE", "Page index must be between 0 and 100000");
        }
        Long total = jdbcTemplate.queryForObject(
                """
                SELECT COUNT(*)
                FROM BATCH_JOB_EXECUTION execution
                JOIN BATCH_JOB_INSTANCE instance
                    ON instance.JOB_INSTANCE_ID = execution.JOB_INSTANCE_ID
                WHERE instance.JOB_NAME = ?
                """,
                Long.class,
                jobName);
        long totalElements = total == null ? 0 : total;
        List<JobExecutionSummaryResponse> content = jdbcTemplate.query(
                """
                SELECT execution.JOB_EXECUTION_ID, execution.STATUS,
                       execution.START_TIME, execution.END_TIME
                FROM BATCH_JOB_EXECUTION execution
                JOIN BATCH_JOB_INSTANCE instance
                    ON instance.JOB_INSTANCE_ID = execution.JOB_INSTANCE_ID
                WHERE instance.JOB_NAME = ?
                ORDER BY execution.JOB_EXECUTION_ID DESC
                LIMIT ? OFFSET ?
                """,
                (resultSet, rowNumber) -> {
                    Instant startedAt = toInstant(resultSet.getTimestamp("START_TIME"));
                    Instant endedAt = toInstant(resultSet.getTimestamp("END_TIME"));
                    String status = resultSet.getString("STATUS");
                    return new JobExecutionSummaryResponse(
                            resultSet.getLong("JOB_EXECUTION_ID"),
                            status,
                            startedAt,
                            endedAt,
                            durationMillis(startedAt, endedAt),
                            failureSummary(status, List.of()));
                },
                jobName,
                size,
                (long) page * size);
        int totalPages = (int) Math.ceil((double) totalElements / size);
        return new JobExecutionPageResponse(
                content,
                page,
                size,
                totalElements,
                totalPages,
                page == 0,
                page + 1 >= totalPages);
    }

    public JobExecutionDetailResponse execution(String jobName, long executionId) {
        requireDefinition(jobName);
        JobExecution execution = jobRepository.getJobExecution(executionId);
        if (execution == null || !jobName.equals(execution.getJobInstance().getJobName())) {
            throw notFound("BATCH_EXECUTION_NOT_FOUND", "Batch execution was not found");
        }
        Instant startedAt = toInstant(execution.getStartTime());
        Instant endedAt = toInstant(execution.getEndTime());
        List<StepExecutionResponse> steps = execution.getStepExecutions().stream()
                .sorted(Comparator.comparing(StepExecution::getId))
                .map(this::stepSummary)
                .toList();
        return new JobExecutionDetailResponse(
                execution.getId(),
                jobName,
                execution.getStatus().name(),
                startedAt,
                endedAt,
                durationMillis(startedAt, endedAt),
                failureSummary(execution.getStatus().name(), execution.getAllFailureExceptions()),
                steps);
    }

    public SchedulePreviewResponse previewSchedule(String jobName, ScheduleUpdateRequest request) {
        BatchJobDefinition definition = requireDefinition(jobName);
        validateScheduleChange(definition, request);
        Instant nextRun = clock.instant().plusSeconds(request.intervalSeconds());
        return new SchedulePreviewResponse(
                Duration.ofSeconds(request.intervalSeconds()).toString(),
                "UTC",
                nextRun);
    }

    @Transactional
    public ScheduleChangeResponse updateSchedule(String jobName, ScheduleUpdateRequest request) {
        BatchJobDefinition definition = requireDefinition(jobName);
        validateScheduleChange(definition, request);
        String requestId = requireRequestId(request.requestId());
        BatchActionRequestRepository.ActionRequest action = actionRequests.getOrCreate(
                requestId,
                jobName,
                "SCHEDULE",
                null,
                clock.instant(),
                hashPayload(request.intervalSeconds() + "|" + request.timeZone()));
        BatchJobSchedule current = schedules.find(jobName);
        if ("COMPLETED".equals(action.status())) {
            return new ScheduleChangeResponse(
                    current.intervalSeconds(),
                    current.timeZone(),
                    current.intervalSeconds(),
                    current.timeZone(),
                    current.nextRunAt());
        }
        BatchJobSchedule previous = schedules.updateSchedule(jobName, request.intervalSeconds(), "UTC");
        actionRequests.updateStatus(requestId, "COMPLETED");
        current = schedules.find(jobName);
        return new ScheduleChangeResponse(
                previous.intervalSeconds(),
                previous.timeZone(),
                current.intervalSeconds(),
                current.timeZone(),
                current.nextRunAt());
    }

    @Transactional
    public EnabledStateResponse updateEnabled(String jobName, boolean enabled, String requestId) {
        BatchJobDefinition definition = requireDefinition(jobName);
        if (!definition.canPause()) {
            throw forbidden("BATCH_SCHEDULE_CONTROL_DENIED", "This job's schedule cannot be paused");
        }
        String validatedRequestId = requireRequestId(requestId);
        BatchActionRequestRepository.ActionRequest action = actionRequests.getOrCreate(
                validatedRequestId,
                jobName,
                enabled ? "ENABLE" : "PAUSE",
                null,
                clock.instant(),
                hashPayload(Boolean.toString(enabled)));
        BatchJobSchedule current = schedules.find(jobName);
        if ("COMPLETED".equals(action.status())) {
            return new EnabledStateResponse(
                    current.enabled(),
                    current.enabled(),
                    current.enabled() ? current.nextRunAt() : null);
        }
        BatchJobSchedule previous = schedules.updateEnabled(jobName, enabled);
        actionRequests.updateStatus(validatedRequestId, "COMPLETED");
        current = schedules.find(jobName);
        return new EnabledStateResponse(
                previous.enabled(),
                current.enabled(),
                current.enabled() ? current.nextRunAt() : null);
    }

    public ActionAcceptedResponse startJob(String jobName, String requestId) {
        BatchJobDefinition definition = requireDefinition(jobName);
        if (!definition.canRunNow()) {
            throw forbidden("BATCH_MANUAL_RUN_DENIED", "Manual launch is not permitted for this job");
        }
        String validatedRequestId = requireRequestId(requestId);
        BatchActionRequestRepository.ActionRequest request = actionRequests.getOrCreate(
                validatedRequestId,
                jobName,
                "RUN",
                null,
                clock.instant(),
                hashPayload("manual"));
        if ("REJECTED".equals(request.status())) {
            throw conflict("BATCH_JOB_ALREADY_RUNNING", "Another execution of this job is already running");
        }
        JobParameters parameters = new JobParametersBuilder()
                .addString("triggerType", "manual", true)
                .addString("requestId", validatedRequestId, true)
                .addLong("executionAt", request.executionAt().toEpochMilli(), false)
                .toJobParameters();
        return ensureActionLaunched(definition, request, parameters);
    }

    public ActionAcceptedResponse restartExecution(long executionId, String requestId) {
        JobExecution failedExecution = jobRepository.getJobExecution(executionId);
        if (failedExecution == null) {
            throw notFound("BATCH_EXECUTION_NOT_FOUND", "Batch execution was not found");
        }
        String jobName = failedExecution.getJobInstance().getJobName();
        BatchJobDefinition definition = requireDefinition(jobName);
        if (!definition.canRestart()) {
            throw forbidden("BATCH_RESTART_DENIED", "Restart is not permitted for this job");
        }
        if (failedExecution.getStatus() != BatchStatus.FAILED
                && failedExecution.getStatus() != BatchStatus.STOPPED) {
            throw conflict("BATCH_EXECUTION_NOT_RESTARTABLE", "Only failed or stopped executions can be restarted");
        }
        String validatedRequestId = requireRequestId(requestId);
        Long stableExecutionAt = failedExecution.getJobParameters().getLong("executionAt");
        BatchActionRequestRepository.ActionRequest request = actionRequests.getOrCreate(
                validatedRequestId,
                jobName,
                "RESTART",
                executionId,
                stableExecutionAt == null ? clock.instant() : Instant.ofEpochMilli(stableExecutionAt),
                hashPayload("restart|" + executionId));
        if (request.executionId() != null) {
            return accepted(request);
        }
        JobInstance instance = failedExecution.getJobInstance();
        JobExecution latest = jobRepository.getLastJobExecution(instance);
        if (latest != null && latest.getStatus().isRunning()) {
            actionRequests.updateExecution(validatedRequestId, latest.getId(), latest.getStatus().name());
            return accepted(actionRequests.find(validatedRequestId).orElseThrow());
        }
        if (latest != null && latest.getStatus() == BatchStatus.COMPLETED) {
            throw conflict("BATCH_EXECUTION_NOT_RESTARTABLE", "This job instance has already completed");
        }
        if (hasOtherRunningExecution(jobName)) {
            throw conflict("BATCH_JOB_ALREADY_RUNNING", "Another execution of this job is already running");
        }
        return launch(definition, request, failedExecution.getJobParameters());
    }

    private ActionAcceptedResponse ensureActionLaunched(
            BatchJobDefinition definition,
            BatchActionRequestRepository.ActionRequest request,
            JobParameters parameters) {
        if (request.executionId() != null) {
            return accepted(request);
        }
        JobExecution previous = jobRepository.getLastJobExecution(definition.name(), parameters);
        if (previous != null) {
            if (previous.getStatus().isRunning() || previous.getStatus() == BatchStatus.COMPLETED) {
                actionRequests.updateExecution(request.requestId(), previous.getId(), previous.getStatus().name());
                return accepted(actionRequests.find(request.requestId()).orElseThrow());
            }
        }
        if (hasOtherRunningExecution(definition.name())) {
            actionRequests.updateStatus(request.requestId(), "REJECTED");
            throw conflict("BATCH_JOB_ALREADY_RUNNING", "Another execution of this job is already running");
        }
        return launch(definition, request, parameters);
    }

    private ActionAcceptedResponse launch(
            BatchJobDefinition definition,
            BatchActionRequestRepository.ActionRequest request,
            JobParameters parameters) {
        try {
            JobExecution execution = jobOperator.run(requireJob(definition.name()), parameters);
            actionRequests.updateExecution(request.requestId(), execution.getId(), execution.getStatus().name());
            return accepted(actionRequests.find(request.requestId()).orElseThrow());
        } catch (JobExecutionAlreadyRunningException exception) {
            JobExecution running = jobRepository.getLastJobExecution(definition.name(), parameters);
            if (running == null) {
                throw conflict("BATCH_JOB_ALREADY_RUNNING", "Another execution of this job is already running");
            }
            actionRequests.updateExecution(request.requestId(), running.getId(), running.getStatus().name());
            return accepted(actionRequests.find(request.requestId()).orElseThrow());
        } catch (JobInstanceAlreadyCompleteException exception) {
            JobExecution completed = jobRepository.getLastJobExecution(definition.name(), parameters);
            if (completed == null) {
                throw conflict("BATCH_EXECUTION_ALREADY_COMPLETE", "This job instance has already completed");
            }
            actionRequests.updateExecution(request.requestId(), completed.getId(), completed.getStatus().name());
            return accepted(actionRequests.find(request.requestId()).orElseThrow());
        } catch (JobRestartException exception) {
            throw conflict("BATCH_EXECUTION_NOT_RESTARTABLE", "The selected job execution cannot be restarted");
        } catch (org.springframework.batch.core.job.parameters.InvalidJobParametersException exception) {
            throw badRequest("INVALID_BATCH_JOB_PARAMETERS", "The batch job parameters are invalid");
        }
    }

    private JobSummaryResponse jobSummary(BatchJobDefinition definition) {
        BatchJobSchedule schedule = schedules.find(definition.name());
        JobInstance lastInstance = jobRepository.getLastJobInstance(definition.name());
        JobExecution lastExecution = lastInstance == null ? null : jobRepository.getLastJobExecution(lastInstance);
        return new JobSummaryResponse(
                definition.name(),
                definition.description(),
                Duration.ofSeconds(schedule.intervalSeconds()).toString(),
                schedule.intervalSeconds(),
                schedule.timeZone(),
                schedule.enabled(),
                lastExecution == null ? "NEVER" : lastExecution.getStatus().name(),
                lastExecution == null ? null : toInstant(lastExecution.getStartTime()),
                schedule.enabled() && !schedule.hasActiveRun() ? schedule.nextRunAt() : null,
                definition.canPause(),
                definition.canEditSchedule(),
                definition.canEditTimeZone(),
                definition.canRunNow(),
                definition.canRestart());
    }

    private StepExecutionResponse stepSummary(StepExecution step) {
        ExecutionContext context = step.getExecutionContext();
        Instant startedAt = toInstant(step.getStartTime());
        Instant endedAt = toInstant(step.getEndTime());
        return new StepExecutionResponse(
                step.getStepName(),
                step.getStatus().name(),
                startedAt,
                endedAt,
                durationMillis(startedAt, endedAt),
                step.getReadCount(),
                step.getWriteCount(),
                step.getFilterCount(),
                step.getCommitCount(),
                step.getRollbackCount(),
                step.getSkipCount(),
                integerMetric(context, "sessionsStarted"),
                integerMetric(context, "drawsAdvanced"),
                integerMetric(context, "overdueWins"),
                integerMetric(context, "stuckSessions"));
    }

    private static Integer integerMetric(ExecutionContext context, String key) {
        return context.containsKey(key) ? context.getInt(key) : null;
    }

    private boolean hasOtherRunningExecution(String jobName) {
        return jobRepository.findRunningJobExecutions(jobName).stream().findAny().isPresent();
    }

    private BatchJobDefinition requireDefinition(String jobName) {
        try {
            BatchJobDefinition definition = BatchJobDefinition.require(jobName);
            requireJob(jobName);
            schedules.find(jobName);
            return definition;
        } catch (IllegalArgumentException exception) {
            throw notFound("BATCH_JOB_NOT_FOUND", "Batch job was not found");
        }
    }

    private Job requireJob(String jobName) {
        Job job = jobs.get(jobName);
        if (job == null) {
            throw notFound("BATCH_JOB_NOT_FOUND", "Batch job was not found");
        }
        return job;
    }

    private static void validateScheduleChange(BatchJobDefinition definition, ScheduleUpdateRequest request) {
        if (!definition.canEditSchedule()) {
            throw forbidden("BATCH_SCHEDULE_EDIT_DENIED", "This job's schedule cannot be edited");
        }
        if (request.intervalSeconds() < 10 || request.intervalSeconds() > 86_400) {
            throw badRequest("INVALID_BATCH_SCHEDULE", "Report interval must be between 10 and 86400 seconds");
        }
        if (!"UTC".equalsIgnoreCase(Objects.requireNonNullElse(request.timeZone(), ""))) {
            throw badRequest(
                    "INVALID_BATCH_TIME_ZONE",
                    "This fixed-delay schedule is timezone-independent and must remain UTC");
        }
    }

    private static String requireRequestId(String requestId) {
        try {
            UUID.fromString(requestId);
            return requestId;
        } catch (IllegalArgumentException | NullPointerException exception) {
            throw badRequest("INVALID_BATCH_REQUEST_ID", "A valid UUID idempotency request ID is required");
        }
    }

    private static String hashPayload(String payload) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(payload.getBytes(StandardCharsets.UTF_8));
            return java.util.HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is required for batch action idempotency", exception);
        }
    }

    private ActionAcceptedResponse accepted(BatchActionRequestRepository.ActionRequest request) {
        return new ActionAcceptedResponse(request.requestId(), request.executionId(), request.status());
    }

    private String failureSummary(String status, List<Throwable> failures) {
        if (status == null || status.equals(BatchStatus.COMPLETED.name())
                || status.equals(BatchStatus.STARTING.name())
                || status.equals(BatchStatus.STARTED.name())) {
            return null;
        }
        List<String> failureTypes = failures.stream()
                .map(Throwable::getClass)
                .map(Class::getSimpleName)
                .filter(name -> !name.isBlank())
                .distinct()
                .limit(3)
                .toList();
        return failureTypes.isEmpty()
                ? "Execution failed. Review step status and application logs."
                : "Execution failed (" + String.join(", ", failureTypes) + "). Review application logs.";
    }

    private Long durationMillis(Instant startedAt, Instant endedAt) {
        if (startedAt == null) {
            return null;
        }
        return Duration.between(startedAt, endedAt == null ? clock.instant() : endedAt).toMillis();
    }

    private static Instant toInstant(java.sql.Timestamp timestamp) {
        return timestamp == null ? null : timestamp.toInstant();
    }

    private static Instant toInstant(LocalDateTime timestamp) {
        return timestamp == null ? null : timestamp.toInstant(ZoneOffset.UTC);
    }

    private static BatchManagementException badRequest(String code, String message) {
        return new BatchManagementException(HttpStatus.BAD_REQUEST, code, message);
    }

    private static BatchManagementException forbidden(String code, String message) {
        return new BatchManagementException(HttpStatus.FORBIDDEN, code, message);
    }

    private static BatchManagementException notFound(String code, String message) {
        return new BatchManagementException(HttpStatus.NOT_FOUND, code, message);
    }

    private static BatchManagementException conflict(String code, String message) {
        return new BatchManagementException(HttpStatus.CONFLICT, code, message);
    }
}
