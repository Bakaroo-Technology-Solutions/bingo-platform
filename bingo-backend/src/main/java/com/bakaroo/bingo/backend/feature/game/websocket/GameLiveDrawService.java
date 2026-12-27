package com.bakaroo.bingo.backend.feature.game.websocket;

import com.bakaroo.bingo.backend.common.exception.ConflictException;
import com.bakaroo.bingo.backend.common.exception.NotFoundException;
import com.bakaroo.bingo.backend.feature.audit.service.AuditLogService;
import com.bakaroo.bingo.backend.feature.game.service.RoomSessionCadenceService;
import com.bakaroo.bingo.backend.feature.game.dto.DrawEventResponse;
import com.bakaroo.bingo.backend.feature.game.entity.DrawEvent;
import com.bakaroo.bingo.backend.feature.game.entity.GameSession;
import com.bakaroo.bingo.backend.feature.game.entity.GameSessionState;
import com.bakaroo.bingo.backend.feature.game.entity.WinClaimStatus;
import com.bakaroo.bingo.backend.feature.game.repository.WinClaimRepository;
import com.bakaroo.bingo.backend.feature.game.service.GameSnapshotMapper;
import com.bakaroo.bingo.backend.feature.game.repository.DrawEventRepository;
import com.bakaroo.bingo.backend.feature.game.repository.GameSessionRepository;
import com.bakaroo.bingo.backend.feature.notification.dto.TemplatedNotificationEventRequest;
import com.bakaroo.bingo.backend.feature.notification.entity.NotificationCategory;
import com.bakaroo.bingo.backend.feature.notification.entity.NotificationPriority;
import com.bakaroo.bingo.backend.feature.notification.service.NotificationEventService;
import com.bakaroo.bingo.backend.feature.user.entity.User;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.IntStream;
import java.security.SecureRandom;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

@Service
public class GameLiveDrawService {

    private static final Logger log = LoggerFactory.getLogger(GameLiveDrawService.class);

    private static final List<Integer> BINGO_POOL = IntStream.rangeClosed(1, 75).boxed().toList();

    private final GameSessionRepository gameSessionRepository;
    private final DrawEventRepository drawEventRepository;
    private final ApplicationEventPublisher applicationEventPublisher;
    private final AuditLogService auditLogService;
    private final TransactionTemplate transactionTemplate;
    private final RoomSessionCadenceService roomSessionCadence;
    private final NotificationEventService notifications;
    private final WinClaimRepository winClaims;
    private final GameSnapshotMapper snapshots;
    private final SecureRandom secureRandom = new SecureRandom();
    private final ConcurrentHashMap<Long, AtomicInteger> consecutiveDrawFailures = new ConcurrentHashMap<>();

    @Autowired
    public GameLiveDrawService(GameSessionRepository gameSessionRepository,
            DrawEventRepository drawEventRepository,
            ApplicationEventPublisher applicationEventPublisher,
            AuditLogService auditLogService,
            PlatformTransactionManager transactionManager, RoomSessionCadenceService roomSessionCadence,
            NotificationEventService notifications, WinClaimRepository winClaims, GameSnapshotMapper snapshots) {
        this.roomSessionCadence = roomSessionCadence;
        this.notifications = notifications;
        this.winClaims = winClaims;
        this.snapshots = snapshots;
        this.gameSessionRepository = gameSessionRepository;
        this.drawEventRepository = drawEventRepository;
        this.applicationEventPublisher = applicationEventPublisher;
        this.auditLogService = auditLogService;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
    }

    public GameLiveDrawService(GameSessionRepository gameSessionRepository,
            DrawEventRepository drawEventRepository, ApplicationEventPublisher applicationEventPublisher,
            AuditLogService auditLogService, PlatformTransactionManager transactionManager,
            RoomSessionCadenceService roomSessionCadence, NotificationEventService notifications) {
        this(gameSessionRepository, drawEventRepository, applicationEventPublisher, auditLogService,
                transactionManager, roomSessionCadence, notifications, null, null);
    }

