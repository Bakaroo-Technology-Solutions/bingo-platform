package com.bakaroo.bingo.backend.feature.game.service;

import com.bakaroo.bingo.backend.common.exception.ConflictException;
import com.bakaroo.bingo.backend.feature.game.entity.*;
import com.bakaroo.bingo.backend.feature.game.repository.*;
import com.bakaroo.bingo.backend.common.money.MoneyValues;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.math.RoundingMode;
import java.util.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

/** Pattern completion is measured from cards and calls; an accepted player claim selects the prize's ball call. */
@Service
public class GameWinnerService {
    private final TicketRepository tickets;
    private final DrawEventRepository draws;
    private final GameSnapshotMapper snapshots;
    private final GameSessionRepository sessions;
    private final WinClaimRepository claims;
    private final BingoPatternEvaluator evaluator = new BingoPatternEvaluator();

    @Autowired
    public GameWinnerService(TicketRepository tickets, DrawEventRepository draws, GameSnapshotMapper snapshots,
            GameSessionRepository sessions, WinClaimRepository claims) {
        this.tickets = tickets;
        this.draws = draws;
        this.snapshots = snapshots;
        this.sessions = sessions;
        this.claims = claims;
    }

    public GameWinnerService(TicketRepository tickets, DrawEventRepository draws, GameSnapshotMapper snapshots,
            GameSessionRepository sessions) {
        this(tickets, draws, snapshots, sessions, null);
    }

    public Winners winners(Long sessionId, BingoPatternType pattern) {
        return winners(sessionId, pattern, true);
    }

    public Winners winners(Long sessionId, BingoPatternType pattern, boolean allowMultipleWinners) {
        WinClaim acceptedClaim = firstAcceptedPlayerClaim(sessionId, pattern);
        if (acceptedClaim != null) {
            int sequence = acceptedClaim.getWinningDrawSequence() == null
                    ? winningSequence(acceptedClaim.getTicket(), pattern)
                    : acceptedClaim.getWinningDrawSequence();
            List<Long> ticketIds = allowMultipleWinners
                    ? ticketsCompletedOnSequence(sessionId, pattern, sequence)
                    : List.of(acceptedClaim.getTicket().getId());
            return new Winners(sequence, ticketIds);
        }
        boolean preserveLegacyBigZ = pattern == BingoPatternType.BIG_Z && sessions.isClosedOrSettled(sessionId);
        return evaluate(sessionId, List.of(pattern), allowMultipleWinners, preserveLegacyBigZ).winners().get(pattern);
    }

    private WinClaim firstAcceptedPlayerClaim(Long sessionId, BingoPatternType pattern) {
        if (claims == null) return null;
        return claims.findBySessionIdOrderByCreatedAtDesc(sessionId).stream()
                .filter(WinClaim::isPlayerInitiated)
                .filter(WinClaim::isServerValidationPassed)
                .filter(claim -> claim.getClaimedPattern() == pattern)
                .filter(claim -> claim.getStatus() == WinClaimStatus.PENDING_REVIEW
                        || claim.getStatus() == WinClaimStatus.APPROVED)
                .min(Comparator.comparing(WinClaim::getCreatedAt,
                        Comparator.nullsLast(Comparator.naturalOrder()))
                        .thenComparing(WinClaim::getId, Comparator.nullsLast(Comparator.naturalOrder())))
                .orElse(null);
    }

