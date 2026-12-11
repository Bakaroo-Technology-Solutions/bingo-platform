package com.bakaroo.bingo.batch.management;

import java.time.Clock;
import java.time.Instant;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.batch.core.job.Job;
import org.springframework.batch.core.job.JobExecution;
import org.springframework.batch.core.job.parameters.JobParameters;
import org.springframework.batch.core.job.parameters.JobParametersBuilder;
import org.springframework.batch.core.launch.JobExecutionAlreadyRunningException;
import org.springframework.batch.core.launch.JobInstanceAlreadyCompleteException;
import org.springframework.batch.core.launch.JobOperator;
import org.springframework.batch.core.launch.JobRestartException;
import org.springframework.batch.core.repository.JobRepository;
import org.springframework.batch.core.job.parameters.InvalidJobParametersException;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(name = "app.batch.scheduler.enabled", havingValue = "true")
public class BatchSchedulePoller {

    private static final Logger log = LoggerFactory.getLogger(BatchSchedulePoller.class);

    private final BatchScheduleRepository schedules;
    private final JobRepository jobRepository;
    private final JobOperator jobOperator;
    private final java.util.Map<String, Job> jobs;
    private final Clock clock;

    public BatchSchedulePoller(
            BatchScheduleRepository schedules,
            JobRepository jobRepository,
            JobOperator jobOperator,
            java.util.Map<String, Job> jobs,
            Clock clock) {
        this.schedules = schedules;
        this.jobRepository = jobRepository;
        this.jobOperator = jobOperator;
        this.jobs = jobs;
        this.clock = clock;
    }

    @Scheduled(fixedDelayString = "${app.batch.scheduler.poll-interval:PT1S}")
    public void poll() {
        for (BatchJobDefinition definition : BatchJobDefinition.all()) {
            try {
                schedules.prepareOrFindActiveRun(definition.name(), clock.instant())
                        .ifPresent(schedule -> dispatch(definition, schedule));
            } catch (RuntimeException exception) {
                log.atError()
                        .addKeyValue("jobName", definition.name())
                        .addKeyValue("failureType", exception.getClass().getSimpleName())
                        .setCause(exception)
                        .log("Batch schedule poll failed; the persisted run remains eligible for recovery");
            }
        }
    }

    private void dispatch(BatchJobDefinition definition, BatchJobSchedule schedule) {
        Instant scheduledAt = schedule.activeScheduledAt();
        if (scheduledAt == null || schedule.activeExecutionAt() == null) {
            throw new IllegalStateException("Scheduled run is missing its stable execution window");
        }
        Job job = jobs.get(definition.name());
        if (job == null) {
            throw new IllegalStateException("Configured Spring Batch job is not registered");
        }
        JobParameters parameters = scheduledParameters(schedule);
        JobExecution previous = schedule.activeExecutionId() == null
                ? jobRepository.getLastJobExecution(definition.name(), parameters)
                : jobRepository.getJobExecution(schedule.activeExecutionId());
        if (previous != null) {
            if (previous.getStatus().isRunning()) {
                schedules.recordExecution(definition.name(), scheduledAt, previous.getId());
                return;
            }
            if (previous.getStatus().name().equals("COMPLETED")) {
                schedules.finishRun(definition.name(), scheduledAt);
                return;
            }
            if (previous.getStatus().name().equals("ABANDONED")) {
                log.atError()
                        .addKeyValue("jobName", definition.name())
                        .addKeyValue("executionId", previous.getId())
                        .log("Scheduled execution was abandoned and needs operator review");
                schedules.finishRun(definition.name(), scheduledAt);
                return;
            }
        }
        launch(definition, job, parameters, schedule);
    }

    private void launch(
            BatchJobDefinition definition,
            Job job,
            JobParameters parameters,
            BatchJobSchedule schedule) {
        try {
            JobExecution execution = jobOperator.run(job, parameters);
            schedules.recordExecution(definition.name(), schedule.activeScheduledAt(), execution.getId());
            log.atInfo()
                    .addKeyValue("jobName", definition.name())
                    .addKeyValue("executionId", execution.getId())
                    .addKeyValue("scheduledAt", schedule.activeScheduledAt())
                    .log("Scheduled Spring Batch execution accepted");
        } catch (JobExecutionAlreadyRunningException exception) {
            JobExecution running = jobRepository.getLastJobExecution(definition.name(), parameters);
            if (running == null) {
                throw new IllegalStateException("JobRepository reported a running execution without metadata", exception);
            }
            schedules.recordExecution(definition.name(), schedule.activeScheduledAt(), running.getId());
        } catch (JobInstanceAlreadyCompleteException exception) {
            schedules.finishRun(definition.name(), schedule.activeScheduledAt());
        } catch (JobRestartException | InvalidJobParametersException exception) {
            throw new IllegalStateException("Scheduled Spring Batch execution could not be started", exception);
        }
    }

    private static JobParameters scheduledParameters(BatchJobSchedule schedule) {
        return new JobParametersBuilder()
                .addString("triggerType", "scheduled", true)
                .addLong("scheduledWindow", schedule.activeScheduledAt().toEpochMilli(), true)
                .addLong("executionAt", schedule.activeExecutionAt().toEpochMilli(), false)
                .toJobParameters();
    }
}
