package com.bakaroo.bingo.backend.feature.game.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.bakaroo.bingo.backend.common.exception.ConflictException;
import com.bakaroo.bingo.backend.feature.game.entity.WinClaim;
import java.math.BigDecimal;
import org.junit.jupiter.api.Test;

class BingoGameServiceClaimHistoryTest {

    @Test
    void missingCurrentPrizePreviewDoesNotBlockClaimHistory() {
        WinClaim claim = mock(WinClaim.class);
        when(claim.getId()).thenReturn(42L);
        GameWinnerService winners = mock(GameWinnerService.class);
        when(winners.share(claim)).thenThrow(new ConflictException(
                "PRIZE_NOT_CONFIGURED", "Prize is not configured"));

        BingoGameService.ClaimPrizePreview preview =
                BingoGameService.calculateClaimPrizePreview(claim, winners);

        assertNull(preview.amount());
        assertTrue(preview.requiresSupport());
    }

    @Test
    void availablePrizePreviewRemainsVisible() {
        WinClaim claim = mock(WinClaim.class);
        GameWinnerService winners = mock(GameWinnerService.class);
        when(winners.share(claim)).thenReturn(new BigDecimal("10.01"));

        BingoGameService.ClaimPrizePreview preview =
                BingoGameService.calculateClaimPrizePreview(claim, winners);

        assertEquals(new BigDecimal("10.01"), preview.amount());
        assertFalse(preview.requiresSupport());
    }
}
