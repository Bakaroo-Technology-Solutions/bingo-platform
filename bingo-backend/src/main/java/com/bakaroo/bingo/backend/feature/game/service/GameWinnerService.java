package com.bakaroo.bingo.backend.feature.game.service;

import com.bakaroo.bingo.backend.common.exception.ConflictException;
import com.bakaroo.bingo.backend.feature.game.entity.*;
import com.bakaroo.bingo.backend.feature.game.repository.*;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

/** Winner eligibility depends on cards and calls, never claim/review order. */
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
        boolean preserveLegacyBigZ = pattern == BingoPatternType.BIG_Z && sessions.isClosedOrSettled(sessionId);
        return evaluate(sessionId, List.of(pattern), allowMultipleWinners, preserveLegacyBigZ).winners().get(pattern);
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

    /**
     * Keeps each ticket that completes a pattern active as a claim candidate.
     * This is intentionally broader than a tie group: tickets can remain claimable
     * after a missed window, while winners()/evaluate() define same-ball ties.
     */
    public Winners eligibleWinners(Long sessionId, BingoPatternType pattern, boolean allowMultipleWinners) {
        boolean preserveLegacyBigZ = pattern == BingoPatternType.BIG_Z && sessions.isClosedOrSettled(sessionId);
        List<Ticket> sold = tickets.findBySessionIdOrderByIdAsc(sessionId);
        Set<Long> disqualified = disqualifiedTicketIds(sessionId);
        Map<Long, Ticket> ticketById = new LinkedHashMap<>();
        Map<Long, BingoCard> cards = new LinkedHashMap<>();
        for (Ticket ticket : sold) {
            if (disqualified.contains(ticket.getId())) continue;
            ticketById.put(ticket.getId(), ticket);
            cards.put(ticket.getId(), new BingoCard(snapshots.readGrid(ticket.getGridJson())));
        }
        Set<Integer> called = new HashSet<>();
        LinkedHashSet<Long> eligible = new LinkedHashSet<>();
        Set<Long> eligibleOwners = new HashSet<>();
        int firstWinningSequence = 0;
        for (DrawEvent draw : draws.findBySessionIdOrderBySequenceNoAsc(sessionId)) {
            called.add(draw.getNumberDrawn());
            for (Map.Entry<Long, BingoCard> entry : cards.entrySet()) {
                boolean matches = preserveLegacyBigZ
                        ? evaluator.matchesLegacyBigZ(entry.getValue(), called)
                        : evaluator.matches(entry.getValue(), called, pattern);
                if (matches) {
                    Ticket ticket = ticketById.get(entry.getKey());
                    if (firstWinningSequence == 0) {
                        firstWinningSequence = draw.getSequenceNo();
                    }
                    if (!allowMultipleWinners && !eligibleOwners.add(ticket.getOwner().getId())) continue;
                    eligible.add(entry.getKey());
                }
            }
        }
        return new Winners(firstWinningSequence, List.copyOf(eligible));
    }

    private Set<Long> disqualifiedTicketIds(Long sessionId) {
        if (claims == null) return Set.of();
        return claims.findBySessionIdOrderByCreatedAtDesc(sessionId).stream()
                .filter(WinClaim::isPlayerInitiated)
                .filter(claim -> !claim.isServerValidationPassed())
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
        BigDecimal pool = snapshots.readPrizes(claim.getSession().getPrizesSnapshotJson()).stream()
                .filter(prize -> prize.prizeType() == claim.getClaimedPattern()).findFirst()
                .orElseThrow(() -> new ConflictException("PRIZE_NOT_CONFIGURED", "Prize is not configured")).amount();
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
        if (sameWindowClaims.stream().noneMatch(existing ->
                existing.getTicket().getId().equals(claim.getTicket().getId()))) {
            throw new ConflictException("CLAIM_NOT_IN_WINDOW", "The validated claim is not in its claim window");
        }
        BigInteger[] parts = pool.movePointRight(2).toBigIntegerExact()
                .divideAndRemainder(BigInteger.valueOf(sameWindowClaims.size()));
        int tieIndex = sameWindowClaims.stream().sorted(Comparator.comparing(c -> c.getTicket().getId()))
                .map(c -> c.getTicket().getId()).toList().indexOf(claim.getTicket().getId());
        return new BigDecimal(parts[0].add(BigInteger.valueOf(tieIndex < parts[1].intValueExact() ? 1 : 0)), 2);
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
