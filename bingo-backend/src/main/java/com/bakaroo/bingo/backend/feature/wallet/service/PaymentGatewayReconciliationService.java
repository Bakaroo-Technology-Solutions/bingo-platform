package com.bakaroo.bingo.backend.feature.wallet.service;

import com.bakaroo.bingo.backend.common.exception.ConflictException;
import com.bakaroo.bingo.backend.feature.admin.service.ScheduledProcessHealthRegistry;
import com.bakaroo.bingo.backend.feature.audit.service.AuditLogService;
import com.bakaroo.bingo.backend.feature.user.entity.User;
import com.bakaroo.bingo.backend.feature.auth.permission.StaffPermission;
import com.bakaroo.bingo.backend.feature.wallet.dto.PaymentGatewayDailyReconciliationResponse;
import com.bakaroo.bingo.backend.feature.wallet.dto.PaymentGatewayProcessingRunResponse;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

@Service
public class PaymentGatewayReconciliationService {
    public static final String MATCHING_PROCESS = "payment-gateway-matching-recovery";
    public static final String DAILY_PROCESS = "payment-gateway-daily-reconciliation";

    private static final Logger log = LoggerFactory.getLogger(PaymentGatewayReconciliationService.class);
    private static final int LEASE_SECONDS = 300;

    private final JdbcTemplate jdbc;
    private final PaymentGatewayMatchingProcessor matching;
    private final PaymentGatewayProcessingRunStore runs;
    private final PaymentGatewayHealthMonitor healthMonitor;
    private final PaymentGatewayFinancialReconciliationService financialReconciliation;
    private final ScheduledProcessHealthRegistry processHealth;
    private final AuditLogService audit;
    private final int batchSize;
    @Value("${app.business-timezone:Africa/Addis_Ababa}")
    private String businessTimezone = "Africa/Addis_Ababa";

    public PaymentGatewayReconciliationService(JdbcTemplate jdbc, PaymentGatewayMatchingProcessor matching,
            PaymentGatewayProcessingRunStore runs, PaymentGatewayHealthMonitor healthMonitor,
            PaymentGatewayFinancialReconciliationService financialReconciliation,
            ScheduledProcessHealthRegistry processHealth, AuditLogService audit,
            @Value("${app.payment-gateway.reconciliation-batch-size:25}") int batchSize) {
        if (batchSize < 1 || batchSize > 100) {
            throw new IllegalStateException("Payment gateway reconciliation batch size must be from 1 to 100");
        }
        this.jdbc = jdbc;
        this.matching = matching;
        this.runs = runs;
        this.healthMonitor = healthMonitor;
        this.financialReconciliation = financialReconciliation;
        this.processHealth = processHealth;
        this.audit = audit;
        this.batchSize = batchSize;
    }

    public PaymentGatewayProcessingRunResponse runScheduledMatching() {
        return runMatching(null, false);
    }

    public PaymentGatewayProcessingRunResponse runManualMatching(User actor) {
        if (actor == null || !actor.isActive()
                || !actor.hasStaffPermission(StaffPermission.GATEWAY_RECONCILIATION_MANAGE)) {
            throw new ConflictException("PAYMENT_GATEWAY_RECONCILIATION_AUTHORIZATION_REQUIRED",
                    "An active administrator is required to run reconciliation");
        }
        return runMatching(actor, true);
    }

