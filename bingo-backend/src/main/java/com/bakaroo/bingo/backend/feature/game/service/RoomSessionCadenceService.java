package com.bakaroo.bingo.backend.feature.game.service;

import com.bakaroo.bingo.backend.feature.game.config.GamePolicyProperties;
import com.bakaroo.bingo.backend.feature.game.entity.BingoRoom;
import com.bakaroo.bingo.backend.feature.game.entity.GameSession;
import com.bakaroo.bingo.backend.feature.game.entity.GameSessionState;
import com.bakaroo.bingo.backend.feature.game.repository.BingoRoomRepository;
import com.bakaroo.bingo.backend.feature.game.repository.GameSessionRepository;
import com.bakaroo.bingo.backend.feature.notification.dto.TemplatedNotificationEventRequest;
import com.bakaroo.bingo.backend.feature.notification.entity.NotificationCategory;
import com.bakaroo.bingo.backend.feature.notification.entity.NotificationPriority;
import com.bakaroo.bingo.backend.feature.notification.service.NotificationEventService;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.temporal.ChronoUnit;
import java.util.Locale;
import java.util.Optional;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class RoomSessionCadenceService {
    private final BingoRoomRepository rooms;
    private final GameSessionRepository sessions;
    private final GamePolicyProperties policy;
    private final NotificationEventService notifications;

    public RoomSessionCadenceService(BingoRoomRepository rooms, GameSessionRepository sessions,
            GamePolicyProperties policy, NotificationEventService notifications) {
        this.rooms = rooms;
        this.sessions = sessions;
        this.policy = policy;
        this.notifications = notifications;
    }

    @Transactional
    public void ensureNextSession(Long roomId) {
        BingoRoom room = rooms.findByIdForUpdate(roomId).orElse(null);
        if (room == null || !room.isActive()) return;
        Instant now = Instant.now();
        if (sessions.existsFutureNonCancelledSession(roomId, now, null)) return;
        nextTime(room, now, now).ifPresent(scheduled -> publishNext(room,
                sessions.saveAndFlush(createSession(room, scheduled))));
    }

    @Transactional
    public void scheduleAfterSuccessfulCompletion(GameSession completed, Instant completedAt) {
        if (!completed.isAutoScheduled()) return;
        Long roomId = completed.getRoom().getId();
        BingoRoom room = rooms.findByIdForUpdate(roomId).orElse(null);
        if (room == null || !room.isActive()
                || sessions.existsFutureNonCancelledSession(roomId, completedAt, completed.getId())) return;
        nextTime(room, completed.getScheduledStartAt(), completedAt)
                .ifPresent(scheduled -> publishNext(room, sessions.saveAndFlush(createSession(room, scheduled))));
    }

    @Transactional
    public boolean deferSessionToNextCadence(GameSession session, Instant after) {
        BingoRoom room = rooms.findByIdForUpdate(session.getRoom().getId()).orElse(null);
        if (room == null || !room.isActive()) return false;
        Optional<Instant> next = nextTime(room, session.getScheduledStartAt(), after);
        while (next.isPresent()) {
            GameSession conflicting = sessions.findByRoomIdAndScheduledStartAt(room.getId(), next.get())
                    .orElse(null);
            if (conflicting == null || conflicting.getId().equals(session.getId())) {
                session.setScheduledStartAt(next.get());
                if (session.isAutoScheduled()) {
                    session.setSessionName(sessionName(room, next.get()));
                }
                return true;
            }
            next = nextTime(room, session.getScheduledStartAt(), next.get());
        }
        return false;
    }

    private void publishNext(BingoRoom room, GameSession session) {
        if (room.isPrivateRoom() || session.getState() != GameSessionState.OPEN) return;
        notifications.enqueueTemplatedForActivePlayers(new TemplatedNotificationEventRequest(
                "next-game-available:session:" + session.getId(), "NEXT_GAME_AVAILABLE",
                NotificationCategory.GAME,
                NotificationPriority.NORMAL, java.util.List.of(), "/games/sessions/" + session.getId(),
                session.getScheduledStartAt(), java.util.Map.of("gameName", session.getSessionName(),
                        "roomName", room.getName(),
                        "scheduledStartTime", session.getScheduledStartAt().toString())));
    }

    private GameSession createSession(BingoRoom room, Instant scheduled) {
        GameSession session = new GameSession();
        session.setRoom(room);
        session.setSessionName(sessionName(room, scheduled));
        session.setState(GameSessionState.OPEN);
        session.setScheduledStartAt(scheduled);
        session.setAutoScheduled(true);
        session.setTicketPriceSnapshot(room.getTicketPrice());
        session.setPrizePercentageSnapshot(room.getPrizePercentage());
        session.setCurrencySnapshot(room.getCurrency());
        session.setSessionCapacitySnapshot(room.getSessionCapacity());
        session.setMaxTicketsPerPlayerSnapshot(room.getMaxTicketsPerPlayer());
        session.setTicketSalesCloseOnSessionStart(true);
        session.setAllowMultipleWinnersPerPrize(room.isAllowMultipleWinnersPerPrize());
        session.setPatternsSnapshotJson(room.getConfiguredPatternsJson());
        session.setPrizesSnapshotJson(room.getConfiguredPrizesJson());
        session.setMinimumHouseMarginBps(policy.minimumHouseMarginBps());
        session.setSessionCostReserve(policy.sessionCostReserve());
        session.setClaimWindowSeconds(policy.claimWindow().toSeconds());
        return session;
    }

    private Optional<Instant> nextTime(BingoRoom room, Instant anchor, Instant after) {
        Optional<Cadence> cadence = Cadence.from(room.getScheduleRule());
        if (cadence.isEmpty()) return Optional.empty();
        ZoneId zone = ZoneId.of(room.getTimezone());
        ZonedDateTime zonedAnchor = anchor.atZone(zone);
        int occurrence = 1;
        ZonedDateTime next = cadence.get().occurrence(zonedAnchor, occurrence);
        while (!next.toInstant().isAfter(after)) {
            next = cadence.get().occurrence(zonedAnchor, ++occurrence);
        }
        return Optional.of(next.toInstant().truncatedTo(ChronoUnit.SECONDS));
    }

    private String sessionName(BingoRoom room, Instant scheduled) {
        String cadence = Cadence.from(room.getScheduleRule())
                .map(Cadence::displayName)
                .orElse(room.getScheduleRule());
        String prefix = cadence + " ";
        String roomName = room.getName();
        int roomNameLength = Math.max(0, 120 - prefix.length());
        if (roomName.length() > roomNameLength) roomName = roomName.substring(0, roomNameLength);
        return prefix + roomName;
    }

    private enum Cadence {
        HOURLY {
            @Override ZonedDateTime occurrence(ZonedDateTime anchor, int index) { return anchor.plusHours(index); }
        },
        DAILY {
            @Override ZonedDateTime occurrence(ZonedDateTime anchor, int index) { return anchor.plusDays(index); }
        },
        WEEKLY {
            @Override ZonedDateTime occurrence(ZonedDateTime anchor, int index) { return anchor.plusWeeks(index); }
        },
        BIWEEKLY {
            @Override ZonedDateTime occurrence(ZonedDateTime anchor, int index) { return anchor.plusWeeks(2L * index); }
        },
        MONTHLY {
            @Override ZonedDateTime occurrence(ZonedDateTime anchor, int index) { return anchor.plusMonths(index); }
        };

        abstract ZonedDateTime occurrence(ZonedDateTime anchor, int index);

        String displayName() {
            String value = name().toLowerCase(Locale.ROOT);
            return Character.toUpperCase(value.charAt(0)) + value.substring(1);
        }

        static Optional<Cadence> from(String value) {
            if (value == null) return Optional.empty();
            try {
                return Optional.of(valueOf(value.trim().toUpperCase(Locale.ROOT)));
            } catch (IllegalArgumentException exception) {
                return Optional.empty();
            }
        }
    }
}
