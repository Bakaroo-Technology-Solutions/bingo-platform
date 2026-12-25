package com.bakaroo.bingo.backend.feature.game.service;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import com.bakaroo.bingo.backend.common.exception.ConflictException;
import com.bakaroo.bingo.backend.feature.game.entity.*;
import com.bakaroo.bingo.backend.feature.game.repository.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.test.util.ReflectionTestUtils;
import static org.mockito.Mockito.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class GameWinnerServiceTest {
    @Test void batchEvaluationMatchesIndependentHistoricalEvaluationsAndLoadsSnapshotOnce() {
        var tickets = mock(TicketRepository.class);
        var draws = mock(DrawEventRepository.class);
        var sessions = mock(GameSessionRepository.class);
        var mapper = new GameSnapshotMapper(new ObjectMapper());
        when(sessions.isClosedOrSettled(42L)).thenReturn(false);
        String grid = "[[1,16,31,46,61],[2,17,32,47,62],[3,18,0,48,63],[4,19,33,49,64],[5,20,34,50,65]]";
        Ticket first = mock(Ticket.class);
        Ticket tied = mock(Ticket.class);
        when(first.getId()).thenReturn(10L);
        when(tied.getId()).thenReturn(12L);
        when(first.getGridJson()).thenReturn(grid);
        when(tied.getGridJson()).thenReturn(grid);
        when(tickets.findBySessionIdOrderByIdAsc(42L)).thenReturn(List.of(first, tied));
        List<DrawEvent> history = new ArrayList<>();
        for (int number = 1; number <= 75; number++) {
            DrawEvent draw = new DrawEvent();
            draw.setSequenceNo(number);
            draw.setNumberDrawn(number);
            history.add(draw);
        }
        when(draws.findBySessionIdOrderBySequenceNoAsc(42L)).thenReturn(history);

        GameWinnerService service = new GameWinnerService(tickets, draws, mapper, sessions);
        List<BingoPatternType> patterns = List.of(BingoPatternType.LINE, BingoPatternType.TWO_LINES,
                BingoPatternType.FULL_HOUSE, BingoPatternType.FOUR_CORNERS);
        var historicalResults = new java.util.EnumMap<BingoPatternType, GameWinnerService.Winners>(BingoPatternType.class);
        for (BingoPatternType pattern : patterns) {
            historicalResults.put(pattern, fullHistoricalReference(
                    List.of(first, tied), history, mapper, pattern, true));
        }

        clearInvocations(tickets, draws);
        var optimized = service.evaluate(42L, patterns, true, false);

        assertEquals(historicalResults, optimized.winners());
        verify(tickets, times(1)).findBySessionIdOrderByIdAsc(42L);
        verify(draws, times(1)).findBySessionIdOrderBySequenceNoAsc(42L);
        assertEquals(75, optimized.drawSequence());
        assertEquals(75, optimized.calledNumbers().size());
    }

    private GameWinnerService.Winners fullHistoricalReference(List<Ticket> tickets, List<DrawEvent> history,
            GameSnapshotMapper mapper, BingoPatternType pattern, boolean allowMultipleWinners) {
        var cards = new java.util.LinkedHashMap<Long, BingoCard>();
        for (Ticket ticket : tickets) {
            cards.put(ticket.getId(), new BingoCard(mapper.readGrid(ticket.getGridJson())));
        }
        BingoPatternEvaluator evaluator = new BingoPatternEvaluator();
        var called = new java.util.HashSet<Integer>();
        for (DrawEvent draw : history) {
            called.add(draw.getNumberDrawn());
            List<Long> matching = cards.entrySet().stream()
                    .filter(entry -> evaluator.matches(entry.getValue(), called, pattern))
                    .map(java.util.Map.Entry::getKey).toList();
            if (!matching.isEmpty()) {
                return new GameWinnerService.Winners(draw.getSequenceNo(), allowMultipleWinners
                        ? matching : List.of(matching.get(0)));
            }
        }
        return new GameWinnerService.Winners(0, List.of());
    }

    @Test void laterCompletedTicketsCannotWinEvenAfterEveryNumberIsCalled() {
        var tickets = mock(TicketRepository.class);
        var draws = mock(DrawEventRepository.class);
        var mapper = new GameSnapshotMapper(new ObjectMapper());
        var sessions = mock(GameSessionRepository.class);
        when(sessions.isClosedOrSettled(42L)).thenReturn(false);
        var first = mock(Ticket.class);
        var later = mock(Ticket.class);
        var tied = mock(Ticket.class);
        when(first.getId()).thenReturn(10L);
        when(later.getId()).thenReturn(11L);
        when(tied.getId()).thenReturn(12L);
        var firstOwner = mock(com.bakaroo.bingo.backend.feature.user.entity.User.class);
        var laterOwner = mock(com.bakaroo.bingo.backend.feature.user.entity.User.class);
        var tiedOwner = mock(com.bakaroo.bingo.backend.feature.user.entity.User.class);
        when(firstOwner.getId()).thenReturn(1L);
        when(laterOwner.getId()).thenReturn(2L);
        when(tiedOwner.getId()).thenReturn(1L);
        when(first.getOwner()).thenReturn(firstOwner);
        when(later.getOwner()).thenReturn(laterOwner);
        when(tied.getOwner()).thenReturn(tiedOwner);
        var claimSession = mock(GameSession.class);
        when(claimSession.getId()).thenReturn(42L);
        when(first.getSession()).thenReturn(claimSession);
        when(later.getSession()).thenReturn(claimSession);
        when(tied.getSession()).thenReturn(claimSession);
        String grid = "[[1,16,31,46,61],[2,17,32,47,62],[3,18,0,48,63],[4,19,33,49,64],[5,20,34,50,65]]";
        when(first.getGridJson()).thenReturn(grid);
        when(tied.getGridJson()).thenReturn(grid);
        when(later.getGridJson()).thenReturn("[[6,16,31,46,61],[7,17,32,47,62],[8,18,0,48,63],[9,19,33,49,64],[10,20,34,50,65]]");
        when(tickets.findBySessionIdOrderByIdAsc(42L)).thenReturn(List.of(first,later,tied));
        var calls = new ArrayList<DrawEvent>();
        for (int n=1;n<=75;n++) {
            var d = new DrawEvent();
            d.setSequenceNo(n); d.setNumberDrawn(n); calls.add(d);
        }
        when(draws.findBySessionIdOrderBySequenceNoAsc(42L)).thenReturn(calls);
        var claims = mock(WinClaimRepository.class);
        var service = new GameWinnerService(tickets,draws,mapper,sessions,claims);
        var result = service.eligibleWinners(42L,BingoPatternType.LINE,false);
        assertEquals(5,result.sequence());
        assertEquals(List.of(10L),result.ticketIds());
        assertEquals(new GameWinnerService.Winners(5, List.of(10L, 12L)),
                service.winners(42L, BingoPatternType.LINE, true));
        var session = new GameSession();
        ReflectionTestUtils.setField(session,"id",42L);
        session.setAllowMultipleWinnersPerPrize(true);
        session.setPrizesSnapshotJson("[{\"prizeType\":\"LINE\",\"amount\":10.00,\"settlementPath\":\"PLAYER_WALLET\"}]");
        var claim = new WinClaim();
        claim.setSession(session); claim.setClaimedPattern(BingoPatternType.LINE);
        claim.setDrawSequenceSnapshot(29); claim.setWinningDrawSequence(29); claim.setTicket(first);
        WinClaim firstClaim = mock(WinClaim.class);
        when(firstClaim.isServerValidationPassed()).thenReturn(true);
        when(firstClaim.getClaimedPattern()).thenReturn(BingoPatternType.LINE);
        when(firstClaim.getDrawSequenceSnapshot()).thenReturn(29);
        when(firstClaim.getWinningDrawSequence()).thenReturn(29);
        when(firstClaim.getStatus()).thenReturn(WinClaimStatus.PENDING_REVIEW);
        when(firstClaim.getTicket()).thenReturn(first);
        WinClaim duplicateFirstClaim = mock(WinClaim.class);
        when(duplicateFirstClaim.isServerValidationPassed()).thenReturn(true);
        when(duplicateFirstClaim.getClaimedPattern()).thenReturn(BingoPatternType.LINE);
        when(duplicateFirstClaim.getWinningDrawSequence()).thenReturn(29);
        when(duplicateFirstClaim.getStatus()).thenReturn(WinClaimStatus.APPROVED);
        when(duplicateFirstClaim.getTicket()).thenReturn(first);
        WinClaim laterClaim = mock(WinClaim.class);
        when(laterClaim.isServerValidationPassed()).thenReturn(true);
        when(laterClaim.getClaimedPattern()).thenReturn(BingoPatternType.LINE);
        when(laterClaim.getDrawSequenceSnapshot()).thenReturn(29);
        when(laterClaim.getWinningDrawSequence()).thenReturn(29);
        when(laterClaim.getStatus()).thenReturn(WinClaimStatus.PENDING_REVIEW);
        when(laterClaim.getTicket()).thenReturn(later);
        when(claims.findBySessionIdOrderByCreatedAtDesc(42L))
                .thenReturn(List.of(firstClaim, duplicateFirstClaim, laterClaim));
        assertEquals(new BigDecimal("5.00"), service.share(claim));
        claim.setTicket(later);
        assertEquals(new BigDecimal("5.00"), service.share(claim));
        claim.setTicket(tied);
        assertThrows(ConflictException.class, () -> service.share(claim));
    }

    @Test void singlePrizeConfigurationStillAllowsManualTieCandidates() {
        var tickets = mock(TicketRepository.class);
        var draws = mock(DrawEventRepository.class);
        var mapper = new GameSnapshotMapper(new ObjectMapper());
        var sessions = mock(GameSessionRepository.class);
        when(sessions.isClosedOrSettled(42L)).thenReturn(false);
        Ticket first = mock(Ticket.class);
        Ticket second = mock(Ticket.class);
        when(first.getId()).thenReturn(10L);
        when(second.getId()).thenReturn(11L);
        var firstOwner = mock(com.bakaroo.bingo.backend.feature.user.entity.User.class);
        var secondOwner = mock(com.bakaroo.bingo.backend.feature.user.entity.User.class);
        when(firstOwner.getId()).thenReturn(1L);
        when(secondOwner.getId()).thenReturn(2L);
        when(first.getOwner()).thenReturn(firstOwner);
        when(second.getOwner()).thenReturn(secondOwner);
        String grid = "[[1,16,31,46,61],[2,17,32,47,62],[3,18,0,48,63],[4,19,33,49,64],[5,20,34,50,65]]";
        when(first.getGridJson()).thenReturn(grid);
        when(second.getGridJson()).thenReturn(grid);
        when(tickets.findBySessionIdOrderByIdAsc(42L)).thenReturn(List.of(first, second));
        List<DrawEvent> calls = new ArrayList<>();
        for (int number = 1; number <= 5; number++) {
            DrawEvent draw = new DrawEvent();
            draw.setSequenceNo(number);
            draw.setNumberDrawn(number);
            calls.add(draw);
        }
        when(draws.findBySessionIdOrderBySequenceNoAsc(42L)).thenReturn(calls);

        var result = new GameWinnerService(tickets, draws, mapper, sessions)
                .eligibleWinners(42L, BingoPatternType.LINE, false);
        assertEquals(List.of(10L), result.ticketIds());
    }

}
