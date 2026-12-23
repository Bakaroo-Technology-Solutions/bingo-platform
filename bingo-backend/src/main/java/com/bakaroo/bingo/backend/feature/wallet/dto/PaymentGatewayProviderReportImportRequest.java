package com.bakaroo.bingo.backend.feature.wallet.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

public record PaymentGatewayProviderReportImportRequest(
        @NotNull @Positive Long receivingBankAccountId,
        @NotBlank @Pattern(regexp = "^[A-Za-z0-9._/-]{1,120}$") String reportReference,
        @NotNull Instant coverageStart,
        @NotNull Instant coverageEnd,
        @NotNull @Size(max = 1000) List<@Valid Transaction> transactions) {

    public record Transaction(
            @NotBlank @Size(max = 120) String transactionReference,
            @NotBlank @Pattern(regexp = "PAYMENT|REVERSAL") String eventKind,
            @NotBlank @Pattern(regexp = "INCOMING|OUTGOING") String direction,
            @NotNull @DecimalMin("0.01") @Digits(integer = 17, fraction = 2) BigDecimal amount,
            @NotBlank @Pattern(regexp = "^[A-Z]{3}$") String currency,
            @NotNull Instant transactionAt) {
    }
}
