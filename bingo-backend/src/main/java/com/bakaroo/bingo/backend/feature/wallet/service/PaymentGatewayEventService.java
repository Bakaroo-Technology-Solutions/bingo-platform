package com.bakaroo.bingo.backend.feature.wallet.service;

import com.bakaroo.bingo.backend.feature.wallet.dto.PaymentGatewayEventBatchRequest;
import com.bakaroo.bingo.backend.feature.wallet.dto.PaymentGatewayEventBatchResponse;
import com.bakaroo.bingo.backend.feature.wallet.dto.PaymentGatewayEventRequest;
import com.bakaroo.bingo.backend.feature.wallet.dto.PaymentGatewayEventResult;
import com.bakaroo.bingo.backend.feature.wallet.dto.PaymentGatewayHeartbeatRequest;
import com.bakaroo.bingo.backend.feature.wallet.dto.PaymentGatewayHeartbeatResponse;
import com.bakaroo.bingo.backend.feature.wallet.security.GatewayDevicePrincipal;
import com.bakaroo.bingo.backend.common.exception.BadRequestException;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validator;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

@Service
public class PaymentGatewayEventService {
    // Accept older events already durable in a gateway queue before a parser upgrade.
    private static final Set<String> SUPPORTED_INGESTION_PARSER_VERSIONS =
            Set.copyOf(PaymentGatewayProviderSettingsService.SUPPORTED_PARSER_VERSIONS);
    private static final Logger log = LoggerFactory.getLogger(PaymentGatewayEventService.class);
    private final JdbcTemplate jdbc;
    private final Validator validator;
    private final PaymentGatewayOperationalMetrics metrics;
    private final PaymentGatewayPayerPhoneFingerprintService phoneFingerprints;
    private final TelebirrReferenceNormalizer referenceNormalizer;
    private final ApplicationEventPublisher events;
    private final TransactionTemplate eventTransaction;
    private final PaymentGatewayProviderSettingsService providerSettings;
    private final PaymentGatewayReferenceLockService referenceLocks;