    public PaymentGatewayProcessingRunResponse runMatching(User actor, boolean manual) {
        String owner = UUID.randomUUID().toString();
        String trigger = manual ? "MANUAL" : "SCHEDULED";
        Long runId = runs.start(MATCHING_PROCESS, owner, trigger,
                actor == null ? null : actor.getId(), LEASE_SECONDS);
        if (runId == null) {
            if (manual) {
                throw new ConflictException("PAYMENT_GATEWAY_RECONCILIATION_ALREADY_RUNNING",
                        "Another payment gateway matching run is already active");
            }
            return null;
        }

        Instant startedAt = Instant.now();
        processHealth.started(MATCHING_PROCESS, startedAt);
        int recovered = 0;
        int processed = 0;
        int retryableFailures = 0;
        int unrecoveredFailures = 0;
        String errorCode = null;
        try {
            recovered += matching.recoverMissingOutboxEntries(batchSize);
            recovered += matching.requeueCompletedUnmatchedForRecovery(batchSize).size();
            List<Long> pending = jdbc.query("""
                    select id
                    from payment_gateway_matching_outbox
                    where status in ('PENDING','RETRY') and available_at<=utc_timestamp(6)
                    order by id
                    limit ?
                    """, (row, index) -> row.getLong("id"), batchSize);
            for (Long outboxId : pending) {
                if (!runs.renew(MATCHING_PROCESS, owner, LEASE_SECONDS)) {
                    throw new IllegalStateException("Payment gateway reconciliation lease was lost");
                }
                try {
                    if (matching.process(outboxId)) {
                        processed++;
                    }
                } catch (RuntimeException failure) {
                    log.warn("Payment gateway matching failed for outbox {}", outboxId);
                    try {
                        if (matching.scheduleRetry(outboxId)) {
                            unrecoveredFailures++;
                        } else {
                            retryableFailures++;
                        }
                    } catch (RuntimeException retryFailure) {
                        unrecoveredFailures++;
                        log.warn("Payment gateway matching retry could not be persisted for outbox {}", outboxId);
                    }
                }
            }
            healthMonitor.refresh();
            Backlog backlog = backlog();
            String status = unrecoveredFailures > 0 ? "FAILED"
                    : retryableFailures > 0 ? "DEGRADED" : "SUCCEEDED";
            errorCode = unrecoveredFailures > 0 ? "PAYMENT_GATEWAY_PROCESSING_UNRECOVERED"
                    : retryableFailures > 0 ? "PAYMENT_GATEWAY_PROCESSING_RETRYING" : null;
            if (manual) {
                audit.record(actor, "PAYMENT_GATEWAY_MATCHING_RECONCILIATION_RUN",
                        "PAYMENT_GATEWAY_PROCESSING_RUN", runId, "Authorized matching recovery run",
                        null, Map.of("processedEventCount", processed, "retryableFailureCount", retryableFailures,
                                "unrecoveredFailureCount", unrecoveredFailures));
            }
            runs.finish(MATCHING_PROCESS, owner, runId, status, recovered, processed, retryableFailures,
                    unrecoveredFailures, backlog.count(), backlog.oldestAt(), errorCode);
            updateHealth(MATCHING_PROCESS, status, processed, backlog.count(), errorCode);
        } catch (RuntimeException | Error failure) {
            try {
                Backlog backlog = backlog();
                runs.finish(MATCHING_PROCESS, owner, runId, "FAILED", recovered, processed,
                        retryableFailures, unrecoveredFailures + 1, backlog.count(), backlog.oldestAt(),
                        "PAYMENT_GATEWAY_RECONCILIATION_RUN_FAILED");
            } catch (RuntimeException persistenceFailure) {
                log.warn("Payment gateway reconciliation run outcome could not be persisted");
            }
            processHealth.failed(MATCHING_PROCESS, Instant.now(), "PAYMENT_GATEWAY_RECONCILIATION_RUN_FAILED");
            throw failure;
        }
        return runs.find(runId);
    }

    public PaymentGatewayProcessingRunResponse runScheduledDailyReport() {
        return runDailyReport(null, LocalDate.now(ZoneId.of(businessTimezone)).minusDays(1), false);
    }

    public PaymentGatewayProcessingRunResponse runManualDailyReport(User actor, LocalDate businessDate) {
        if (actor == null || !actor.isActive()
                || !actor.hasStaffPermission(StaffPermission.GATEWAY_RECONCILIATION_MANAGE)) {
            throw new ConflictException("PAYMENT_GATEWAY_RECONCILIATION_AUTHORIZATION_REQUIRED",
                    "An active administrator is required to run reconciliation");
        }
        return runDailyReport(actor, businessDate, true);
    }

