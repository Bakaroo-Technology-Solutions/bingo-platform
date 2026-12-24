package com.bakaroo.bingo.backend.feature.wallet.service;

import java.util.List;
import java.util.Locale;
import java.util.Set;

public final class PaymentGatewayProviderCatalog {
    public record Definition(
            String code,
            String displayName,
            String currency,
            boolean gatewayEnrollmentSupported,
            boolean eventIngestionSupported,
            boolean playerDepositSupported) {
    }

    private static final List<Definition> IMPLEMENTED_PROVIDERS = List.of(
            new Definition("TELEBIRR", "Telebirr", "ETB", true, true, true));
    private static final Set<String> REGISTERED_PROVIDERS = Set.of("TELEBIRR", "CBE_BIRR", "M_PESA");

    private PaymentGatewayProviderCatalog() {
    }

    public static List<Definition> implementedProviders() {
        return IMPLEMENTED_PROVIDERS;
    }

    public static Set<String> registeredProviderCodes() {
        return REGISTERED_PROVIDERS;
    }

    public static boolean supportsGatewayEnrollment(String providerCode) {
        return find(providerCode).map(Definition::gatewayEnrollmentSupported).orElse(false);
    }

    public static boolean supportsPlayerDeposits(String providerCode) {
        return find(providerCode).map(Definition::playerDepositSupported).orElse(false);
    }

    public static String providerCodeForReceivingAccount(String bankName) {
        if (bankName == null) {
            return null;
        }
        String normalized = bankName.trim().toUpperCase(Locale.ROOT);
        return IMPLEMENTED_PROVIDERS.stream()
                .filter(provider -> provider.code().equals(normalized))
                .map(Definition::code)
                .findFirst()
                .orElse(null);
    }

    private static java.util.Optional<Definition> find(String providerCode) {
        if (providerCode == null) {
            return java.util.Optional.empty();
        }
        String normalized = providerCode.trim().toUpperCase(Locale.ROOT);
        return IMPLEMENTED_PROVIDERS.stream()
                .filter(provider -> provider.code().equals(normalized))
                .findFirst();
    }
}