    public List<DrawEventResponse> advanceDueDraws(Instant now) {
        List<DrawEventResponse> draws = new ArrayList<>();
        List<Long> sessionIds = gameSessionRepository
                .findByStateInAndStartedAtIsNotNullAndEndedAtIsNullOrderByScheduledStartAtAsc(
                        List.of(GameSessionState.STARTED, GameSessionState.DRAWING))
                .stream()
                .map(GameSession::getId)
                .toList();

        for (Long sessionId : sessionIds) {
            try {
                Optional<DrawEventResponse> draw = advanceSessionDrawIfDue(sessionId, now);
                if (draw.isPresent()) {
                    consecutiveDrawFailures.remove(sessionId);
                    draws.add(draw.get());
                }
            } catch (RuntimeException exception) {
                int failures = consecutiveDrawFailures.computeIfAbsent(sessionId, ignored -> new AtomicInteger())
                        .incrementAndGet();
                log.atError().addKeyValue("operation", "scheduled_session_draw")
                        .addKeyValue("outcome", "failed").addKeyValue("sessionId", sessionId)
                        .addKeyValue("consecutiveFailures", failures)
                        .addKeyValue("alert", failures >= 3 ? "REPEATED_SESSION_DRAW_FAILURE" : "NONE")
                        .addKeyValue("failureType", exception.getClass().getSimpleName())
                        .setCause(exception).log("Due session draw failed; sweep continues to other sessions");
            }
        }
        return draws;
    }

    public Optional<DrawEventResponse> advanceSessionDrawIfDue(Long sessionId, Instant now) {
        try {
            return transactionTemplate.execute(status -> advanceSessionDrawInTransaction(sessionId, now, null, false));
        } catch (OptimisticLockingFailureException ex) {
            return Optional.empty();
        }
    }

    public DrawEventResponse triggerAutomaticDraw(Long sessionId, Instant now, User operator) {
        Optional<DrawEventResponse> draw;
        try {
            draw = transactionTemplate.execute(
                    status -> advanceSessionDrawInTransaction(sessionId, now, operator, true));
        } catch (OptimisticLockingFailureException ex) {
            throw new ConflictException("CONCURRENT_DRAW_CONFLICT", "The session changed while drawing a number");
        }
        if (draw == null || draw.isEmpty()) {
            throw new ConflictException("DRAW_NOT_AVAILABLE", "No draw is available for this session");
        }
        return draw.get();
    }

    private Optional<DrawEventResponse> advanceSessionDrawInTransaction(Long sessionId, Instant now,
            User requestedBy, boolean operatorTriggered) {
        GameSession session = gameSessionRepository.findByIdForUpdate(sessionId).orElse(null);
        if (session == null || session.getStartedAt() == null || session.getEndedAt() != null) {
            if (operatorTriggered) {
                if (session == null) {
                    throw new NotFoundException("SESSION_NOT_FOUND", "Game session not found");
                }
                throw new ConflictException("SESSION_NOT_DRAWING", "Draws can only be triggered for an active session");
            }
            return Optional.empty();
        }
        if (session.getState() != GameSessionState.STARTED && session.getState() != GameSessionState.DRAWING) {
            if (operatorTriggered) {
                throw new ConflictException("SESSION_NOT_DRAWING", "Draws can only be triggered for an active session");
            }
            return Optional.empty();
        }
        GameSessionState initialState = session.getState();

        Optional<DrawEvent> lastDraw = drawEventRepository.findTopBySessionIdOrderBySequenceNoDesc(sessionId);
        Instant anchor = lastDraw.map(DrawEvent::getDrawnAt).orElse(session.getStartedAt());
        int currentSequence = lastDraw.map(DrawEvent::getSequenceNo).orElse(0);

        if (currentSequence >= 75) {
            if (winClaims != null && snapshots != null && hasPlayerClaimForEveryPattern(session, currentSequence)) {
                closeFinishedSession(session, now);
                publishStateChangeIfNeeded(session, initialState);
                return Optional.empty();
            }
            Instant finalClaimDeadline = anchor.plusSeconds(finalClaimWindowSeconds(session));
            if (finalClaimDeadline.isAfter(now)) {
                return Optional.empty();
            }
            // Keep the final ball's timestamp as endedAt so claims received
            // during the grace period remain valid even if this scheduler tick
            // runs a little late.
            closeFinishedSession(session, anchor);
            publishStateChangeIfNeeded(session, initialState);
            return Optional.empty();
        }

        Duration drawInterval = Duration.ofSeconds(session.getDrawIntervalSeconds());
        if (session.isPeriodicPauseEnabled()
                && lastDraw.filter(draw -> draw.getSequenceNo() % session.getCallsBetweenPauses() == 0).isPresent()) {
            drawInterval = Duration.ofSeconds(session.getPeriodicPauseIntervalSeconds());
        }
        if (anchor != null && anchor.plus(drawInterval).isAfter(now)) {
            return Optional.empty();
        }

        if (currentSequence > 0 && winClaims != null && snapshots != null) {
            if (hasPlayerClaimForEveryPattern(session, currentSequence)) {
                closeFinishedSession(session, now);
                publishStateChangeIfNeeded(session, initialState);
                return Optional.empty();
            }
        }

        List<Integer> remainingNumbers = remainingNumbers(sessionId);
        if (remainingNumbers.isEmpty()) {
            closeFinishedSession(session, now);
            publishStateChangeIfNeeded(session, initialState);
            return Optional.empty();
        }

        if (session.getState() == GameSessionState.STARTED) {
            session.setState(GameSessionState.DRAWING);
        }

        DrawEvent draw = new DrawEvent();
        draw.setSession(session);
        draw.setSequenceNo((int) drawEventRepository.countBySessionId(sessionId) + 1);
        draw.setNumberDrawn(pickNumber(remainingNumbers));
        draw.setOperationId(java.util.UUID.randomUUID().toString());
        draw.setDrawnBy(requestedBy);
        draw.setDrawnAt(now.truncatedTo(ChronoUnit.MICROS));
        draw = drawEventRepository.save(draw);

        DrawEventResponse response = new DrawEventResponse(draw.getId(), session.getId(), draw.getSequenceNo(),
                draw.getNumberDrawn(), draw.getOperationId(), draw.getDrawnAt());
        auditLogService.record(requestedBy, "BINGO_NUMBER_DRAWN", "GAME_SESSION", session.getId(), null,
                draw.getOperationId(), Map.of(
                        "source", operatorTriggered ? "ADMIN_AUTOMATIC_TRIGGER" : "SCHEDULER",
                        "sequenceNo", draw.getSequenceNo(),
                        "numberDrawn", draw.getNumberDrawn()));
        applicationEventPublisher.publishEvent(new GameDrawRecordedEvent(response));
        publishStateChangeIfNeeded(session, initialState);
        return Optional.of(response);
    }

