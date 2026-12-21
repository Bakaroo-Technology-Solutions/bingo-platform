package com.bakaroo.bingo.backend.feature.wallet.service;

import java.sql.Timestamp;
import java.time.Instant;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class PaymentGatewayClaimConflictRecorder {
    private final JdbcTemplate jdbc;

    public PaymentGatewayClaimConflictRecorder(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void record(long existingClaimId, String normalizedReference, long competingPlayerId,
            java.math.BigDecimal amount, String currency, Long receivingAccountId,
            PaymentGatewayPayerPhoneFingerprintService.Fingerprint payerFingerprint, String operationId) {
        Instant now = Instant.now();
        jdbc.update("""
                insert into deposit_payment_claim_conflicts
                    (normalized_transaction_reference, existing_deposit_claim_id, competing_player_id,
                     contested_amount, currency, receiving_bank_account_id, payer_phone_fingerprint,
                     payer_phone_fingerprint_key_id, payer_phone_fingerprint_expires_at,
                     operation_id, status, created_at)
                values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 'OPEN', ?)
                """, normalizedReference, existingClaimId, competingPlayerId, amount, currency, receivingAccountId,
                payerFingerprint == null ? null : payerFingerprint.value(),
                payerFingerprint == null ? null : payerFingerprint.keyId(),
                payerFingerprint == null ? null : Timestamp.from(payerFingerprint.expiresAt()),
                operationId, Timestamp.from(now));

        jdbc.query("""
                select id from payment_gateway_events
                where payment_provider='TELEBIRR'
                  and normalized_transaction_reference=? and event_kind='PAYMENT'
                  and ingestion_status='ACCEPTED'
                for update
                """, result -> {
            while (result.next()) {
                long eventId = result.getLong(1);
                Integer open = jdbc.queryForObject("""
                        select count(*) from payment_gateway_exceptions
                        where payment_event_id=? and deposit_claim_id=?
                          and exception_code='COMPETING_CLAIM' and status='OPEN'
                        """, Integer.class, eventId, existingClaimId);
                if (open == null || open == 0) {
                    jdbc.update("""
                            insert into payment_gateway_exceptions
                                (payment_event_id, deposit_claim_id, exception_code, status, created_at)
                            values (?, ?, 'COMPETING_CLAIM', 'OPEN', ?)
                            """, eventId, existingClaimId, Timestamp.from(now));
                }
                jdbc.update("""
                        update payment_gateway_events
                        set matching_status='EXCEPTION', exception_code='COMPETING_CLAIM', updated_at=?
                        where id=? and verification_status='UNVERIFIED' and settlement_status='UNKNOWN'
                        """, Timestamp.from(now), eventId);
            }
            return null;
        });
    }
}
