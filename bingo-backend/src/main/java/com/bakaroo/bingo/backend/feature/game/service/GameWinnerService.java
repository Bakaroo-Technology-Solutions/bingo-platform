package com.bakaroo.bingo.backend.feature.game.service;

import com.bakaroo.bingo.backend.common.exception.ConflictException;
import com.bakaroo.bingo.backend.feature.game.entity.*;
import com.bakaroo.bingo.backend.feature.game.repository.*;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.*;
import org.springframework.stereotype.Service;

/** Winner eligibility and cent allocation depend on cards and calls, never claim/review order. */
@Service
public class GameWinnerService {
    private final TicketRepository tickets;
    private final DrawEventRepository draws;
    private final GameSnapshotMapper snapshots;
    private final GameSessionRepository sessions;
    private final BingoPatternEvaluator evaluator = new BingoPatternEvaluator();

    public GameWinnerService(TicketRepository tickets, DrawEventRepository draws, GameSnapshotMapper snapshots,
            GameSessionRepository sessions) {
        this.tickets = tickets;
        this.draws = draws;
        this.snapshots = snapshots;
        this.sessions = sessions;
    }

    public Winners winners(Long sessionId, BingoPatternType pattern) {
        return winners(sessionId, pattern, true);
    }

    public Winners winners(Long sessionId, BingoPatternType pattern, boolean allowMultipleWinners) {
        boolean preserveLegacyBigZ = pattern == BingoPatternType.BIG_Z && sessions.isClosedOrSettled(sessionId);
        return evaluate(sessionId, List.of(pattern), allowMultipleWinners, preserveLegacyBigZ).winners().get(pattern);
    }

    /** Evaluate configured patterns from one ticket/draw snapshot. Each pattern keeps its earliest sequence. */
    public Evaluation evaluate(Long sessionId, Collection<BingoPatternType> patterns,
            boolean allowMultipleWinners, boolean preserveLegacyBigZ) {
        List<Ticket> sold = tickets.findBySessionIdOrderByIdAsc(sessionId);
        Map<Long, Ticket> ticketById = new LinkedHashMap<>();
        Map<Long, BingoCard> cards = new LinkedHashMap<>();
        for (Ticket ticket : sold) {
            ticketById.put(ticket.getId(), ticket);
            cards.put(ticket.getId(), new BingoCard(snapshots.readGrid(ticket.getGridJson())));
        }
        List<DrawEvent> history = draws.findBySessionIdOrderBySequenceNoAsc(sessionId);
        Set<Integer> called = new HashSet<>();
        List<Integer> calledNumbers = history.stream().map(DrawEvent::getNumberDrawn).toList();
        Map<BingoPatternType, Winners> found = new EnumMap<>(BingoPatternType.class);
        for (DrawEvent draw : history) {
            int number = draw.getNumberDrawn();
            called.add(number);
            for (BingoPatternType pattern : patterns) {
                if (found.containsKey(pattern)) continue;
                List<Long> matching = new ArrayList<>();
                for (Map.Entry<Long, BingoCard> card : cards.entrySet()) {
                    boolean match = pattern == BingoPatternType.BIG_Z && preserveLegacyBigZ
                            ? evaluator.matchesLegacyBigZ(card.getValue(), called)
                            : evaluator.matches(card.getValue(), called, pattern);
                    if (match) matching.add(card.getKey());
                }
                if (!matching.isEmpty()) {
                    found.put(pattern, new Winners(draw.getSequenceNo(),
                            allowMultipleWinners ? List.copyOf(matching) : List.of(matching.get(0))));
                }
            }
            if (found.size() == patterns.size()) break;
        }
        for (BingoPatternType pattern : patterns) found.putIfAbsent(pattern, new Winners(0, List.of()));
        return new Evaluation(Map.copyOf(found), Map.copyOf(ticketById), Map.copyOf(cards), List.copyOf(calledNumbers),
                history.isEmpty() ? 0 : history.get(history.size() - 1).getSequenceNo(),
                preserveLegacyBigZ);
    }

    public BigDecimal share(WinClaim claim) {
        Winners result = winners(claim.getSession().getId(), claim.getClaimedPattern(),
                claim.getSession().isAllowMultipleWinnersPerPrize());
        int index = result.ticketIds().indexOf(claim.getTicket().getId());
        if (index < 0 || claim.getDrawSequenceSnapshot() < result.sequence()) {
            throw new ConflictException("NOT_EARLIEST_WINNER", "Only tickets completing this pattern on its earliest call qualify");
        }
        BigDecimal pool = snapshots.readPrizes(claim.getSession().getPrizesSnapshotJson()).stream()
                .filter(prize -> prize.prizeType() == claim.getClaimedPattern()).findFirst()
                .orElseThrow(() -> new ConflictException("PRIZE_NOT_CONFIGURED", "Prize is not configured")).amount();
        return split(pool, result.ticketIds().size(), index);
    }

    public static BigDecimal split(BigDecimal pool, int winners, int index) {
        if (winners < 1 || index < 0 || index >= winners) throw new IllegalArgumentException("Invalid winner index");
        BigInteger[] parts = pool.movePointRight(2).toBigIntegerExact().divideAndRemainder(BigInteger.valueOf(winners));
        // Stable ascending ticket IDs receive leftover cents; all shares sum exactly to the pool.
        return new BigDecimal(parts[0].add(BigInteger.valueOf(index < parts[1].intValueExact() ? 1 : 0)), 2);
    }

    public record Winners(int sequence, List<Long> ticketIds) { }
    public record Evaluation(Map<BingoPatternType, Winners> winners, Map<Long, Ticket> tickets,
            Map<Long, BingoCard> cards,
            List<Integer> calledNumbers, int drawSequence, boolean preserveLegacyBigZ) { }
}
