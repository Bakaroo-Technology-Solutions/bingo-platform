package com.bakaroo.bingo.backend.feature.game.service;

import com.bakaroo.bingo.backend.feature.auth.service.BingoUserPrincipal;
import com.bakaroo.bingo.backend.feature.game.entity.*;
import com.bakaroo.bingo.backend.feature.game.repository.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.*;
import org.mockito.junit.jupiter.MockitoExtension;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class SpectatorBoardTest {
    @Mock GameSessionRepository gameSessionRepository;
    @Mock TicketRepository ticketRepository;
    @Mock GameWinnerService winners;
    @Spy ObjectMapper objectMapper = new ObjectMapper();
    @Spy @InjectMocks BingoGameService service;

    @Test
    void displaysOneSoldTicketThenSwitchesToWinningTicket() {
        BingoUserPrincipal principal = mock(BingoUserPrincipal.class);
        doReturn(null).when(service).getPlayerSession(42L, principal);
        GameSession session = new GameSession();
        session.setState(GameSessionState.DRAWING);
        session.setPatternsSnapshotJson("[\"LINE\"]");
        when(gameSessionRepository.findById(42L)).thenReturn(Optional.of(session));
        Ticket first = mock(Ticket.class);
        Ticket winner = mock(Ticket.class);
        when(first.getGridJson()).thenReturn("[[1]]");
        when(ticketRepository.findBySessionIdOrderByIdAsc(42L)).thenReturn(List.of(first, winner));
        assertEquals(List.of(List.of(1)), service.getSpectatorBoard(42L, principal).grid());
        session.setState(GameSessionState.CLOSED);
        when(first.getId()).thenReturn(1L);
        when(winner.getId()).thenReturn(2L);
        when(winner.getGridJson()).thenReturn("[[2]]");
        when(winners.winners(42L, BingoPatternType.LINE, session.isAllowMultipleWinnersPerPrize()))
                .thenReturn(new GameWinnerService.Winners(5, List.of(2L)));
        var board = service.getSpectatorBoard(42L, principal);
        assertEquals(List.of(List.of(2)), board.grid());
        assertEquals(List.of(BingoPatternType.LINE), board.winningPatterns());
        assertEquals(List.of(new BingoGameService.SpectatorWinningTicket(
                List.of(List.of(2)), List.of(BingoPatternType.LINE))), board.winningTickets());
    }

    @Test
    void displaysAllWinnersAndAggregatesTheirPatterns() {
        BingoUserPrincipal principal = mock(BingoUserPrincipal.class);
        doReturn(null).when(service).getPlayerSession(42L, principal);
        GameSession session = new GameSession();
        session.setState(GameSessionState.CLOSED);
        session.setPatternsSnapshotJson("[\"LINE\",\"FULL_HOUSE\"]");
        session.setAllowMultipleWinnersPerPrize(true);
        when(gameSessionRepository.findById(42L)).thenReturn(Optional.of(session));

        Ticket first = mock(Ticket.class);
        Ticket lineWinner = mock(Ticket.class);
        Ticket multiplePatternWinner = mock(Ticket.class);
        when(first.getId()).thenReturn(1L);
        when(lineWinner.getId()).thenReturn(2L);
        when(lineWinner.getGridJson()).thenReturn("[[2]]");
        when(multiplePatternWinner.getId()).thenReturn(3L);
        when(multiplePatternWinner.getGridJson()).thenReturn("[[3]]");
        when(ticketRepository.findBySessionIdOrderByIdAsc(42L))
                .thenReturn(List.of(first, lineWinner, multiplePatternWinner));
        when(winners.winners(42L, BingoPatternType.LINE, true))
                .thenReturn(new GameWinnerService.Winners(5, List.of(2L, 3L)));
        when(winners.winners(42L, BingoPatternType.FULL_HOUSE, true))
                .thenReturn(new GameWinnerService.Winners(6, List.of(3L)));

        var board = service.getSpectatorBoard(42L, principal);

        assertEquals(List.of(List.of(2)), board.grid());
        assertEquals(List.of(BingoPatternType.LINE), board.winningPatterns());
        assertEquals(List.of(
                new BingoGameService.SpectatorWinningTicket(
                        List.of(List.of(2)), List.of(BingoPatternType.LINE)),
                new BingoGameService.SpectatorWinningTicket(
                        List.of(List.of(3)), List.of(BingoPatternType.LINE, BingoPatternType.FULL_HOUSE))),
                board.winningTickets());
    }

    @Test
    void emptyGameHasNoSpectatorTicket() {
        BingoUserPrincipal principal = mock(BingoUserPrincipal.class);
        doReturn(null).when(service).getPlayerSession(42L, principal);
        when(gameSessionRepository.findById(42L)).thenReturn(Optional.of(new GameSession()));
        when(ticketRepository.findBySessionIdOrderByIdAsc(42L)).thenReturn(List.of());
        assertTrue(service.getSpectatorBoard(42L, principal).grid().isEmpty());
        verify(service).getPlayerSession(42L, principal);
    }
}
