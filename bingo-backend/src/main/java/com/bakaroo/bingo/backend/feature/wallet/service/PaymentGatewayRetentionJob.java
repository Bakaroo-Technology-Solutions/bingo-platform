package com.bakaroo.bingo.backend.feature.wallet.service;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
@ConditionalOnProperty(
        name = { "app.jobs.enabled", "spring.task.scheduling.enabled",
                "app.payment-gateway.retention-enabled" },
        havingValue = "true",
        matchIfMissing = true)
public class PaymentGatewayRetentionJob {
    private final JdbcTemplate jdbc;

    public PaymentGatewayRetentionJob(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Scheduled(
            fixedDelayString = "${app.payment-gateway.retention-delay-ms:3600000}",
            initialDelayString = "${app.payment-gateway.retention-delay-ms:3600000}")
    @Transactional
    public void pruneSecurityWindows() {
        Instant now = Instant.now();
        jdbc.update("delete from payment_gateway_request_nonces where received_at < ?",
                Timestamp.from(now.minus(10, ChronoUnit.MINUTES)));
        long expiredWindow = now.minus(1, ChronoUnit.DAYS).getEpochSecond() / 60;
        jdbc.update("delete from payment_gateway_rate_windows where window_minute < ?", expiredWindow);
        jdbc.update("delete from payment_gateway_enrollment_rate_windows where window_minute < ?", expiredWindow);
        jdbc.update("""
                delete from payment_gateway_enrollment_invitations
                where used_at is null and expires_at < ?
                """, Timestamp.from(now.minus(7, ChronoUnit.DAYS)));
        jdbc.update("""
                update payment_gateway_events
                set payer_phone_fingerprint=NULL, payer_phone_fingerprint_key_id=NULL,
                    payer_phone_fingerprint_expires_at=NULL, updated_at=?
                where payer_phone_fingerprint_expires_at is not null
                  and payer_phone_fingerprint_expires_at <= ?
                """, Timestamp.from(now), Timestamp.from(now));
        jdbc.update("""
                update deposit_claims
                set payer_phone_fingerprint=NULL, payer_phone_fingerprint_key_id=NULL,
                    payer_phone_fingerprint_expires_at=NULL
                where payer_phone_fingerprint_expires_at is not null
                  and payer_phone_fingerprint_expires_at <= ?
                """, Timestamp.from(now));
        jdbc.update("""
                update deposit_payment_claim_conflicts
                set payer_phone_fingerprint=NULL, payer_phone_fingerprint_key_id=NULL,
                    payer_phone_fingerprint_expires_at=NULL
                where payer_phone_fingerprint_expires_at is not null
                  and payer_phone_fingerprint_expires_at <= ?
                """, Timestamp.from(now));
    }
}
