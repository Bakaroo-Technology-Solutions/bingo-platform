package com.bakaroo.bingo.backend.feature.game.dto;

import com.bakaroo.bingo.backend.feature.game.entity.BingoPatternType;
import com.bakaroo.bingo.backend.feature.game.entity.WinClaimStatus;
import com.bakaroo.bingo.backend.feature.game.entity.PrizeSettlementPath;
import java.time.Instant;
import java.util.List;

public record WinClaimResponse(
        Long id,
        Long ticketId,
        Long sessionId,
        String sessionName,
        Long claimantId,
        String claimantDisplayName,
        String claimantPhoneNumber,
        String publicTicketCode,
        BingoPatternType claimedPattern,
        WinClaimStatus status,
        boolean serverValidationPassed,
        boolean playerInitiated,
        Integer winningDrawSequence,
        String serverValidationCode,
        String serverValidationMessage,
        int drawSequenceSnapshot,
        List<Integer> calledNumbersSnapshot,
        String evidenceJson,
        String operationId,
        String reviewNote,
        Long reviewedBy,
        Instant reviewedAt,
        Long entitlementId,
        Instant createdAt,
        Instant updatedAt,
        java.math.BigDecimal prizeAmount,
        String prizeCurrency,
        com.bakaroo.bingo.backend.feature.game.entity.PrizeEntitlementStatus prizeStatus,
        PrizeSettlementPath settlementPath,
        Instant claimDeadline,
        String nextAction,
        boolean prizeCreditEnabled) {
}
