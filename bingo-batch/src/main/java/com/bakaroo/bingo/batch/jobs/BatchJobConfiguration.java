package com.bakaroo.bingo.batch.jobs;

import com.bakaroo.bingo.batch.api.BatchApiDtos.LiveDrawSweepResult;
import com.bakaroo.bingo.batch.api.BatchApiDtos.UnclaimedWinReportResult;
import java.time.Instant;
import org.springframework.batch.core.job.builder.JobBuilder;
import org.springframework.batch.core.repository.JobRepository;
import org.springframework.batch.core.job.Job;
import org.springframework.batch.core.step.builder.StepBuilder;
import org.springframework.batch.core.step.Step;
import org.springframework.batch.core.step.StepExecution;
import org.springframework.batch.core.step.StepContribution;
import org.springframework.batch.core.step.tasklet.Tasklet;
import org.springframework.batch.infrastructure.repeat.RepeatStatus;
import org.springframework.batch.core.listener.JobExecutionListener;
import org.springframework.batch.core.launch.JobLauncher;
import org.springframework.batch.core.launch.support.TaskExecutorJobLauncher;
import org.springframework.core.task.TaskExecutor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.transaction.PlatformTransactionManager;

@Configuration
public class BatchJobConfiguration {

    @Bean
    Job liveDrawSweepJob(
            JobRepository jobRepository,
            Step liveDrawSweepStep,
            JobExecutionListener jobConcurrencyListener) {
        return new JobBuilder("liveDrawSweepJob", jobRepository)
                .listener(jobConcurrencyListener)
                .start(liveDrawSweepStep)
                .build();
    }

    @Bean
    Step liveDrawSweepStep(
            JobRepository jobRepository,
            PlatformTransactionManager transactionManager,
            BackendGameOperationsClient backendOperations) {
        Tasklet tasklet = (contribution, chunkContext) -> {
            Instant executionAt = executionAt(contribution);
            LiveDrawSweepResult result = backendOperations.runLiveDrawSweep(executionAt);
            StepExecution stepExecution = contribution.getStepExecution();
            stepExecution.getExecutionContext().putInt("sessionsStarted", result.sessionsStarted());
            stepExecution.getExecutionContext().putInt("drawsAdvanced", result.drawsAdvanced());
            contribution.incrementWriteCount(result.sessionsStarted() + result.drawsAdvanced());
            return RepeatStatus.FINISHED;
        };
        return new StepBuilder("liveDrawSweepStep", jobRepository)
                .tasklet(tasklet, transactionManager)
                .build();
    }

    @Bean
    Job unclaimedWinReportJob(
            JobRepository jobRepository,
            Step unclaimedWinReportStep,
            JobExecutionListener jobConcurrencyListener) {
        return new JobBuilder("unclaimedWinReportJob", jobRepository)
                .listener(jobConcurrencyListener)
                .start(unclaimedWinReportStep)
                .build();
    }

    @Bean
    Step unclaimedWinReportStep(
            JobRepository jobRepository,
            PlatformTransactionManager transactionManager,
            BackendGameOperationsClient backendOperations) {
        Tasklet tasklet = (contribution, chunkContext) -> {
            UnclaimedWinReportResult result = backendOperations.runUnclaimedWinReport();
            StepExecution stepExecution = contribution.getStepExecution();
            stepExecution.getExecutionContext().putInt("overdueWins", result.overdueWins());
            stepExecution.getExecutionContext().putInt("stuckSessions", result.stuckSessions());
            for (int count = result.overdueWins() + result.stuckSessions(); count > 0; count--) {
                contribution.incrementReadCount();
            }
            return RepeatStatus.FINISHED;
        };
        return new StepBuilder("unclaimedWinReportStep", jobRepository)
                .tasklet(tasklet, transactionManager)
                .build();
    }

    private static Instant executionAt(StepContribution contribution) {
        Long epochMillis = contribution.getStepExecution().getJobParameters().getLong("executionAt");
        if (epochMillis != null) {
            return Instant.ofEpochMilli(epochMillis);
        }
        throw new IllegalStateException("Job parameters are missing the stable executionAt value");
    }

    @Bean
    TaskExecutor batchJobTaskExecutor() {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(2);
        executor.setMaxPoolSize(4);
        executor.setQueueCapacity(20);
        executor.setThreadNamePrefix("bingo-batch-job-");
        executor.setRejectedExecutionHandler(new java.util.concurrent.ThreadPoolExecutor.AbortPolicy());
        executor.setWaitForTasksToCompleteOnShutdown(true);
        executor.setAwaitTerminationSeconds(30);
        return executor;
    }

    @Bean
    JobLauncher jobLauncher(JobRepository jobRepository, TaskExecutor batchJobTaskExecutor) throws Exception {
        TaskExecutorJobLauncher launcher = new TaskExecutorJobLauncher();
        launcher.setJobRepository(jobRepository);
        launcher.setTaskExecutor(batchJobTaskExecutor);
        launcher.afterPropertiesSet();
        return launcher;
    }
}
