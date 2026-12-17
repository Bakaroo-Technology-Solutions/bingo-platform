package com.bakaroo.bingo.backend.feature.accounting.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;

public record FinancialLedgerBackfillApplyRequest(
        @NotBlank @Pattern(regexp = "[0-9a-fA-F-]{36}") String planId) {
}
