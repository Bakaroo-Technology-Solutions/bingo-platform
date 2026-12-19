package com.bakaroo.bingo.backend.feature.admin.service;

import com.bakaroo.bingo.backend.feature.game.entity.BingoRoom;
import com.bakaroo.bingo.backend.feature.game.entity.GameSession;
import com.bakaroo.bingo.backend.feature.game.entity.GameSessionState;
import com.bakaroo.bingo.backend.feature.game.repository.DrawEventRepository;
import com.bakaroo.bingo.backend.feature.game.repository.GameSessionRepository;
import com.bakaroo.bingo.backend.feature.game.repository.TicketRepository;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Pageable;
import org.springframework.test.util.ReflectionTestUtils;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class DashboardGameOperationsServiceTest {
    @Mock GameSessionRepository sessions;
    @Mock TicketRepository tickets;
    @Mock DrawEventRepository draws;
    @InjectMocks DashboardGameOperationsService service;

    @Test
    void usesAddisBusinessDayAndActualLifecycleStatesWithBoundedPreviews() {
        Instant now = Instant.parse("2026-12-15T21:30:00Z"); // 00:30 on December 16 in Addis Ababa
        GameSession live = session(1L, GameSessionState.DRAWING, now.minusSeconds(3600));
        live.setStartedAt(now.minusSeconds(1200));
        GameSession upcoming = session(2L, GameSessionState.OPEN, now.plusSeconds(3600));
        upcoming.setTicketSalesCloseOnSessionStart(true);
        when(sessions.findDashboardLiveSessions(any(), any())).thenReturn(List.of(live));
        when(sessions.findDashboardUpcomingSessions(any(), eq(now), any())).thenReturn(List.of(upcoming));
        when(tickets.countBySessionIds(List.of(1L, 2L))).thenReturn(List.<Object[]>of(new Object[] {1L, 24L}, new Object[] {2L, 5L}));
        when(draws.countBySessionIds(List.of(1L, 2L))).thenReturn(List.<Object[]>of(new Object[] {1L, 8L}));
        when(sessions.countByStateIn(List.of(GameSessionState.STARTED, GameSessionState.DRAWING))).thenReturn(1L);
        when(sessions.countByStateInAndScheduledStartAtGreaterThan(any(), eq(now))).thenReturn(1L);
        when(sessions.countByState(GameSessionState.CLOSED)).thenReturn(3L);
        when(sessions.countSessionsWithOpenTicketSales(now)).thenReturn(1L);
        when(sessions.countByStateInAndEndedAtGreaterThanEqualAndEndedAtLessThan(any(), any(), any())).thenReturn(2L);
        when(tickets.countByPurchasedAtGreaterThanEqualAndPurchasedAtLessThan(any(), any())).thenReturn(45L);

        var result = service.at(now);

        Instant from = Instant.parse("2026-12-15T21:00:00Z");
        Instant to = Instant.parse("2026-12-16T21:00:00Z");
        assertEquals("Africa/Addis_Ababa", result.businessTimezone());
        assertEquals(1L, result.activeSessions());
        assertEquals(3L, result.sessionsAwaitingSettlement());
        assertEquals(45L, result.ticketsSoldToday());
        assertEquals(GameSessionState.DRAWING, result.liveSessions().getFirst().state());
        assertEquals(24L, result.liveSessions().getFirst().ticketCount());
        assertEquals(8L, result.liveSessions().getFirst().drawCount());
        assertEquals("OPEN", result.upcomingSessionList().getFirst().ticketSalesStatus());
        verify(sessions).countByStateInAndEndedAtGreaterThanEqualAndEndedAtLessThan(
                List.of(GameSessionState.CLOSED, GameSessionState.SETTLED), from, to);
        verify(sessions).countByStateInAndEndedAtGreaterThanEqualAndEndedAtLessThan(
                List.of(GameSessionState.CANCELLED), from, to);
        verify(tickets).countByPurchasedAtGreaterThanEqualAndPurchasedAtLessThan(from, to);
        verify(sessions).findDashboardLiveSessions(
                eq(List.of(GameSessionState.STARTED, GameSessionState.DRAWING)), any());
        verify(sessions).findDashboardUpcomingSessions(
                eq(List.of(GameSessionState.DRAFT, GameSessionState.OPEN)), eq(now), any());
        verify(sessions).findDashboardLiveSessions(any(), org.mockito.ArgumentMatchers.argThat((Pageable p) -> p.getPageSize() == 5));
    }

    @Test
    void preservesLifecycleStateInsteadOfInferringItFromScheduledStartTime() {
        Instant now = Instant.parse("2026-12-16T12:00:00Z");
        GameSession active = session(1L, GameSessionState.STARTED, now.plusSeconds(1800));
        GameSession draft = session(2L, GameSessionState.DRAFT, now.plusSeconds(3600));
        when(sessions.findDashboardLiveSessions(any(), any())).thenReturn(List.of(active));
        when(sessions.findDashboardUpcomingSessions(any(), eq(now), any())).thenReturn(List.of(draft));
        when(tickets.countBySessionIds(List.of(1L, 2L))).thenReturn(List.of());
        when(draws.countBySessionIds(List.of(1L, 2L))).thenReturn(List.of());

        var result = service.at(now);

        assertEquals(GameSessionState.STARTED, result.liveSessions().getFirst().state());
        assertEquals("CLOSED", result.liveSessions().getFirst().ticketSalesStatus());
        assertEquals(GameSessionState.DRAFT, result.upcomingSessionList().getFirst().state());
        assertEquals("NOT_OPEN", result.upcomingSessionList().getFirst().ticketSalesStatus());
    }

    @Test
    void reportsSoldOutWithoutOpeningSalesAfterCapacityIsReached() {
        Instant now = Instant.parse("2026-12-16T12:00:00Z");
        GameSession upcoming = session(2L, GameSessionState.OPEN, now.plusSeconds(3600));
        when(sessions.findDashboardLiveSessions(any(), any())).thenReturn(List.of());
        when(sessions.findDashboardUpcomingSessions(any(), eq(now), any())).thenReturn(List.of(upcoming));
        when(tickets.countBySessionIds(List.of(2L))).thenReturn(List.<Object[]>of(new Object[] {2L, 100L}));
        when(draws.countBySessionIds(List.of(2L))).thenReturn(List.of());

        assertEquals("SOLD_OUT", service.at(now).upcomingSessionList().getFirst().ticketSalesStatus());
    }

    private GameSession session(Long id, GameSessionState state, Instant scheduledStart) {
        BingoRoom room = new BingoRoom();
        room.setName("Main room");
        room.setActive(true);
        GameSession session = new GameSession();
        ReflectionTestUtils.setField(session, "id", id);
        session.setRoom(room);
        session.setSessionName("Session " + id);
        session.setState(state);
        session.setScheduledStartAt(scheduledStart);
        session.setTicketPriceSnapshot(new BigDecimal("10.00"));
        session.setCurrencySnapshot("ETB");
        session.setSessionCapacitySnapshot(100);
        return session;
    }
}
