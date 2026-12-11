package com.bakaroo.bingo.batch.jobs;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;

import com.bakaroo.bingo.batch.management.BatchJobDefinition;
import org.junit.jupiter.api.Test;
import org.springframework.batch.core.BatchStatus;
import org.springframework.batch.core.job.JobExecution;
import org.springframework.batch.core.job.JobInstance;
import org.springframework.batch.core.repository.JobRepository;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;

class JobExecutionConcurrencyListenerTest {

    private final JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
    private final JobRepository jobRepository = mock(JobRepository.class);
    private final JobExecutionConcurrencyListener listener =
            new JobExecutionConcurrencyListener(jdbcTemplate, jobRepository);

    @Test
    void insertsLockForNewExecutionAndDeletesItAfterCompletion() {
        var execution = execution(10L, BatchStatus.STARTED);

        listener.beforeJob(execution);
        listener.afterJob(execution);

        verify(jdbcTemplate).update(
                org.mockito.ArgumentMatchers.contains("INSERT INTO bingo_batch_job_execution_lock"),
                eq(BatchJobDefinition.UNCLAIMED_WIN_REPORT),
                eq(10L),
                any());
        verify(jdbcTemplate).update(
                "DELETE FROM bingo_batch_job_execution_lock WHERE job_name = ? AND job_execution_id = ?",
                BatchJobDefinition.UNCLAIMED_WIN_REPORT,
                10L);
    }

    @Test
    void refusesToReplaceLockOwnedByRunningExecution() {
        var execution = execution(11L, BatchStatus.STARTED);
        when(jdbcTemplate.update(anyString(), any(Object[].class)))
                .thenThrow(new DuplicateKeyException("already locked"));
        when(jdbcTemplate.queryForObject(anyString(), eq(Long.class), eq(BatchJobDefinition.UNCLAIMED_WIN_REPORT)))
                .thenReturn(10L);
        var current = execution(10L, BatchStatus.STARTED);
        when(jobRepository.getJobExecution(10L)).thenReturn(current);

        assertThrows(IllegalStateException.class, () -> listener.beforeJob(execution));
        verify(jdbcTemplate, never()).update(
                org.mockito.ArgumentMatchers.contains("SET job_execution_id"),
                any(Object[].class));
    }

    @Test
    void replacesStaleLockButFailsIfCompareAndSwapDoesNotMatch() {
        var execution = execution(12L, BatchStatus.STARTED);
        doThrow(new DuplicateKeyException("already locked"))
                .doReturn(1)
                .when(jdbcTemplate).update(anyString(), any(Object[].class));
        when(jdbcTemplate.queryForObject(anyString(), eq(Long.class), eq(BatchJobDefinition.UNCLAIMED_WIN_REPORT)))
                .thenReturn(10L);
        var previous = execution(10L, BatchStatus.COMPLETED);
        when(jobRepository.getJobExecution(10L)).thenReturn(previous);

        listener.beforeJob(execution);
        verify(jdbcTemplate).update(
                org.mockito.ArgumentMatchers.contains("SET job_execution_id"),
                eq(12L),
                any(),
                eq(BatchJobDefinition.UNCLAIMED_WIN_REPORT),
                eq(10L));

        doThrow(new DuplicateKeyException("already locked"))
                .doReturn(0)
                .when(jdbcTemplate).update(anyString(), any(Object[].class));
        doReturn(null).when(jdbcTemplate)
                .queryForObject(anyString(), eq(Long.class), eq(BatchJobDefinition.UNCLAIMED_WIN_REPORT));

        assertThrows(IllegalStateException.class, () -> listener.beforeJob(execution));
    }

    private static JobExecution execution(long id, BatchStatus status) {
        var execution = mock(JobExecution.class);
        var instance = mock(JobInstance.class);
        when(instance.getJobName()).thenReturn(BatchJobDefinition.UNCLAIMED_WIN_REPORT);
        when(execution.getJobInstance()).thenReturn(instance);
        when(execution.getId()).thenReturn(id);
        when(execution.getJobInstanceId()).thenReturn(id + 100);
        when(execution.getStatus()).thenReturn(status);
        return execution;
    }
}
