package com.bakaroo.bingo.backend.feature.wallet.dto;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

public record PaymentGatewayDailyReconciliationResponse(
        Long reportId,
        LocalDate businessDate,
        String businessTimezone,
        Instant periodStartUtc,
        Instant periodEndUtc,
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
        List<Category> categories,
        List<Finding> findings) {

    public record Category(String code, long recordCount, BigDecimal amount) {
    }

    public record Finding(String code, long recordCount, BigDecimal amount) {
    }
}