    private PaymentGatewayProcessingRunResponse runDailyReport(User actor, LocalDate businessDate, boolean manual) {
        String owner = UUID.randomUUID().toString();
        Long runId = runs.start(DAILY_PROCESS, owner, manual ? "MANUAL" : "SCHEDULED",
                actor == null ? null : actor.getId(), LEASE_SECONDS);
        if (runId == null) {
            if (manual) {
                throw new ConflictException("PAYMENT_GATEWAY_RECONCILIATION_ALREADY_RUNNING",
                        "Another payment gateway financial reconciliation is already active");
            }
            return null;
        }
        processHealth.started(DAILY_PROCESS, Instant.now());
        try {
            if (!runs.renew(DAILY_PROCESS, owner, LEASE_SECONDS)) {
                throw new IllegalStateException("Payment gateway reconciliation lease was lost");
            }
            PaymentGatewayDailyReconciliationResponse report =
                    financialReconciliation.reconcile(businessDate, actor);
            Backlog backlog = new Backlog(report.openExceptionCount(), earliestOpenException());
            String status = "RECONCILED".equals(report.status()) ? "SUCCEEDED" : "DEGRADED";
            String errorCode = "SUCCEEDED".equals(status) ? null : "PAYMENT_GATEWAY_FINANCIAL_DISCREPANCIES";
            runs.finish(DAILY_PROCESS, owner, runId, status, 0,
                    Math.toIntExact(Math.min(Integer.MAX_VALUE, report.providerEvidenceCount()
                            + report.gatewayEventCount())),
                    0, 0, backlog.count(), backlog.oldestAt(), errorCode);
            updateHealth(DAILY_PROCESS, status, report.providerEvidenceCount() + report.gatewayEventCount(),
                    backlog.count(), errorCode);
        } catch (RuntimeException | Error failure) {
            try {
                Backlog backlog = new Backlog(0, null);
                runs.finish(DAILY_PROCESS, owner, runId, "FAILED", 0, 0, 0, 1,
                        backlog.count(), backlog.oldestAt(), "PAYMENT_GATEWAY_DAILY_RECONCILIATION_FAILED");
            } catch (RuntimeException persistenceFailure) {
                log.warn("Payment gateway daily reconciliation outcome could not be persisted");
            }
            processHealth.failed(DAILY_PROCESS, Instant.now(),
                    "PAYMENT_GATEWAY_DAILY_RECONCILIATION_FAILED");
            throw failure;
        }
        return runs.find(runId);
    }

    public PaymentGatewayDailyReconciliationResponse dailyReport(LocalDate date) {
        return financialReconciliation.get(date);
    }

    public List<PaymentGatewayProcessingRunResponse> recentRuns(String processKey, int limit) {
        if (processKey != null && !List.of(MATCHING_PROCESS, DAILY_PROCESS).contains(processKey)) {
            throw new com.bakaroo.bingo.backend.common.exception.BadRequestException(
                    "INVALID_PAYMENT_GATEWAY_PROCESS", "Unsupported payment gateway process key");
        }
        return runs.recentRuns(processKey, limit);
    }

    private Backlog backlog() {
        return jdbc.queryForObject("""
                select count(*) as backlog_count, min(available_at) as oldest_at
                from payment_gateway_matching_outbox
                where status in ('PENDING','RETRY')
                """, (row, index) -> new Backlog(row.getLong("backlog_count"),
                row.getTimestamp("oldest_at") == null ? null : row.getTimestamp("oldest_at").toInstant()));
    }

    private Instant earliestOpenException() {
        Timestamp oldest = jdbc.queryForObject("""
                select min(created_at) from (
                    select created_at from payment_gateway_exceptions where status='OPEN'
                    union all
                    select created_at from deposit_payment_claim_conflicts where status='OPEN'
                ) open_exceptions
                """, Timestamp.class);
        return oldest == null ? null : oldest.toInstant();
    }

    private void updateHealth(String process, String status, long processed, Long backlog, String errorCode) {
        Instant completedAt = Instant.now();
        if ("SUCCEEDED".equals(status)) {
            processHealth.succeeded(process, completedAt, processed, backlog);
        } else if ("DEGRADED".equals(status)) {
            processHealth.degraded(process, completedAt, errorCode);
        } else {
            processHealth.failed(process, completedAt, errorCode);
        }
    }

    private record Backlog(long count, Instant oldestAt) {
    }
}
