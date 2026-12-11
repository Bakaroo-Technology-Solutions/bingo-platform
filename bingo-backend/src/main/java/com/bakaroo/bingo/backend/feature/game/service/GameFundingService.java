package com.bakaroo.bingo.backend.feature.game.service;

import com.bakaroo.bingo.backend.feature.game.entity.GameSession;
import com.bakaroo.bingo.backend.feature.game.model.BingoPrizeConfig;
import jakarta.persistence.EntityManager;
import java.math.BigDecimal;
import java.math.RoundingMode;
import org.springframework.stereotype.Service;

/** A session's wallet sales are frozen by its session lock at start. */
@Service
public class GameFundingService {
    private final EntityManager entityManager;
    private final GameSnapshotMapper snapshots;

    public GameFundingService(EntityManager entityManager, GameSnapshotMapper snapshots) {
        this.entityManager = entityManager;
        this.snapshots = snapshots;
    }

    public FundingSummary summarize(GameSession session) {
        BigDecimal walletSales = sum("""
                select sum(w.transferableBalanceBefore - w.transferableBalanceAfter)
                from WalletTransaction w, Ticket t
                where t.session.id = :id and w.operationId = t.operationId
                  and w.referenceType = 'BINGO_TICKET' and w.referenceId = t.id
                  and w.transactionType = com.bakaroo.bingo.backend.feature.wallet.entity.WalletTransactionType.TICKET_PURCHASE_DEBIT
                  and w.currency = t.session.currencySnapshot
                """, session.getId());
        BigDecimal grossTicketSales = sum("""
                select sum(t.session.ticketPriceSnapshot)
                from Ticket t
                where t.session.id = :id
                """, session.getId());
        BigDecimal revenue = walletSales;
        BigDecimal liability = snapshots.readPrizes(session.getPrizesSnapshotJson()).stream()
                .map(BingoPrizeConfig::amount).reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal costs = session.getSessionCostReserve() == null ? BigDecimal.ZERO : session.getSessionCostReserve();
        int margin = session.getMinimumHouseMarginBps() == null ? 10000 : session.getMinimumHouseMarginBps();
        BigDecimal retained = grossTicketSales.multiply(BigDecimal.valueOf(margin))
                .divide(BigDecimal.valueOf(10000), 2, RoundingMode.CEILING);
        BigDecimal required = liability.add(costs).add(retained);
        return new FundingSummary(revenue, liability, costs, retained, required,
                revenue.signum() > 0 && revenue.compareTo(required) >= 0);
    }

    private BigDecimal sum(String query, Long id) {
        BigDecimal result = entityManager.createQuery(query, BigDecimal.class).setParameter("id", id).getSingleResult();
        return result == null ? BigDecimal.ZERO : result;
    }

    public record FundingSummary(BigDecimal cashBackedRevenue, BigDecimal prizeLiability,
            BigDecimal costReserve, BigDecimal requiredHouseRetention,
            BigDecimal totalRequired, boolean funded) { }
}
