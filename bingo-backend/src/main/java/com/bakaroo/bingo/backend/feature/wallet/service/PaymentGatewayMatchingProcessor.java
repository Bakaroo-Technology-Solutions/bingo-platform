package com.bakaroo.bingo.backend.feature.wallet.service;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class PaymentGatewayMatchingProcessor {
    private static final Duration CLOCK_SKEW = Duration.ofMinutes(5);
    private final JdbcTemplate jdbc;
    private final PaymentGatewayPayerPhoneFingerprintService phoneFingerprints;
    private final PaymentGatewayReferenceLockService referenceLocks;
    private final PaymentGatewayHealthSettingsService settings;

    public PaymentGatewayMatchingProcessor(JdbcTemplate jdbc,
            PaymentGatewayPayerPhoneFingerprintService phoneFingerprints,
            PaymentGatewayReferenceLockService referenceLocks,
            PaymentGatewayHealthSettingsService settings) {
        this.jdbc = jdbc;
        this.phoneFingerprints = phoneFingerprints;
        this.referenceLocks = referenceLocks;
        this.settings = settings;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public boolean process(long outboxId) {
        if (!settings.get().automaticMatchingEnabled()) {
            return false;
        }
        String normalizedReference = jdbc.query("""
                select e.normalized_transaction_reference
                from payment_gateway_matching_outbox o
                join payment_gateway_events e on e.id=o.payment_event_id
                where o.id=?
                """, rs -> rs.next() ? rs.getString(1) : null, outboxId);
        if (normalizedReference == null) {
            return false;
        }
        // Global order: normalized reference lock, then outbox, deposit claim,
        // payment event and match selection rows.
        referenceLocks.lock(normalizedReference);
        OutboxRow outbox = jdbc.query("""
                select payment_event_id, status, available_at
                from payment_gateway_matching_outbox
                where id=?
                for update
                """, result -> result.next()
                ? new OutboxRow(result.getLong("payment_event_id"), result.getString("status"),
                        result.getTimestamp("available_at").toInstant())
                : null, outboxId);
        if (outbox == null || !List.of("PENDING", "RETRY").contains(outbox.status())
                || outbox.availableAt().isAfter(Instant.now())) {
            return false;
        }

        jdbc.update("""
                update payment_gateway_matching_outbox
                set attempt_count=attempt_count + 1, updated_at=current_timestamp(6)
                where id=?
                """, outboxId);
        matchEvent(outbox.eventId());
        jdbc.update("""
                update payment_gateway_matching_outbox
                set status='COMPLETED', last_error_code=NULL, updated_at=current_timestamp(6)
                where id=?
                """, outboxId);
        return true;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public boolean scheduleRetry(long outboxId) {
        var retryPolicy = settings.get();
        String normalizedReference = jdbc.query("""
                select e.normalized_transaction_reference
                from payment_gateway_matching_outbox o
                join payment_gateway_events e on e.id=o.payment_event_id
                where o.id=?
                """, rs -> rs.next() ? rs.getString(1) : null, outboxId);
        if (normalizedReference == null) {
            return false;
        }
        referenceLocks.lock(normalizedReference);
        jdbc.update("""
                update payment_gateway_matching_outbox
                set status=case when attempt_count + 1 >= ? then 'FAILED' else 'RETRY' end,
                    attempt_count=attempt_count + 1,
                    available_at=timestampadd(SECOND,
                        least(3600, ? * pow(2, least(attempt_count, 10))), current_timestamp(6)),
                    last_error_code='MATCH_PROCESSING_FAILED',
                    updated_at=current_timestamp(6)
                where id=? and status in ('PENDING','RETRY')
                """, retryPolicy.matchingMaxAttempts(), retryPolicy.matchingRetryBaseSeconds(), outboxId);
        RetryState state = jdbc.query("""
                select status, payment_event_id from payment_gateway_matching_outbox where id=?
                """, result -> result.next()
                ? new RetryState(result.getString("status"), result.getLong("payment_event_id"))
                : null, outboxId);
        if (state == null || !"FAILED".equals(state.status())) {
            return false;
        }
        recordException(state.eventId(), null, "OTHER");
        return true;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public int recoverMissingOutboxEntries(int limit) {
        return jdbc.update("""
                insert ignore into payment_gateway_matching_outbox
                    (payment_event_id, status, attempt_count, available_at, created_at, updated_at)
                select e.id, 'PENDING', 0, current_timestamp(6), current_timestamp(6), current_timestamp(6)
                from payment_gateway_events e
                where e.ingestion_status='ACCEPTED' and e.parsing_status='PARSED'
                  and e.matching_status='UNMATCHED' and e.verification_status='UNVERIFIED'
                  and e.settlement_status='UNKNOWN'
                  and not exists (
                      select 1 from payment_gateway_matching_outbox o where o.payment_event_id=e.id
                  )
                order by e.id
                limit ?
                """, Math.max(1, Math.min(100, limit)));
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public List<Long> pendingMatchesForClaim(long claimId) {
        List<Long> due = jdbc.query("""
                select o.id
                from payment_gateway_matching_outbox o
                join payment_gateway_events e on e.id=o.payment_event_id
                join deposit_claims d
                  on d.payment_provider=e.payment_provider
                 and d.normalized_payment_reference=e.normalized_transaction_reference
                where d.id=? and e.matching_status='UNMATCHED'
                  and o.status in ('PENDING','RETRY') and o.available_at<=utc_timestamp(6)
                  and e.event_kind='PAYMENT'
                order by o.id
                """, (result, row) -> result.getLong(1), claimId);
        List<Long> completed = jdbc.query("""
                select o.id
                from payment_gateway_matching_outbox o
                join payment_gateway_events e on e.id=o.payment_event_id
                join deposit_claims d
                  on d.payment_provider=e.payment_provider
                 and d.normalized_payment_reference=e.normalized_transaction_reference
                where d.id=? and e.matching_status='UNMATCHED' and o.status='COMPLETED'
                  and e.event_kind='PAYMENT'
                order by o.id
                """, (result, row) -> result.getLong(1), claimId);
        List<Long> ready = new ArrayList<>(due);
        ready.addAll(requeueCompleted(completed));
        return ready.stream().distinct().sorted().toList();
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public List<Long> requeueCompletedUnmatchedForRecovery(int limit) {
        List<Long> ids = jdbc.query("""
                select o.id
                from payment_gateway_matching_outbox o
                join payment_gateway_events e on e.id=o.payment_event_id
                where o.status='COMPLETED' and e.matching_status='UNMATCHED'
                  and e.event_kind='PAYMENT'
                  and (exists (
                        select 1 from deposit_claims d
                        where d.payment_provider=e.payment_provider
                          and d.normalized_payment_reference=e.normalized_transaction_reference
                      ) or exists (
                        select 1 from deposit_payment_claim_conflicts c
                        where c.payment_provider=e.payment_provider
                          and c.normalized_transaction_reference=e.normalized_transaction_reference
                          and c.status='OPEN'
                      ))
                order by o.id
                limit ?
                """, (result, row) -> result.getLong(1), Math.max(1, Math.min(100, limit)));
        return requeueCompleted(ids);
    }

    private List<Long> requeueCompleted(List<Long> ids) {
        List<Long> requeued = new ArrayList<>();
        for (Long id : ids) {
            int updated = jdbc.update("""
                    update payment_gateway_matching_outbox o
                    join payment_gateway_events e on e.id=o.payment_event_id
                    set o.status='PENDING', o.available_at=current_timestamp(6),
                        o.last_error_code=NULL, o.updated_at=current_timestamp(6)
                    where o.id=? and o.status='COMPLETED' and e.matching_status='UNMATCHED'
                    """, id);
            if (updated == 1) {
                requeued.add(id);
            }
        }
        return List.copyOf(requeued);
    }

    private void matchEvent(long eventId) {
        PaymentEvent event = jdbc.query("""
                select id, event_kind, transaction_direction, ingestion_status, parsing_status, payment_provider,
                       receiving_bank_account_id, normalized_transaction_reference,
                       amount, currency, verification_status, settlement_status,
                       payer_phone_fingerprint, payer_phone_fingerprint_key_id,
                       payer_phone_fingerprint_expires_at, payer_phone_masked, provider_transaction_at,
                       sms_received_at, backend_received_at
                from payment_gateway_events
                where id=?
                for update
                """, result -> result.next()
                ? new PaymentEvent(result.getLong("id"), result.getString("event_kind"),
                        result.getString("transaction_direction"), result.getString("ingestion_status"),
                        result.getString("parsing_status"), result.getString("payment_provider"),
                        result.getLong("receiving_bank_account_id"),
                        result.getString("normalized_transaction_reference"), result.getBigDecimal("amount"),
                        result.getString("currency"), result.getString("verification_status"),
                        result.getString("settlement_status"), result.getString("payer_phone_fingerprint"),
                        result.getString("payer_phone_fingerprint_key_id"),
                        instant(result.getTimestamp("payer_phone_fingerprint_expires_at")),
                        result.getString("payer_phone_masked"),
                        instant(result.getTimestamp("provider_transaction_at")),
                        instant(result.getTimestamp("sms_received_at")),
                        result.getTimestamp("backend_received_at").toInstant())
                : null, eventId);
        if (event == null) {
            throw new IllegalStateException("Payment gateway matching event is missing");
        }

        if ("REVERSAL".equals(event.eventKind())) {
            processReversal(event);
            return;
        }
        if (!"PAYMENT".equals(event.eventKind()) || !"INCOMING".equals(event.direction())
                || !"ACCEPTED".equals(event.ingestionStatus()) || !"PARSED".equals(event.parsingStatus())
                || !"TELEBIRR".equals(event.provider())
                || !"UNVERIFIED".equals(event.verificationStatus())
                || !"UNKNOWN".equals(event.settlementStatus())) {
            recordException(event.id(), null, "OTHER");
            return;
        }

        List<DepositCandidate> candidates = findCandidates(event.provider(), event.normalizedReference());
        if (candidates.isEmpty()) {
            return;
        }
        if (candidates.size() > 1) {
            recordException(event.id(), null, "AMBIGUOUS_CANDIDATE");
            return;
        }
        DepositCandidate candidate = candidates.get(0);

        Long conflictClaimId = findOpenClaimConflict(event.provider(), event.normalizedReference());
        if (conflictClaimId != null) {
            recordException(event.id(), conflictClaimId, "COMPETING_CLAIM");
            return;
        }
        if (hasKnownReversal(event)) {
            recordException(event.id(), candidate.id(), "PAYMENT_REVERSED");
            return;
        }
        if (event.providerAt() == null || event.smsAt() == null) {
            recordMatchOnce(event.id(), candidate.id(), "MISMATCH", "MISSING_MATCH_DATA");
            recordException(event.id(), candidate.id(), "MISSING_MATCH_DATA");
            return;
        }
        if (!validTiming(event)) {
            recordMatchOnce(event.id(), candidate.id(), "MISMATCH", "INVALID_TRANSACTION_TIME");
            recordException(event.id(), candidate.id(), "INVALID_TRANSACTION_TIME");
            return;
        }
        if (candidate.playerTransactionAt() != null
                && Duration.between(candidate.playerTransactionAt(), event.providerAt())
                        .abs().compareTo(CLOCK_SKEW) > 0) {
            recordMatchOnce(event.id(), candidate.id(), "MISMATCH", "INVALID_TRANSACTION_TIME");
            recordException(event.id(), candidate.id(), "INVALID_TRANSACTION_TIME");
            return;
        }
        if (!"PENDING".equals(candidate.status())) {
            recordException(event.id(), candidate.id(), "OTHER");
            return;
        }
        if (candidate.receivingAccountId() == null || !candidate.receivingAccountActive()
                || !candidate.receivingAccountDepositsEnabled()) {
            recordMatchOnce(event.id(), candidate.id(), "MISMATCH", "UNBOUND_ACCOUNT");
            recordException(event.id(), candidate.id(), "UNBOUND_ACCOUNT");
            return;
        }
        if (!Objects.equals(candidate.receivingAccountId(), event.receivingAccountId())) {
            recordMatchOnce(event.id(), candidate.id(), "MISMATCH", "ACCOUNT_MISMATCH");
            recordException(event.id(), candidate.id(), "ACCOUNT_MISMATCH");
            return;
        }
        if (!recipientAccountSuffixMatches(candidate)) {
            recordMatchOnce(event.id(), candidate.id(), "MISMATCH", "ACCOUNT_MISMATCH");
            recordException(event.id(), candidate.id(), "ACCOUNT_MISMATCH");
            return;
        }
        if (!sameAmount(candidate.amount(), event.amount())) {
            recordMatchOnce(event.id(), candidate.id(), "MISMATCH", "AMOUNT_MISMATCH");
            recordException(event.id(), candidate.id(), "AMOUNT_MISMATCH");
            return;
        }
        if (!Objects.equals(candidate.currency(), event.currency())) {
            recordMatchOnce(event.id(), candidate.id(), "MISMATCH", "CURRENCY_MISMATCH");
            recordException(event.id(), candidate.id(), "CURRENCY_MISMATCH");
            return;
        }
        PayerPhoneValidationResult payerValidationStatus = validatePayer(event, candidate);
        if (payerValidationStatus != PayerPhoneValidationResult.FULL_NUMBER_MATCH
                && payerValidationStatus != PayerPhoneValidationResult.MASKED_NUMBER_CONSISTENT) {
            String failure = payerValidationStatus == PayerPhoneValidationResult.NUMBER_UNAVAILABLE
                    ? "MISSING_MATCH_DATA" : "PAYER_MISMATCH";
            recordMatchOnce(event.id(), candidate.id(), "MISMATCH", failure, payerValidationStatus.name());
            recordException(event.id(), candidate.id(), failure);
            return;
        }

        if (hasConflictingSelection(event.id(), candidate.id())) {
            recordMatchOnce(event.id(), candidate.id(), "AMBIGUOUS", "AMBIGUOUS_CANDIDATE",
                    payerValidationStatus.name());
            recordException(event.id(), candidate.id(), "AMBIGUOUS_CANDIDATE");
            return;
        }
        recordMatchOnce(event.id(), candidate.id(), "EXACT", null, payerValidationStatus.name());
        reserveExactMatch(event.id(), candidate.id());
        int modeUpdated = jdbc.update("""
                update deposit_claims
                set verification_mode='SMS_ASSISTED'
                where id=? and status='PENDING' and verification_mode='MANUAL'
                """, candidate.id());
        if (modeUpdated == 0) {
            String mode = jdbc.queryForObject(
                    "select verification_mode from deposit_claims where id=?",
                    String.class, candidate.id());
            if (!"SMS_ASSISTED".equals(mode)) {
                throw new IllegalStateException("Deposit is not eligible for SMS-assisted review");
            }
        }
        jdbc.update("""
                update payment_gateway_events
                set matching_status='MATCHED', exception_code=NULL, updated_at=current_timestamp(6)
                where id=? and verification_status='UNVERIFIED' and settlement_status='UNKNOWN'
                """, event.id());
    }

    private void processReversal(PaymentEvent reversal) {
        PaymentEvent original = jdbc.query("""
                select id, event_kind, transaction_direction, ingestion_status, parsing_status, payment_provider,
                       receiving_bank_account_id, normalized_transaction_reference,
                       amount, currency, verification_status, settlement_status,
                       payer_phone_fingerprint, payer_phone_fingerprint_key_id,
                       payer_phone_fingerprint_expires_at, payer_phone_masked, provider_transaction_at,
                       sms_received_at, backend_received_at
                from payment_gateway_events
                where payment_provider=? and receiving_bank_account_id=?
                  and normalized_transaction_reference=? and event_kind='PAYMENT'
                limit 1
                """, result -> result.next()
                ? new PaymentEvent(result.getLong("id"), result.getString("event_kind"),
                        result.getString("transaction_direction"), result.getString("ingestion_status"),
                        result.getString("parsing_status"), result.getString("payment_provider"),
                        result.getLong("receiving_bank_account_id"),
                        result.getString("normalized_transaction_reference"), result.getBigDecimal("amount"),
                        result.getString("currency"), result.getString("verification_status"),
                        result.getString("settlement_status"), result.getString("payer_phone_fingerprint"),
                        result.getString("payer_phone_fingerprint_key_id"),
                        instant(result.getTimestamp("payer_phone_fingerprint_expires_at")),
                        result.getString("payer_phone_masked"),
                        instant(result.getTimestamp("provider_transaction_at")),
                        instant(result.getTimestamp("sms_received_at")),
                        result.getTimestamp("backend_received_at").toInstant())
                : null, reversal.provider(), reversal.receivingAccountId(), reversal.normalizedReference());
        if (original == null) {
            recordException(reversal.id(), null, "PAYMENT_REVERSED");
            return;
        }
        Long claimId = jdbc.query("""
                select deposit_claim_id from deposit_payment_match_selections
                where payment_event_id=?
                """, result -> result.next() ? result.getLong(1) : null, original.id());
        recordException(original.id(), claimId, "PAYMENT_REVERSED");
        recordException(reversal.id(), claimId, "PAYMENT_REVERSED");
    }

    private List<DepositCandidate> findCandidates(String paymentProvider, String normalizedReference) {
        return jdbc.query("""
                select d.id, d.receiving_bank_account_id, d.submitted_cash_amount, d.currency, d.status,
                       d.recipient_account_suffix, d.player_transaction_at, a.masked_account_number,
                       d.payer_phone_fingerprint, d.payer_phone_fingerprint_key_id,
                       d.payer_phone_fingerprint_expires_at, u.normalized_phone,
                       a.active as receiving_account_active,
                       a.player_deposits_enabled as receiving_account_deposits_enabled
                from deposit_claims d
                join users u on u.id=d.player_id
                left join deposit_receiving_bank_accounts a on a.id=d.receiving_bank_account_id
                where d.payment_provider=? and d.normalized_payment_reference=?
                order by d.id
                for update
                """, (result, row) -> new DepositCandidate(result.getLong("id"),
                        nullableLong(result, "receiving_bank_account_id"),
                        result.getBigDecimal("submitted_cash_amount"), result.getString("currency"),
                        result.getString("status"), result.getString("recipient_account_suffix"),
                        instant(result.getTimestamp("player_transaction_at")),
                        result.getString("masked_account_number"), result.getString("payer_phone_fingerprint"),
                        result.getString("payer_phone_fingerprint_key_id"),
                        instant(result.getTimestamp("payer_phone_fingerprint_expires_at")),
                        result.getString("normalized_phone"), result.getBoolean("receiving_account_active"),
                        result.getBoolean("receiving_account_deposits_enabled")),
                paymentProvider, normalizedReference);
    }

    private Long findOpenClaimConflict(String paymentProvider, String normalizedReference) {
        return jdbc.query("""
                select existing_deposit_claim_id
                from deposit_payment_claim_conflicts
                where payment_provider=? and normalized_transaction_reference=? and status='OPEN'
                order by id
                limit 1
                """, result -> result.next() ? result.getLong(1) : null, paymentProvider, normalizedReference);
    }

    private boolean hasKnownReversal(PaymentEvent event) {
        Integer count = jdbc.queryForObject("""
                select count(*) from payment_gateway_events
                where payment_provider=? and receiving_bank_account_id=?
                  and normalized_transaction_reference=? and event_kind='REVERSAL'
                  and ingestion_status='ACCEPTED'
                """, Integer.class, event.provider(), event.receivingAccountId(), event.normalizedReference());
        return count != null && count > 0;
    }

    private boolean validTiming(PaymentEvent event) {
        if (event.backendAt() == null) {
            return false;
        }
        return !event.providerAt().isAfter(event.smsAt().plus(CLOCK_SKEW))
                && !event.providerAt().isAfter(event.backendAt().plus(CLOCK_SKEW))
                && !event.smsAt().isAfter(event.backendAt().plus(CLOCK_SKEW));
    }

    private boolean recipientAccountSuffixMatches(DepositCandidate candidate) {
        if (candidate.recipientAccountSuffix() == null) {
            return true;
        }
        if (candidate.maskedAccountNumber() == null) {
            return false;
        }
        String accountDigits = candidate.maskedAccountNumber().replaceAll("[^0-9]", "");
        return accountDigits.length() >= 4
                && candidate.recipientAccountSuffix()
                        .equals(accountDigits.substring(accountDigits.length() - 4));
    }

    private PayerPhoneValidationResult validatePayer(PaymentEvent event, DepositCandidate candidate) {
        if (candidate.payerPhoneFingerprint() == null || candidate.accountHolderPhone() == null) {
            return PayerPhoneValidationResult.NUMBER_UNAVAILABLE;
        }
        if (event.payerPhoneFingerprint() != null) {
            boolean matches = phoneFingerprints.matches(event.payerPhoneFingerprint(),
                    event.payerPhoneFingerprintKeyId(), event.payerPhoneFingerprintExpiresAt(),
                    candidate.payerPhoneFingerprint(), candidate.payerPhoneFingerprintKeyId(),
                    candidate.payerPhoneFingerprintExpiresAt(), Instant.now());
            return matches && sameAsAccountHolder(candidate)
                    ? PayerPhoneValidationResult.FULL_NUMBER_MATCH
                    : PayerPhoneValidationResult.NUMBER_MISMATCH;
        }
        if (event.payerPhoneMasked() == null) {
            return PayerPhoneValidationResult.NUMBER_UNAVAILABLE;
        }
        PayerPhoneValidationResult result =
                MaskedPhoneNumber.validate(event.payerPhoneMasked(), candidate.accountHolderPhone());
        return result == PayerPhoneValidationResult.MASKED_NUMBER_CONSISTENT
                && !sameAsAccountHolder(candidate)
                        ? PayerPhoneValidationResult.NUMBER_MISMATCH : result;
    }

    private boolean sameAsAccountHolder(DepositCandidate candidate) {
        PaymentGatewayPayerPhoneFingerprintService.Fingerprint accountPhone =
                phoneFingerprints.createNormalized(candidate.accountHolderPhone(), Instant.now());
        return accountPhone != null && phoneFingerprints.matches(candidate.payerPhoneFingerprint(),
                candidate.payerPhoneFingerprintKeyId(), candidate.payerPhoneFingerprintExpiresAt(),
                accountPhone.value(), accountPhone.keyId(), accountPhone.expiresAt(), Instant.now());
    }

    private boolean hasConflictingSelection(long eventId, long claimId) {
        Long selectedForEvent = jdbc.query("""
                select deposit_claim_id from deposit_payment_match_selections
                where payment_event_id=?
                for update
                """, result -> result.next() ? result.getLong(1) : null, eventId);
        Long selectedForClaim = jdbc.query("""
                select payment_event_id from deposit_payment_match_selections
                where deposit_claim_id=?
                for update
                """, result -> result.next() ? result.getLong(1) : null, claimId);
        return selectedForEvent != null && selectedForEvent != claimId
                || selectedForClaim != null && selectedForClaim != eventId;
    }

    private void reserveExactMatch(long eventId, long claimId) {
        Integer existing = jdbc.queryForObject("""
                select count(*) from deposit_payment_match_selections
                where deposit_claim_id=? and payment_event_id=? and matching_result='EXACT'
                """, Integer.class, claimId, eventId);
        if (existing != null && existing > 0) {
            return;
        }
        Instant now = Instant.now();
        jdbc.update("""
                insert into deposit_payment_match_selections
                    (deposit_claim_id, payment_event_id, matching_result, selected_at,
                     selected_by_system, selection_reason)
                values (?, ?, 'EXACT', ?, 'PAYMENT_GATEWAY_AUTO_MATCH',
                        'Exact candidate reservation; payment remains unverified')
                """, claimId, eventId, Timestamp.from(now));
    }

    private void recordMatchOnce(long eventId, long claimId, String result, String failure) {
        recordMatchOnce(eventId, claimId, result, failure, null);
    }

    private void recordMatchOnce(long eventId, long claimId, String result, String failure,
            String payerValidationStatus) {
        Integer existing = jdbc.queryForObject("""
                select count(*) from deposit_payment_matches
                where payment_event_id=? and deposit_claim_id=? and matching_result=?
                """, Integer.class, eventId, claimId, result);
        if (existing != null && existing > 0) {
            if (payerValidationStatus != null) {
                jdbc.update("""
                        update deposit_payment_matches set payer_validation_status=?
                        where payment_event_id=? and deposit_claim_id=? and matching_result=?
                        """, payerValidationStatus, eventId, claimId, result);
            }
            return;
        }
        Instant now = Instant.now();
        jdbc.update("""
                insert into deposit_payment_matches
                    (deposit_claim_id, payment_event_id, matching_result, matching_failure_reason,
                     payer_validation_status, matched_at, verification_evidence_reference, created_at, updated_at)
                values (?, ?, ?, ?, ?, ?, NULL, ?, ?)
                """, claimId, eventId, result, failure, payerValidationStatus, Timestamp.from(now),
                Timestamp.from(now), Timestamp.from(now));
    }

    private void recordException(long eventId, Long claimId, String code) {
        Integer existing = jdbc.queryForObject("""
                select count(*) from payment_gateway_exceptions
                where payment_event_id=? and exception_code=? and status='OPEN'
                  and ((? is null and deposit_claim_id is null) or deposit_claim_id=?)
                """, Integer.class, eventId, code, claimId, claimId);
        if (existing == null || existing == 0) {
            jdbc.update("""
                    insert into payment_gateway_exceptions
                        (payment_event_id, deposit_claim_id, exception_code, status, created_at)
                    values (?, ?, ?, 'OPEN', current_timestamp(6))
                    """, eventId, claimId, code);
        }
        jdbc.update("""
                update payment_gateway_events
                set matching_status='EXCEPTION', exception_code=?, updated_at=current_timestamp(6)
                where id=? and verification_status='UNVERIFIED' and settlement_status='UNKNOWN'
                """, code, eventId);
    }

    private boolean sameAmount(BigDecimal claimAmount, BigDecimal eventAmount) {
        return claimAmount != null && eventAmount != null && claimAmount.compareTo(eventAmount) == 0;
    }

    private static Long nullableLong(java.sql.ResultSet result, String column) throws java.sql.SQLException {
        long value = result.getLong(column);
        return result.wasNull() ? null : value;
    }

    private static Instant instant(Timestamp value) {
        return value == null ? null : value.toInstant();
    }

    private record OutboxRow(long eventId, String status, Instant availableAt) {
    }

    private record RetryState(String status, long eventId) {
    }

    private record PaymentEvent(long id, String eventKind, String direction, String ingestionStatus,
            String parsingStatus, String provider,
            long receivingAccountId, String normalizedReference, BigDecimal amount, String currency,
            String verificationStatus, String settlementStatus, String payerPhoneFingerprint,
            String payerPhoneFingerprintKeyId, Instant payerPhoneFingerprintExpiresAt, String payerPhoneMasked,
            Instant providerAt, Instant smsAt, Instant backendAt) {
    }

    private record DepositCandidate(long id, Long receivingAccountId, BigDecimal amount, String currency,
            String status, String recipientAccountSuffix, Instant playerTransactionAt, String maskedAccountNumber,
            String payerPhoneFingerprint, String payerPhoneFingerprintKeyId, Instant payerPhoneFingerprintExpiresAt,
            String accountHolderPhone, boolean receivingAccountActive, boolean receivingAccountDepositsEnabled) {
    }
}
