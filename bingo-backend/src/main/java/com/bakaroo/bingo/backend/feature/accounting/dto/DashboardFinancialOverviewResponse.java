package com.bakaroo.bingo.backend.feature.accounting.dto;

import java.time.Instant;

public record DashboardFinancialOverviewResponse(
        Instant generatedAt,
        String businessTimezone,
        String currency,
        DashboardFinancialMetric verifiedDepositsToday,
        DashboardFinancialMetric completedWithdrawalsToday,
        DashboardFinancialMetric ticketSalesToday,
        DashboardFinancialMetric prizesPaidToday,
        DashboardFinancialMetric refundsToday,
        DashboardFinancialMetric pendingWithdrawals,
        String playerWalletBalance,
        String transferableWalletBalance,
        String promotionalWalletBalance,
        String grossGamingRevenue,
        String grossGamingRevenueBasis) { }
