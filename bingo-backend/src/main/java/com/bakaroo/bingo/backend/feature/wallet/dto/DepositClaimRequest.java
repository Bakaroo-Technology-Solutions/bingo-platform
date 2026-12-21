package com.bakaroo.bingo.backend.feature.wallet.dto;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;

public record DepositClaimRequest(
        Long receivingBankAccountId,
        @NotNull @DecimalMin(value = "0.01", inclusive = true)
        @DecimalMax("99999999999999999.99") @Digits(integer = 17, fraction = 2)
        BigDecimal submittedCashAmount,
        @NotBlank @Pattern(regexp = "^[A-Z]{3}$", message = "Currency must be a three letter ISO code") String currency,
        @NotBlank @ValidTelebirrReference
        String telebirrReference,
        @Size(max = 40) @Pattern(regexp = "\\+?[0-9][0-9\\s().-]{7,38}") String payerPhoneNumber) {

    public DepositClaimRequest(BigDecimal submittedCashAmount, String currency, String telebirrReference) {
        this(null, submittedCashAmount, currency, telebirrReference, null);
    }

    public DepositClaimRequest(Long receivingBankAccountId, BigDecimal submittedCashAmount, String currency,
            String telebirrReference) {
        this(receivingBankAccountId, submittedCashAmount, currency, telebirrReference, null);
    }

    @Override
    public String toString() {
        return "DepositClaimRequest[receivingBankAccountId=" + receivingBankAccountId
                + ", submittedCashAmount=" + submittedCashAmount + ", currency=" + currency
                + ", telebirrReference=[REDACTED], payerPhoneNumber=[REDACTED]]";
    }
}