    private boolean hasPlayerClaimForEveryPattern(GameSession session, int currentSequence) {
        List<com.bakaroo.bingo.backend.feature.game.entity.WinClaim> accepted =
                winClaims.findBySessionIdOrderByCreatedAtDesc(session.getId()).stream()
                        .filter(claim -> claim.isPlayerInitiated() && claim.isServerValidationPassed()
                                && (claim.getStatus() == WinClaimStatus.PENDING_REVIEW
                                        || claim.getStatus() == WinClaimStatus.APPROVED))
                        .toList();
        List<com.bakaroo.bingo.backend.feature.game.entity.BingoPatternType> patterns =
                snapshots.readPatterns(session.getPatternsSnapshotJson());
        return !patterns.isEmpty() && patterns.stream().allMatch(pattern -> accepted.stream()
                .anyMatch(claim -> claim.getClaimedPattern() == pattern
                        && claim.getDrawSequenceSnapshot() <= currentSequence));
    }

    private int finalClaimWindowSeconds(GameSession session) {
        return session.getClaimWindowSeconds() == null
                ? session.getDrawIntervalSeconds()
                : Math.toIntExact(Math.min(Integer.MAX_VALUE, session.getClaimWindowSeconds()));
    }

    private void publishStateChangeIfNeeded(GameSession session, GameSessionState initialState) {
        if (session.getState() != initialState) {
            applicationEventPublisher.publishEvent(
                    new GameSessionStateChangedEvent(session.getId(), session.getState()));
        }
    }

    private List<Integer> remainingNumbers(Long sessionId) {
        boolean[] seen = new boolean[75];
        drawEventRepository.findBySessionIdOrderBySequenceNoAsc(sessionId).forEach(draw -> {
            if (draw.getNumberDrawn() >= 1 && draw.getNumberDrawn() <= 75) {
                seen[draw.getNumberDrawn() - 1] = true;
            }
        });
        List<Integer> remaining = new ArrayList<>();
        for (Integer number : BINGO_POOL) {
            if (!seen[number - 1]) {
                remaining.add(number);
            }
        }
        return remaining;
    }

    private int pickNumber(List<Integer> remainingNumbers) {
        return remainingNumbers.get(secureRandom.nextInt(remainingNumbers.size()));
    }

    private void closeFinishedSession(GameSession session, Instant now) {
        if (session.getState() != GameSessionState.CLOSED
                && session.getState() != GameSessionState.SETTLED
                && session.getState() != GameSessionState.CANCELLED) {
            session.setState(GameSessionState.CLOSED);
            session.setEndedAt(now);
            notifications.enqueueTemplatedForSessionParticipants(new TemplatedNotificationEventRequest(
                    "game-completed:session:" + session.getId(), "GAME_COMPLETED", NotificationCategory.GAME,
                    NotificationPriority.NORMAL, List.of(), "/games/sessions/" + session.getId(), null,
                    Map.of("gameName", session.getSessionName(), "roomName", session.getRoom().getName())),
                    session.getId());
            roomSessionCadence.scheduleAfterSuccessfulCompletion(session, now);
        }
    }
}
