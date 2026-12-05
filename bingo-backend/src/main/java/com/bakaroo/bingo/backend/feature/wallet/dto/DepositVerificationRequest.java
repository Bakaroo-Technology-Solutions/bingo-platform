package com.bakaroo.bingo.backend.feature.wallet.dto;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

public record DepositVerificationRequest(@Positive Long statementEntryId,
        @Size(max = 120) String paymentReference) {
    public DepositVerificationRequest(String paymentReference) {
        this(null, paymentReference);
    }

    public DepositVerificationRequest(Long statementEntryId) {
        this(statementEntryId, null);
    }

    @AssertTrue(message = "A reconciled bank statement entry is required")
    public boolean hasEvidence() {
        return statementEntryId != null || paymentReference != null && !paymentReference.isBlank();
    }
}