    public PaymentGatewayEventService(JdbcTemplate jdbc, Validator validator,
            PaymentGatewayOperationalMetrics metrics,
            PaymentGatewayPayerPhoneFingerprintService phoneFingerprints,
            TelebirrReferenceNormalizer referenceNormalizer,
            ApplicationEventPublisher events,
            PlatformTransactionManager transactionManager,
            PaymentGatewayProviderSettingsService providerSettings,
            PaymentGatewayReferenceLockService referenceLocks) {
        this.jdbc = jdbc;
        this.validator = validator;
        this.metrics = metrics;
        this.phoneFingerprints = phoneFingerprints;
        this.referenceNormalizer = referenceNormalizer;
        this.events = events;
        this.providerSettings = providerSettings;
        this.referenceLocks = referenceLocks;
        this.eventTransaction = new TransactionTemplate(transactionManager);
        this.eventTransaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    public PaymentGatewayEventBatchResponse acceptEvents(
            GatewayDevicePrincipal principal, PaymentGatewayEventBatchRequest batch) {
        List<PaymentGatewayEventResult> results = new ArrayList<>(batch.events().size());
        for (PaymentGatewayEventRequest event : batch.events()) {
            results.add(acceptOne(principal, event));
        }
        List<String> acceptedIds = results.stream()
                .filter(PaymentGatewayEventResult::durablyAccepted)
                .map(PaymentGatewayEventResult::eventId)
                .filter(Objects::nonNull)
                .distinct()
                .toList();
        return new PaymentGatewayEventBatchResponse(acceptedIds, List.copyOf(results));
    }

    public PaymentGatewayEventResult acceptEvent(
            GatewayDevicePrincipal principal, PaymentGatewayEventRequest event) {
        return acceptOne(principal, event);
    }

    private PaymentGatewayEventResult acceptOne(
            GatewayDevicePrincipal principal, PaymentGatewayEventRequest event) {
        long startedAt = System.nanoTime();
        metrics.received();
        try {
            if (event == null) {
                recordRejected(principal);
                metrics.parsingFailure();
                return PaymentGatewayEventResult.rejected(null, "INVALID_EVENT");
            }
            if (principal == null
                    || !PaymentGatewayProviderSettingsService.PROVIDER.equals(principal.paymentProvider())) {
                recordRejected(principal);
                return PaymentGatewayEventResult.rejected(event.eventId(), "GATEWAY_DEVICE_NOT_ACTIVE");
            }
            Set<ConstraintViolation<PaymentGatewayEventRequest>> violations = validator.validate(event);
            if (!violations.isEmpty()) {
                recordRejected(principal);
                if (violations.stream().anyMatch(this::isParsingViolation)) {
                    metrics.parsingFailure();
                }
                return PaymentGatewayEventResult.rejected(event.eventId(), "INVALID_EVENT");
            }
            if (!referenceNormalizer.canonicalize(event.providerTransactionReference())
                    .equals(event.normalizedTransactionReference())) {
                recordRejected(principal);
                metrics.parsingFailure();
                return PaymentGatewayEventResult.rejected(event.eventId(), "REFERENCE_NORMALIZATION_MISMATCH");
            }
            if (event.payerPhoneNumber() != null && !event.payerPhoneNumber().isBlank()) {
                if (MaskedPhoneNumber.containsMaskMarker(event.payerPhoneNumber())) {
                    if (MaskedPhoneNumber.parse(event.payerPhoneNumber()).isEmpty()) {
                        recordRejected(principal);
                        return PaymentGatewayEventResult.rejected(event.eventId(), "INVALID_PAYER_PHONE");
                    }
                } else if (!phoneFingerprints.isConfigured()) {
                    recordRejected(principal);
                    return PaymentGatewayEventResult.rejected(event.eventId(), "PAYER_FINGERPRINT_UNAVAILABLE");
                }
            }
            try {
                PersistedEvent persisted = eventTransaction.execute(
                        status -> persist(principal, event));
                if (persisted == null) {
                    recordRejected(principal);
                    return PaymentGatewayEventResult.rejected(event.eventId(), "INGESTION_FAILED");
                }
                if (persisted.result().durablyAccepted()) {
                    if ("ACCEPTED".equals(persisted.result().status())) {
                        metrics.accepted();
                    } else {
                        metrics.duplicate();
                    }
                } else if ("CONFLICT".equals(persisted.result().status())) {
                    metrics.conflict();
                    metrics.deviceDeliveryFailure(deviceIdentifier(principal));
                } else {
                    metrics.rejected();
                    metrics.deviceDeliveryFailure(deviceIdentifier(principal));
                }
                return persisted.result();
            } catch (DuplicateKeyException duplicate) {
                try {
                    PaymentGatewayEventResult result = resolveUniqueRace(principal, event);
                    recordMetric(result, principal);
                    return result;
                } catch (DataAccessException unavailable) {
                    metrics.retryableFailure();
                    metrics.deviceDeliveryFailure(deviceIdentifier(principal));
                    log.warn("Payment gateway event {} could not be resolved after a uniqueness race; retry required",
                            event.eventId());
                    return PaymentGatewayEventResult.retry(event.eventId());
                }
            } catch (RejectedEventException rejected) {
                recordRejected(principal);
                return PaymentGatewayEventResult.rejected(event.eventId(), rejected.code());
            } catch (BadRequestException invalidPhone) {
                recordRejected(principal);
                return PaymentGatewayEventResult.rejected(event.eventId(), "INVALID_PAYER_PHONE");
            } catch (DataAccessException unavailable) {
                metrics.retryableFailure();
                metrics.deviceDeliveryFailure(deviceIdentifier(principal));
                log.warn("Payment gateway event {} could not be durably stored; retry required", event.eventId());
                return PaymentGatewayEventResult.retry(event.eventId());
            }
        } finally {
            metrics.recordLatency(System.nanoTime() - startedAt);
        }
    }

    private PersistedEvent persist(GatewayDevicePrincipal principal, PaymentGatewayEventRequest event) {
        requireCurrentDevice(principal);
        referenceLocks.lock(event.normalizedTransactionReference());
        ExistingEvent existingByDelivery = findExisting(event.eventId());
        if (existingByDelivery != null) {
            if (!Objects.equals(existingByDelivery.deviceId(), principal.id())) {
                return new PersistedEvent(PaymentGatewayEventResult.conflict(
                        event.eventId(), "GATEWAY_EVENT_ID_OWNERSHIP_CONFLICT"));
            }
            PaymentGatewayPayerPhoneFingerprintService.Fingerprint replayFingerprint =
                    event.payerPhoneNumber() == null || MaskedPhoneNumber.containsMaskMarker(event.payerPhoneNumber())
                            ? null : phoneFingerprints.create(event.payerPhoneNumber(), Instant.now());
            String replayConflict = evidenceConflict(existingByDelivery, existingByDelivery.provider(),
                    existingByDelivery.accountId(), event, replayFingerprint);
            if (replayConflict != null) {
                Assignment originalAssignment = findAssignment(principal.id(), existingByDelivery.assignmentVersion());
                if (originalAssignment != null) {
                    recordConflictingDelivery(existingByDelivery.id(), principal, originalAssignment,
                            event, replayFingerprint, replayConflict);
                }
                return new PersistedEvent(PaymentGatewayEventResult.conflict(
                        event.eventId(), "GATEWAY_PAYMENT_EVIDENCE_CONFLICT"));
            }
            markSuccessfulDelivery(principal, Instant.now());
            incrementDuplicateDelivery(existingByDelivery.id());
            return new PersistedEvent(PaymentGatewayEventResult.duplicate(event.eventId()));
        }

        Assignment assignment = findAssignment(principal.id(), event.assignmentVersion());
        if (assignment == null) {
            return new PersistedEvent(
                    PaymentGatewayEventResult.rejected(event.eventId(), "GATEWAY_ASSIGNMENT_VERSION_INVALID"));
        }
        if (!isAssignedAtEventTime(assignment, event)) {
            return new PersistedEvent(
                    PaymentGatewayEventResult.rejected(event.eventId(), "GATEWAY_ASSIGNMENT_TIME_INVALID"));
        }
        if (!isAssignedSubscription(assignment, event.deviceSubscriptionId())) {
            return new PersistedEvent(
                    PaymentGatewayEventResult.rejected(event.eventId(), "GATEWAY_SIM_ASSIGNMENT_MISMATCH"));
        }

        Instant now = Instant.now();
        PaymentGatewayPayerPhoneFingerprintService.Fingerprint payerFingerprint =
                event.payerPhoneNumber() == null || MaskedPhoneNumber.containsMaskMarker(event.payerPhoneNumber())
                        ? null : phoneFingerprints.create(event.payerPhoneNumber(), now);
        ExistingEvent paymentIdentity = findPaymentIdentity(assignment.paymentProvider(),
                assignment.receivingBankAccountId(), event.normalizedTransactionReference(), event.eventKind());
        if (paymentIdentity != null) {
            String conflictCode = evidenceConflict(paymentIdentity, assignment.paymentProvider(),
                    assignment.receivingBankAccountId(), event, payerFingerprint);
            if (conflictCode == null) {
                markSuccessfulDelivery(principal, now);
                incrementDuplicateDelivery(paymentIdentity.id());
                return new PersistedEvent(PaymentGatewayEventResult.duplicate(event.eventId()));
            }
            recordConflictingDelivery(paymentIdentity.id(), principal, assignment, event, payerFingerprint, conflictCode);
            return new PersistedEvent(PaymentGatewayEventResult.conflict(
                    event.eventId(), "GATEWAY_PAYMENT_EVIDENCE_CONFLICT"));
        }

        if ("PAYMENT".equals(event.eventKind()) && !"INCOMING".equals(event.transactionDirection())) {
            recordRejected(principal);
            metrics.parsingFailure();
            return new PersistedEvent(PaymentGatewayEventResult.rejected(event.eventId(), "PAYMENT_NOT_INCOMING"));
        }

        // A provider pause suspends uncommitted work without deleting or permanently rejecting it.
        // Delivery-ID and payment-identity retries above remain safely acknowledgeable.
        if (providerSettings.ingestionPaused()) {
            return new PersistedEvent(PaymentGatewayEventResult.suspended(
                    event.eventId(), "PROVIDER_INGESTION_PAUSED"));
        }

        if (!SUPPORTED_INGESTION_PARSER_VERSIONS.contains(event.parserVersion())) {
            return new PersistedEvent(PaymentGatewayEventResult.suspended(
                    event.eventId(), "UNSUPPORTED_PARSER_VERSION"));
        }
        String configurationSuspension = providerSettings.capturedEventSuspensionCode(
                event.providerConfigurationVersion(), event.parserVersion(), event.currency());
        if (configurationSuspension != null) {
            return new PersistedEvent(PaymentGatewayEventResult.suspended(event.eventId(), configurationSuspension));
        }
        if (!isReceivingAccountActive(assignment.receivingBankAccountId())) {
            return new PersistedEvent(
                    PaymentGatewayEventResult.suspended(event.eventId(), "GATEWAY_RECEIVING_ACCOUNT_INACTIVE"));
        }

        jdbc.update("""
                insert into payment_gateway_events
                    (event_identifier, gateway_device_id, payment_provider, receiving_bank_account_id,
                     assignment_version, device_subscription_id,
                     provider_transaction_reference, normalized_transaction_reference, event_kind,
                     transaction_direction, payer_phone_fingerprint, payer_phone_masked,
                     payer_phone_fingerprint_key_id,
                     payer_phone_fingerprint_expires_at,
                     amount, currency, provider_transaction_at, sms_received_at, device_captured_at, backend_received_at,
                     ingestion_status, parsing_status, matching_status, verification_status,
                     settlement_status, message_fingerprint, parser_version, provider_configuration_version,
                     created_at, updated_at)
                values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 'ACCEPTED', 'PARSED',
                        'UNMATCHED', 'UNVERIFIED', 'UNKNOWN', ?, ?, ?, ?, ?)
                """, event.eventId(), principal.id(), assignment.paymentProvider(),
                assignment.receivingBankAccountId(), assignment.version(),
                event.deviceSubscriptionId(),
                event.providerTransactionReference().trim(),
                event.normalizedTransactionReference(), event.eventKind(), event.transactionDirection(),
                payerFingerprint == null ? null : payerFingerprint.value(),
                maskedPayerPhone(event.payerPhoneNumber()),
                payerFingerprint == null ? null : payerFingerprint.keyId(),
                payerFingerprint == null ? null : Timestamp.from(payerFingerprint.expiresAt()),
                event.amount(), event.currency(),
                timestamp(event.providerTransactionTimestamp()), Timestamp.from(event.smsReceivedTimestamp()),
                timestamp(event.deviceCapturedTimestamp()), Timestamp.from(now),
                event.messageFingerprint().toLowerCase(java.util.Locale.ROOT),
                event.parserVersion(), event.providerConfigurationVersion(), Timestamp.from(now), Timestamp.from(now));
        Long paymentEventId = jdbc.queryForObject("select last_insert_id()", Long.class);
        if (paymentEventId == null) {
            throw new IllegalStateException("Payment gateway event insert did not return an identifier");
        }
        jdbc.update("""
                insert into payment_gateway_matching_outbox
                    (payment_event_id, status, attempt_count, available_at, created_at, updated_at)
                values (?, 'PENDING', 0, ?, ?, ?)
                """, paymentEventId, Timestamp.from(now), Timestamp.from(now), Timestamp.from(now));
        Long outboxId = jdbc.queryForObject("select last_insert_id()", Long.class);
        if (outboxId == null) {
            throw new IllegalStateException("Payment gateway outbox insert did not return an identifier");
        }

        markSuccessfulDelivery(principal, now);
        events.publishEvent(new PaymentGatewayEventAccepted(paymentEventId, outboxId));
        return new PersistedEvent(PaymentGatewayEventResult.accepted(event.eventId()));
    }

    private String maskedPayerPhone(String rawPhoneNumber) {
        if (rawPhoneNumber == null || rawPhoneNumber.isBlank()) {
            return null;
        }
        if (MaskedPhoneNumber.containsMaskMarker(rawPhoneNumber)) {
            return MaskedPhoneNumber.parse(rawPhoneNumber).map(MaskedPhoneNumber::canonical).orElse(null);
        }
        String digits = rawPhoneNumber.replaceAll("\\D", "");
        return digits.length() < 4 ? null : "***" + digits.substring(digits.length() - 4);
    }

    private void markSuccessfulDelivery(GatewayDevicePrincipal principal, Instant now) {
        int updated = jdbc.update("""
                update payment_gateway_devices
                set last_successful_event_delivery_at=?, updated_at=?
                where id=? and status='ACTIVE' and credential_key_id=?
                """, Timestamp.from(now), Timestamp.from(now), principal.id(), principal.credentialKeyId());
        if (updated != 1) {
            throw new RejectedEventException("GATEWAY_DEVICE_NOT_ACTIVE");
        }
    }

    private PaymentGatewayEventResult resolveUniqueRace(
            GatewayDevicePrincipal principal, PaymentGatewayEventRequest event) {
        return eventTransaction.execute(status -> {
            try {
                requireCurrentDevice(principal);
            } catch (RejectedEventException rejected) {
                return PaymentGatewayEventResult.rejected(event.eventId(), rejected.code());
            }
            Assignment assignment = findAssignment(principal.id(), event.assignmentVersion());
            if (assignment == null) {
                return PaymentGatewayEventResult.rejected(event.eventId(), "GATEWAY_ASSIGNMENT_VERSION_INVALID");
            }
            if (!isAssignedAtEventTime(assignment, event)) {
                return PaymentGatewayEventResult.rejected(event.eventId(), "GATEWAY_ASSIGNMENT_TIME_INVALID");
            }
            if (!isAssignedSubscription(assignment, event.deviceSubscriptionId())) {
                return PaymentGatewayEventResult.rejected(event.eventId(), "GATEWAY_SIM_ASSIGNMENT_MISMATCH");
            }
            ExistingEvent existing = findExisting(event.eventId());
            if (existing != null) {
                PaymentGatewayPayerPhoneFingerprintService.Fingerprint payerFingerprint =
                        event.payerPhoneNumber() == null
                                || MaskedPhoneNumber.containsMaskMarker(event.payerPhoneNumber())
                                        ? null : phoneFingerprints.create(event.payerPhoneNumber(), Instant.now());
                String conflictCode = evidenceConflict(existing, assignment.paymentProvider(),
                        assignment.receivingBankAccountId(), event, payerFingerprint);
                if (conflictCode == null) {
                    markSuccessfulDelivery(principal, Instant.now());
                    incrementDuplicateDelivery(existing.id());
                    return PaymentGatewayEventResult.duplicate(event.eventId());
                }
                recordConflictingDelivery(existing.id(), principal, assignment, event, payerFingerprint, conflictCode);
                return PaymentGatewayEventResult.conflict(event.eventId(), "GATEWAY_PAYMENT_EVIDENCE_CONFLICT");
            }
            PaymentGatewayPayerPhoneFingerprintService.Fingerprint payerFingerprint =
                    event.payerPhoneNumber() == null || MaskedPhoneNumber.containsMaskMarker(event.payerPhoneNumber())
                            ? null : phoneFingerprints.create(event.payerPhoneNumber(), Instant.now());
            ExistingEvent paymentIdentity = findPaymentIdentity(assignment.paymentProvider(),
                    assignment.receivingBankAccountId(), event.normalizedTransactionReference(), event.eventKind());
            if (paymentIdentity != null) {
                String conflictCode = evidenceConflict(paymentIdentity, assignment.paymentProvider(),
                        assignment.receivingBankAccountId(), event, payerFingerprint);
                if (conflictCode == null) {
                    markSuccessfulDelivery(principal, Instant.now());
                    incrementDuplicateDelivery(paymentIdentity.id());
                    return PaymentGatewayEventResult.duplicate(event.eventId());
                }
                recordConflictingDelivery(paymentIdentity.id(), principal, assignment, event, payerFingerprint, conflictCode);
                return PaymentGatewayEventResult.conflict(event.eventId(), "GATEWAY_PAYMENT_EVIDENCE_CONFLICT");
            }
            return PaymentGatewayEventResult.retry(event.eventId());
        });
    }

    private void incrementDuplicateDelivery(long paymentEventId) {
        jdbc.update("update payment_gateway_events set duplicate_delivery_count=duplicate_delivery_count+1 where id=?",
                paymentEventId);
    }

    private void recordConflictingDelivery(long paymentEventId, GatewayDevicePrincipal principal,
            Assignment assignment, PaymentGatewayEventRequest event,
            PaymentGatewayPayerPhoneFingerprintService.Fingerprint payerFingerprint, String conflictCode) {
        jdbc.update("""
                insert into payment_gateway_event_delivery_conflicts
                    (payment_event_id, incoming_event_identifier, gateway_device_id, payment_provider,
                     receiving_bank_account_id, normalized_transaction_reference, event_kind,
                     transaction_direction, amount, currency, payer_phone_fingerprint,
                     payer_phone_fingerprint_key_id, payer_phone_masked, provider_transaction_at,
                     message_fingerprint, parser_version, conflict_code, observed_at)
                values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, utc_timestamp(6))
                """, paymentEventId, event.eventId(), principal.id(), assignment.paymentProvider(),
                assignment.receivingBankAccountId(), event.normalizedTransactionReference(), event.eventKind(),
                event.transactionDirection(), event.amount(), event.currency(),
                payerFingerprint == null ? null : payerFingerprint.value(),
                payerFingerprint == null ? null : payerFingerprint.keyId(), maskedPayerPhone(event.payerPhoneNumber()),
                timestamp(event.providerTransactionTimestamp()), event.messageFingerprint().toLowerCase(java.util.Locale.ROOT),
                event.parserVersion(), conflictCode);
        jdbc.update("""
                update payment_gateway_events
                set conflicting_delivery_count=conflicting_delivery_count+1
                where id=?
                """, paymentEventId);
        recordConflictingPaymentReference(paymentEventId, conflictCode);
    }

    private void recordConflictingPaymentReference(long paymentEventId, String exceptionCode) {
        Long claimId = jdbc.query("""
                select d.id
                from payment_gateway_events e
                left join deposit_claims d
                  on d.payment_provider=e.payment_provider
                 and d.normalized_payment_reference=e.normalized_transaction_reference
                where e.id=?
                order by d.id
                limit 1
                """, result -> result.next() ? result.getObject(1, Long.class) : null, paymentEventId);
        Integer open = jdbc.queryForObject("""
                select count(*) from payment_gateway_exceptions
                where payment_event_id=? and exception_code=? and status='OPEN'
                """, Integer.class, paymentEventId, exceptionCode);
        if (open == null || open == 0) {
            jdbc.update("""
                    insert into payment_gateway_exceptions
                        (payment_event_id, deposit_claim_id, exception_code, status, created_at)
                    values (?, ?, ?, 'OPEN', utc_timestamp(6))
                    """, paymentEventId, claimId, exceptionCode);
        }
        jdbc.update("""
                update payment_gateway_events
                set matching_status='EXCEPTION', exception_code=?, updated_at=utc_timestamp(6)
                where id=? and verification_status='UNVERIFIED' and settlement_status='UNKNOWN'
                """, exceptionCode, paymentEventId);
    }

    private void recordMetric(PaymentGatewayEventResult result, GatewayDevicePrincipal principal) {
        if ("DUPLICATE".equals(result.status())) {
            metrics.duplicate();
        } else if ("CONFLICT".equals(result.status())) {
            metrics.conflict();
            metrics.deviceDeliveryFailure(deviceIdentifier(principal));
        } else if ("RETRY".equals(result.status())) {
            metrics.retryableFailure();
            metrics.deviceDeliveryFailure(deviceIdentifier(principal));
        } else {
            metrics.rejected();
            metrics.deviceDeliveryFailure(deviceIdentifier(principal));
        }
    }

    private void recordRejected(GatewayDevicePrincipal principal) {
        metrics.rejected();
        metrics.deviceDeliveryFailure(deviceIdentifier(principal));
    }

    private String deviceIdentifier(GatewayDevicePrincipal principal) {
        return principal == null ? null : principal.deviceIdentifier();
    }

    private boolean isParsingViolation(ConstraintViolation<PaymentGatewayEventRequest> violation) {
        return Set.of("eventKind", "providerTransactionReference", "normalizedTransactionReference",
                "transactionDirection", "amount", "currency", "parserVersion", "messageFingerprint",
                "assignmentVersion")
                .contains(violation.getPropertyPath().toString());
    }

    @Transactional
    public PaymentGatewayHeartbeatResponse acceptHeartbeat(
            GatewayDevicePrincipal principal, PaymentGatewayHeartbeatRequest heartbeat) {
        try {
            requireCurrentDevice(principal);
        } catch (RejectedEventException rejected) {
            throw new com.bakaroo.bingo.backend.common.exception.ConflictException(
                    rejected.code(), "The gateway device is not active");
        }
        Instant now = Instant.now();
        int updated = jdbc.update("""
                update payment_gateway_devices
                set application_version=?, reported_parser_version=coalesce(?, reported_parser_version),
                    last_heartbeat_at=?, pending_event_count=?,
                    sms_permission_available=?, unsupported_reversal_count=?, updated_at=?
                where id=? and status='ACTIVE' and credential_key_id=?
                """, heartbeat.applicationVersion().trim(), heartbeat.parserVersion(), Timestamp.from(now), heartbeat.pendingEventCount(),
                heartbeat.smsPermissionGranted(),
                heartbeat.unsupportedReversalCount(), Timestamp.from(now), principal.id(), principal.credentialKeyId());
        if (updated != 1) {
            throw new com.bakaroo.bingo.backend.common.exception.ConflictException(
                    "GATEWAY_DEVICE_NOT_ACTIVE", "The gateway device is not active");
        }
        // Keep assignment/device and provider settings from changing while their single response snapshot is built.
        jdbc.queryForObject("""
                select configuration_version from payment_gateway_provider_settings
                where provider_name=? for update
                """, Integer.class, PaymentGatewayProviderSettingsService.PROVIDER);
        var settings = providerSettings.get();
        String deviceParserVersion = heartbeat.parserVersion();
        if (deviceParserVersion == null
                || !PaymentGatewayProviderSettingsService.SUPPORTED_PARSER_VERSIONS.contains(deviceParserVersion)) {
            deviceParserVersion = jdbc.query("""
                    select coalesce(
                        (select reported_parser_version from payment_gateway_devices where id=?),
                        (select parser_version from payment_gateway_events where gateway_device_id=?
                         order by backend_received_at desc, id desc limit 1),
                        ?)
                    """, result -> result.next() ? result.getString(1) : settings.supportedParserVersion(),
                    principal.id(), principal.id(), settings.supportedParserVersion());
        }
        return new PaymentGatewayHeartbeatResponse(principal.assignmentVersion(), principal.paymentProvider(),
                principal.receivingBankAccountId(), principal.receivingSubscriptionId(),
                principal.singleSimAuthorized(), settings.enabled(), settings.authorizedSmsSenderIdentifiers(),
                settings.currency(), settings.providerTimezone(), deviceParserVersion,
                settings.configurationVersion(), PaymentGatewayProviderSettingsService.SUPPORTED_PARSER_VERSIONS,
                PaymentGatewayProviderSettingsService.DEPRECATED_PARSER_VERSIONS);
    }

    private void requireCurrentDevice(GatewayDevicePrincipal principal) {
        if (principal == null) {
            throw new RejectedEventException("GATEWAY_DEVICE_NOT_ACTIVE");
        }
        DeviceState current = jdbc.query("""
                select status, credential_key_id, receiving_bank_account_id, payment_provider,
                       assignment_version, receiving_subscription_id, single_sim_authorized
                from payment_gateway_devices
                where id=?
                for update
                """, result -> result.next()
                ? new DeviceState(result.getString("status"), result.getString("credential_key_id"),
                        result.getLong("receiving_bank_account_id"), result.getString("payment_provider"),
                        result.getInt("assignment_version"),
                        result.getObject("receiving_subscription_id", Long.class),
                        result.getBoolean("single_sim_authorized"))
                : null, principal.id());
        if (current == null || !"ACTIVE".equals(current.status())
                || !Objects.equals(principal.credentialKeyId(), current.keyId())
                || !Objects.equals(principal.receivingBankAccountId(), current.accountId())
                || !Objects.equals(principal.paymentProvider(), current.provider())
                || principal.assignmentVersion() != current.assignmentVersion()
                || !Objects.equals(principal.receivingSubscriptionId(), current.receivingSubscriptionId())
                || principal.singleSimAuthorized() != current.singleSimAuthorized()) {
            throw new RejectedEventException("GATEWAY_DEVICE_NOT_ACTIVE");
        }
    }

    private Assignment findAssignment(Long deviceId, int version) {
        return jdbc.query("""
                select assignment_version, payment_provider, receiving_bank_account_id,
                       receiving_subscription_id, single_sim_authorized, valid_from, valid_until
                from payment_gateway_device_assignments
                where device_id=? and assignment_version=?
                """, result -> result.next()
                ? new Assignment(result.getInt("assignment_version"), result.getString("payment_provider"),
                        result.getLong("receiving_bank_account_id"),
                        result.getObject("receiving_subscription_id", Long.class),
                        result.getBoolean("single_sim_authorized"),
                        result.getTimestamp("valid_from").toInstant(),
                        instant(result.getTimestamp("valid_until")))
                : null, deviceId, version);
    }

    private boolean isAssignedAtEventTime(Assignment assignment, PaymentGatewayEventRequest event) {
        Instant receivedAt = event.smsReceivedTimestamp();
        return !receivedAt.isBefore(assignment.validFrom())
                && (assignment.validUntil() == null || receivedAt.isBefore(assignment.validUntil()))
                && !receivedAt.isAfter(Instant.now().plus(5, ChronoUnit.MINUTES));
    }

    private boolean isAssignedSubscription(Assignment assignment, Long deviceSubscriptionId) {
        if (assignment.receivingSubscriptionId() != null) {
            return Objects.equals(assignment.receivingSubscriptionId(), deviceSubscriptionId);
        }
        return assignment.singleSimAuthorized();
    }

    private boolean isReceivingAccountActive(Long accountId) {
        Boolean active = jdbc.query("""
                select active, gateway_assignment_enabled
                from deposit_receiving_bank_accounts
                where id=?
                for update
                """, result -> result.next()
                        ? result.getBoolean("active") && result.getBoolean("gateway_assignment_enabled")
                        : null, accountId);
        return Boolean.TRUE.equals(active);
    }

    private ExistingEvent findExisting(String eventId) {
        return jdbc.query("""
                select id, gateway_device_id, payment_provider, receiving_bank_account_id,
                       assignment_version, device_subscription_id,
                       provider_transaction_reference, normalized_transaction_reference, event_kind,
                       transaction_direction, payer_phone_fingerprint, payer_phone_fingerprint_key_id,
                       payer_phone_masked, amount, currency, provider_transaction_at, sms_received_at, message_fingerprint,
                       parser_version
                from payment_gateway_events
                where event_identifier=?
                for update
                """, result -> result.next() ? mapExisting(result) : null, eventId);
    }

    private ExistingEvent findPaymentIdentity(
            String provider, long accountId, String normalizedReference, String eventKind) {
        return jdbc.query("""
                select id, gateway_device_id, payment_provider, receiving_bank_account_id,
                       assignment_version, device_subscription_id,
                       provider_transaction_reference, normalized_transaction_reference, event_kind,
                       transaction_direction, payer_phone_fingerprint, payer_phone_fingerprint_key_id,
                       payer_phone_masked, amount, currency, provider_transaction_at, sms_received_at,
                       message_fingerprint, parser_version
                from payment_gateway_events
                where payment_provider=? and receiving_bank_account_id=?
                  and normalized_transaction_reference=? and event_kind=?
                for update
                """, result -> result.next() ? mapExisting(result) : null,
                provider, accountId, normalizedReference, eventKind);
    }

    private ExistingEvent mapExisting(ResultSet result) throws SQLException {
        return new ExistingEvent(result.getLong("id"), result.getLong("gateway_device_id"),
                result.getString("payment_provider"), result.getLong("receiving_bank_account_id"),
                result.getInt("assignment_version"), result.getObject("device_subscription_id", Long.class),
                result.getString("provider_transaction_reference"),
                result.getString("normalized_transaction_reference"), result.getString("event_kind"),
                result.getString("transaction_direction"), result.getString("payer_phone_fingerprint"),
                result.getString("payer_phone_fingerprint_key_id"), result.getString("payer_phone_masked"),
                result.getBigDecimal("amount"), result.getString("currency"),
                instant(result.getTimestamp("provider_transaction_at")),
                instant(result.getTimestamp("sms_received_at")), result.getString("message_fingerprint"),
                result.getString("parser_version"));
    }

    private String evidenceConflict(ExistingEvent existing, String provider, long accountId,
            PaymentGatewayEventRequest event,
            PaymentGatewayPayerPhoneFingerprintService.Fingerprint payerFingerprint) {
        if (!Objects.equals(existing.provider(), provider)
                || !Objects.equals(existing.accountId(), accountId)) return "ACCOUNT_MISMATCH";
        if (!Objects.equals(existing.normalizedReference(), event.normalizedTransactionReference())) return "REFERENCE_MISMATCH";
        if (!Objects.equals(existing.eventKind(), event.eventKind())
                || !Objects.equals(existing.direction(), event.transactionDirection())) return "OTHER";
        if (existing.amount() == null || existing.amount().compareTo(event.amount()) != 0) return "AMOUNT_MISMATCH";
        if (!Objects.equals(existing.currency(), event.currency())) return "CURRENCY_MISMATCH";
        if (!sameDatabaseInstant(existing.providerAt(), event.providerTransactionTimestamp())) return "INVALID_TRANSACTION_TIME";
        if (!samePayerEvidence(existing, payerFingerprint, maskedPayerPhone(event.payerPhoneNumber()))) return "PAYER_MISMATCH";
        return null;
    }

    private boolean samePayerEvidence(ExistingEvent existing,
            PaymentGatewayPayerPhoneFingerprintService.Fingerprint incomingFingerprint, String incomingMasked) {
        if (existing.payerPhoneFingerprint() != null || incomingFingerprint != null) {
            return existing.payerPhoneFingerprint() != null && incomingFingerprint != null
                    && Objects.equals(existing.payerPhoneFingerprintKeyId(), incomingFingerprint.keyId())
                    && Objects.equals(existing.payerPhoneFingerprint(), incomingFingerprint.value());
        }
        return Objects.equals(existing.payerPhoneMasked(), incomingMasked);
    }

    private boolean sameDatabaseInstant(Instant stored, Instant submitted) {
        if (stored == null || submitted == null) {
            return stored == submitted;
        }
        return Duration.between(stored, submitted).abs().compareTo(Duration.ofNanos(1_000)) < 0;
    }

    private Timestamp timestamp(Instant value) {
        return value == null ? null : Timestamp.from(value);
    }

    private Instant instant(Timestamp value) {
        return value == null ? null : value.toInstant();
    }

    private record DeviceState(String status, String keyId, Long accountId, String provider,
            int assignmentVersion, Long receivingSubscriptionId, boolean singleSimAuthorized) {
    }

    private record Assignment(int version, String paymentProvider, Long receivingBankAccountId,
            Long receivingSubscriptionId, boolean singleSimAuthorized, Instant validFrom, Instant validUntil) {
    }

    private record ExistingEvent(Long id, Long deviceId, String provider, Long accountId, int assignmentVersion,
            Long deviceSubscriptionId,
            String reference,
            String normalizedReference, String eventKind, String direction, String payerPhoneFingerprint,
            String payerPhoneFingerprintKeyId, String payerPhoneMasked, BigDecimal amount, String currency,
            Instant providerAt, Instant smsAt, String fingerprint, String parserVersion) {
    }

    private record PersistedEvent(PaymentGatewayEventResult result) {
    }

    private static final class RejectedEventException extends RuntimeException {
        private final String code;

        private RejectedEventException(String code) {
            this.code = code;
        }

        private String code() {
            return code;
        }
    }
}
