package com.bakaroo.bingo.backend.feature.wallet.dto;

import java.math.BigDecimal;
import java.time.Instant;

public record PlayerWithdrawalLimitsResponse(BigDecimal minimumAmount, BigDecimal maximumAmount,
        BigDecimal dailyAmountLimit, BigDecimal dailyAmountUsed, int dailyRequestLimit, long dailyRequestsUsed,
        String currency, String timeZone, Instant windowStartsAt) {}
