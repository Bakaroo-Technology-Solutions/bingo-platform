package com.bakaroo.bingo.backend.feature.accounting.dto;

import java.math.BigDecimal;

public record WalletLedgerReconciliationItem(
        Long playerId,
        String playerName,
        String currency,
        boolean walletExists,
        boolean ledgerEntriesExist,
        BigDecimal walletTransferableBalance,
        BigDecimal ledgerTransferableBalance,
        BigDecimal transferableDifference,
        BigDecimal walletPromotionalBalance,
        BigDecimal ledgerPromotionalBalance,
        BigDecimal promotionalDifference) {
}
