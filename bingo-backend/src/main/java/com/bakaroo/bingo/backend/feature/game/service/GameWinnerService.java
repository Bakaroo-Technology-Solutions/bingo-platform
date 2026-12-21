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
        List<Ticket> sold = tickets.findBySessionIdOrderByIdAsc(sessionId);
        Map<Long, BingoCard> cards = new LinkedHashMap<>();
        for (Ticket ticket : sold) cards.put(ticket.getId(), new BingoCard(snapshots.readGrid(ticket.getGridJson())));
        Set<Integer> called = new HashSet<>();
        for (DrawEvent draw : draws.findBySessionIdOrderBySequenceNoAsc(sessionId)) {
            called.add(draw.getNumberDrawn());
            List<Long> matching = cards.entrySet().stream()
                    .filter(entry -> preserveLegacyBigZ
                            ? evaluator.matchesLegacyBigZ(entry.getValue(), called)
                            : evaluator.matches(entry.getValue(), called, pattern))
                    .map(Map.Entry::getKey)
                    .toList();
            if (!matching.isEmpty()) {
                return new Winners(draw.getSequenceNo(),
                        allowMultipleWinners ? matching : List.of(matching.getFirst()));
            }
        }
        return new Winners(0, List.of());
    }

    /** Keeps each player's first eligible ticket active while later numbers are drawn. */
    public Winners eligibleWinners(Long sessionId, BingoPatternType pattern, boolean allowMultipleWinners) {
        boolean preserveLegacyBigZ = pattern == BingoPatternType.BIG_Z && sessions.isClosedOrSettled(sessionId);
        List<Ticket> sold = tickets.findBySessionIdOrderByIdAsc(sessionId);
        Map<Long, BingoCard> cards = new LinkedHashMap<>();
        for (Ticket ticket : sold) cards.put(ticket.getId(), new BingoCard(snapshots.readGrid(ticket.getGridJson())));
        Set<Integer> called = new HashSet<>();
        LinkedHashSet<Long> eligible = new LinkedHashSet<>();
        int firstWinningSequence = 0;
        for (DrawEvent draw : draws.findBySessionIdOrderBySequenceNoAsc(sessionId)) {
            called.add(draw.getNumberDrawn());
            for (Map.Entry<Long, BingoCard> entry : cards.entrySet()) {
                boolean matches = preserveLegacyBigZ
                        ? evaluator.matchesLegacyBigZ(entry.getValue(), called)
                        : evaluator.matches(entry.getValue(), called, pattern);
                if (matches) {
                    if (firstWinningSequence == 0) firstWinningSequence = draw.getSequenceNo();
                    eligible.add(entry.getKey());
                }
            }
        }
        return new Winners(firstWinningSequence, List.copyOf(eligible));
    }

    public Winners eligibleWinners(Long sessionId, BingoPatternType pattern) {
        return eligibleWinners(sessionId, pattern, true);
    }

    public BigDecimal share(WinClaim claim) {
        BigDecimal pool = snapshots.readPrizes(claim.getSession().getPrizesSnapshotJson()).stream()
                .filter(prize -> prize.prizeType() == claim.getClaimedPattern()).findFirst()
                .orElseThrow(() -> new ConflictException("PRIZE_NOT_CONFIGURED", "Prize is not configured")).amount();
        List<WinClaim> sameWindowClaims = claims == null ? new ArrayList<>(List.of(claim)) : claims
                .findBySessionIdOrderByCreatedAtDesc(claim.getSession().getId()).stream()
                .filter(existing -> existing.isServerValidationPassed())
                .filter(existing -> existing.getClaimedPattern() == claim.getClaimedPattern())
                .filter(existing -> existing.getDrawSequenceSnapshot() == claim.getDrawSequenceSnapshot())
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

    public record Winners(int sequence, List<Long> ticketIds) { }
}
