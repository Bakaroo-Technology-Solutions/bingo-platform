package com.bakaroo.bingo.backend.feature.wallet.verification;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.time.Instant;
import org.junit.jupiter.api.Test;

class DepositPaymentVerificationProviderTest {

    @Test
    void syntheticProviderAdapterUsesTheAuthorizedEvidenceContract() {
        Instant transactionAt = Instant.parse("2025-01-01T10:00:00Z");
        var request = new DepositPaymentVerificationProvider.VerificationRequest(
                "TELEBIRR", 12, "TX-123", new BigDecimal("10.00"), "ETB", transactionAt);
        DepositPaymentVerificationProvider provider = new SyntheticSettlementProvider();

        assertTrue(provider.supports("TELEBIRR"));
        assertFalse(provider.supports("M_PESA"));
        var verified = assertInstanceOf(
                DepositPaymentVerificationProvider.Verified.class, provider.verify(request));
        assertEquals(request.normalizedTransactionReference(), verified.normalizedTransactionReference());
        assertEquals(request.receivingBankAccountId(), verified.receivingBankAccountId());
        assertEquals(0, request.amount().compareTo(verified.amount()));
        assertEquals(request.currency(), verified.currency());
        assertEquals(transactionAt, verified.providerTransactionAt());
        assertEquals(DepositPaymentVerificationProvider.VerificationMethod.PROVIDER_API, verified.method());
    }

    @Test
    void verificationRequestRequiresExactServerSidePaymentContext() {
        assertThrows(IllegalArgumentException.class, () -> new DepositPaymentVerificationProvider.VerificationRequest(
                "TELEBIRR", 0, "TX-123", new BigDecimal("10.00"), "ETB", Instant.now()));
        assertThrows(IllegalArgumentException.class, () -> new DepositPaymentVerificationProvider.VerificationRequest(
                "TELEBIRR", 12, "TX-123", BigDecimal.ZERO, "ETB", Instant.now()));
    }

    @Test
    void verifiedResultRequiresBoundedEvidenceAndProviderTransactionTime() {
        var verified = new DepositPaymentVerificationProvider.Verified(
                "TX-123",
                12,
                new BigDecimal("10.00"),
                "ETB",
                Instant.parse("2025-01-01T10:00:00Z"),
                "provider-record-123",
                DepositPaymentVerificationProvider.VerificationMethod.PROVIDER_API,
                Instant.parse("2025-01-01T10:00:03Z"));

        assertEquals(DepositPaymentVerificationProvider.VerificationMethod.PROVIDER_API, verified.method());
        assertThrows(NullPointerException.class, () -> new DepositPaymentVerificationProvider.Verified(
                "TX-123", 12, new BigDecimal("10.00"), "ETB", null, "provider-record-123",
                DepositPaymentVerificationProvider.VerificationMethod.PROVIDER_API,
                Instant.parse("2025-01-01T10:00:03Z")));
        assertThrows(IllegalArgumentException.class, () -> new DepositPaymentVerificationProvider.Verified(
                "TX-123", 12, new BigDecimal("10.00"), "ETB", Instant.parse("2025-01-01T10:00:00Z"),
                "x".repeat(121), DepositPaymentVerificationProvider.VerificationMethod.PROVIDER_API,
                Instant.parse("2025-01-01T10:00:03Z")));
    }

    private static final class SyntheticSettlementProvider implements DepositPaymentVerificationProvider {
        @Override
        public boolean supports(String paymentProvider) {
            return "TELEBIRR".equals(paymentProvider);
        }

        @Override
        public VerificationResult verify(VerificationRequest request) {
            return new Verified(
                    request.normalizedTransactionReference(),
                    request.receivingBankAccountId(),
                    request.amount(),
                    request.currency(),
                    request.expectedTransactionAt(),
                    "synthetic-settlement-record",
                    VerificationMethod.PROVIDER_API,
                    Instant.parse("2025-01-01T10:00:03Z"));
        }
    }
}