    /** Returns all non-disqualified tickets that completed a pattern on one exact ball call. */
    public List<Long> ticketsCompletedOnSequence(Long sessionId, BingoPatternType pattern, int sequence) {
        if (sequence <= 0) return List.of();
        boolean preserveLegacyBigZ = pattern == BingoPatternType.BIG_Z && sessions.isClosedOrSettled(sessionId);
        Set<Long> disqualified = disqualifiedTicketIds(sessionId);
        List<Ticket> sold = tickets.findBySessionIdOrderByIdAsc(sessionId);
        List<DrawEvent> history = draws.findBySessionIdOrderBySequenceNoAsc(sessionId);
        Set<Integer> called = new HashSet<>();
        for (DrawEvent draw : history) {
            called.add(draw.getNumberDrawn());
            if (draw.getSequenceNo() != sequence) continue;
            List<Long> completed = new ArrayList<>();
            for (Ticket ticket : sold) {
                if (disqualified.contains(ticket.getId())) continue;
                BingoCard card = new BingoCard(snapshots.readGrid(ticket.getGridJson()));
                boolean matches = preserveLegacyBigZ
                        ? evaluator.matchesLegacyBigZ(card, called)
                        : evaluator.matches(card, called, pattern);
                if (matches) completed.add(ticket.getId());
            }
            return List.copyOf(completed);
        }
        return List.of();
    }

