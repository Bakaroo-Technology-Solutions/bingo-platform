package com.bakaroo.bingo.backend.feature.admin.dto;

import java.math.BigDecimal;
import java.time.Instant;

public record AdminDashboardMetricsResponse(
        Instant generatedAt,
        String businessTimezone,
        long activePlayers,
        Long openDepositReviews,
        Long pendingDepositReviews,
        Long depositsAwaitingConfirmation,
        Long openWinClaims,
        long activeSessions,
        BigDecimal playerWalletBalanceTotal,
        Long pendingWithdrawals,
        Long withdrawalsAwaitingConfirmation,
        Long supportTicketsNeedingResponse) {
}
