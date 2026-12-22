package com.bakaroo.bingo.backend.feature.wallet.dto;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.Instant;

public record PaymentGatewayEventRequest(
        @NotBlank @Pattern(regexp = "[0-9a-fA-F-]{36}") String eventId,
        @NotBlank @Pattern(regexp = "[0-9a-fA-F]{64}") String messageFingerprint,
        @NotBlank @Pattern(regexp = "TELEBIRR_SMS_UNTRUSTED") String source,
        @NotBlank @Pattern(regexp = "UNVERIFIED") String verificationStatus,
        @NotBlank @Pattern(regexp = "PAYMENT|REVERSAL") String eventKind,
        @NotBlank @Size(max = 120) String providerTransactionReference,
        @NotBlank @Pattern(regexp = "[A-Z0-9]{1,120}") String normalizedTransactionReference,
        @NotNull @DecimalMin(value = "0.01") @Digits(integer = 17, fraction = 2) BigDecimal amount,
        @NotBlank @Pattern(regexp = "ETB") String currency,
        @NotBlank @Pattern(regexp = "INCOMING|OUTGOING|UNKNOWN") String transactionDirection,
        @Size(max = 40) String payerPhoneNumber,
        Instant providerTransactionTimestamp,
        @NotNull Instant smsReceivedTimestamp,
        @NotBlank @Size(max = 40) @Pattern(regexp = "[A-Za-z0-9._+-]+") String parserVersion,
        @Min(1) int assignmentVersion,
        @PositiveOrZero Long deviceSubscriptionId,
        @Min(0) Integer providerConfigurationVersion,
        Instant deviceCapturedTimestamp) {

    public PaymentGatewayEventRequest {
        if (providerConfigurationVersion == null) {
            providerConfigurationVersion = 0;
        }
    }

    @Override
    public String toString() {
        return "PaymentGatewayEventRequest[eventId=" + eventId + ", eventKind=" + eventKind
                + ", normalizedTransactionReference=[REDACTED], amount=" + amount
                + ", currency=" + currency + ", transactionDirection=" + transactionDirection
                + ", assignmentVersion=" + assignmentVersion
                + ", providerConfigurationVersion=" + providerConfigurationVersion
                + ", deviceCapturedTimestamp=" + deviceCapturedTimestamp
                + ", deviceSubscriptionId=" + deviceSubscriptionId
                + ", payerPhoneNumber=[REDACTED]]";
    }
}
