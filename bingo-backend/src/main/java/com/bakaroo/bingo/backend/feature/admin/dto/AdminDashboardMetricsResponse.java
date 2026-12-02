package com.bakaroo.bingo.backend.feature.admin.dto;

import java.math.BigDecimal;
import java.time.Instant;

public record AdminDashboardMetricsResponse(
        Instant generatedAt,
        String businessTimezone,
        long activePlayers,
        long openSupportTickets,
        long openDepositReviews,
        long openWinClaims,
        long activeSessions,
        BigDecimal playerWalletBalanceTotal,
        long pendingWithdrawals,
        long supportTicketsNeedingResponse) {
}