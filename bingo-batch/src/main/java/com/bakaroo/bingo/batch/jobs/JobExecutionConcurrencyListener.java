package com.bakaroo.bingo.batch.jobs;

import org.springframework.batch.core.job.JobExecution;
import org.springframework.batch.core.listener.JobExecutionListener;
import org.springframework.batch.core.repository.JobRepository;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Component;

@Component
public class JobExecutionConcurrencyListener implements JobExecutionListener {

    private final JdbcTemplate jdbcTemplate;
    private final JobRepository jobRepository;

    public JobExecutionConcurrencyListener(JdbcTemplate jdbcTemplate, JobRepository jobRepository) {
        this.jdbcTemplate = jdbcTemplate;
        this.jobRepository = jobRepository;
    }

    @Override
    public void beforeJob(JobExecution execution) {
        String jobName = execution.getJobInstance().getJobName();
        try {
            jdbcTemplate.update(
                    """
                    INSERT INTO bingo_batch_job_execution_lock
                        (job_name, job_execution_id, job_instance_id, locked_at)
                    VALUES (?, ?, ?, UTC_TIMESTAMP(3))
                    """,
                    jobName,
                    execution.getId(),
                    execution.getJobInstanceId());
        } catch (DuplicateKeyException duplicate) {
            Long currentExecutionId = jdbcTemplate.queryForObject(
                    "SELECT job_execution_id FROM bingo_batch_job_execution_lock WHERE job_name = ?",
                    Long.class,
                    jobName);
            JobExecution currentExecution = currentExecutionId == null
                    ? null
                    : jobRepository.getJobExecution(currentExecutionId);
            if (currentExecution != null && currentExecution.getStatus().isRunning()) {
                throw new IllegalStateException("Another execution of this job is already running", duplicate);
            }
            int replaced = jdbcTemplate.update(
                    """
                    UPDATE bingo_batch_job_execution_lock
                    SET job_execution_id = ?, job_instance_id = ?, locked_at = UTC_TIMESTAMP(3)
                    WHERE job_name = ? AND job_execution_id = ?
                    """,
                    execution.getId(),
                    execution.getJobInstanceId(),
                    jobName,
                    currentExecutionId);
            if (replaced != 1) {
                throw new IllegalStateException("Could not acquire the job execution lock", duplicate);
            }
        }
    }

    @Override
    public void afterJob(JobExecution execution) {
        jdbcTemplate.update(
                "DELETE FROM bingo_batch_job_execution_lock WHERE job_name = ? AND job_execution_id = ?",
                execution.getJobInstance().getJobName(),
                execution.getId());
    }
}
