package com.bakaroo.bingo.backend.feature.wallet.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

public record DepositReceivingAccountRemediationRequest(
        @NotNull @Positive Long receivingBankAccountId,
        @NotBlank @Size(max = 120) String supportingEvidenceReference) {
}
