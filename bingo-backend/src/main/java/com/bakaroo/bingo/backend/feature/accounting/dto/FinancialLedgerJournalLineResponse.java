package com.bakaroo.bingo.backend.feature.accounting.dto;

import java.math.BigDecimal;

public record FinancialLedgerJournalLineResponse(
        Integer lineNumber,
        String accountCode,
        String accountName,
        Long walletOwnerId,
        BigDecimal debitAmount,
        BigDecimal creditAmount,
        String currency) {
}
