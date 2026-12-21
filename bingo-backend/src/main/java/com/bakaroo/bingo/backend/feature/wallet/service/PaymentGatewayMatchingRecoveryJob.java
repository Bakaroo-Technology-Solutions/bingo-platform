package com.bakaroo.bingo.backend.feature.wallet.service;

import com.bakaroo.bingo.backend.feature.admin.service.ScheduledProcessHealthRegistry;
import java.time.Instant;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
public class PaymentGatewayMatchingRecoveryJob {
    private static final Logger log = LoggerFactory.getLogger(PaymentGatewayMatchingRecoveryJob.class);
    private static final String PROCESS_NAME = "payment-gateway-matching-recovery";

    private final JdbcTemplate jdbc;
    private final PaymentGatewayMatchingProcessor processor;
    private final ScheduledProcessHealthRegistry health;

    public PaymentGatewayMatchingRecoveryJob(JdbcTemplate jdbc, PaymentGatewayMatchingProcessor processor,
            ScheduledProcessHealthRegistry health) {
        this.jdbc = jdbc;
        this.processor = processor;
        this.health = health;
    }

    @Scheduled(fixedDelayString = "${app.payment-gateway.matching-poll-delay:5000}",
            initialDelayString = "${app.payment-gateway.matching-initial-delay:5000}")
    public void recoverPendingMatches() {
        Instant startedAt = Instant.now();
        health.started(PROCESS_NAME, startedAt);
        try {
            processor.requeueCompletedUnmatchedForRecovery(25);
            List<Long> pending = jdbc.query("""
                    select id
                    from payment_gateway_matching_outbox
                    where status in ('PENDING','RETRY') and available_at <= current_timestamp(6)
                    order by id
                    limit 25
                    """, (result, row) -> result.getLong("id"));
            int completed = 0;
            for (Long outboxId : pending) {
                try {
                    if (processor.process(outboxId)) {
                        completed++;
                    }
                } catch (RuntimeException failure) {
                    try {
                        processor.scheduleRetry(outboxId);
                    } catch (RuntimeException retryFailure) {
                        log.warn("Payment gateway matching retry could not be scheduled for outbox {}",
                                outboxId);
                    }
                    log.warn("Payment gateway matching failed for outbox {}", outboxId);
                }
            }
            Long backlog = jdbc.queryForObject("""
                    select count(*) from payment_gateway_matching_outbox
                    where status in ('PENDING','RETRY')
                    """, Long.class);
            health.succeeded(PROCESS_NAME, Instant.now(), (long) completed, backlog == null ? 0L : backlog);
        } catch (RuntimeException | Error failure) {
            health.failed(PROCESS_NAME, Instant.now(), "PAYMENT_GATEWAY_MATCHING_RECOVERY_FAILED");
            throw failure;
        }
    }
}
