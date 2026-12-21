package com.bakaroo.bingo.backend.feature.wallet.service;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
public class PaymentGatewayOperationalMetrics {
    private final JdbcTemplate jdbc;
    private final MeterRegistry registry;
    private final Counter received;
    private final Counter accepted;
    private final Counter duplicates;
    private final Counter rejected;
    private final Counter conflicts;
    private final Counter parsingFailures;
    private final Counter retryableFailures;
    private final Timer ingestionLatency;
    private final AtomicLong processingBacklog = new AtomicLong();

    public PaymentGatewayOperationalMetrics(MeterRegistry registry, JdbcTemplate jdbc) {
        this.registry = registry;
        this.jdbc = jdbc;
        this.received = registry.counter("bingo.payment_gateway.events.received");
        this.accepted = registry.counter("bingo.payment_gateway.events.accepted");
        this.duplicates = registry.counter("bingo.payment_gateway.events.duplicate");
        this.rejected = registry.counter("bingo.payment_gateway.events.rejected");
        this.conflicts = registry.counter("bingo.payment_gateway.events.conflicting");
        this.parsingFailures = registry.counter("bingo.payment_gateway.events.parsing.failures");
        this.retryableFailures = registry.counter("bingo.payment_gateway.events.retryable.failures");
        this.ingestionLatency = registry.timer("bingo.payment_gateway.ingestion.latency");
        registry.gauge("bingo.payment_gateway.processing.backlog", processingBacklog, AtomicLong::doubleValue);
    }

    public void received() { received.increment(); }
    public void accepted() { accepted.increment(); }
    public void duplicate() { duplicates.increment(); }
    public void rejected() { rejected.increment(); }
    public void conflict() { conflicts.increment(); }
    public void parsingFailure() { parsingFailures.increment(); }
    public void retryableFailure() { retryableFailures.increment(); }
    public void recordLatency(long nanos) { ingestionLatency.record(nanos, TimeUnit.NANOSECONDS); }
    public void deviceDeliveryFailure(String deviceIdentifier) {
        if (deviceIdentifier != null && !deviceIdentifier.isBlank()) {
            Counter.builder("bingo.payment_gateway.device.delivery.failures")
                    .tag("device_id", deviceIdentifier)
                    .register(registry)
                    .increment();
        }
    }

    @Scheduled(fixedDelayString = "${app.payment-gateway.metrics-poll-delay:15000}")
    public void refreshBacklog() {
        Long count = jdbc.queryForObject("""
                select count(*) from payment_gateway_matching_outbox
                where status in ('PENDING','RETRY')
                """, Long.class);
        processingBacklog.set(count == null ? 0 : count);
    }
}
