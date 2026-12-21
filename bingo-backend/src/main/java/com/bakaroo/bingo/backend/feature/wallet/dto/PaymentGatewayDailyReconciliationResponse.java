package com.bakaroo.bingo.backend.feature.wallet.dto;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

public record PaymentGatewayDailyReconciliationResponse(
        Long reportId,
        LocalDate businessDate,
        String status,
        long providerEvidenceCount,
        long gatewayEventCount,
        long matchedDepositCount,
        long verifiedDepositCount,
        long walletCreditCount,
        long ledgerEntryCount,
        long openExceptionCount,
        BigDecimal providerAmount,
        BigDecimal gatewayAmount,
        BigDecimal verifiedAmount,
        BigDecimal walletCreditAmount,
        BigDecimal ledgerAmount,
        Instant generatedAt,
        List<Finding> findings) {

    public record Finding(String code, long recordCount, BigDecimal amount) {
    }
}
