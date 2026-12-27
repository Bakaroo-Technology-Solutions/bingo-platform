package com.bakaroo.bingo.backend.feature.wallet.service;

import com.bakaroo.bingo.backend.common.api.PageResponse;
import com.bakaroo.bingo.backend.feature.auth.service.BingoUserPrincipal;
import com.bakaroo.bingo.backend.feature.audit.service.AuditLogService;
import com.bakaroo.bingo.backend.feature.wallet.dto.PaymentGatewayDeviceAuditResponse;
import com.bakaroo.bingo.backend.feature.wallet.dto.PaymentGatewayDeviceDetailsResponse;
import com.bakaroo.bingo.backend.feature.wallet.dto.PaymentGatewayEventResponse;
import com.bakaroo.bingo.backend.feature.wallet.dto.PaymentGatewayHealthSettingsResponse;
import com.bakaroo.bingo.backend.feature.wallet.dto.PaymentGatewayOverviewResponse;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.http.HttpStatus;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class PaymentGatewayAdminQueryService {
    private static final ZoneId DEFAULT_BUSINESS_ZONE = ZoneId.of("Africa/Addis_Ababa");
    private final JdbcTemplate jdbc;
    private final AuditLogService auditLogService;
    private final PaymentGatewayHealthSettingsService healthSettings;
    private final PaymentGatewayHealthPolicy healthPolicy;
    private final PaymentGatewayReferenceLockService referenceLocks;
    private final PaymentGatewayProcessingBacklogService processingBacklogs;
    @Value("${app.business-timezone:Africa/Addis_Ababa}")
    private String businessTimezone = "Africa/Addis_Ababa";
    @Value("${spring.task.scheduling.enabled:true}")
    private boolean schedulingEnabled = true;
    @Value("${app.payment-gateway.matching-recovery-enabled:true}")
    private boolean matchingRecoveryEnabled = true;
    @Value("${app.payment-gateway.financial-reconciliation-enabled:true}")
    private boolean financialReconciliationEnabled = true;

    public PaymentGatewayAdminQueryService(JdbcTemplate jdbc, AuditLogService auditLogService,
            PaymentGatewayHealthSettingsService healthSettings, PaymentGatewayHealthPolicy healthPolicy,
            PaymentGatewayReferenceLockService referenceLocks,
            PaymentGatewayProcessingBacklogService processingBacklogs) {
        this.jdbc = jdbc;
        this.auditLogService = auditLogService;
        this.healthSettings = healthSettings;
        this.healthPolicy = healthPolicy;
        this.referenceLocks = referenceLocks;
        this.processingBacklogs = processingBacklogs;
    }

    @Transactional(readOnly = true)
    public PaymentGatewayOverviewResponse overview() {
        var timing = healthSettings.get();
        long online = 0;
        long stale = 0;
        long offline = 0;
        long active = 0;
        long smsPermissionUnavailable = 0;
        long smsPermissionUnknown = 0;
        long deliveryStalled = 0;
        long freshHeartbeatDevices = 0;
        Instant smsPermissionLastObservedAt = null;
        Instant lastHeartbeat = null;
        Instant lastSuccessfulDelivery = null;
        Instant now = Instant.now();
        PaymentGatewayProcessingBacklogService.Snapshot backlog =
                processingBacklogs.snapshot(timing.processingBacklogAgeSeconds());
        List<OverviewDevice> devices = jdbc.query("""
                select status, last_heartbeat_at, last_successful_event_delivery_at,
                       pending_event_count, sms_permission_available
                from payment_gateway_devices where status='ACTIVE'
                """,
                (row, index) -> new OverviewDevice(row.getString("status"),
                        row.getTimestamp("last_heartbeat_at") == null ? null
                                : row.getTimestamp("last_heartbeat_at").toInstant(),
                        row.getTimestamp("last_successful_event_delivery_at") == null ? null
                                : row.getTimestamp("last_successful_event_delivery_at").toInstant(),
                        row.getLong("pending_event_count"),
                        (Boolean) row.getObject("sms_permission_available")));
        for (OverviewDevice device : devices) {
            if ("ACTIVE".equals(device.status())) {
                active++;
                boolean freshHeartbeat = device.heartbeat() != null && !device.heartbeat().isAfter(now)
                        && Duration.between(device.heartbeat(), now)
                                .compareTo(Duration.ofMinutes(timing.staleAfterMinutes())) <= 0;
                if (device.heartbeat() != null && !device.heartbeat().isAfter(now)
                        && (lastHeartbeat == null || device.heartbeat().isAfter(lastHeartbeat))) {
                    lastHeartbeat = device.heartbeat();
                }
                if (device.lastSuccessfulDelivery() != null && !device.lastSuccessfulDelivery().isAfter(now)
                        && (lastSuccessfulDelivery == null
                                || device.lastSuccessfulDelivery().isAfter(lastSuccessfulDelivery))) {
                    lastSuccessfulDelivery = device.lastSuccessfulDelivery();
                }
                if (!freshHeartbeat) {
                    smsPermissionUnknown++;
                } else {
                    freshHeartbeatDevices++;
                    if (smsPermissionLastObservedAt == null
                            || device.heartbeat().isAfter(smsPermissionLastObservedAt)) {
                        smsPermissionLastObservedAt = device.heartbeat();
                    }
                    if (Boolean.FALSE.equals(device.smsPermissionAvailable())) {
                        smsPermissionUnavailable++;
                    } else if (device.smsPermissionAvailable() == null) {
                        smsPermissionUnknown++;
                    }
                    if (device.pendingEventCount() > 0
                            && (device.lastSuccessfulDelivery() == null
                                    || device.lastSuccessfulDelivery().isAfter(now)
                                    || Duration.between(device.lastSuccessfulDelivery(), now)
                                            .compareTo(Duration.ofMinutes(timing.uploadStalledAfterMinutes())) > 0)) {
                        deliveryStalled++;
                    }
                }
            }
            String state = healthPolicy.connectivity(device.status(), device.heartbeat(), now,
                    timing.staleAfterMinutes(), timing.offlineAfterMinutes());
            switch (state) {
                case "ONLINE" -> { if ("ACTIVE".equals(device.status())) online++; }
                case "STALE" -> { if ("ACTIVE".equals(device.status())) stale++; }
                case "OFFLINE" -> { if ("ACTIVE".equals(device.status())) offline++; }
                default -> { }
            }
        }
        LocalDate businessDate = LocalDate.now(ZoneId.of(businessTimezone));
        BusinessDayWindow businessDay = businessWindow(businessDate);
        Timestamp dayStart = Timestamp.from(businessDay.start());
        Timestamp dayEnd = Timestamp.from(businessDay.end());
        Timestamp hourStart = Timestamp.from(now.minus(Duration.ofHours(1)));
        Timestamp queryNow = Timestamp.from(now);
        OverviewCounts counts = jdbc.queryForObject("""
                select
                  (select count(*) from payment_gateway_devices) as registered_devices,
                  (select count(*) from payment_gateway_devices where status='PENDING') as pending_devices,
                  (select count(*) from payment_gateway_devices where status in ('DISABLED','QUARANTINED'))
                    as suspended_devices,
                  (select count(*) from payment_gateway_devices where status='REVOKED') as revoked_devices,
                  (select count(*) from payment_gateway_events
                    where event_kind='PAYMENT' and ingestion_status='ACCEPTED'
                      and backend_received_at >= ? and backend_received_at < ?) as payments_received_today,
                  (select count(distinct m.payment_event_id) from deposit_payment_matches m
                    where m.matching_result in ('EXACT','MANUAL_LINK') and m.matched_at >= ? and m.matched_at < ?)
                    as payments_matched_today,
                  (select count(distinct v.payment_event_id) from deposit_verification_attempts v
                    where v.payment_event_id is not null and v.outcome='MATCHED'
                      and v.verified_at >= ? and v.verified_at < ?) as payments_verified_today,
                  (select count(distinct d.id) from deposit_claims d
                    join wallet_transactions w on w.reference_type='DEPOSIT_CLAIM' and w.reference_id=d.id
                      and w.transaction_type='DEPOSIT_CREDIT'
                    where d.verification_mode='AUTOMATIC_VERIFIED' and d.status='APPROVED'
                      and exists (
                        select 1 from financial_ledger_journals j
                        join financial_ledger_journal_lines l on l.journal_id=j.id
                        where j.source_type='DEPOSIT_CLAIM' and j.source_id=cast(d.id as char)
                          and j.event_type='DEPOSIT_CREDIT' and j.posted_at >= ? and j.posted_at < ?
                          and l.account_code='PLAYER_WALLET_LIABILITY'
                      )) as automatically_approved_and_posted_today,
                  (select count(*) from payment_gateway_events
                    where event_kind='PAYMENT' and ingestion_status='ACCEPTED'
                      and backend_received_at >= ? and backend_received_at < ?) as accepted_events_last_hour,
                  (select count(*) from payment_gateway_events
                    where parsing_status='FAILED' and created_at >= ? and created_at < ?) as parser_failures_last_hour,
                  (select count(*) from payment_gateway_events
                    where event_kind='PAYMENT' and matching_status='MATCHED') as matched_payments,
                  (select count(distinct v.payment_event_id) from deposit_verification_attempts v
                    where v.payment_event_id is not null and v.outcome='MATCHED') as verified_payments,
                  (select count(*) from deposit_claims
                    where verification_mode='AUTOMATIC_VERIFIED' and status='APPROVED')
                    as automatically_approved_deposits,
                  (select count(distinct m.payment_event_id) from deposit_payment_matches m
                    join deposit_claims d on d.id=m.deposit_claim_id
                    left join deposit_verification_attempts v
                      on v.payment_event_id=m.payment_event_id and v.outcome='MATCHED'
                    where m.matching_result='EXACT' and d.status in ('PENDING','COMPLETION_PENDING')
                      and v.id is null) as pending_verification,
                  (select count(*) from deposit_claims where status='PENDING') as processing_deposits,
                  (select count(*) from payment_gateway_events
                    where event_kind='PAYMENT' and matching_status='UNMATCHED') as unmatched_payments,
                  (select coalesce(sum(duplicate_delivery_count), 0) from payment_gateway_events)
                    as duplicate_payment_deliveries,
                  (select coalesce(sum(conflicting_delivery_count), 0) from payment_gateway_events)
                    as conflicting_payment_deliveries,
                  ((select count(*) from payment_gateway_exceptions where status='OPEN')
                    + (select count(*) from deposit_payment_claim_conflicts where status='OPEN'))
                    as verification_exceptions,
                  (select max(backend_received_at) from payment_gateway_events
                    where event_kind='PAYMENT' and ingestion_status='ACCEPTED')
                    as last_accepted_payment_event_received_at,
                  (select status from payment_gateway_processing_runs
                    where process_key='payment-gateway-matching-recovery'
                    order by started_at desc, id desc limit 1) as last_matching_run_status,
                  (select completed_at from payment_gateway_processing_runs
                    where process_key='payment-gateway-matching-recovery'
                    order by started_at desc, id desc limit 1) as last_matching_run_completed_at,
                  (select status from payment_gateway_processing_runs
                    where process_key='payment-gateway-daily-reconciliation'
                    order by started_at desc, id desc limit 1) as last_reconciliation_run_status,
                  (select completed_at from payment_gateway_processing_runs
                    where process_key='payment-gateway-daily-reconciliation'
                    order by started_at desc, id desc limit 1) as last_reconciliation_run_completed_at
                """, (row, index) -> new OverviewCounts(
                row.getLong("registered_devices"),
                row.getLong("pending_devices"),
                row.getLong("suspended_devices"),
                row.getLong("revoked_devices"),
                row.getLong("payments_received_today"),
                row.getLong("payments_matched_today"),
                row.getLong("payments_verified_today"),
                row.getLong("automatically_approved_and_posted_today"),
                row.getLong("accepted_events_last_hour"),
                row.getLong("parser_failures_last_hour"),
                row.getLong("matched_payments"),
                row.getLong("verified_payments"),
                row.getLong("automatically_approved_deposits"),
                row.getLong("pending_verification"),
                row.getLong("processing_deposits"),
                row.getLong("unmatched_payments"),
                row.getLong("duplicate_payment_deliveries"),
                row.getLong("conflicting_payment_deliveries"),
                row.getLong("verification_exceptions"),
                backlog.pendingCount(), backlog.scheduledCount(), backlog.dueCount(),
                backlog.overdueCount(), backlog.failedCount(),
                instant(row.getTimestamp("last_accepted_payment_event_received_at")),
                row.getString("last_matching_run_status"),
                instant(row.getTimestamp("last_matching_run_completed_at")),
                row.getString("last_reconciliation_run_status"),
                instant(row.getTimestamp("last_reconciliation_run_completed_at"))),
                dayStart, dayEnd, dayStart, dayEnd, dayStart, dayEnd, dayStart, dayEnd,
                hourStart, queryNow, hourStart, queryNow);

        List<Boolean> providerState = jdbc.query("""
                select enabled from payment_gateway_provider_settings where provider_name=?
                """, (row, index) -> row.getBoolean("enabled"), "TELEBIRR");
        Boolean providerEnabled = providerState.isEmpty() ? null : providerState.get(0);
        List<PaymentGatewayOverviewResponse.OperationalAlertSummary> openAlerts = jdbc.query("""
                select alert_type, count(*) as alert_count, min(first_seen_at) as first_seen_at,
                       max(last_seen_at) as last_seen_at
                from payment_gateway_operational_alerts
                where status='OPEN'
                group by alert_type
                order by alert_type
                """, (row, index) -> new PaymentGatewayOverviewResponse.OperationalAlertSummary(
                row.getString("alert_type"), row.getLong("alert_count"),
                row.getTimestamp("first_seen_at").toInstant(), row.getTimestamp("last_seen_at").toInstant()));

        List<PaymentGatewayOverviewResponse.HealthIndicator> indicators = gatewayHealthIndicators(
                providerEnabled, active, online, offline, stale, smsPermissionUnavailable,
                smsPermissionUnknown, deliveryStalled, freshHeartbeatDevices, smsPermissionLastObservedAt,
                counts, timing, now, lastSuccessfulDelivery);
        String overallStatus = overallGatewayStatus(providerEnabled, indicators);
        String overallState = overallGatewayState(indicators);
        return new PaymentGatewayOverviewResponse(now, businessTimezone, counts.registeredDevices(), active,
                counts.pendingDevices(),
                online, offline, stale, counts.suspendedDevices(), counts.revokedDevices(), counts.paymentsReceivedToday(),
                counts.paymentsMatchedToday(), counts.paymentsVerifiedToday(),
                counts.automaticallyApprovedAndPostedDepositsToday(), counts.matchedPayments(),
                counts.verifiedPayments(), counts.automaticallyApprovedDeposits(), counts.pendingVerification(),
                counts.processingDeposits(), counts.unmatchedPayments(), counts.duplicatePaymentDeliveries(),
                counts.conflictingPaymentDeliveries(), counts.verificationExceptions(),
                counts.processingBacklog(), counts.scheduledProcessingRetries(), counts.dueProcessingBacklog(),
                counts.overdueProcessingBacklog(), counts.failedProcessingEvents(),
                counts.parserFailuresLastHour(), smsPermissionUnavailable, smsPermissionUnknown, deliveryStalled,
                lastHeartbeat, lastSuccessfulDelivery,
                counts.lastAcceptedPaymentEventReceivedAt(), overallStatus, overallState, indicators, openAlerts);
    }

    private record OverviewDevice(String status, Instant heartbeat, Instant lastSuccessfulDelivery,
            long pendingEventCount, Boolean smsPermissionAvailable) { }

    record BusinessDayWindow(Instant start, Instant end) { }

    static BusinessDayWindow businessDayWindow(LocalDate businessDate) {
        return new BusinessDayWindow(
                businessDate.atStartOfDay(DEFAULT_BUSINESS_ZONE).toInstant(),
                businessDate.plusDays(1).atStartOfDay(DEFAULT_BUSINESS_ZONE).toInstant());
    }

    private BusinessDayWindow businessWindow(LocalDate businessDate) {
        ZoneId zone = ZoneId.of(businessTimezone);
        return new BusinessDayWindow(
                businessDate.atStartOfDay(zone).toInstant(),
                businessDate.plusDays(1).atStartOfDay(zone).toInstant());
    }

    private record OverviewCounts(long registeredDevices, long pendingDevices, long suspendedDevices,
            long revokedDevices, long paymentsReceivedToday, long paymentsMatchedToday,
            long paymentsVerifiedToday, long automaticallyApprovedAndPostedDepositsToday, long acceptedEventsLastHour,
            long parserFailuresLastHour, long matchedPayments, long verifiedPayments,
            long automaticallyApprovedDeposits, long pendingVerification, long processingDeposits,
            long unmatchedPayments,
            long duplicatePaymentDeliveries, long conflictingPaymentDeliveries, long verificationExceptions,
            long processingBacklog, long scheduledProcessingRetries, long dueProcessingBacklog,
            long overdueProcessingBacklog, long failedProcessingEvents,
            Instant lastAcceptedPaymentEventReceivedAt, String lastMatchingRunStatus,
            Instant lastMatchingRunCompletedAt, String lastReconciliationRunStatus,
            Instant lastReconciliationRunCompletedAt) { }

    private List<PaymentGatewayOverviewResponse.HealthIndicator> gatewayHealthIndicators(Boolean providerEnabled,
            long activeDevices, long onlineDevices, long offlineDevices, long staleDevices,
            long smsPermissionUnavailable, long smsPermissionUnknown, long deliveryStalled,
            long freshHeartbeatDevices, Instant smsPermissionLastObservedAt,
            OverviewCounts counts, PaymentGatewayHealthSettingsResponse timing, Instant now,
            Instant lastSuccessfulDelivery) {
        List<PaymentGatewayOverviewResponse.HealthIndicator> indicators = new ArrayList<>();
        if (providerEnabled == null) {
            indicators.add(healthIndicator("PAYMENT_GATEWAY_CONFIGURATION", "UNKNOWN", "NOT_CONFIGURED",
                    null, null, "/payment-gateways/settings"));
            indicators.add(healthIndicator("PAYMENT_GATEWAY_CONNECTIVITY", "UNKNOWN", "NOT_CONFIGURED",
                    null, null, "/payment-gateways/devices"));
        } else if (!providerEnabled) {
            indicators.add(healthIndicator("PAYMENT_GATEWAY_CONFIGURATION", "UNKNOWN", "DISABLED",
                    null, now, "/payment-gateways/settings"));
            indicators.add(healthIndicator("PAYMENT_GATEWAY_CONNECTIVITY", "UNKNOWN", "DISABLED",
                    null, now, "/payment-gateways/devices"));
        } else {
            indicators.add(healthIndicator("PAYMENT_GATEWAY_CONFIGURATION", "HEALTHY", "ENABLED",
                    1L, now, "/payment-gateways/settings"));
            if (activeDevices == 0) {
                indicators.add(healthIndicator("PAYMENT_GATEWAY_CONNECTIVITY", "WARNING", "NO_ACTIVE_DEVICES",
                        0L, now, "/payment-gateways/devices"));
            } else if (offlineDevices > 0) {
                indicators.add(healthIndicator("PAYMENT_GATEWAY_CONNECTIVITY", "CRITICAL", "OFFLINE",
                        offlineDevices, now, "/payment-gateways/devices?healthStatus=OFFLINE"));
            } else if (staleDevices > 0) {
                indicators.add(healthIndicator("PAYMENT_GATEWAY_CONNECTIVITY", "WARNING", "STALE",
                        staleDevices, now, "/payment-gateways/devices?healthStatus=STALE"));
            } else {
                indicators.add(healthIndicator("PAYMENT_GATEWAY_CONNECTIVITY", "HEALTHY", "ONLINE",
                        onlineDevices, now, "/payment-gateways/devices?healthStatus=ONLINE"));
            }
        }

        if (providerEnabled == null || !providerEnabled || activeDevices == 0) {
            indicators.add(healthIndicator("PAYMENT_GATEWAY_SMS_PERMISSION", "UNKNOWN",
                    providerEnabled == null ? "NOT_CONFIGURED" : !providerEnabled ? "DISABLED" : "NO_ACTIVE_DEVICES",
                    null, null, "/payment-gateways/devices"));
            indicators.add(healthIndicator("PAYMENT_GATEWAY_EVENT_DELIVERY", "UNKNOWN",
                    providerEnabled == null ? "NOT_CONFIGURED" : !providerEnabled ? "DISABLED" : "NO_ACTIVE_DEVICES",
                    null, null, "/payment-gateways/devices"));
        } else {
            indicators.add(smsPermissionUnavailable > 0
                    ? healthIndicator("PAYMENT_GATEWAY_SMS_PERMISSION", "WARNING", "PERMISSION_UNAVAILABLE",
                            smsPermissionUnavailable, smsPermissionLastObservedAt,
                            "/payment-gateways/devices?smsPermission=UNAVAILABLE")
                    : smsPermissionUnknown > 0
                            ? healthIndicator("PAYMENT_GATEWAY_SMS_PERMISSION", "UNKNOWN", "NOT_OBSERVED",
                                    smsPermissionUnknown, smsPermissionLastObservedAt,
                                    "/payment-gateways/devices?smsPermission=UNKNOWN")
                            : healthIndicator("PAYMENT_GATEWAY_SMS_PERMISSION", "HEALTHY", "AVAILABLE",
                                    activeDevices, smsPermissionLastObservedAt,
                                    "/payment-gateways/devices?smsPermission=AVAILABLE"));
            boolean freshDeliveryEvidence = freshHeartbeatDevices > 0 && lastSuccessfulDelivery != null
                    && !lastSuccessfulDelivery.isAfter(now)
                    && Duration.between(lastSuccessfulDelivery, now)
                            .compareTo(Duration.ofMinutes(timing.uploadStalledAfterMinutes())) <= 0;
            indicators.add(deliveryStalled > 0
                    ? healthIndicator("PAYMENT_GATEWAY_EVENT_DELIVERY", "WARNING", "DELIVERY_STALLED",
                            deliveryStalled, lastSuccessfulDelivery, "/payment-gateways/devices?delivery=STALLED")
                    : freshDeliveryEvidence
                            ? healthIndicator("PAYMENT_GATEWAY_EVENT_DELIVERY", "HEALTHY", "DELIVERING",
                                    null, lastSuccessfulDelivery, "/payment-gateways/devices?delivery=OBSERVED")
                            : counts.acceptedEventsLastHour() > 0
                                    ? healthIndicator("PAYMENT_GATEWAY_EVENT_DELIVERY", "WARNING",
                                            "DELIVERY_EVIDENCE_STALE", counts.acceptedEventsLastHour(),
                                            lastSuccessfulDelivery, "/payment-gateways/payments")
                                    : freshHeartbeatDevices > 0
                                            ? healthIndicator("PAYMENT_GATEWAY_EVENT_DELIVERY", "HEALTHY", "IDLE",
                                                    0L, now, "/payment-gateways/devices?delivery=OBSERVED")
                                            : healthIndicator("PAYMENT_GATEWAY_EVENT_DELIVERY", "UNKNOWN",
                                                    "STALE_OBSERVATION", null, lastSuccessfulDelivery,
                                                    "/payment-gateways/devices?delivery=UNKNOWN"));
        }

        Instant lastMatchingAt = counts.lastMatchingRunCompletedAt();
        if (!schedulingEnabled || !matchingRecoveryEnabled) {
            indicators.add(healthIndicator("PAYMENT_GATEWAY_MATCHING_PROCESSOR", "UNKNOWN", "DISABLED",
                    null, lastMatchingAt, "/payment-gateways/reconciliation"));
        } else if (counts.lastMatchingRunStatus() == null) {
            indicators.add(healthIndicator("PAYMENT_GATEWAY_MATCHING_PROCESSOR", "UNKNOWN", "WAITING_FOR_FIRST_RUN",
                    null, null, "/payment-gateways/reconciliation"));
        } else if ("FAILED".equals(counts.lastMatchingRunStatus())) {
            indicators.add(healthIndicator("PAYMENT_GATEWAY_MATCHING_PROCESSOR", "CRITICAL", "FAILED",
                    counts.failedProcessingEvents(), lastMatchingAt, "/payment-gateways/reconciliation"));
        } else if ("DEGRADED".equals(counts.lastMatchingRunStatus())) {
            indicators.add(healthIndicator("PAYMENT_GATEWAY_MATCHING_PROCESSOR", "WARNING", "DEGRADED",
                    counts.processingBacklog(), lastMatchingAt, "/payment-gateways/reconciliation"));
        } else if ("RUNNING".equals(counts.lastMatchingRunStatus())) {
            indicators.add(healthIndicator("PAYMENT_GATEWAY_MATCHING_PROCESSOR", "UNKNOWN", "RUNNING",
                    null, lastMatchingAt, "/payment-gateways/reconciliation"));
        } else if (!"SUCCEEDED".equals(counts.lastMatchingRunStatus())) {
            indicators.add(healthIndicator("PAYMENT_GATEWAY_MATCHING_PROCESSOR", "UNKNOWN",
                    counts.lastMatchingRunStatus(), null, lastMatchingAt, "/payment-gateways/reconciliation"));
        } else if (lastMatchingAt == null || lastMatchingAt.isAfter(now)
                || Duration.between(lastMatchingAt, now)
                        .compareTo(Duration.ofMinutes(timing.heartbeatIntervalMinutes() * 3)) > 0) {
            indicators.add(healthIndicator("PAYMENT_GATEWAY_MATCHING_PROCESSOR", "UNKNOWN", "STALE",
                    null, lastMatchingAt, "/payment-gateways/reconciliation"));
        } else {
            indicators.add(healthIndicator("PAYMENT_GATEWAY_MATCHING_PROCESSOR", "HEALTHY", "SUCCEEDED",
                    null, lastMatchingAt, "/payment-gateways/reconciliation"));
        }

        String parserCategory = counts.parserFailuresLastHour() > 0 ? "WARNING"
                : counts.acceptedEventsLastHour() == 0 ? "UNKNOWN" : "HEALTHY";
        String parserState = counts.parserFailuresLastHour() > 0 ? "FAILURES"
                : counts.acceptedEventsLastHour() == 0 ? "NO_RECENT_PARSER_ACTIVITY" : "NO_FAILURES";
        indicators.add(healthIndicator("PAYMENT_GATEWAY_PARSER", parserCategory, parserState,
                counts.parserFailuresLastHour() > 0 ? counts.parserFailuresLastHour() : null,
                counts.acceptedEventsLastHour() == 0 ? null : now, "/payment-gateways/payments"));

        boolean backlogWarning = counts.overdueProcessingBacklog() > 0
                || counts.dueProcessingBacklog() >= timing.processingBacklogThreshold();
        indicators.add(healthIndicator("PAYMENT_GATEWAY_PROCESSING_BACKLOG",
                backlogWarning ? "WARNING" : "HEALTHY",
                counts.overdueProcessingBacklog() > 0 ? "OVERDUE"
                        : counts.dueProcessingBacklog() >= timing.processingBacklogThreshold()
                                ? "DUE_BACKLOG"
                                : counts.dueProcessingBacklog() > 0 ? "DUE"
                                        : counts.scheduledProcessingRetries() > 0
                                                ? "SCHEDULED_RETRIES" : "IDLE",
                counts.dueProcessingBacklog(), now, "/payment-gateways/payments?processingState="
                        + (counts.overdueProcessingBacklog() > 0 ? "OVERDUE"
                                : counts.dueProcessingBacklog() > 0 ? "DUE" : "SCHEDULED")));
        indicators.add(healthIndicator("PAYMENT_GATEWAY_PROCESSING_FAILURES",
                counts.failedProcessingEvents() > 0 ? "CRITICAL" : "HEALTHY",
                counts.failedProcessingEvents() > 0 ? "FAILED" : "NONE",
                counts.failedProcessingEvents(), now, "/payment-gateways/payments?processingState=FAILED"));
        indicators.add(healthIndicator("PAYMENT_GATEWAY_VERIFICATION", "UNKNOWN", "NO_SERVICE_TELEMETRY",
                null, null, "/payment-gateways/exceptions"));

        String reconciliationStatus = counts.lastReconciliationRunStatus();
        Instant reconciliationCompletedAt = counts.lastReconciliationRunCompletedAt();
        boolean reconciliationStale = reconciliationCompletedAt == null
                || reconciliationCompletedAt.isAfter(now)
                || Duration.between(reconciliationCompletedAt, now).compareTo(Duration.ofHours(48)) > 0;
        String reconciliationCategory = !schedulingEnabled || !financialReconciliationEnabled
                ? "UNKNOWN"
                : reconciliationStatus == null || "RUNNING".equals(reconciliationStatus)
                ? "UNKNOWN" : "FAILED".equals(reconciliationStatus) ? "CRITICAL"
                        : "DEGRADED".equals(reconciliationStatus) ? "WARNING"
                                : "SUCCEEDED".equals(reconciliationStatus) && !reconciliationStale
                                        ? "HEALTHY" : "UNKNOWN";
        String reconciliationState = !schedulingEnabled || !financialReconciliationEnabled
                ? "DISABLED"
                : reconciliationStatus == null ? "WAITING_FOR_FIRST_RUN"
                        : "SUCCEEDED".equals(reconciliationStatus) && reconciliationStale
                                ? "STALE" : reconciliationStatus;
        indicators.add(healthIndicator("PAYMENT_GATEWAY_RECONCILIATION", reconciliationCategory,
                reconciliationState,
                "FAILED".equals(reconciliationStatus) || "DEGRADED".equals(reconciliationStatus) ? 1L : null,
                reconciliationCompletedAt, "/payment-gateways/reconciliation?view=daily-report"));
        return List.copyOf(indicators);
    }

    private String overallGatewayStatus(Boolean providerEnabled,
            List<PaymentGatewayOverviewResponse.HealthIndicator> indicators) {
        String category = indicators.stream()
                .max(java.util.Comparator.comparingInt(indicator -> healthSeverity(indicator.category())))
                .map(PaymentGatewayOverviewResponse.HealthIndicator::category)
                .orElse("HEALTHY");
        if ("CRITICAL".equals(category)) return "CRITICAL";
        if ("WARNING".equals(category)) return "WARNING";
        if ("UNKNOWN".equals(category)) {
            if (providerEnabled == null) return "NOT_CONFIGURED";
            if (!providerEnabled) return "DISABLED";
            return "UNKNOWN";
        }
        return "HEALTHY";
    }

    private String overallGatewayState(List<PaymentGatewayOverviewResponse.HealthIndicator> indicators) {
        return indicators.stream()
                .max(java.util.Comparator.comparingInt(indicator -> healthSeverity(indicator.category())))
                .map(PaymentGatewayOverviewResponse.HealthIndicator::state)
                .orElse("OPERATIONAL");
    }

    private static int healthSeverity(String category) {
        return switch (category) {
            case "CRITICAL" -> 4;
            case "WARNING" -> 3;
            case "UNKNOWN" -> 2;
            default -> 1;
        };
    }

    private PaymentGatewayOverviewResponse.HealthIndicator healthIndicator(String id, String category, String state,
            Long count, Instant observedAt, String href) {
        return new PaymentGatewayOverviewResponse.HealthIndicator(id, category, state, count, observedAt, href);
    }

    @Transactional(readOnly = true)
    public PageResponse<PaymentGatewayEventResponse> events(
            String query, String provider, Long receivingAccountId, String deviceIdentifier, String matchingStatus,
            String verificationStatus, String parsingStatus, String processingState, boolean duplicateOnly,
            boolean conflictingOnly,
            LocalDate from, LocalDate to,
            int page, int size, String sort, String direction) {
        if (page < 0 || size < 1 || size > 100) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid payment event page");
        }
        if (from != null && to != null && from.isAfter(to)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Payment event start date is after end date");
        }
        if (to != null && to.equals(LocalDate.MAX)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid payment event end date");
        }
        String orderBy = switch (sort == null ? "receivedAt" : sort) {
            case "amount" -> "e.amount";
            case "provider" -> "e.payment_provider";
            case "reference" -> "e.normalized_transaction_reference";
            default -> "e.backend_received_at";
        };
        String orderDirection = "asc".equalsIgnoreCase(direction) ? "asc" : "desc";
        StringBuilder where = new StringBuilder(" where 1=1 ");
        List<Object> parameters = new ArrayList<>();
        if (query != null && !query.isBlank()) {
            where.append("""
                     and (e.event_identifier like ? or e.normalized_transaction_reference like ?
                          or d.operation_id like ? or cast(e.id as char) like ?)
                    """);
            String search = "%" + query.trim() + "%";
            parameters.add(search);
            parameters.add(search);
            parameters.add(search);
            parameters.add(search);
        }
        if (provider != null && !provider.isBlank()) {
            where.append(" and e.payment_provider=?");
            parameters.add(provider);
        }
        if (receivingAccountId != null) {
            where.append(" and e.receiving_bank_account_id=?");
            parameters.add(receivingAccountId);
        }
        if (deviceIdentifier != null && !deviceIdentifier.isBlank()) {
            where.append(" and e.gateway_device_id=(select id from payment_gateway_devices where device_identifier=?)");
            parameters.add(deviceIdentifier);
        }
        if (matchingStatus != null && !matchingStatus.isBlank()) {
            where.append(" and e.matching_status=?");
            parameters.add(matchingStatus);
        }
        if (verificationStatus != null && !verificationStatus.isBlank()) {
            where.append(" and e.verification_status=?");
            parameters.add(verificationStatus);
        }
        if (parsingStatus != null && !parsingStatus.isBlank()) {
            if (!Set.of("RECEIVED", "PARSED", "FAILED", "UNKNOWN").contains(parsingStatus)) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid payment event parsing status");
            }
            where.append(" and e.parsing_status=?");
            parameters.add(parsingStatus);
        }
        if (processingState != null && !processingState.isBlank()) {
            if (!Set.of("PENDING", "SCHEDULED", "DUE", "OVERDUE", "FAILED", "COMPLETED")
                    .contains(processingState)) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid payment processing state");
            }
            String processingPredicate = switch (processingState) {
                case "PENDING" -> "o.status in ('PENDING','RETRY')";
                case "SCHEDULED" -> "o.status in ('PENDING','RETRY') and o.available_at>utc_timestamp(6)";
                case "DUE" -> "o.status in ('PENDING','RETRY') and o.available_at<=utc_timestamp(6)";
                case "OVERDUE" -> "o.status in ('PENDING','RETRY') "
                        + "and o.available_at<=timestampadd(SECOND, -?, utc_timestamp(6))";
                case "FAILED" -> "o.status='FAILED'";
                default -> "o.status='COMPLETED'";
            };
            where.append(" and exists (select 1 from payment_gateway_matching_outbox o "
                    + "where o.payment_event_id=e.id and " + processingPredicate + ")");
            if ("OVERDUE".equals(processingState)) {
                parameters.add(healthSettings.get().processingBacklogAgeSeconds());
            }
        }
        if (duplicateOnly) {
            where.append(" and e.duplicate_delivery_count>0");
        }
        if (conflictingOnly) {
            where.append(" and e.conflicting_delivery_count>0");
        }
        if (from != null) {
            where.append(" and e.backend_received_at>=?");
            parameters.add(Timestamp.from(businessWindow(from).start()));
        }
        if (to != null) {
            where.append(" and e.backend_received_at<?");
            parameters.add(Timestamp.from(businessWindow(to).end()));
        }

        Long total = jdbc.queryForObject("""
                select count(*)
                from payment_gateway_events e
                left join deposit_payment_matches m on m.payment_event_id=e.id
                left join deposit_claims d on d.id=m.deposit_claim_id
                left join deposit_receiving_bank_accounts a on a.id=e.receiving_bank_account_id
                left join payment_gateway_matching_outbox o on o.payment_event_id=e.id
                """ + where, Long.class, parameters.toArray());
        parameters.add(size);
        parameters.add((long) page * size);
        List<PaymentGatewayEventResponse> content = jdbc.query("""
                select e.id, e.event_identifier, e.payment_provider,
                       e.normalized_transaction_reference, e.receiving_bank_account_id,
                       e.payer_phone_masked, a.account_holder_name as receiving_account_name,
                       e.amount, e.currency, e.provider_transaction_at, e.sms_received_at,
                       e.backend_received_at, e.parsing_status,
                       e.parser_version, e.provider_configuration_version, e.assignment_version,
                       e.gateway_device_id, gd.device_identifier, e.matching_status,
                       e.verification_status, e.settlement_status, d.id as deposit_id,
                       d.operation_id as deposit_operation_id, d.status as deposit_status
                       , o.status as matching_processing_status,
                       e.duplicate_delivery_count, e.conflicting_delivery_count
                from payment_gateway_events e
                join payment_gateway_devices gd on gd.id=e.gateway_device_id
                left join deposit_payment_matches m on m.payment_event_id=e.id
                left join deposit_claims d on d.id=m.deposit_claim_id
                left join deposit_receiving_bank_accounts a on a.id=e.receiving_bank_account_id
                left join payment_gateway_matching_outbox o on o.payment_event_id=e.id
                """ + where + " order by " + orderBy + " " + orderDirection + ", e.id desc limit ? offset ?",
                (row, index) -> new PaymentGatewayEventResponse(
                        row.getLong("id"), row.getString("event_identifier"), row.getString("payment_provider"),
                        mask(row.getString("normalized_transaction_reference")),
                        row.getString("payer_phone_masked"),
                        row.getLong("receiving_bank_account_id"), row.getString("receiving_account_name"),
                        row.getBigDecimal("amount"),
                        row.getString("currency"), instant(row.getTimestamp("provider_transaction_at")),
                        row.getTimestamp("backend_received_at").toInstant(), row.getString("device_identifier"),
                        row.getString("matching_status"), row.getString("verification_status"),
                        row.getString("settlement_status"), nullableLong(row, "deposit_id"),
                        row.getString("deposit_operation_id"), row.getString("deposit_status"),
                        row.getString("parsing_status"), instant(row.getTimestamp("sms_received_at")),
                        row.getString("parser_version"), row.getInt("provider_configuration_version"),
                        row.getInt("assignment_version"), row.getString("matching_processing_status"),
                        row.getLong("duplicate_delivery_count"), row.getLong("conflicting_delivery_count")),
                parameters.toArray());
        long count = total == null ? 0 : total;
        int totalPages = (int) Math.ceil((double) count / size);
        return new PageResponse<>(content, page, size, count, totalPages, page == 0,
                totalPages == 0 || page >= totalPages - 1);
    }

    @Transactional(readOnly = true)
    public PaymentGatewayDeviceDetailsResponse.ActivitySummary deviceActivitySummary(String deviceIdentifier) {
        Long deviceId = jdbc.query("""
                select id from payment_gateway_devices where device_identifier=?
                """, result -> result.next() ? result.getLong(1) : null, deviceIdentifier);
        if (deviceId == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Gateway device not found");
        }
        return jdbc.queryForObject("""
                select
                  (select count(*) from payment_gateway_events
                    where gateway_device_id=? and event_kind='PAYMENT' and ingestion_status='ACCEPTED')
                    as received_payment_events,
                  (select count(*) from payment_gateway_events
                    where gateway_device_id=? and event_kind='PAYMENT' and matching_status='MATCHED')
                    as matched_payments,
                  (select count(*) from payment_gateway_events
                    where gateway_device_id=? and event_kind='PAYMENT' and matching_status='UNMATCHED')
                    as unmatched_payments,
                  (select count(distinct m.payment_event_id)
                    from deposit_payment_matches m
                    join payment_gateway_events e on e.id=m.payment_event_id
                    join deposit_claims d on d.id=m.deposit_claim_id
                    left join deposit_verification_attempts v
                      on v.payment_event_id=m.payment_event_id and v.outcome='MATCHED'
                    where e.gateway_device_id=? and m.matching_result='EXACT'
                      and d.status in ('PENDING','COMPLETION_PENDING') and v.id is null)
                    as pending_verification,
                  (select count(*)
                    from payment_gateway_exceptions x
                    join payment_gateway_events e on e.id=x.payment_event_id
                    where e.gateway_device_id=? and x.status='OPEN')
                    as verification_exceptions,
                  (select count(*)
                    from payment_gateway_matching_outbox o
                    join payment_gateway_events e on e.id=o.payment_event_id
                    where e.gateway_device_id=? and o.status='FAILED')
                    as failed_payment_processing
                """, (row, index) -> new PaymentGatewayDeviceDetailsResponse.ActivitySummary(
                row.getLong("received_payment_events"),
                row.getLong("matched_payments"),
                row.getLong("unmatched_payments"),
                row.getLong("pending_verification"),
                row.getLong("verification_exceptions"),
                row.getLong("failed_payment_processing")),
                deviceId, deviceId, deviceId, deviceId, deviceId, deviceId);
    }

    @Transactional(readOnly = true)
    public List<PaymentGatewayDeviceAuditResponse> deviceAudit(String deviceIdentifier) {
        Long deviceId = jdbc.query("""
                select id from payment_gateway_devices where device_identifier=?
                """, result -> result.next() ? result.getLong(1) : null, deviceIdentifier);
        if (deviceId == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Gateway device not found");
        }
        return jdbc.query("""
                select id, action, actor_user_id,
                       JSON_UNQUOTE(JSON_EXTRACT(metadata_json, '$.reason')) as reason,
                       occurred_at
                from payment_gateway_audit_events
                where device_id=?
                order by occurred_at desc, id desc
                limit 100
                """, (row, index) -> new PaymentGatewayDeviceAuditResponse(row.getLong("id"),
                row.getString("action"), nullableLong(row, "actor_user_id"), row.getString("reason"),
                row.getTimestamp("occurred_at").toInstant()), deviceId);
    }

    @Transactional
    public void resolveException(BingoUserPrincipal principal, String caseType, long caseId,
            String action, String reason) {
        if (principal == null || principal.getUser() == null) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Administrator identity is required");
        }
        if (!"PAYMENT_EVENT".equals(caseType) && !"COMPETING_DEPOSIT".equals(caseType)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Unsupported exception type");
        }
        String table = "PAYMENT_EVENT".equals(caseType)
                ? "payment_gateway_exceptions" : "deposit_payment_claim_conflicts";
        String normalizedReference = "PAYMENT_EVENT".equals(caseType)
                ? jdbc.query("""
                        select p.normalized_transaction_reference
                        from payment_gateway_exceptions x
                        join payment_gateway_events p on p.id=x.payment_event_id
                        where x.id=?
                        """, rs -> rs.next() ? rs.getString(1) : null, caseId)
                : jdbc.query("select normalized_transaction_reference from deposit_payment_claim_conflicts where id=?",
                        rs -> rs.next() ? rs.getString(1) : null, caseId);
        if (normalizedReference == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Exception was not found");
        }
        referenceLocks.lock(normalizedReference);
        int updated = jdbc.update("""
                update %s
                set status=?, resolved_at=current_timestamp(6), resolved_by_user_id=?
                where id=? and status='OPEN'
                """.formatted(table), action, principal.getUser().getId(), caseId);
        if (updated != 1) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Exception is no longer open");
        }
        auditLogService.record(principal.getUser(), "PAYMENT_GATEWAY_EXCEPTION_" + action,
                caseType, caseId, reason.trim(), null, Map.of("caseType", caseType));
    }

    @Transactional
    public void retryMatching(BingoUserPrincipal principal, long paymentEventId) {
        if (principal == null || principal.getUser() == null) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Administrator identity is required");
        }
        String normalizedReference = jdbc.query("select normalized_transaction_reference "
                + "from payment_gateway_events where id=?", rs -> rs.next() ? rs.getString(1) : null,
                paymentEventId);
        if (normalizedReference == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Payment event was not found");
        }
        referenceLocks.lock(normalizedReference);
        int updated = jdbc.update("""
                update payment_gateway_matching_outbox o
                join payment_gateway_events e on e.id=o.payment_event_id
                set o.status='PENDING', o.attempt_count=0, o.available_at=current_timestamp(6),
                    o.last_error_code=null, o.updated_at=current_timestamp(6),
                    e.matching_status='UNMATCHED', e.exception_code=null, e.updated_at=current_timestamp(6)
                where e.id=? and (
                    (e.matching_status='UNMATCHED' and o.status='COMPLETED')
                    or (e.matching_status='EXCEPTION' and e.exception_code='OTHER' and o.status='FAILED')
                )
                """, paymentEventId);
        if (updated != 1) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Payment event is not eligible for matching retry");
        }
        auditLogService.record(principal.getUser(), "PAYMENT_GATEWAY_MATCHING_RETRY_REQUESTED",
                "PAYMENT_GATEWAY_EVENT", paymentEventId, null, null, Map.of());
    }

    private static String mask(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return "***" + value.substring(Math.max(0, value.length() - 4));
    }

    private static Long nullableLong(java.sql.ResultSet result, String column) throws java.sql.SQLException {
        long value = result.getLong(column);
        return result.wasNull() ? null : value;
    }

    private static Instant instant(Timestamp value) {
        return value == null ? null : value.toInstant();
    }
}
