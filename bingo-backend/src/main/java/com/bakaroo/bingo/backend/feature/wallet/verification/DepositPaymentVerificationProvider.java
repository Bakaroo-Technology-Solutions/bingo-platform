package com.bakaroo.bingo.backend.feature.wallet.verification;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Objects;

/**
 * Server-side port for independently verifying a payment with an authorized provider source.
 * Implementations must authenticate the provider response and must not use SMS content or receipt URLs as proof.
 */
public interface DepositPaymentVerificationProvider {

    boolean supports(String paymentProvider);

    VerificationResult verify(VerificationRequest request);

    record VerificationRequest(
            String paymentProvider,
            long receivingBankAccountId,
            String normalizedTransactionReference,
            BigDecimal amount,
            String currency,
            Instant expectedTransactionAt) {

        public VerificationRequest {
            if (paymentProvider == null || paymentProvider.isBlank()) {
                throw new IllegalArgumentException("Payment provider is required");
            }
            if (receivingBankAccountId <= 0) {
                throw new IllegalArgumentException("Receiving account is required");
            }
            if (normalizedTransactionReference == null || normalizedTransactionReference.isBlank()) {
                throw new IllegalArgumentException("Normalized transaction reference is required");
            }
            if (amount == null || amount.signum() <= 0) {
                throw new IllegalArgumentException("Payment amount must be positive");
            }
            if (currency == null || currency.isBlank()) {
                throw new IllegalArgumentException("Currency is required");
            }
        }
    }

    sealed interface VerificationResult permits Verified, NotFound, Conflicting, TemporarilyUnavailable {
    }

    record Verified(
            String normalizedTransactionReference,
            long receivingBankAccountId,
            BigDecimal amount,
            String currency,
            Instant providerTransactionAt,
            String evidenceReference,
            VerificationMethod method,
            Instant verifiedAt) implements VerificationResult {

        public Verified {
            if (normalizedTransactionReference == null || normalizedTransactionReference.isBlank()) {
                throw new IllegalArgumentException("Verified transaction reference is required");
            }
            if (receivingBankAccountId <= 0) {
                throw new IllegalArgumentException("Verified receiving account is required");
            }
            if (amount == null || amount.signum() <= 0) {
                throw new IllegalArgumentException("Verified payment amount must be positive");
            }
            if (currency == null || currency.isBlank()) {
                throw new IllegalArgumentException("Verified currency is required");
            }
            Objects.requireNonNull(providerTransactionAt, "Provider transaction time is required");
            if (evidenceReference == null || evidenceReference.isBlank() || evidenceReference.length() > 120) {
                throw new IllegalArgumentException("A bounded provider evidence reference is required");
            }
            Objects.requireNonNull(method, "Verification method is required");
            Objects.requireNonNull(verifiedAt, "Verification time is required");
        }
    }

    record NotFound() implements VerificationResult {
    }

    record Conflicting(String reasonCode) implements VerificationResult {
        public Conflicting {
            if (reasonCode == null || reasonCode.isBlank()) {
                throw new IllegalArgumentException("A conflict reason code is required");
            }
        }
    }

    record TemporarilyUnavailable(String reasonCode) implements VerificationResult {
        public TemporarilyUnavailable {
            if (reasonCode == null || reasonCode.isBlank()) {
                throw new IllegalArgumentException("An availability reason code is required");
            }
        }
    }

    enum VerificationMethod {
        PROVIDER_API,
        PROVIDER_SETTLEMENT_FILE
    }
}
