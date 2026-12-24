package com.bakaroo.bingo.backend.feature.wallet.service;

import com.bakaroo.bingo.backend.feature.audit.service.AuditLogService;
import com.bakaroo.bingo.backend.feature.auth.service.BingoUserPrincipal;
import com.bakaroo.bingo.backend.feature.auth.permission.StaffPermission;
import com.bakaroo.bingo.backend.feature.user.entity.User;
import com.bakaroo.bingo.backend.feature.wallet.dto.PaymentGatewayHealthSettingsRequest;
import com.bakaroo.bingo.backend.feature.wallet.dto.PaymentGatewayHealthSettingsResponse;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class PaymentGatewayHealthSettingsService {
    private final JdbcTemplate jdbc;
    private final AuditLogService audit;

    public PaymentGatewayHealthSettingsService(JdbcTemplate jdbc, AuditLogService audit) {
        this.jdbc = jdbc;
        this.audit = audit;
    }

    @Transactional(readOnly = true)
    public PaymentGatewayHealthSettingsResponse get() {
        return jdbc.queryForObject("""
                select stale_after_minutes, offline_after_minutes, extended_offline_after_minutes,
                       upload_stalled_after_minutes, configuration_version, updated_by_user_id, updated_at,
                       automatic_matching_enabled, matching_retry_base_seconds, matching_max_attempts,
                       processing_backlog_threshold, processing_backlog_age_seconds, queued_event_alert_threshold
                from payment_gateway_health_settings where id=1
                """, (r, n) -> new PaymentGatewayHealthSettingsResponse(r.getLong(1), r.getLong(2),
                r.getLong(3), r.getLong(4), r.getInt(5), r.getObject(6, Long.class), r.getTimestamp(7).toInstant(),
                r.getBoolean(8), r.getLong(9), r.getInt(10), r.getLong(11), r.getLong(12), r.getLong(13), 15));
    }

    @Transactional
    public PaymentGatewayHealthSettingsResponse update(BingoUserPrincipal principal,
            PaymentGatewayHealthSettingsRequest request) {
        User actor = principal == null ? null : principal.getUser();
        if (principal == null || actor == null || !actor.isActive()
                || !actor.hasStaffPermission(StaffPermission.GATEWAY_DEVICE_MANAGE)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN,
                    "An active staff account with gateway-device management permission is required");
        }
        if (request == null || request.reason() == null || request.reason().isBlank()
                || request.staleAfterMinutes() < 45 || request.staleAfterMinutes() > 240
                || request.offlineAfterMinutes() <= request.staleAfterMinutes()
                || request.offlineAfterMinutes() > 1440
                || request.extendedOfflineAfterMinutes() <= request.offlineAfterMinutes()
                || request.extendedOfflineAfterMinutes() > 10080
                || request.uploadStalledAfterMinutes() < 15 || request.uploadStalledAfterMinutes() > 1440
                || request.automaticMatchingEnabled() == null
                || request.matchingRetryBaseSeconds() < 1 || request.matchingRetryBaseSeconds() > 3600
                || request.matchingMaxAttempts() < 1 || request.matchingMaxAttempts() > 20
                || request.processingBacklogThreshold() < 1 || request.processingBacklogThreshold() > 100000
                || request.processingBacklogAgeSeconds() < 1 || request.processingBacklogAgeSeconds() > 604800
                || request.queuedEventAlertThreshold() < 1 || request.queuedEventAlertThreshold() > 100000) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Gateway health timing values are invalid");
        }
        PaymentGatewayHealthSettingsResponse previous = get();
        if (request.expectedConfigurationVersion() != previous.configurationVersion()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Gateway settings changed; refresh before saving");
        }
        Instant now = Instant.now();
        int version = previous.configurationVersion() + 1;
        int updated = jdbc.update("""
                update payment_gateway_health_settings set stale_after_minutes=?, offline_after_minutes=?,
                    extended_offline_after_minutes=?, upload_stalled_after_minutes=?, configuration_version=?,
                    updated_by_user_id=?, updated_at=?, automatic_matching_enabled=?, matching_retry_base_seconds=?,
                    matching_max_attempts=?, processing_backlog_threshold=?, processing_backlog_age_seconds=?,
                    queued_event_alert_threshold=? where id=1 and configuration_version=?
                """, request.staleAfterMinutes(), request.offlineAfterMinutes(),
                request.extendedOfflineAfterMinutes(), request.uploadStalledAfterMinutes(), version,
                actor.getId(), Timestamp.from(now), request.automaticMatchingEnabled(), request.matchingRetryBaseSeconds(),
                request.matchingMaxAttempts(), request.processingBacklogThreshold(), request.processingBacklogAgeSeconds(),
                request.queuedEventAlertThreshold(), request.expectedConfigurationVersion());
        if (updated != 1) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Gateway settings changed; refresh before saving");
        }
        audit.record(actor, "PAYMENT_GATEWAY_HEALTH_POLICY_UPDATED", "PAYMENT_GATEWAY_HEALTH_SETTINGS", 1L,
                request.reason().trim(), null, Map.ofEntries(
                        Map.entry("previousVersion", previous.configurationVersion()),
                        Map.entry("configurationVersion", version),
                        Map.entry("previousStaleAfterMinutes", previous.staleAfterMinutes()),
                        Map.entry("staleAfterMinutes", request.staleAfterMinutes()),
                        Map.entry("previousOfflineAfterMinutes", previous.offlineAfterMinutes()),
                        Map.entry("offlineAfterMinutes", request.offlineAfterMinutes()),
                        Map.entry("previousExtendedOfflineAfterMinutes", previous.extendedOfflineAfterMinutes()),
                        Map.entry("extendedOfflineAfterMinutes", request.extendedOfflineAfterMinutes()),
                        Map.entry("previousUploadStalledAfterMinutes", previous.uploadStalledAfterMinutes()),
                        Map.entry("uploadStalledAfterMinutes", request.uploadStalledAfterMinutes()),
                        Map.entry("previousAutomaticMatchingEnabled", previous.automaticMatchingEnabled()),
                        Map.entry("automaticMatchingEnabled", request.automaticMatchingEnabled()),
                        Map.entry("previousMatchingRetryBaseSeconds", previous.matchingRetryBaseSeconds()),
                        Map.entry("matchingRetryBaseSeconds", request.matchingRetryBaseSeconds()),
                        Map.entry("previousMatchingMaxAttempts", previous.matchingMaxAttempts()),
                        Map.entry("matchingMaxAttempts", request.matchingMaxAttempts()),
                        Map.entry("previousProcessingBacklogThreshold", previous.processingBacklogThreshold()),
                        Map.entry("processingBacklogThreshold", request.processingBacklogThreshold()),
                        Map.entry("previousProcessingBacklogAgeSeconds", previous.processingBacklogAgeSeconds()),
                        Map.entry("processingBacklogAgeSeconds", request.processingBacklogAgeSeconds()),
                        Map.entry("previousQueuedEventAlertThreshold", previous.queuedEventAlertThreshold()),
                        Map.entry("queuedEventAlertThreshold", request.queuedEventAlertThreshold())));
        return get();
    }
}
