package com.bakaroo.bingo.backend.feature.wallet.service;

import com.bakaroo.bingo.backend.common.api.PageResponse;
import com.bakaroo.bingo.backend.feature.auth.service.BingoUserPrincipal;
import com.bakaroo.bingo.backend.feature.audit.service.AuditLogService;
import com.bakaroo.bingo.backend.feature.wallet.dto.PaymentGatewayDeviceAuditResponse;
import com.bakaroo.bingo.backend.feature.wallet.dto.PaymentGatewayEventResponse;
import com.bakaroo.bingo.backend.feature.wallet.dto.PaymentGatewayOverviewResponse;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class PaymentGatewayAdminQueryService {
    private final JdbcTemplate jdbc;
    private final AuditLogService auditLogService;
    private final PaymentGatewayHealthSettingsService healthSettings;
    private final PaymentGatewayHealthPolicy healthPolicy;
    private final PaymentGatewayReferenceLockService referenceLocks;

    public PaymentGatewayAdminQueryService(JdbcTemplate jdbc, AuditLogService auditLogService,
            PaymentGatewayHealthSettingsService healthSettings, PaymentGatewayHealthPolicy healthPolicy,
            PaymentGatewayReferenceLockService referenceLocks) {
        this.jdbc = jdbc;
        this.auditLogService = auditLogService;
        this.healthSettings = healthSettings;
        this.healthPolicy = healthPolicy;
        this.referenceLocks = referenceLocks;
    }

    @Transactional(readOnly = true)
    public PaymentGatewayOverviewResponse overview() {
        var timing = healthSettings.get();
        long online = 0;
        long stale = 0;
        long offline = 0;
        long suspended = 0;
        long revoked = 0;
        Instant now = Instant.now();
        List<OverviewDevice> devices = jdbc.query("select status, last_heartbeat_at from payment_gateway_devices",
                (row, index) -> new OverviewDevice(row.getString("status"),
                        row.getTimestamp("last_heartbeat_at") == null ? null
                                : row.getTimestamp("last_heartbeat_at").toInstant()));
        for (OverviewDevice device : devices) {
            String state = healthPolicy.connectivity(device.status(), device.heartbeat(), now,
                    timing.staleAfterMinutes(), timing.offlineAfterMinutes());
            switch (state) {
                case "ONLINE" -> online++;
                case "STALE" -> stale++;
                case "OFFLINE" -> offline++;
                case "REVOKED" -> revoked++;
                default -> suspended++;
            }
        }
        final long onlineDevices = online, staleDevices = stale, offlineDevices = offline,
                suspendedDevices = suspended, revokedDevices = revoked;
        return jdbc.queryForObject("""
                select
                  (select count(*) from payment_gateway_devices) as registered_devices,
                  (select count(*) from payment_gateway_events
                    where event_kind='PAYMENT' and ingestion_status='ACCEPTED'
                      and backend_received_at >= utc_date()) as payments_received_today,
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
                  (select count(*) from payment_gateway_events
                    where event_kind='PAYMENT' and matching_status='UNMATCHED') as unmatched_payments,
                  (select coalesce(sum(duplicate_delivery_count), 0) from payment_gateway_events)
                    as duplicate_payment_deliveries,
                  (select coalesce(sum(conflicting_delivery_count), 0) from payment_gateway_events)
                    as conflicting_payment_deliveries,
                  ((select count(*) from payment_gateway_exceptions where status='OPEN')
                    + (select count(*) from deposit_payment_claim_conflicts where status='OPEN'))
                    as verification_exceptions,
                  (select count(*) from payment_gateway_matching_outbox where status in ('PENDING','RETRY'))
                    as processing_backlog,
                  (select max(backend_received_at) from payment_gateway_events
                    where ingestion_status='ACCEPTED') as last_synchronization
                """, (row, index) -> new PaymentGatewayOverviewResponse(
                row.getLong("registered_devices"), onlineDevices, offlineDevices, staleDevices, suspendedDevices,
                revokedDevices,
                row.getLong("payments_received_today"),
                row.getLong("matched_payments"), row.getLong("verified_payments"),
                row.getLong("automatically_approved_deposits"), row.getLong("pending_verification"),
                row.getLong("unmatched_payments"), row.getLong("duplicate_payment_deliveries"),
                row.getLong("conflicting_payment_deliveries"),
                row.getLong("verification_exceptions"), row.getLong("processing_backlog"),
                instant(row.getTimestamp("last_synchronization"))));
    }

    private record OverviewDevice(String status, Instant heartbeat) { }

    @Transactional(readOnly = true)
    public PageResponse<PaymentGatewayEventResponse> events(
            String query, String provider, String matchingStatus, String verificationStatus, String parsingStatus,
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
        if (from != null) {
            where.append(" and e.backend_received_at>=?");
            parameters.add(Timestamp.from(from.atStartOfDay(ZoneOffset.UTC).toInstant()));
        }
        if (to != null) {
            where.append(" and e.backend_received_at<?");
            parameters.add(Timestamp.from(to.plusDays(1).atStartOfDay(ZoneOffset.UTC).toInstant()));
        }

        Long total = jdbc.queryForObject("""
                select count(*)
                from payment_gateway_events e
                left join deposit_payment_matches m on m.payment_event_id=e.id
                left join deposit_claims d on d.id=m.deposit_claim_id
                left join deposit_receiving_bank_accounts a on a.id=e.receiving_bank_account_id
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
                from payment_gateway_events e
                join payment_gateway_devices gd on gd.id=e.gateway_device_id
                left join deposit_payment_matches m on m.payment_event_id=e.id
                left join deposit_claims d on d.id=m.deposit_claim_id
                left join deposit_receiving_bank_accounts a on a.id=e.receiving_bank_account_id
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
                        row.getInt("assignment_version")),
                parameters.toArray());
        long count = total == null ? 0 : total;
        int totalPages = (int) Math.ceil((double) count / size);
        return new PageResponse<>(content, page, size, count, totalPages, page == 0,
                totalPages == 0 || page >= totalPages - 1);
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
                select id, action, actor_user_id, occurred_at
                from payment_gateway_audit_events
                where device_id=?
                order by occurred_at desc, id desc
                limit 100
                """, (row, index) -> new PaymentGatewayDeviceAuditResponse(row.getLong("id"),
                row.getString("action"), nullableLong(row, "actor_user_id"), null,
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
