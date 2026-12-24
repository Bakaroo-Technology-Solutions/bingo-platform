package com.bakaroo.bingo.backend.feature.wallet.service;

import com.bakaroo.bingo.backend.feature.wallet.dto.PaymentGatewayProviderCatalogEntry;
import java.sql.Timestamp;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.HttpStatus;

@Service
public class PaymentGatewayProviderCatalogService {
    private final JdbcTemplate jdbc;
    private final PaymentGatewayProviderSettingsService providerSettings;

    public PaymentGatewayProviderCatalogService(
            JdbcTemplate jdbc, PaymentGatewayProviderSettingsService providerSettings) {
        this.jdbc = jdbc;
        this.providerSettings = providerSettings;
    }

    @Transactional(readOnly = true)
    public List<PaymentGatewayProviderCatalogEntry> list() {
        return jdbc.queryForList("""
                select provider_code, display_name, description, integration_status,
                       administratively_enabled, supported_currencies,
                       supported_integration_methods, sms_parsing_supported,
                       payment_matching_supported, trusted_verification_supported,
                       automatic_approval_eligible, reconciliation_supported,
                       deposits_available, withdrawals_available, configuration_version,
                       updated_by_user_id, created_at, updated_at
                from payment_provider_registry
                order by display_name, provider_code
                """).stream().map(this::entry).toList();
    }

    @Transactional(readOnly = true)
    public PaymentGatewayProviderCatalogEntry get(String providerCode) {
        String normalized = providerCode == null ? "" : providerCode.trim().toUpperCase(Locale.ROOT);
        return list().stream()
                .filter(provider -> provider.providerCode().equals(normalized))
                .findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Payment provider not found"));
    }

    @Transactional(readOnly = true)
    public boolean selectableForGatewayEnrollment(String providerCode) {
        return providerCode != null && list().stream().anyMatch(provider ->
                provider.providerCode().equalsIgnoreCase(providerCode)
                        && provider.selectableForGatewayEnrollment());
    }

    private PaymentGatewayProviderCatalogEntry entry(Map<String, Object> row) {
        String code = (String) row.get("provider_code");
        String status = (String) row.get("integration_status");
        boolean implemented = PaymentGatewayProviderCatalog.implementedProviders().stream()
                .anyMatch(provider -> provider.code().equals(code));
        List<String> currencies = jsonArray(row.get("supported_currencies"));
        List<String> methods = jsonArray(row.get("supported_integration_methods"));
        boolean adminEnabled = Boolean.TRUE.equals(row.get("administratively_enabled"));
        int eligibleAccounts = implemented && currencies.size() == 1
                ? count("""
                        select count(*) from deposit_receiving_bank_accounts
                        where payment_provider_code=? and currency=? and active=true
                          and player_deposits_enabled=true and gateway_assignment_enabled=true
                        """, code, currencies.getFirst())
                : 0;
        int devices = implemented
                ? count("select count(*) from payment_gateway_devices where payment_provider=?", code)
                : 0;
        boolean settingsEnabled = implemented
                && code.equals(PaymentGatewayProviderSettingsService.PROVIDER)
                && providerSettings.get().enabled();
        boolean ready = implemented && "READY".equals(status) && adminEnabled;
        String verificationAvailability = !ready ? "UNAVAILABLE"
                : Boolean.TRUE.equals(row.get("trusted_verification_supported"))
                    ? "TRUSTED_PROVIDER_VERIFICATION" : "MANUAL_REVIEW_ONLY";
        String operationalHealth = !implemented ? "NOT_INTEGRATED"
                : devices == 0 ? "NO_DEVICES" : "VIEW_DEVICE_HEALTH";
        String currency = currencies.size() == 1 ? currencies.getFirst() : "";
        return new PaymentGatewayProviderCatalogEntry(
                code,
                (String) row.get("display_name"),
                (String) row.get("description"),
                implemented ? status : "NOT_INTEGRATED",
                adminEnabled && implemented,
                currency,
                currencies,
                methods,
                ready && methods.contains("SMS_GATEWAY"),
                ready && Boolean.TRUE.equals(row.get("sms_parsing_supported")),
                ready && Boolean.TRUE.equals(row.get("deposits_available")),
                ready && Boolean.TRUE.equals(row.get("sms_parsing_supported")),
                ready && Boolean.TRUE.equals(row.get("payment_matching_supported")),
                ready && Boolean.TRUE.equals(row.get("trusted_verification_supported")),
                ready && Boolean.TRUE.equals(row.get("automatic_approval_eligible")),
                ready && Boolean.TRUE.equals(row.get("reconciliation_supported")),
                ready && Boolean.TRUE.equals(row.get("deposits_available")),
                ready && Boolean.TRUE.equals(row.get("withdrawals_available")),
                verificationAvailability,
                operationalHealth,
                settingsEnabled,
                eligibleAccounts,
                devices,
                ready && methods.contains("SMS_GATEWAY") && settingsEnabled && eligibleAccounts > 0,
                ((Number) row.get("configuration_version")).intValue(),
                nullableLong(row.get("updated_by_user_id")),
                instant(row.get("created_at")),
                instant(row.get("updated_at")));
    }

    private int count(String sql, Object... args) {
        Integer result = jdbc.queryForObject(sql, Integer.class, args);
        return result == null ? 0 : result;
    }

    private static List<String> jsonArray(Object value) {
        if (value == null) return List.of();
        String json = value.toString().trim();
        if (json.length() < 2 || json.charAt(0) != '[' || json.charAt(json.length() - 1) != ']') {
            throw new IllegalStateException("Payment provider registry contains malformed JSON capability data");
        }
        String contents = json.substring(1, json.length() - 1).trim();
        if (contents.isEmpty()) return List.of();
        return Arrays.stream(contents.split(","))
                .map(String::trim)
                .map(item -> {
                    if (item.length() < 2 || item.charAt(0) != '"' || item.charAt(item.length() - 1) != '"') {
                        throw new IllegalStateException("Payment provider registry contains a non-string capability");
                    }
                    return item.substring(1, item.length() - 1);
                })
                .toList();
    }

    private static Long nullableLong(Object value) {
        return value instanceof Number number ? number.longValue() : null;
    }

    private static java.time.Instant instant(Object value) {
        if (value instanceof Timestamp timestamp) return timestamp.toInstant();
        if (value instanceof java.time.Instant instant) return instant;
        throw new IllegalStateException("Payment provider registry contains an invalid timestamp");
    }
}
