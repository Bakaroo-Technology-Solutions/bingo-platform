package com.bakaroo.bingo.backend.feature.accounting.dto;

import java.math.BigDecimal;

public record FinancialLedgerTrialBalanceItem(
        String accountCode,
        String accountName,
        String accountType,
        String normalBalance,
        String currency,
        BigDecimal totalDebits,
        BigDecimal totalCredits,
        BigDecimal balance) {
}
