package com.bakaroo.bingo.backend.feature.game.dto;

import com.bakaroo.bingo.backend.feature.game.entity.BingoPatternType;
import com.bakaroo.bingo.backend.feature.game.entity.PrizeEntitlementStatus;
import com.bakaroo.bingo.backend.feature.game.entity.PrizeSettlementPath;
import com.bakaroo.bingo.backend.feature.game.entity.WinClaimStatus;
import java.math.BigDecimal;
import java.time.Instant;

public record PlayerPrizeEntitlementResponse(Long id, Long sessionId, String sessionName, String ticketCode,
        BingoPatternType prizeType, PrizeEntitlementStatus status, WinClaimStatus claimStatus,
        BigDecimal amount, String currency,
        PrizeSettlementPath settlementPath, Instant createdAt, Instant settledAt) {}