    /** Evaluate configured patterns from one ticket/draw snapshot. Each pattern keeps its earliest sequence. */
    public Evaluation evaluate(Long sessionId, Collection<BingoPatternType> patterns,
            boolean allowMultipleWinners, boolean preserveLegacyBigZ) {
        List<Ticket> sold = tickets.findBySessionIdOrderByIdAsc(sessionId);
        Set<Long> disqualified = disqualifiedTicketIds(sessionId);
        Map<Long, Ticket> ticketById = new LinkedHashMap<>();
        Map<Long, BingoCard> cards = new LinkedHashMap<>();
        for (Ticket ticket : sold) {
            if (disqualified.contains(ticket.getId())) continue;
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

    /** Compatibility name for the current winner group. A winner group is always
     * determined by the earliest ball call that completes the configured pattern.
     */
    public Winners eligibleWinners(Long sessionId, BingoPatternType pattern, boolean allowMultipleWinners) {
        return winners(sessionId, pattern, allowMultipleWinners);
    }

    private Set<Long> disqualifiedTicketIds(Long sessionId) {
        if (claims == null) return Set.of();
        return claims.findBySessionIdOrderByCreatedAtDesc(sessionId).stream()
                .filter(WinClaim::isPlayerInitiated)
                .filter(claim -> claim.getStatus() == WinClaimStatus.DISQUALIFIED
                        || (claim.getStatus() == WinClaimStatus.FAILED_SERVER_VALIDATION
                                && "CLAIM_DOES_NOT_MATCH_DRAWN_NUMBERS".equals(claim.getServerValidationCode())))
                .map(claim -> claim.getTicket().getId())
                .collect(java.util.stream.Collectors.toUnmodifiableSet());
    }

    public Winners eligibleWinners(Long sessionId, BingoPatternType pattern) {
        return eligibleWinners(sessionId, pattern, true);
    }

    /** Returns the ball call on which this specific ticket first completed a pattern. */
    public int winningSequence(Ticket ticket, BingoPatternType pattern) {
        boolean preserveLegacyBigZ = pattern == BingoPatternType.BIG_Z
                && sessions.isClosedOrSettled(ticket.getSession().getId());
        BingoCard card = new BingoCard(snapshots.readGrid(ticket.getGridJson()));
        Set<Integer> called = new HashSet<>();
        for (DrawEvent draw : draws.findBySessionIdOrderBySequenceNoAsc(ticket.getSession().getId())) {
            called.add(draw.getNumberDrawn());
            boolean matches = preserveLegacyBigZ
                    ? evaluator.matchesLegacyBigZ(card, called)
                    : evaluator.matches(card, called, pattern);
            if (matches) return draw.getSequenceNo();
        }
        return 0;
    }

    public BigDecimal share(WinClaim claim) {
        BigDecimal pool = prizePool(claim.getSession(), claim.getClaimedPattern());
        List<WinClaim> sameWindowClaims = claims == null ? new ArrayList<>(List.of(claim)) : claims
                .findBySessionIdOrderByCreatedAtDesc(claim.getSession().getId()).stream()
                .filter(existing -> existing.isServerValidationPassed())
                .filter(existing -> existing.getClaimedPattern() == claim.getClaimedPattern())
                .filter(existing -> Objects.equals(
                        claimWinningSequence(existing), claimWinningSequence(claim)))
                // A staff rejection does not change the tie that was submitted in
                // the closed ball window or increase another claimant's share.
                .filter(existing -> existing.getStatus() == WinClaimStatus.PENDING_REVIEW
                        || existing.getStatus() == WinClaimStatus.APPROVED
                        || existing.getStatus() == WinClaimStatus.REJECTED)
                .toList();
        List<Long> sameWindowTicketIds = sameWindowClaims.stream()
                .map(existing -> existing.getTicket().getId())
                .distinct()
                .sorted()
                .toList();
        if (!sameWindowTicketIds.contains(claim.getTicket().getId())) {
            throw new ConflictException("CLAIM_NOT_IN_WINDOW", "The validated claim is not in its claim window");
        }
        BigInteger[] parts = pool.movePointRight(2).toBigIntegerExact()
                .divideAndRemainder(BigInteger.valueOf(sameWindowTicketIds.size()));
        int tieIndex = sameWindowTicketIds.indexOf(claim.getTicket().getId());
        return new BigDecimal(parts[0].add(BigInteger.valueOf(tieIndex < parts[1].intValueExact() ? 1 : 0)), 2);
    }

    /** Resolves the actual prize pool from the tickets sold for this session. */
    public BigDecimal prizePool(GameSession session, BingoPatternType pattern) {
        BigDecimal configuredAmount = snapshots.readPrizes(session.getPrizesSnapshotJson()).stream()
                .filter(prize -> prize.prizeType() == pattern).findFirst()
                .orElseThrow(() -> new ConflictException("PRIZE_NOT_CONFIGURED", "Prize is not configured"))
                .amount();
        long soldTickets = tickets.countBySessionId(session.getId());
        if (session.getRoom() != null && session.getRoom().isPrivateRoom()) {
            // Private-game configuration begins with a placeholder prize. The
            // actual pool is derived from frozen ticket sales and payout policy.
            if (session.getMinimumPlatformFeeSnapshot() != null
                    && session.getTicketPriceSnapshot() != null
                    && session.getPrizePercentageSnapshot() != null) {
                long potentialWinners = session.isAllowMultipleWinnersPerPrize() ? soldTickets : 1;
                BigDecimal ticketSales = session.getTicketPriceSnapshot()
                        .multiply(BigDecimal.valueOf(soldTickets));
                int marginBps = session.getMinimumHouseMarginBps() == null
                        ? 10000
                        : session.getMinimumHouseMarginBps();
                BigDecimal costs = session.getSessionCostReserve() == null
                        ? BigDecimal.ZERO
                        : session.getSessionCostReserve();
                return PrivateGamePayoutCalculator.calculate(
                        ticketSales,
                        session.getPrizePercentageSnapshot(),
                        session.getMinimumPlatformFeeSnapshot(),
                        marginBps,
                        costs,
                        potentialWinners);
            }
            return MoneyValues.money(configuredAmount);
        }
        int capacity = session.getSessionCapacitySnapshot();
        if (capacity <= 0 && session.getRoom() != null) {
            capacity = session.getRoom().getSessionCapacity();
        }
        if (capacity <= 0) return MoneyValues.money(configuredAmount);
        soldTickets = Math.min(soldTickets, capacity);
        return MoneyValues.money(configuredAmount.multiply(BigDecimal.valueOf(soldTickets))
                .divide(BigDecimal.valueOf(capacity), 2, RoundingMode.HALF_UP));
    }

    private int claimWinningSequence(WinClaim claim) {
        return claim.getWinningDrawSequence() == null
                ? winningSequence(claim.getTicket(), claim.getClaimedPattern())
                : claim.getWinningDrawSequence();
    }

    public record Winners(int sequence, List<Long> ticketIds) { }
    public record Evaluation(Map<BingoPatternType, Winners> winners, Map<Long, Ticket> tickets,
            Map<Long, BingoCard> cards,
            List<Integer> calledNumbers, int drawSequence, boolean preserveLegacyBigZ) { }
}
