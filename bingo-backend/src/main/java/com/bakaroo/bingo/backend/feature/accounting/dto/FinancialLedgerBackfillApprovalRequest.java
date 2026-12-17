package com.bakaroo.bingo.backend.feature.accounting.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record FinancialLedgerBackfillApprovalRequest(
        @NotBlank @Size(max = 255) String reconciliationEvidenceReference) {
}
