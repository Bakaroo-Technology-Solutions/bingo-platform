package com.bakaroo.bingo.backend.feature.admin.dto;

import java.math.BigDecimal;

public record AdminGamePerformanceCurrencyTotals(
        String currency,
        long netTicketCount,
        BigDecimal netTicketSales,
        BigDecimal settledPrizes,
        BigDecimal requiredPlatformRetention) {
}
