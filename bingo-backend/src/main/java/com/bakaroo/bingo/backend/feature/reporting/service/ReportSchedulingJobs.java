package com.bakaroo.bingo.backend.feature.reporting.service;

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

/** Durable report schedule poller; DB row locks make claims safe across backend replicas. */
@Component
@ConditionalOnProperty(prefix="app.reporting",name="schedules-enabled",havingValue="true",matchIfMissing=true)
public class ReportSchedulingJobs {
    private static final Logger log=LoggerFactory.getLogger(ReportSchedulingJobs.class);
    private final ReportManagementService management;
    private final ThreadPoolTaskExecutor executor;

    public ReportSchedulingJobs(ReportManagementService management,@Qualifier("reportingExecutor") ThreadPoolTaskExecutor executor) {
        this.management=management; this.executor=executor;
        management.recoverRuns(Instant.now().minus(Duration.ofMinutes(30)));
    }

    @Scheduled(fixedDelayString="${app.reporting.poll-delay:5000}",initialDelayString="${app.reporting.initial-delay:5000}")
    public void dispatch() {
        management.recoverRuns(Instant.now().minus(Duration.ofMinutes(30)));
        ThreadPoolExecutor pool=executor.getThreadPoolExecutor();
        int capacity=Math.max(0,Math.min(10,pool.getMaximumPoolSize()-pool.getActiveCount()+pool.getQueue().remainingCapacity()-pool.getQueue().size()));
        if(capacity==0)return;
        Instant now=Instant.now();
        management.claimDue(now,capacity);
        List<String> claimed=management.claimPendingRuns(now,capacity);
        for(String id:claimed) {
            try { executor.execute(()->management.executeRun(id)); }
            catch(RuntimeException rejected) {
                log.warn("Could not dispatch report execution {}; it remains recoverable",id);
                management.releaseRun(id);
            }
        }
    }

    @Scheduled(fixedDelayString="${app.reporting.cleanup-delay:3600000}",initialDelayString="${app.reporting.cleanup-delay:3600000}")
    public void expireArtifacts() { management.expireFiles(Instant.now()); }
}
