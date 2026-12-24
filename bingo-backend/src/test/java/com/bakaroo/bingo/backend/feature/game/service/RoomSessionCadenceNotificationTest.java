package com.bakaroo.bingo.backend.feature.game.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.bakaroo.bingo.backend.feature.game.config.GamePolicyProperties;
import com.bakaroo.bingo.backend.feature.game.entity.BingoRoom;
import com.bakaroo.bingo.backend.feature.game.entity.GameSession;
import com.bakaroo.bingo.backend.feature.game.repository.BingoRoomRepository;
import com.bakaroo.bingo.backend.feature.game.repository.GameSessionRepository;
import com.bakaroo.bingo.backend.feature.notification.dto.TemplatedNotificationEventRequest;
import com.bakaroo.bingo.backend.feature.notification.service.NotificationEventService;
import org.mockito.ArgumentCaptor;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

class RoomSessionCadenceNotificationTest {
    private final BingoRoomRepository rooms = mock(BingoRoomRepository.class);
    private final GameSessionRepository sessions = mock(GameSessionRepository.class);
    private final NotificationEventService notifications = mock(NotificationEventService.class);
    private final BingoRoom room = new BingoRoom();
    private RoomSessionCadenceService cadence;

    @BeforeEach
    void setUp() {
        ReflectionTestUtils.setField(room, "id", 12L);
        room.setName("Evening Room");
        room.setActive(true);
        room.setPrivateRoom(false);
        room.setScheduleRule("HOURLY");
        room.setTimezone("UTC");
        room.setTicketPrice(new BigDecimal("10.00"));
        room.setPrizePercentage(new BigDecimal("75.00"));
        room.setCurrency("ETB");
        room.setSessionCapacity(30);
        room.setMaxTicketsPerPlayer(5);
        room.setConfiguredPatternsJson("[\"LINE\"]");
        room.setConfiguredPrizesJson("[]");
        when(rooms.findByIdForUpdate(12L)).thenReturn(Optional.of(room));
        when(sessions.existsFutureNonCancelledSession(eq(12L), any(Instant.class), isNull())).thenReturn(false);
        when(sessions.saveAndFlush(any(GameSession.class))).thenAnswer(invocation -> {
            GameSession saved = invocation.getArgument(0);
            ReflectionTestUtils.setField(saved, "id", 81L);
            return saved;
        });
        cadence = new RoomSessionCadenceService(rooms, sessions,
                new GamePolicyProperties(1000, BigDecimal.ZERO, Duration.ofHours(24)), notifications);
    }

    @Test
    void createsAnOpenNextSessionAndDefersPublicPlayerExpansionToTheOutboxWorker() {
        cadence.ensureNextSession(12L);

        ArgumentCaptor<GameSession> session = ArgumentCaptor.forClass(GameSession.class);
        verify(sessions).saveAndFlush(session.capture());
        assertEquals("Hourly Evening Room", session.getValue().getSessionName());

        ArgumentCaptor<TemplatedNotificationEventRequest> request =
                ArgumentCaptor.forClass(TemplatedNotificationEventRequest.class);
        verify(notifications).enqueueTemplatedForActivePlayers(request.capture());
        assertEquals("NEXT_GAME_AVAILABLE", request.getValue().eventType());
        assertEquals("next-game-available:session:81", request.getValue().eventKey());
        assertEquals("/games/sessions/81", request.getValue().deepLink());
        assertEquals(java.util.List.of(), request.getValue().recipientUserIds());
    }

    @Test
    void doesNotCreateOrNotifyWhenTheScheduledSessionAlreadyExists() {
        when(sessions.existsFutureNonCancelledSession(eq(12L), any(Instant.class), isNull())).thenReturn(true);

        cadence.ensureNextSession(12L);

        verify(sessions, never()).saveAndFlush(any(GameSession.class));
        verify(notifications, never()).enqueueTemplatedForActivePlayers(any());
    }

    @Test
    void doesNotBroadcastAutomaticallyScheduledPrivateRoomSessions() {
        room.setPrivateRoom(true);

        cadence.ensureNextSession(12L);

        verify(sessions).saveAndFlush(any(GameSession.class));
        verify(notifications, never()).enqueueTemplatedForActivePlayers(any());
    }

    @Test
    void successfulAutomaticCompletionCreatesOneNextGameEvent() {
        room.setScheduleRule("WEEKLY");
        GameSession completed = new GameSession();
        ReflectionTestUtils.setField(completed, "id", 80L);
        completed.setRoom(room);
        completed.setSessionName("Earlier game");
        completed.setAutoScheduled(true);
        completed.setScheduledStartAt(Instant.now().minus(Duration.ofHours(2)));

        cadence.scheduleAfterSuccessfulCompletion(completed, Instant.now());

        ArgumentCaptor<GameSession> session = ArgumentCaptor.forClass(GameSession.class);
        verify(sessions).saveAndFlush(session.capture());
        assertEquals("Weekly Evening Room", session.getValue().getSessionName());

        ArgumentCaptor<TemplatedNotificationEventRequest> request =
                ArgumentCaptor.forClass(TemplatedNotificationEventRequest.class);
        verify(notifications).enqueueTemplatedForActivePlayers(request.capture());
        assertEquals("NEXT_GAME_AVAILABLE", request.getValue().eventType());
        assertEquals("next-game-available:session:81", request.getValue().eventKey());
    }

    @Test
    void defersTheSameOpenSessionWithoutCreatingTheNextGame() {
        Instant scheduled = Instant.now().truncatedTo(java.time.temporal.ChronoUnit.HOURS);
        GameSession deferred = new GameSession();
        ReflectionTestUtils.setField(deferred, "id", 90L);
        deferred.setRoom(room);
        deferred.setAutoScheduled(true);
        deferred.setState(com.bakaroo.bingo.backend.feature.game.entity.GameSessionState.OPEN);
        deferred.setScheduledStartAt(scheduled);
        when(sessions.findByRoomIdAndScheduledStartAt(eq(12L), any(Instant.class)))
                .thenReturn(Optional.empty());

        assertTrue(cadence.deferSessionToNextCadence(deferred, scheduled.plusSeconds(1)));

        assertEquals(scheduled.plus(Duration.ofHours(1)), deferred.getScheduledStartAt());
        assertEquals("Hourly Evening Room", deferred.getSessionName());
        verify(sessions, never()).saveAndFlush(any(GameSession.class));
        verify(notifications, never()).enqueueTemplatedForActivePlayers(any());
    }
}
