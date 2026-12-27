package com.bakaroo.bingo.backend.feature.wallet.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.bakaroo.bingo.backend.common.exception.BadRequestException;
import com.bakaroo.bingo.backend.feature.wallet.dto.PaymentGatewayProviderSettingsResponse;
import java.time.Instant;
import java.sql.Timestamp;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;
import org.junit.jupiter.api.Test;

class PaymentGatewayProviderSettingsServiceTest {
    @Test
    void preservesShortcodeAsAnExactIdentifierAndNormalizesOnlyAsciiCase() {
        assertEquals(List.of("127", "TELEBIRR"),
                PaymentGatewayProviderSettingsService.normalizeSenderIdentifiers(
                        List.of("127", "teleBIRR")));
    }

    @Test
    void rejectsPhoneFormattingCharactersAndDuplicateIdentifiers() {
        assertThrows(BadRequestException.class, () ->
                PaymentGatewayProviderSettingsService.normalizeSenderIdentifiers(List.of("+127")));
        assertThrows(BadRequestException.class, () ->
                PaymentGatewayProviderSettingsService.normalizeSenderIdentifiers(List.of("127-extra")));
        assertThrows(BadRequestException.class, () ->
                PaymentGatewayProviderSettingsService.normalizeSenderIdentifiers(List.of("telebirr", "TELEBIRR")));
    }

    @Test
    void catalogExposesOnlyImplementedProvidersForGatewayEnrollment() {
        assertEquals(List.of("TELEBIRR"), PaymentGatewayProviderCatalog.implementedProviders().stream()
                .filter(PaymentGatewayProviderCatalog.Definition::gatewayEnrollmentSupported)
                .map(PaymentGatewayProviderCatalog.Definition::code)
                .toList());
        assertEquals("TELEBIRR", PaymentGatewayProviderCatalog.providerCodeForReceivingAccount(" telebirr "));
        assertNull(PaymentGatewayProviderCatalog.providerCodeForReceivingAccount("CBE Birr"));
        assertFalse(PaymentGatewayProviderCatalog.supportsGatewayEnrollment("CBE_BIRR"));
    }

    @Test
    void catalogMarksTelebirrSelectableOnlyWhenAnEligibleAccountExists() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        PaymentGatewayProviderSettingsService settings = mock(PaymentGatewayProviderSettingsService.class);
        when(jdbc.queryForList(anyString())).thenReturn(List.of(registryRow(
                "TELEBIRR", "Telebirr", "READY", true, "[\"ETB\"]",
                "[\"SMS_GATEWAY\",\"PROVIDER_STATEMENT_IMPORT\"]", true, true, true, true, 3)));
        when(jdbc.queryForObject(anyString(), eq(Integer.class), any(Object[].class))).thenReturn(2);
        when(settings.get()).thenReturn(new PaymentGatewayProviderSettingsResponse(
                "TELEBIRR", true, List.of("127"), "ETB", "Africa/Addis_Ababa",
                "telebirr-incoming-template-v3", 3, List.of("telebirr-incoming-template-v3"),
                List.of(), List.of("MANUAL", "SMS_ASSISTED"), false, null, Instant.EPOCH));

        var provider = new PaymentGatewayProviderCatalogService(jdbc, settings).list().getFirst();

        assertEquals("TELEBIRR", provider.providerCode());
        assertEquals(2, provider.eligibleReceivingAccountCount());
        assertTrue(provider.selectableForGatewayEnrollment());
        assertTrue(provider.settingsEnabled());
    }

    @Test
    void pausedProviderIsNotSelectableForGatewayEnrollment() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        PaymentGatewayProviderSettingsService settings = mock(PaymentGatewayProviderSettingsService.class);
        when(jdbc.queryForList(anyString())).thenReturn(List.of(registryRow(
                "TELEBIRR", "Telebirr", "READY", true, "[\"ETB\"]",
                "[\"SMS_GATEWAY\",\"PROVIDER_STATEMENT_IMPORT\"]", true, true, true, true, 3)));
        when(jdbc.queryForObject(anyString(), eq(Integer.class), any(Object[].class))).thenReturn(1);
        when(settings.get()).thenReturn(new PaymentGatewayProviderSettingsResponse(
                "TELEBIRR", false, List.of("127"), "ETB", "Africa/Addis_Ababa",
                "telebirr-incoming-template-v3", 3, List.of("telebirr-incoming-template-v3"),
                List.of(), List.of("MANUAL", "SMS_ASSISTED"), false, null, Instant.EPOCH));

        var provider = new PaymentGatewayProviderCatalogService(jdbc, settings).list().getFirst();

        assertFalse(provider.settingsEnabled());
        assertFalse(provider.selectableForGatewayEnrollment());
    }

    @Test
    void unintegratedProvidersRemainVisibleButHaveNoOperationalCapabilities() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        PaymentGatewayProviderSettingsService settings = mock(PaymentGatewayProviderSettingsService.class);
        when(jdbc.queryForList(anyString())).thenReturn(List.of(
                registryRow("CBE_BIRR", "CBE Birr", "NOT_INTEGRATED", false, "[]", "[]",
                        false, false, false, false, 1),
                registryRow("M_PESA", "M-PESA", "NOT_INTEGRATED", false, "[]", "[]",
                        false, false, false, false, 1)));

        var providers = new PaymentGatewayProviderCatalogService(jdbc, settings).list();

        assertEquals(List.of("CBE_BIRR", "M_PESA"), providers.stream()
                .map(provider -> provider.providerCode()).toList());
        assertTrue(providers.stream().allMatch(provider ->
                "NOT_INTEGRATED".equals(provider.integrationStatus())
                        && !provider.administrativelyEnabled()
                        && !provider.playerDepositSupported()
                        && !provider.gatewayEnrollmentSupported()
                        && !provider.selectableForGatewayEnrollment()
                        && provider.supportedCurrencies().isEmpty()
                        && provider.supportedIntegrationMethods().isEmpty()));
    }

    private static Map<String, Object> registryRow(
            String code, String name, String status, boolean enabled,
            String currencies, String methods, boolean sms, boolean matching,
            boolean deposits, boolean reconciliation, int version) {
        Map<String, Object> row = new HashMap<>();
        row.put("provider_code", code);
        row.put("display_name", name);
        row.put("description", "Provider test entry");
        row.put("integration_status", status);
        row.put("administratively_enabled", enabled);
        row.put("supported_currencies", currencies);
        row.put("supported_integration_methods", methods);
        row.put("sms_parsing_supported", sms);
        row.put("payment_matching_supported", matching);
        row.put("trusted_verification_supported", false);
        row.put("automatic_approval_eligible", false);
        row.put("reconciliation_supported", reconciliation);
        row.put("deposits_available", deposits);
        row.put("withdrawals_available", false);
        row.put("configuration_version", version);
        row.put("updated_by_user_id", null);
        row.put("created_at", Timestamp.from(Instant.EPOCH));
        row.put("updated_at", Timestamp.from(Instant.EPOCH));
        return row;
    }
}
