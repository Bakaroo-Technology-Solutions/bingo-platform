package com.bakaroo.bingo.backend.feature.wallet.service;

import com.bakaroo.bingo.backend.common.exception.BadRequestException;
import com.bakaroo.bingo.backend.common.exception.NotFoundException;
import com.bakaroo.bingo.backend.feature.audit.service.AuditLogService;
import com.bakaroo.bingo.backend.feature.auth.service.BingoUserPrincipal;
import com.bakaroo.bingo.backend.feature.auth.permission.StaffPermission;
import com.bakaroo.bingo.backend.feature.user.entity.User;
import com.bakaroo.bingo.backend.feature.wallet.dto.PaymentGatewayProviderSettingsRequest;
import com.bakaroo.bingo.backend.feature.wallet.dto.PaymentGatewayProviderSettingsResponse;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Instant;
import java.time.ZoneId;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class PaymentGatewayProviderSettingsService {
    public static final String PROVIDER = "TELEBIRR";
    public static final String CURRENCY = "ETB";
    public static final String PROVIDER_TIMEZONE = "Africa/Addis_Ababa";
    public static final String PARSER_VERSION = "telebirr-incoming-template-v3";
    public static final List<String> SUPPORTED_PARSER_VERSIONS = List.of(
            "telebirr-incoming-template-v1", "telebirr-incoming-template-v2", PARSER_VERSION);
    public static final List<String> DEPRECATED_PARSER_VERSIONS = List.of(
            "telebirr-incoming-template-v1", "telebirr-incoming-template-v2");

    private static final TypeReference<List<String>> STRING_LIST = new TypeReference<>() { };
    private final JdbcTemplate jdbc;
    private final ObjectMapper objectMapper;
    private final AuditLogService audit;

    public PaymentGatewayProviderSettingsService(
            JdbcTemplate jdbc, ObjectMapper objectMapper, AuditLogService audit) {
        this.jdbc = jdbc;
        this.objectMapper = objectMapper;
        this.audit = audit;
    }

    @Transactional(readOnly = true)
    public PaymentGatewayProviderSettingsResponse get() {
        PaymentGatewayProviderSettingsResponse settings = jdbc.query("""
                select provider_name, enabled, authorized_sms_sender_identifiers, currency,
                       provider_timezone, supported_parser_version, configuration_version,
                       updated_by_user_id, updated_at
                from payment_gateway_provider_settings
                where provider_name=?
                """, result -> result.next()
                ? toResponse(
                        result.getString("provider_name"),
                        result.getBoolean("enabled"),
                        result.getString("authorized_sms_sender_identifiers"),
                        result.getString("currency"),
                        result.getString("provider_timezone"),
                        result.getString("supported_parser_version"),
                        result.getInt("configuration_version"),
                        result.getObject("updated_by_user_id", Long.class),
                        result.getTimestamp("updated_at").toInstant())
                : null, PROVIDER);
        if (settings == null) {
            throw new IllegalStateException("Telebirr provider configuration is unavailable");
        }
        return settings;
    }

    @Transactional(readOnly = true)
    public String capturedEventSuspensionCode(int version, String parserVersion, String currency) {
        if (!SUPPORTED_PARSER_VERSIONS.contains(parserVersion) || !CURRENCY.equals(currency)) {
            return "PROVIDER_CONFIGURATION_INVALID";
        }
        if (version == 0) {
            return get().enabled() ? null : "PROVIDER_INGESTION_PAUSED";
        }
        Boolean exists = jdbc.query("""
                select 1
                from payment_gateway_provider_configuration_history
                where provider_name=? and configuration_version=?
                """, result -> result.next() ? Boolean.TRUE : null,
                PROVIDER, version);
        return exists == null ? "PROVIDER_CONFIGURATION_INVALID" : null;
    }

    /** Current pause controls new ingestion; already committed event-ID retries are handled before this check. */
    @Transactional(readOnly = true)
    public boolean ingestionPaused() {
        return !get().enabled();
    }

    @Transactional
    public PaymentGatewayProviderSettingsResponse update(
            BingoUserPrincipal principal, PaymentGatewayProviderSettingsRequest request) {
        User actor = requireAdmin(principal);
        validate(request);
        var current = jdbc.query("""
                select provider_name, enabled, authorized_sms_sender_identifiers, currency,
                       provider_timezone, supported_parser_version, configuration_version,
                       updated_by_user_id, updated_at
                from payment_gateway_provider_settings
                where provider_name=?
                for update
                """, result -> result.next()
                ? toResponse(
                        result.getString("provider_name"),
                        result.getBoolean("enabled"),
                        result.getString("authorized_sms_sender_identifiers"),
                        result.getString("currency"),
                        result.getString("provider_timezone"),
                        result.getString("supported_parser_version"),
                        result.getInt("configuration_version"),
                        result.getObject("updated_by_user_id", Long.class),
                        result.getTimestamp("updated_at").toInstant())
                : null, PROVIDER);
        if (current == null) {
            throw new NotFoundException("PAYMENT_GATEWAY_PROVIDER_CONFIGURATION_NOT_FOUND",
                    "Telebirr provider configuration is unavailable");
        }
        if (request.expectedConfigurationVersion() != current.configurationVersion()) {
            throw new com.bakaroo.bingo.backend.common.exception.ConflictException(
                    "PAYMENT_GATEWAY_CONFIGURATION_CHANGED", "Provider settings changed; refresh before saving");
        }

        List<String> senders = normalizeSenderIdentifiers(request.authorizedSmsSenderIdentifiers());
        Instant now = Instant.now();
        int version = current.configurationVersion() + 1;
        int updated = jdbc.update("""
                update payment_gateway_provider_settings
                set enabled=?, authorized_sms_sender_identifiers=?, currency=?, provider_timezone=?,
                    supported_parser_version=?, configuration_version=?, updated_by_user_id=?, updated_at=?
                where provider_name=? and configuration_version=?
                """, request.enabled(), serialize(senders), CURRENCY, request.providerTimezone().trim(),
                request.supportedParserVersion(), version, actor.getId(), java.sql.Timestamp.from(now), PROVIDER,
                request.expectedConfigurationVersion());
        if (updated != 1) {
            throw new com.bakaroo.bingo.backend.common.exception.ConflictException(
                    "PAYMENT_GATEWAY_CONFIGURATION_CHANGED", "Provider settings changed; refresh before saving");
        }
        jdbc.update("""
                insert into payment_gateway_provider_configuration_history
                    (provider_name, configuration_version, enabled, authorized_sms_sender_identifiers,
                     currency, provider_timezone, supported_parser_version, updated_by_user_id, effective_at)
                values (?, ?, ?, ?, ?, ?, ?, ?, ?)
                """, PROVIDER, version, request.enabled(), serialize(senders), CURRENCY,
                request.providerTimezone().trim(), request.supportedParserVersion(), actor.getId(), java.sql.Timestamp.from(now));

        audit.record(actor, "PAYMENT_GATEWAY_PROVIDER_SETTINGS_UPDATED",
                "PAYMENT_GATEWAY_PROVIDER_SETTINGS", 1L, request.reason().trim(), null,
                Map.ofEntries(
                        Map.entry("provider", PROVIDER),
                        Map.entry("previousVersion", current.configurationVersion()),
                        Map.entry("configurationVersion", version),
                        Map.entry("previousEnabled", current.enabled()),
                        Map.entry("enabled", request.enabled()),
                        Map.entry("previousAuthorizedSmsSenderIdentifiers",
                                current.authorizedSmsSenderIdentifiers()),
                        Map.entry("authorizedSmsSenderIdentifiers", senders),
                        Map.entry("currency", CURRENCY),
                        Map.entry("previousProviderTimezone", current.providerTimezone()),
                        Map.entry("providerTimezone", request.providerTimezone().trim()),
                        Map.entry("previousSupportedParserVersion", current.supportedParserVersion()),
                        Map.entry("supportedParserVersion", request.supportedParserVersion())));
        return new PaymentGatewayProviderSettingsResponse(PROVIDER, request.enabled(), senders, CURRENCY,
                request.providerTimezone().trim(), request.supportedParserVersion(), version, SUPPORTED_PARSER_VERSIONS,
                DEPRECATED_PARSER_VERSIONS, List.of("MANUAL", "SMS_ASSISTED"), false, actor.getId(), now);
    }

    private void validate(PaymentGatewayProviderSettingsRequest request) {
        if (request == null || request.enabled() == null
                || request.authorizedSmsSenderIdentifiers() == null
                || request.authorizedSmsSenderIdentifiers().isEmpty()
                || request.currency() == null || request.providerTimezone() == null
                || request.supportedParserVersion() == null || request.reason() == null
                || request.reason().isBlank()) {
            throw new BadRequestException("PAYMENT_GATEWAY_PROVIDER_CONFIGURATION_INVALID",
                    "A valid Telebirr provider configuration is required");
        }
        try {
            ZoneId.of(request.providerTimezone().trim());
        } catch (RuntimeException invalidZone) {
            throw new BadRequestException("PAYMENT_GATEWAY_PROVIDER_TIMEZONE_INVALID",
                    "Choose a valid provider timezone");
        }
        if (!CURRENCY.equals(request.currency())
                || !SUPPORTED_PARSER_VERSIONS.contains(request.supportedParserVersion())) {
            throw new BadRequestException("PAYMENT_GATEWAY_PROVIDER_CONFIGURATION_UNSUPPORTED",
                    "The currency or parser version is not supported");
        }
        if (!PROVIDER_TIMEZONE.equals(request.providerTimezone().trim())) {
            throw new BadRequestException("PAYMENT_GATEWAY_PROVIDER_TIMEZONE_UNSUPPORTED",
                    "Telebirr transaction timestamps use Africa/Addis_Ababa; changing this requires a coordinated parser release");
        }
        List<String> senders = normalizeSenderIdentifiers(request.authorizedSmsSenderIdentifiers());
        if (senders.isEmpty()) {
            throw new BadRequestException("PAYMENT_GATEWAY_SENDER_IDENTIFIERS_INVALID",
                    "Use unique alphanumeric SMS sender identifiers");
        }
    }

    static List<String> normalizeSenderIdentifiers(List<String> senders) {
        if (senders == null) {
            return List.of();
        }
        LinkedHashSet<String> unique = new LinkedHashSet<>();
        for (String sender : senders) {
            if (sender == null || !sender.matches("[A-Za-z0-9]{1,32}")) {
                throw new BadRequestException("PAYMENT_GATEWAY_SENDER_IDENTIFIERS_INVALID",
                        "Use alphanumeric SMS sender identifiers");
            }
            if (!unique.add(sender.toUpperCase(Locale.ROOT))) {
                throw new BadRequestException("PAYMENT_GATEWAY_SENDER_IDENTIFIERS_INVALID",
                        "Sender identifiers must be unique");
            }
        }
        return List.copyOf(unique);
    }

    private String serialize(List<String> values) {
        try {
            return objectMapper.writeValueAsString(values);
        } catch (Exception failure) {
            throw new IllegalStateException("Unable to serialize Telebirr sender configuration", failure);
        }
    }

    private PaymentGatewayProviderSettingsResponse toResponse(
            String provider, boolean enabled, String senderJson, String currency, String timezone,
            String parserVersion, int version, Long updatedBy, Instant updatedAt) {
        try {
            List<String> senders = objectMapper.readValue(senderJson, STRING_LIST);
            return new PaymentGatewayProviderSettingsResponse(provider, enabled, List.copyOf(senders),
                    currency, timezone, parserVersion, version, SUPPORTED_PARSER_VERSIONS,
                    DEPRECATED_PARSER_VERSIONS, List.of("MANUAL", "SMS_ASSISTED"), false, updatedBy, updatedAt);
        } catch (Exception failure) {
            throw new IllegalStateException("Stored Telebirr provider configuration is invalid", failure);
        }
    }

    private User requireAdmin(BingoUserPrincipal principal) {
        User actor = principal == null ? null : principal.getUser();
        if (actor == null || !actor.isActive()
                || !actor.hasStaffPermission(StaffPermission.GATEWAY_PROVIDER_MANAGE)) {
            throw new com.bakaroo.bingo.backend.common.exception.ConflictException(
                    "FINANCE_AUTHORIZATION_REQUIRED", "An active Admin is required to manage gateway settings");
        }
        return actor;
    }
}
