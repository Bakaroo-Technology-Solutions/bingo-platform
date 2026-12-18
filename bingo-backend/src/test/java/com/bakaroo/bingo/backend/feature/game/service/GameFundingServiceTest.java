package com.bakaroo.bingo.backend.feature.game.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.bakaroo.bingo.backend.feature.game.entity.BingoPatternType;
import com.bakaroo.bingo.backend.feature.game.entity.GameSession;
import com.bakaroo.bingo.backend.feature.game.entity.PrizeSettlementPath;
import com.bakaroo.bingo.backend.feature.game.model.BingoPrizeConfig;
import jakarta.persistence.EntityManager;
import jakarta.persistence.TypedQuery;
import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class GameFundingServiceTest {
    @Mock EntityManager entityManager;
    @Mock GameSnapshotMapper snapshots;
    @Mock TypedQuery<BigDecimal> ticketSalesQuery;

    @Test
    void countsPromotionalTicketPurchasesTowardFunding() {
        GameSession session = org.mockito.Mockito.mock(GameSession.class);
        when(session.getId()).thenReturn(42L);
        when(session.getPrizesSnapshotJson()).thenReturn("prizes");
        when(session.getMinimumHouseMarginBps()).thenReturn(1000);
        when(session.getSessionCostReserve()).thenReturn(BigDecimal.ZERO);
        when(entityManager.createQuery(anyString(), eq(BigDecimal.class))).thenReturn(ticketSalesQuery);
        when(ticketSalesQuery.setParameter("id", 42L)).thenReturn(ticketSalesQuery);
        when(ticketSalesQuery.getSingleResult()).thenReturn(new BigDecimal("100.00"));
        when(snapshots.readPrizes("prizes")).thenReturn(List.of(new BingoPrizeConfig(
                BingoPatternType.LINE, new BigDecimal("10.01"), PrizeSettlementPath.PLAYER_WALLET, 1)));

        GameFundingService.FundingSummary funding =
                new GameFundingService(entityManager, snapshots).summarize(session);

        assertEquals(new BigDecimal("100.00"), funding.ticketSalesRevenue());
        assertEquals(new BigDecimal("10.00"), funding.requiredHouseRetention());
        assertEquals(new BigDecimal("20.01"), funding.totalRequired());
        assertTrue(funding.funded());
        verify(entityManager).createQuery(
                org.mockito.ArgumentMatchers.contains("sum(t.session.ticketPriceSnapshot)"),
                eq(BigDecimal.class));
    }

    @Test
    void appliesPrivateGameMinimumPlatformFeeToFundingRetention() {
        GameSession session = org.mockito.Mockito.mock(GameSession.class);
        when(session.getId()).thenReturn(42L);
        when(session.getPrizesSnapshotJson()).thenReturn("prizes");
        when(session.getMinimumHouseMarginBps()).thenReturn(1000);
        when(session.getMinimumPlatformFeeSnapshot()).thenReturn(new BigDecimal("30.00"));
        when(session.getSessionCostReserve()).thenReturn(BigDecimal.ZERO);
        when(entityManager.createQuery(anyString(), eq(BigDecimal.class))).thenReturn(ticketSalesQuery);
        when(ticketSalesQuery.setParameter("id", 42L)).thenReturn(ticketSalesQuery);
        when(ticketSalesQuery.getSingleResult()).thenReturn(new BigDecimal("100.00"));
        when(snapshots.readPrizes("prizes")).thenReturn(List.of(new BingoPrizeConfig(
                BingoPatternType.LINE, new BigDecimal("70.00"), PrizeSettlementPath.PLAYER_WALLET, 1)));

        GameFundingService.FundingSummary funding =
                new GameFundingService(entityManager, snapshots).summarize(session);

        assertEquals(new BigDecimal("30.00"), funding.requiredHouseRetention());
        assertEquals(new BigDecimal("100.00"), funding.totalRequired());
        assertTrue(funding.funded());
    }
}
