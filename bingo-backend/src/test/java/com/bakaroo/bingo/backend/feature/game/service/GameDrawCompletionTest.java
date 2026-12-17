package com.bakaroo.bingo.backend.feature.game.service;

import com.bakaroo.bingo.backend.feature.audit.service.AuditLogService;
import com.bakaroo.bingo.backend.feature.game.config.GameProperties;
import com.bakaroo.bingo.backend.feature.game.entity.*;
import com.bakaroo.bingo.backend.feature.game.repository.*;
import com.bakaroo.bingo.backend.feature.game.websocket.GameLiveDrawService;
import com.bakaroo.bingo.backend.feature.game.websocket.GameSessionStateChangedEvent;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

class GameDrawCompletionTest {
    GameSessionRepository sessions = mock(GameSessionRepository.class);
    DrawEventRepository draws = mock(DrawEventRepository.class);
    GameWinnerService winners = mock(GameWinnerService.class);
    GameSession game = new GameSession();
    ApplicationEventPublisher events = mock(ApplicationEventPublisher.class);
    Instant now = Instant.parse("2026-11-12T05:00:00Z");
    GameLiveDrawService service;
    @BeforeEach void setup() {
        org.springframework.test.util.ReflectionTestUtils.setField(game,"id",42L); game.setState(GameSessionState.DRAWING);
        com.bakaroo.bingo.backend.feature.game.entity.BingoRoom room =
                new com.bakaroo.bingo.backend.feature.game.entity.BingoRoom();
        room.setName("Test room");
        game.setRoom(room);
        game.setSessionName("Test game");
        game.setStartedAt(now.minusSeconds(60));
        game.setPatternsSnapshotJson("[\"LINE\"]");
        when(sessions.findByIdForUpdate(42L)).thenReturn(Optional.of(game));
        when(draws.findTopBySessionIdOrderBySequenceNoDesc(42L)).thenReturn(Optional.empty());
        when(draws.findBySessionIdOrderBySequenceNoAsc(42L)).thenReturn(List.of());
        when(draws.save(any(DrawEvent.class))).thenAnswer(i -> i.getArgument(0));
        when(winners.winners(anyLong(), any(), anyBoolean())).thenReturn(new GameWinnerService.Winners(0,List.of()));
        var manager = mock(PlatformTransactionManager.class);
        when(manager.getTransaction(any())).thenReturn(new SimpleTransactionStatus());
        var properties = mock(GameProperties.class);
        when(properties.drawInterval()).thenReturn(Duration.ofSeconds(10));
        service = new GameLiveDrawService(sessions, draws, properties,
                events, mock(AuditLogService.class), manager,
                winners, new GameSnapshotMapper(new ObjectMapper()), mock(RoomSessionCadenceService.class),
                mock(com.bakaroo.bingo.backend.feature.notification.service.NotificationEventService.class));
    }
    @Test void lineOnlyClosesOnWinningCallAndDoesNotDrawAgain() {
        when(winners.winners(42L,BingoPatternType.LINE, false)).thenReturn(
            new GameWinnerService.Winners(0,List.of()), new GameWinnerService.Winners(1,List.of(10L,11L)));
        assertTrue(service.advanceSessionDrawIfDue(42L,now).isPresent());
        assertEquals(GameSessionState.CLOSED,game.getState()); assertEquals(now,game.getEndedAt());
        assertTrue(service.advanceSessionDrawIfDue(42L,now.plusSeconds(10)).isEmpty());
        verify(draws,times(1)).save(any());
    }
    @Test void lineAndFullHouseContinueUntilBothAreComplete() {
        game.setPatternsSnapshotJson("[\"LINE\",\"FULL_HOUSE\"]");
        when(winners.winners(42L,BingoPatternType.LINE, false)).thenReturn(new GameWinnerService.Winners(1,List.of(10L)));
        assertTrue(service.advanceSessionDrawIfDue(42L,now).isPresent());
        assertEquals(GameSessionState.DRAWING,game.getState()); assertNull(game.getEndedAt());
    }
    @Test void restartedSchedulerClosesCompletedGameWithoutExtraCall() {
        when(winners.winners(42L,BingoPatternType.LINE, false)).thenReturn(new GameWinnerService.Winners(20,List.of(10L)));
        assertTrue(service.advanceSessionDrawIfDue(42L,now).isEmpty());
        assertEquals(GameSessionState.CLOSED,game.getState()); verify(draws,never()).save(any());
    }
    @Test void noWinnerKeepsDrawing() {
        assertTrue(service.advanceSessionDrawIfDue(42L,now).isPresent());
        assertEquals(GameSessionState.DRAWING,game.getState());
    }

    @Test void firstDrawPublishesTheDrawingStateChange() {
        game.setState(GameSessionState.STARTED);
        assertTrue(service.advanceSessionDrawIfDue(42L,now).isPresent());
        verify(events).publishEvent(new GameSessionStateChangedEvent(42L, GameSessionState.DRAWING));
    }

    @Test void completionPublishesTheClosedStateChange() {
        when(winners.winners(42L, BingoPatternType.LINE, false)).thenReturn(
                new GameWinnerService.Winners(1, List.of(10L)));
        assertTrue(service.advanceSessionDrawIfDue(42L,now).isEmpty());
        verify(events).publishEvent(new GameSessionStateChangedEvent(42L, GameSessionState.CLOSED));
    }

    @Test void drawsEveryTenSecondsAndWaitsTwentySecondsAfterEveryTenthDraw() {
        game.setStartedAt(now);
        List<DrawEvent> savedDraws = new ArrayList<>();
        when(draws.findTopBySessionIdOrderBySequenceNoDesc(42L))
                .thenAnswer(invocation -> savedDraws.isEmpty()
                        ? Optional.empty()
                        : Optional.of(savedDraws.getLast()));
        when(draws.countBySessionId(42L)).thenAnswer(invocation -> (long) savedDraws.size());
        when(draws.save(any(DrawEvent.class))).thenAnswer(invocation -> {
            DrawEvent draw = invocation.getArgument(0);
            savedDraws.add(draw);
            return draw;
        });

        Instant dueAt = now.plusSeconds(10);
        for (int sequenceNo = 1; sequenceNo <= 10; sequenceNo++) {
            assertTrue(service.advanceSessionDrawIfDue(42L, dueAt).isPresent());
            dueAt = dueAt.plusSeconds(10);
        }

        assertTrue(service.advanceSessionDrawIfDue(42L, dueAt.minusSeconds(1)).isEmpty());
        assertTrue(service.advanceSessionDrawIfDue(42L, dueAt).isEmpty());
        var eleventhDraw = service.advanceSessionDrawIfDue(42L, dueAt.plusSeconds(10));
        assertTrue(eleventhDraw.isPresent());
        assertEquals(11, savedDraws.getLast().getSequenceNo());

        assertTrue(service.advanceSessionDrawIfDue(
                42L, savedDraws.getLast().getDrawnAt().plusSeconds(10)).isPresent());
        assertEquals(12, savedDraws.getLast().getSequenceNo());
    }
}
