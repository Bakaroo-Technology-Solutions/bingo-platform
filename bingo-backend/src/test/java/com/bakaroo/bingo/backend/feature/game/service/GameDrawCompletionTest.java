package com.bakaroo.bingo.backend.feature.game.service;

import com.bakaroo.bingo.backend.feature.audit.service.AuditLogService;
import com.bakaroo.bingo.backend.feature.game.entity.*;
import com.bakaroo.bingo.backend.feature.game.repository.*;
import com.bakaroo.bingo.backend.feature.game.websocket.GameLiveDrawService;
import com.bakaroo.bingo.backend.feature.game.websocket.GameSessionStateChangedEvent;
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
        var manager = mock(PlatformTransactionManager.class);
        when(manager.getTransaction(any())).thenReturn(new SimpleTransactionStatus());
        service = new GameLiveDrawService(sessions, draws,
                events, mock(AuditLogService.class), manager, mock(RoomSessionCadenceService.class),
                mock(com.bakaroo.bingo.backend.feature.notification.service.NotificationEventService.class));
    }
    @Test void drawingContinuesEvenAfterAWinningPatternIsComplete() {
        assertTrue(service.advanceSessionDrawIfDue(42L,now).isPresent());
        assertEquals(GameSessionState.DRAWING,game.getState()); assertNull(game.getEndedAt());
        assertTrue(service.advanceSessionDrawIfDue(42L,now.plusSeconds(10)).isPresent());
        verify(draws,times(2)).save(any());
    }
    @Test void configuredPatternsDoNotStopTheDrawBeforeAllNumbersAreCalled() {
        game.setPatternsSnapshotJson("[\"LINE\",\"FULL_HOUSE\"]");
        assertTrue(service.advanceSessionDrawIfDue(42L,now).isPresent());
        assertEquals(GameSessionState.DRAWING,game.getState()); assertNull(game.getEndedAt());
    }
    @Test void restartedSchedulerKeepsDrawingBeforeThePoolIsExhausted() {
        assertTrue(service.advanceSessionDrawIfDue(42L,now).isPresent());
        assertEquals(GameSessionState.DRAWING,game.getState()); verify(draws).save(any());
    }
    @Test void firstDrawPublishesTheDrawingStateChange() {
        game.setState(GameSessionState.STARTED);
        assertTrue(service.advanceSessionDrawIfDue(42L,now).isPresent());
        verify(events).publishEvent(new GameSessionStateChangedEvent(42L, GameSessionState.DRAWING));
    }

    @Test void automaticWinningClaimsForEveryPatternCloseTheSessionBeforeAnotherDraw() {
        DrawEvent previous = new DrawEvent();
        previous.setSession(game);
        previous.setSequenceNo(1);
        previous.setNumberDrawn(1);
        previous.setDrawnAt(now.minusSeconds(30));
        when(draws.findTopBySessionIdOrderBySequenceNoDesc(42L)).thenReturn(Optional.of(previous));
        when(draws.findBySessionIdOrderBySequenceNoAsc(42L)).thenReturn(List.of(previous));
        WinClaim automaticClaim = new WinClaim();
        automaticClaim.setClaimedPattern(BingoPatternType.LINE);
        automaticClaim.setStatus(WinClaimStatus.PENDING_REVIEW);
        automaticClaim.setServerValidationPassed(true);
        automaticClaim.setPlayerInitiated(false);
        automaticClaim.setDrawSequenceSnapshot(1);
        WinClaimRepository claims = mock(WinClaimRepository.class);
        when(claims.findBySessionIdOrderByCreatedAtDesc(42L)).thenReturn(List.of(automaticClaim));
        var manager = mock(PlatformTransactionManager.class);
        when(manager.getTransaction(any())).thenReturn(new SimpleTransactionStatus());
        var serviceWithClaims = new GameLiveDrawService(
                sessions,
                draws,
                events,
                mock(AuditLogService.class),
                manager,
                mock(RoomSessionCadenceService.class),
                mock(com.bakaroo.bingo.backend.feature.notification.service.NotificationEventService.class),
                claims,
                new GameSnapshotMapper(new com.fasterxml.jackson.databind.ObjectMapper()));

        assertTrue(serviceWithClaims.advanceSessionDrawIfDue(42L, now).isEmpty());
        assertEquals(GameSessionState.CLOSED, game.getState());
        assertEquals(now, game.getEndedAt());
        verify(draws, never()).save(any(DrawEvent.class));
    }

    @Test void theSeventyFifthNumberKeepsTheGameOpenForItsConfiguredClaimWindow() {
        List<DrawEvent> previousDraws = new ArrayList<>();
        for (int number = 1; number <= 74; number++) {
            DrawEvent previous = new DrawEvent();
            previous.setSession(game);
            previous.setSequenceNo(number);
            previous.setNumberDrawn(number);
            previous.setDrawnAt(now.minusSeconds((75 - number) * 10L));
            previousDraws.add(previous);
        }
        when(draws.findBySessionIdOrderBySequenceNoAsc(42L)).thenAnswer(i -> List.copyOf(previousDraws));
        when(draws.findTopBySessionIdOrderBySequenceNoDesc(42L)).thenAnswer(i ->
                previousDraws.isEmpty() ? Optional.empty() : Optional.of(previousDraws.getLast()));
        when(draws.countBySessionId(42L)).thenAnswer(i -> (long) previousDraws.size());
        when(draws.save(any(DrawEvent.class))).thenAnswer(invocation -> {
            DrawEvent event = invocation.getArgument(0);
            previousDraws.add(event);
            return event;
        });
        game.setClaimWindowSeconds(30L);

        assertTrue(service.advanceSessionDrawIfDue(42L,now).isPresent());
        assertEquals(GameSessionState.DRAWING,game.getState());
        assertNull(game.getEndedAt());
        assertTrue(service.advanceSessionDrawIfDue(42L, now.plusSeconds(10)).isEmpty());
        assertEquals(GameSessionState.DRAWING, game.getState());
        assertTrue(service.advanceSessionDrawIfDue(42L, now.plusSeconds(30)).isEmpty());
        assertEquals(GameSessionState.CLOSED, game.getState());
        assertEquals(now, game.getEndedAt());
    }

    @Test void theSeventyFifthNumberWaitsForGraceWhenClaimProcessingIsEnabled() {
        List<DrawEvent> allDraws = new ArrayList<>();
        for (int number = 1; number <= 74; number++) {
            DrawEvent previous = new DrawEvent();
            previous.setSession(game);
            previous.setSequenceNo(number);
            previous.setNumberDrawn(number);
            previous.setDrawnAt(now.minusSeconds((75 - number) * 10L));
            allDraws.add(previous);
        }
        when(draws.findBySessionIdOrderBySequenceNoAsc(42L)).thenAnswer(i -> List.copyOf(allDraws));
        when(draws.findTopBySessionIdOrderBySequenceNoDesc(42L)).thenAnswer(i ->
                allDraws.isEmpty() ? Optional.empty() : Optional.of(allDraws.getLast()));
        when(draws.countBySessionId(42L)).thenAnswer(i -> (long) allDraws.size());
        when(draws.save(any(DrawEvent.class))).thenAnswer(i -> {
            DrawEvent event = i.getArgument(0);
            allDraws.add(event);
            return event;
        });
        var manager = mock(PlatformTransactionManager.class);
        when(manager.getTransaction(any())).thenReturn(new SimpleTransactionStatus());
        var cadence = mock(RoomSessionCadenceService.class);
        var notifications = mock(com.bakaroo.bingo.backend.feature.notification.service.NotificationEventService.class);
        var serviceWithClaims = new GameLiveDrawService(sessions, draws, events, mock(AuditLogService.class),
                manager, cadence, notifications, mock(WinClaimRepository.class),
                new GameSnapshotMapper(new com.fasterxml.jackson.databind.ObjectMapper()));
        game.setClaimWindowSeconds(30L);

        assertTrue(serviceWithClaims.advanceSessionDrawIfDue(42L, now).isPresent());
        assertEquals(GameSessionState.DRAWING, game.getState());
        assertTrue(serviceWithClaims.advanceSessionDrawIfDue(42L, now.plusSeconds(10)).isEmpty());
        assertEquals(GameSessionState.DRAWING, game.getState());
        assertTrue(serviceWithClaims.advanceSessionDrawIfDue(42L, now.plusSeconds(30)).isEmpty());
        assertEquals(GameSessionState.CLOSED, game.getState());
        assertEquals(now, game.getEndedAt());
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

    @Test
    void usesTheSessionSnapshotForCustomIntervalsAndDisabledPauses() {
        game.setStartedAt(now);
        game.setDrawIntervalSeconds(5);
        game.setPeriodicPauseEnabled(false);
        game.setCallsBetweenPauses(2);
        game.setPeriodicPauseIntervalSeconds(30);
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

        assertTrue(service.advanceSessionDrawIfDue(42L, now.plusSeconds(5)).isPresent());
        assertTrue(service.advanceSessionDrawIfDue(42L, now.plusSeconds(10)).isPresent());
        assertTrue(service.advanceSessionDrawIfDue(42L, now.plusSeconds(14)).isEmpty());
        assertTrue(service.advanceSessionDrawIfDue(42L, now.plusSeconds(15)).isPresent());
        assertEquals(3, savedDraws.getLast().getSequenceNo());
    }
}
