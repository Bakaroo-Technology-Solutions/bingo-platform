package com.bakaroo.bingo.backend.feature.game.service;

import com.bakaroo.bingo.backend.feature.game.entity.GameSession;
import com.bakaroo.bingo.backend.feature.game.model.BingoPrizeConfig;
import jakarta.persistence.EntityManager;
import java.math.BigDecimal;
import java.math.RoundingMode;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

/** A session's wallet sales are frozen by its session lock at start. */
@Service
public class GameFundingService {
    private final EntityManager entityManager;
    private final GameSnapshotMapper snapshots;
    private final GameWinnerService winners;

    @Autowired
    public GameFundingService(EntityManager entityManager, GameSnapshotMapper snapshots, GameWinnerService winners) {
        this.entityManager = entityManager;
        this.snapshots = snapshots;
        this.winners = winners;
    }

    /** Retained for focused service tests that exercise raw configured liability. */
    public GameFundingService(EntityManager entityManager, GameSnapshotMapper snapshots) {
        this.entityManager = entityManager;
        this.snapshots = snapshots;
        this.winners = null;
    }

    public FundingSummary summarize(GameSession session) {
        BigDecimal ticketSales = sum("""
                select sum(t.session.ticketPriceSnapshot)
                from Ticket t
                where t.session.id = :id
                """, session.getId());
        BigDecimal liability = snapshots.readPrizes(session.getPrizesSnapshotJson()).stream()
                .map(prize -> winners == null
                        ? prize.amount()
                        : winners.prizePool(session, prize.prizeType()))
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal costs = session.getSessionCostReserve() == null ? BigDecimal.ZERO : session.getSessionCostReserve();
        int margin = session.getMinimumHouseMarginBps() == null ? 10000 : session.getMinimumHouseMarginBps();
        BigDecimal percentageRetention = ticketSales.multiply(BigDecimal.valueOf(margin))
                .divide(BigDecimal.valueOf(10000), 2, RoundingMode.CEILING);
        BigDecimal feeFloor = session.getMinimumPlatformFeeSnapshot() == null
                ? BigDecimal.ZERO
                : session.getMinimumPlatformFeeSnapshot();
        BigDecimal retained = percentageRetention.max(feeFloor);
        BigDecimal required = liability.add(costs).add(retained);
        return new FundingSummary(ticketSales, liability, costs, retained, required,
                ticketSales.signum() > 0 && ticketSales.compareTo(required) >= 0);
    }

    public BigDecimal ticketSalesRevenue(Long sessionId) {
        return sum("""
                select sum(t.session.ticketPriceSnapshot)
                from Ticket t
                where t.session.id = :id
                """, sessionId);
    }

    private BigDecimal sum(String query, Long id) {
        BigDecimal result = entityManager.createQuery(query, BigDecimal.class).setParameter("id", id).getSingleResult();
        return result == null ? BigDecimal.ZERO : result;
    }

    public record FundingSummary(BigDecimal ticketSalesRevenue, BigDecimal prizeLiability,
            BigDecimal costReserve, BigDecimal requiredHouseRetention,
            BigDecimal totalRequired, boolean funded) { }
}
