package com.bakaroo.bingo.backend.feature.admin.dto;

public record AdminGamePerformanceCurrencyTotals(
        String currency,
        long netTicketCount,
        String netTicketSales,
        String settledPrizes,
        String requiredPlatformRetention) {
}
