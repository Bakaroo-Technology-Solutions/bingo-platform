package com.bakaroo.bingo.backend.feature.accounting.service;

import java.math.BigDecimal;

public record FinancialLedgerLine(
        String accountCode,
        Long walletOwnerId,
        BigDecimal debitAmount,
        BigDecimal creditAmount) {

    public static FinancialLedgerLine debit(String accountCode, Long walletOwnerId, BigDecimal amount) {
        return new FinancialLedgerLine(accountCode, walletOwnerId, amount, BigDecimal.ZERO.setScale(2));
    }

    public static FinancialLedgerLine credit(String accountCode, Long walletOwnerId, BigDecimal amount) {
        return new FinancialLedgerLine(accountCode, walletOwnerId, BigDecimal.ZERO.setScale(2), amount);
    }
}
