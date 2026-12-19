package com.bakaroo.bingo.backend.feature.reporting.service;

import com.bakaroo.bingo.backend.feature.admin.service.ScheduledProcessControlService;
import com.bakaroo.bingo.backend.feature.admin.service.ScheduledProcessHealthRegistry;
import java.time.Instant;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.ThreadPoolExecutor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.stereotype.Component;
import org.springframework.jdbc.core.JdbcTemplate;

/** Durable report schedule poller; DB row locks make claims safe across backend replicas. */
@Component
@ConditionalOnProperty(prefix="app.reporting",name="schedules-enabled",havingValue="true",matchIfMissing=true)
public class ReportSchedulingJobs {
    private static final Logger log=LoggerFactory.getLogger(ReportSchedulingJobs.class);
    private final ReportManagementService management;
    private final ThreadPoolTaskExecutor executor;
    private final ScheduledProcessHealthRegistry health;
    private final ScheduledProcessControlService controls;
    private final JdbcTemplate jdbc;

    public ReportSchedulingJobs(ReportManagementService management,@Qualifier("reportingExecutor") ThreadPoolTaskExecutor executor,
            ScheduledProcessHealthRegistry health, ScheduledProcessControlService controls, JdbcTemplate jdbc) {
        this.management=management; this.executor=executor; this.health=health; this.controls=controls; this.jdbc=jdbc;
        management.recoverRuns(Instant.now().minus(Duration.ofMinutes(30)));
    }

    @Scheduled(fixedDelayString="${app.reporting.poll-delay:5000}",initialDelayString="${app.reporting.initial-delay:5000}")
    public void dispatch() {
        health.started("scheduled-report-dispatch", Instant.now());
        try {
            management.recoverRuns(Instant.now().minus(Duration.ofMinutes(30)));
            ThreadPoolExecutor pool=executor.getThreadPoolExecutor();
            int capacity=Math.max(0,Math.min(10,pool.getMaximumPoolSize()-pool.getActiveCount()+pool.getQueue().remainingCapacity()-pool.getQueue().size()));
            Instant now=Instant.now();
            int processed=0;
            if(capacity>0) {
                management.claimDue(now,capacity);
                List<String> claimed=management.claimPendingRuns(now,capacity);
                processed=claimed.size();
                for(String id:claimed) {
                    try { executor.execute(()->management.executeRun(id)); }
                    catch(RuntimeException rejected) {
                        log.warn("Could not dispatch report execution {}; it remains recoverable",id);
                        management.releaseRun(id);
                    }
                }
            }
            long backlog=jdbc.queryForObject("select count(*) from scheduled_report_executions where status in ('PENDING','RUNNING')",Long.class);
            health.succeeded("scheduled-report-dispatch",Instant.now(),(long)processed,backlog);
        } catch(RuntimeException | Error failure) {
            health.failed("scheduled-report-dispatch",Instant.now(),failure);
            throw failure;
        }
    }

    @Scheduled(fixedDelayString="${app.reporting.cleanup-delay:3600000}",initialDelayString="${app.reporting.cleanup-delay:3600000}")
    public void expireArtifacts() {
        health.started("report-artifact-cleanup",Instant.now());
        try {
            if(!controls.isEnabled(ScheduledProcessControlService.REPORT_ARTIFACT_CLEANUP)) {
                health.succeeded("report-artifact-cleanup",Instant.now(),0L,
                        jdbc.queryForObject("select count(*) from scheduled_report_executions where status='COMPLETED' and file_expires_at<=utc_timestamp(6)",Long.class));
                return;
            }
            int processed=management.expireFiles(Instant.now());
            long backlog=jdbc.queryForObject("select count(*) from scheduled_report_executions where status='COMPLETED' and file_expires_at<=utc_timestamp(6)",Long.class);
            health.succeeded("report-artifact-cleanup",Instant.now(),(long)processed,backlog);
        } catch(RuntimeException | Error failure) {
            health.failed("report-artifact-cleanup",Instant.now(),failure);
            throw failure;
        }
    }
}
