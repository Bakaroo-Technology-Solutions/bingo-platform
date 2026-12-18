package com.bakaroo.bingo.backend.feature.accounting.dto;

import java.math.BigDecimal;
import com.fasterxml.jackson.annotation.JsonFormat;

public record FinancialLedgerTrialBalanceItem(
        String accountCode,
        String accountName,
        String accountType,
        String normalBalance,
        String currency,
        @JsonFormat(shape = JsonFormat.Shape.STRING) BigDecimal totalDebits,
        @JsonFormat(shape = JsonFormat.Shape.STRING) BigDecimal totalCredits,
        @JsonFormat(shape = JsonFormat.Shape.STRING) BigDecimal balance) {
}
