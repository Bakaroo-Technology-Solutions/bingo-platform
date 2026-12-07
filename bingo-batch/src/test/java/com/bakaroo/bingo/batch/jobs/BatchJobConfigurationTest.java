package com.bakaroo.bingo.batch.jobs;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.bakaroo.bingo.batch.api.BatchApiDtos.LiveDrawSweepResult;
import com.bakaroo.bingo.batch.api.BatchApiDtos.UnclaimedWinReportResult;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.springframework.batch.core.job.Job;
import org.springframework.batch.core.job.parameters.JobParametersBuilder;
import org.springframework.batch.core.launch.JobLauncher;
import org.springframework.batch.core.launch.support.TaskExecutorJobLauncher;
import org.springframework.batch.core.listener.JobExecutionListener;
import org.springframework.batch.core.repository.JobRepository;
import org.springframework.batch.core.step.Step;
import org.springframework.batch.core.step.StepContribution;
import org.springframework.batch.core.step.StepExecution;
import org.springframework.batch.core.scope.context.ChunkContext;
import org.springframework.batch.core.step.tasklet.Tasklet;
import org.springframework.batch.core.step.tasklet.TaskletStep;
import org.springframework.batch.infrastructure.item.ExecutionContext;
import org.springframework.core.task.TaskExecutor;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.transaction.PlatformTransactionManager;

class BatchJobConfigurationTest {

    private final BatchJobConfiguration configuration = new BatchJobConfiguration();

    @Test
    void buildsBothJobsAndExecutesLiveDrawSweepTasklet() throws Exception {
        JobRepository jobRepository = mock(JobRepository.class);
        Step liveStep = mock(Step.class);
        Step reportStep = mock(Step.class);
        JobExecutionListener listener = mock(JobExecutionListener.class);

        Job liveJob = configuration.liveDrawSweepJob(jobRepository, liveStep, listener);
        Job reportJob = configuration.unclaimedWinReportJob(jobRepository, reportStep, listener);

        assertEquals("liveDrawSweepJob", liveJob.getName());
        assertEquals("unclaimedWinReportJob", reportJob.getName());

        var client = mock(BackendGameOperationsClient.class);
        when(client.runLiveDrawSweep(Instant.parse("2026-01-01T00:00:00Z")))
                .thenReturn(new LiveDrawSweepResult(2, 3));
        Step step = configuration.liveDrawSweepStep(
                jobRepository, mock(PlatformTransactionManager.class), client);
        StepExecution stepExecution = stepExecution(true);
        var contribution = new StepContribution(stepExecution);

        assertEquals(
                org.springframework.batch.infrastructure.repeat.RepeatStatus.FINISHED,
                tasklet(step).execute(contribution, mock(ChunkContext.class)));
        assertEquals(2, stepExecution.getExecutionContext().getInt("sessionsStarted"));
        assertEquals(3, stepExecution.getExecutionContext().getInt("drawsAdvanced"));
        assertEquals(5, contribution.getWriteCount());
    }

    @Test
    void executesUnclaimedReportTaskletAndRequiresStableExecutionTime() throws Exception {
        var client = mock(BackendGameOperationsClient.class);
        when(client.runUnclaimedWinReport()).thenReturn(new UnclaimedWinReportResult(2, 1));
        Step step = configuration.unclaimedWinReportStep(
                mock(JobRepository.class), mock(PlatformTransactionManager.class), client);
        StepExecution execution = stepExecution(true);
        var contribution = new StepContribution(execution);

        tasklet(step).execute(contribution, mock(ChunkContext.class));

        assertEquals(2, execution.getExecutionContext().getInt("overdueWins"));
        assertEquals(1, execution.getExecutionContext().getInt("stuckSessions"));
        assertEquals(3, contribution.getReadCount());

        assertThrows(
                IllegalStateException.class,
                () -> tasklet(configuration.liveDrawSweepStep(
                        mock(JobRepository.class),
                        mock(PlatformTransactionManager.class),
                        client))
                        .execute(new StepContribution(stepExecution(false)), mock(ChunkContext.class)));
    }

    @Test
    void configuresBoundedTaskExecutorAndJobLauncher() throws Exception {
        JobRepository repository = mock(JobRepository.class);
        TaskExecutor executor = configuration.batchJobTaskExecutor();
        assertInstanceOf(ThreadPoolTaskExecutor.class, executor);
        assertEquals(2, ((ThreadPoolTaskExecutor) executor).getCorePoolSize());
        assertEquals(4, ((ThreadPoolTaskExecutor) executor).getMaxPoolSize());

        JobLauncher launcher = configuration.jobLauncher(repository, executor);
        assertInstanceOf(TaskExecutorJobLauncher.class, launcher);
        ((ThreadPoolTaskExecutor) executor).shutdown();
    }

    private static Tasklet tasklet(Step step) {
        return ((TaskletStep) step).getTasklet();
    }

    private static StepExecution stepExecution(boolean includeExecutionTime) {
        StepExecution execution = mock(StepExecution.class);
        var parameters = new JobParametersBuilder();
        if (includeExecutionTime) {
            parameters.addLong("executionAt", Instant.parse("2026-01-01T00:00:00Z").toEpochMilli(), false);
        }
        when(execution.getJobParameters()).thenReturn(parameters.toJobParameters());
        when(execution.getExecutionContext()).thenReturn(new ExecutionContext());
        return execution;
    }
}
