package com.bakaroo.bingo.backend.feature.game.service;

import com.bakaroo.bingo.backend.common.exception.BadRequestException;
import com.bakaroo.bingo.backend.common.exception.ConflictException;
import com.bakaroo.bingo.backend.common.exception.NotFoundException;
import com.bakaroo.bingo.backend.common.idempotency.IdempotentResult;
import com.bakaroo.bingo.backend.common.idempotency.IdempotencyService;
import com.bakaroo.bingo.backend.common.money.MoneyValues;
import com.bakaroo.bingo.backend.common.request.RequestHashService;
import com.bakaroo.bingo.backend.feature.audit.service.AuditLogService;
import com.bakaroo.bingo.backend.feature.audit.aspect.AuditLogExcluded;
import com.bakaroo.bingo.backend.feature.accounting.service.FinancialLedgerLine;
import com.bakaroo.bingo.backend.feature.accounting.service.FinancialLedgerPosting;
import com.bakaroo.bingo.backend.feature.accounting.service.FinancialLedgerService;
import com.bakaroo.bingo.backend.feature.auth.service.BingoUserPrincipal;
import com.bakaroo.bingo.backend.feature.notification.dto.TemplatedNotificationEventRequest;
import com.bakaroo.bingo.backend.feature.notification.entity.NotificationCategory;
import com.bakaroo.bingo.backend.feature.notification.entity.NotificationPriority;
import com.bakaroo.bingo.backend.feature.notification.service.NotificationEventService;
import com.bakaroo.bingo.backend.feature.notification.service.GameReminderScheduler;
import com.bakaroo.bingo.backend.feature.game.config.GameProperties;
import com.bakaroo.bingo.backend.feature.game.dto.BingoPrizeConfigRequest;
import com.bakaroo.bingo.backend.feature.game.dto.BingoRoomRequest;
import com.bakaroo.bingo.backend.feature.game.dto.BingoRoomResponse;
import com.bakaroo.bingo.backend.feature.game.dto.DrawEventResponse;
import com.bakaroo.bingo.backend.feature.game.dto.GameSessionRequest;
import com.bakaroo.bingo.backend.feature.game.dto.GameSessionResponse;
import com.bakaroo.bingo.backend.feature.game.dto.PlayerRoomResponse;
import com.bakaroo.bingo.backend.feature.game.dto.PlayerGameSessionResponse;
import com.bakaroo.bingo.backend.feature.game.dto.GameSessionStateUpdateRequest;
import com.bakaroo.bingo.backend.feature.game.dto.GameSessionUpdateRequest;
import com.bakaroo.bingo.backend.feature.game.dto.PrizeEntitlementResponse;
import com.bakaroo.bingo.backend.feature.game.dto.PrizeCreditRecoveryRequest;
import com.bakaroo.bingo.backend.feature.game.dto.TicketPurchaseResponse;
import com.bakaroo.bingo.backend.feature.game.dto.TicketBulkPurchaseRequest;
import com.bakaroo.bingo.backend.feature.game.dto.TicketBulkPurchaseResponse;
import com.bakaroo.bingo.backend.feature.game.dto.UnclaimedWinResponse;
import com.bakaroo.bingo.backend.feature.game.dto.TicketResponse;
import com.bakaroo.bingo.backend.feature.game.dto.PlayerGameHistoryResponse;
import com.bakaroo.bingo.backend.feature.game.dto.SessionTicketLookupResponse;
import com.bakaroo.bingo.backend.feature.game.dto.SessionWinnerResponse;
import com.bakaroo.bingo.backend.feature.game.dto.WinClaimRequest;
import com.bakaroo.bingo.backend.feature.game.dto.WinClaimResponse;
import com.bakaroo.bingo.backend.feature.game.dto.WinClaimReviewRequest;
import com.bakaroo.bingo.backend.feature.game.entity.BingoPatternType;
import com.bakaroo.bingo.backend.feature.game.entity.BingoRoom;
import com.bakaroo.bingo.backend.feature.game.entity.DrawEvent;
import com.bakaroo.bingo.backend.feature.game.entity.GameSession;
import com.bakaroo.bingo.backend.feature.game.entity.GameSessionState;
import com.bakaroo.bingo.backend.feature.game.entity.PrizeEntitlement;
import com.bakaroo.bingo.backend.feature.game.entity.PrizeEntitlementStatus;
import com.bakaroo.bingo.backend.feature.game.entity.PrizeSettlementPath;
import com.bakaroo.bingo.backend.feature.game.entity.Ticket;
import com.bakaroo.bingo.backend.feature.game.entity.WinClaim;
import com.bakaroo.bingo.backend.feature.game.entity.WinClaimStatus;
import com.bakaroo.bingo.backend.feature.game.model.BingoPrizeConfig;
import com.bakaroo.bingo.backend.feature.game.model.BingoRoomSnapshot;
import com.bakaroo.bingo.backend.feature.game.model.BingoSessionSnapshot;
import com.bakaroo.bingo.backend.feature.game.repository.BingoRoomRepository;
import com.bakaroo.bingo.backend.feature.game.repository.DrawEventRepository;
import com.bakaroo.bingo.backend.feature.game.repository.GameSessionRepository;
import com.bakaroo.bingo.backend.feature.game.repository.PrizeEntitlementRepository;
import com.bakaroo.bingo.backend.feature.game.repository.TicketRepository;
import com.bakaroo.bingo.backend.feature.game.repository.WinClaimRepository;
import com.bakaroo.bingo.backend.feature.game.websocket.GameLiveDrawService;
import com.bakaroo.bingo.backend.feature.game.websocket.GameSessionStateChangedEvent;
import com.bakaroo.bingo.backend.feature.user.entity.User;
import com.bakaroo.bingo.backend.feature.user.entity.UserRole;
import com.bakaroo.bingo.backend.feature.user.repository.UserRepository;
import com.bakaroo.bingo.backend.feature.wallet.entity.Wallet;
import com.bakaroo.bingo.backend.feature.wallet.entity.WalletTransaction;
import com.bakaroo.bingo.backend.feature.wallet.entity.WalletTransactionType;
import com.bakaroo.bingo.backend.feature.wallet.repository.WalletRepository;
import com.bakaroo.bingo.backend.feature.wallet.repository.WalletTransactionRepository;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.DataAccessException;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.security.access.AccessDeniedException;
import com.bakaroo.bingo.backend.feature.auth.service.TransactionalStaffAuthorizationService;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.annotation.Scheduled;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

@Service
public class BingoGameService {

    private static final Logger log = LoggerFactory.getLogger(BingoGameService.class);
    private static final SecureRandom PUBLIC_TICKET_CODE_RANDOM = new SecureRandom();
    private static final int PUBLIC_TICKET_CODE_RESERVATION_MAX_ATTEMPTS = 10;
    private final ConcurrentHashMap<Long, ScheduledStartFailure> consecutiveScheduledStartFailures =
            new ConcurrentHashMap<>();

    private static final TypeReference<List<Integer>> INTEGER_LIST = new TypeReference<>() {
    };
    private static final int GRID_SIZE = 5;

    private record ScheduledStartFailure(Instant scheduledStartAt, AtomicInteger count) {
    }

    private record TicketPurchaseFingerprint(
            int count, BigDecimal expectedTicketPrice, String expectedCurrency) {
    }

    private final com.bakaroo.bingo.backend.feature.community.service.GameAccessService gameAccess;
    private final BingoRoomRepository bingoRoomRepository;
    private final GameSessionRepository gameSessionRepository;
    private final TicketRepository ticketRepository;
    private final DrawEventRepository drawEventRepository;
    private final WinClaimRepository winClaimRepository;
    private final PrizeEntitlementRepository prizeEntitlementRepository;
    private final UserRepository userRepository;
    private final WalletRepository walletRepository;
    private final WalletTransactionRepository walletTransactionRepository;
    private final FinancialLedgerService financialLedgerService;
    private final GameProperties gameProperties;
    private final GameSnapshotMapper snapshotMapper;
    private final BingoCardGenerator cardGenerator;
    private final BingoPatternEvaluator patternEvaluator;
    private final IdempotencyService idempotencyService;
    private final RequestHashService requestHashService;
    private final ObjectMapper objectMapper;
    private final GameLiveDrawService gameLiveDrawService;
    private final WinClaimSessionValidator winClaimSessionValidator;
    private final GameRefundService refunds;
    private final GameFundingService funding;
    private final GameWinnerService winners;
    private final com.bakaroo.bingo.backend.feature.game.config.GamePolicyProperties policy;
    private final TransactionTemplate isolatedSessionTransaction;
    private final RoomSessionCadenceService roomSessionCadence;
    private final ApplicationEventPublisher applicationEventPublisher;
    private final AuditLogService auditLogService;
    private final ScheduledSessionStartPolicyService scheduledSessionStartPolicy;
    private final GameDrawPolicyService gameDrawPolicyService;
    private final NotificationEventService notificationEvents;
    private final PrizeCreditControlService prizeCreditControl;
    private final GameSettlementReconciliationService settlementReconciliation;
    private final HistoricalClaimReconciliationService historicalClaimReconciliation;
    private final AutomaticClaimSweepFailureStore automaticClaimSweepFailureStore;
    private final TransactionalStaffAuthorizationService staffAuthorization;
    private GameReminderScheduler gameReminderScheduler;

    public BingoGameService(BingoRoomRepository bingoRoomRepository,
            GameSessionRepository gameSessionRepository,
            TicketRepository ticketRepository,
            DrawEventRepository drawEventRepository,
            WinClaimRepository winClaimRepository,
            PrizeEntitlementRepository prizeEntitlementRepository,
            UserRepository userRepository,
            WalletRepository walletRepository,
            WalletTransactionRepository walletTransactionRepository,
            GameProperties gameProperties,
            GameSnapshotMapper snapshotMapper,
            IdempotencyService idempotencyService,
            RequestHashService requestHashService,
            ObjectMapper objectMapper,
            ApplicationEventPublisher applicationEventPublisher,
            GameLiveDrawService gameLiveDrawService,
            com.bakaroo.bingo.backend.feature.community.service.GameAccessService gameAccess,
            GameFundingService funding, GameWinnerService winners, GameRefundService refunds,
            FinancialLedgerService financialLedgerService,
            com.bakaroo.bingo.backend.feature.game.config.GamePolicyProperties policy,
            PlatformTransactionManager transactionManager,
            RoomSessionCadenceService roomSessionCadence,
            AuditLogService auditLogService,
            ScheduledSessionStartPolicyService scheduledSessionStartPolicy,
            NotificationEventService notificationEvents,
            GameDrawPolicyService gameDrawPolicyService,
            PrizeCreditControlService prizeCreditControl,
            GameSettlementReconciliationService settlementReconciliation,
            HistoricalClaimReconciliationService historicalClaimReconciliation,
            AutomaticClaimSweepFailureStore automaticClaimSweepFailureStore,
            TransactionalStaffAuthorizationService staffAuthorization) {
        this.funding = funding;
        this.refunds = refunds;
        this.winners = winners;
        this.financialLedgerService = financialLedgerService;
        this.policy = policy;
        this.isolatedSessionTransaction = new TransactionTemplate(transactionManager);
        this.isolatedSessionTransaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.roomSessionCadence = roomSessionCadence;
        this.gameAccess = gameAccess;
        this.bingoRoomRepository = bingoRoomRepository;
        this.gameSessionRepository = gameSessionRepository;
        this.ticketRepository = ticketRepository;
        this.drawEventRepository = drawEventRepository;
        this.winClaimRepository = winClaimRepository;
        this.prizeEntitlementRepository = prizeEntitlementRepository;
        this.userRepository = userRepository;
        this.walletRepository = walletRepository;
        this.walletTransactionRepository = walletTransactionRepository;
        this.gameProperties = gameProperties;
        this.snapshotMapper = snapshotMapper;
        this.cardGenerator = new BingoCardGenerator();
        this.patternEvaluator = new BingoPatternEvaluator();
        this.idempotencyService = idempotencyService;
        this.requestHashService = requestHashService;
        this.objectMapper = objectMapper;
        this.applicationEventPublisher = applicationEventPublisher;
        this.auditLogService = auditLogService;
        this.scheduledSessionStartPolicy = scheduledSessionStartPolicy;
        this.notificationEvents = notificationEvents;
        this.gameDrawPolicyService = gameDrawPolicyService;
        this.prizeCreditControl = prizeCreditControl;
        this.settlementReconciliation = settlementReconciliation;
        this.historicalClaimReconciliation = historicalClaimReconciliation;
        this.automaticClaimSweepFailureStore = automaticClaimSweepFailureStore;
        this.staffAuthorization = staffAuthorization;
        this.gameLiveDrawService = gameLiveDrawService;
        this.winClaimSessionValidator = new WinClaimSessionValidator();
    }

    @Autowired(required = false)
    public void setGameReminderScheduler(GameReminderScheduler scheduler) {
        this.gameReminderScheduler = scheduler;
    }

    @Transactional(readOnly = true)
    public List<BingoRoomResponse> listRooms() {
        return bingoRoomRepository.findByActiveTrueOrderByNameAsc().stream().map(this::toRoomResponse).toList();
    }

    @Transactional(readOnly = true)
    public List<PlayerRoomResponse> listPlayerRooms() {
        return bingoRoomRepository.findByActiveTrueOrderByNameAsc().stream().map(this::toPlayerRoomResponse).toList();
    }

    @Transactional(readOnly = true)
    public Page<BingoRoomResponse> listAdminRooms(String query, Boolean active, Pageable pageable) {
        String normalizedQuery = query == null || query.isBlank() ? null : query.trim().toLowerCase(Locale.ROOT);
        Long roomId = null;
        if (normalizedQuery != null) {
            try {
                roomId = Long.valueOf(normalizedQuery);
            } catch (NumberFormatException ignored) {
                roomId = null;
            }
        }
        return bingoRoomRepository.searchAdminRooms(normalizedQuery, roomId, active, pageable)
                .map(this::toRoomResponse);
    }

    @Transactional(readOnly = true)
    public BingoRoomResponse getRoom(Long roomId) {
        return toRoomResponse(requireRoom(roomId));
    }

    @Transactional(readOnly = true)
    public PlayerRoomResponse getPlayerRoom(Long roomId) {
        BingoRoom room = bingoRoomRepository.findById(roomId)
                .filter(r -> r.isActive() || r.isPrivateRoom())
                .orElseThrow(() -> new NotFoundException("ROOM_NOT_FOUND", "Room not found"));
        gameAccess.requireRoomAccess(roomId);
        return toPlayerRoomResponse(room);
    }

    @Transactional(readOnly = true)
    public List<PlayerGameSessionResponse> listPlayerRoomSessions(Long roomId) {
        bingoRoomRepository.findById(roomId)
                .filter(r -> r.isActive() || r.isPrivateRoom())
                .orElseThrow(() -> new NotFoundException("ROOM_NOT_FOUND", "Room not found"));
        gameAccess.requireRoomAccess(roomId);
        return gameSessionRepository.findByRoomIdOrderByScheduledStartAtDesc(roomId).stream()
                .map(this::toPlayerSessionResponse).toList();
    }

    @Transactional(readOnly = true)
    public List<PlayerGameSessionResponse> listPlayerActiveSessions() {
        return gameSessionRepository.findOpenPublicRoomSessions().stream()
                        .filter(session -> ticketRepository.countBySessionId(session.getId())
                                < session.getSessionCapacitySnapshot())
                        .map(this::toPlayerSessionResponse)
                        .toList();
    }

    @Transactional(readOnly = true)
    public List<PlayerGameSessionResponse> listPlayerSessions(BingoUserPrincipal principal) {
        return gameSessionRepository.findPlayerVisibleSessions().stream()
                .filter(session -> !session.getRoom().isPrivateRoom()
                        || gameAccess.isMember(session.getRoom().getId(), principal.getUser().getId()))
                .map(this::toPlayerSessionResponse)
                .toList();
    }

    @Transactional(readOnly = true)
    public PlayerGameSessionResponse getPlayerSession(Long sessionId, BingoUserPrincipal principal) {
        User player = requirePlayer(principal);
        GameSession session = requireSession(sessionId);
        boolean inactivePublicRoom = !session.getRoom().isActive() && !session.getRoom().isPrivateRoom();
        boolean terminalSession = switch (session.getState()) {
            case CLOSED, SETTLED, CANCELLED -> true;
            default -> false;
        };
        if (inactivePublicRoom
                && (!terminalSession || !ticketRepository.existsBySessionIdAndOwnerId(sessionId, player.getId()))) {
            throw new NotFoundException("SESSION_NOT_FOUND", "Game session not found");
        }
        gameAccess.requireRoomAccess(session.getRoom().getId(), principal);
        return toPlayerSessionResponse(session);
    }

    /** Private invitations are sent only to the explicitly invited players. */
    public void notifyPrivateSessionInvitations(Long sessionId, List<Long> recipientUserIds) {
        GameSession session = gameSessionRepository.findById(sessionId)
                .orElseThrow(() -> new NotFoundException("SESSION_NOT_FOUND", "Game session not found"));
        if (!session.getRoom().isPrivateRoom() || session.getState() != GameSessionState.OPEN
                || recipientUserIds == null || recipientUserIds.isEmpty()) return;
        List<Long> recipients = recipientUserIds.stream().distinct().sorted().toList();
        String recipientDigest = digest(recipients.toString());
        notificationEvents.enqueueTemplated(new TemplatedNotificationEventRequest(
                "private-game-invitation:session:" + sessionId + ":players:" + recipientDigest,
                "PRIVATE_GAME_INVITATION_RECEIVED", NotificationCategory.PRIVATE_GAME,
                NotificationPriority.NORMAL, recipients.stream().limit(500).toList(),
                "/games/sessions/" + sessionId, Instant.now().plusSeconds(60L * 60 * 24 * 7),
                Map.of("gameName", session.getSessionName(), "roomName", session.getRoom().getName(),
                        "scheduledStartTime", session.getScheduledStartAt().toString())));
    }

    public void notifyPrivateInvitationAccepted(Long sessionId, Long hostId, Long acceptedPlayerId) {
        GameSession session = gameSessionRepository.findById(sessionId)
                .orElseThrow(() -> new NotFoundException("SESSION_NOT_FOUND", "Game session not found"));
        if (!session.getRoom().isPrivateRoom()) return;
        notificationEvents.enqueueTemplated(new TemplatedNotificationEventRequest(
                "private-game-accepted:session:" + sessionId + ":player:" + acceptedPlayerId,
                "PRIVATE_GAME_INVITATION_ACCEPTED", NotificationCategory.PRIVATE_GAME,
                NotificationPriority.NORMAL, List.of(hostId), "/games/sessions/" + sessionId,
                Instant.now().plusSeconds(60L * 60 * 24 * 30),
                Map.of("gameName", session.getSessionName(), "roomName", session.getRoom().getName())));
    }

    public void notifyPrivateGameStarted(Long sessionId) {
        GameSession session = gameSessionRepository.findById(sessionId)
                .orElseThrow(() -> new NotFoundException("SESSION_NOT_FOUND", "Game session not found"));
        if (!session.getRoom().isPrivateRoom() || session.getState() != GameSessionState.STARTED) return;
        notificationEvents.enqueueTemplatedForSessionParticipants(new TemplatedNotificationEventRequest(
                "private-game-started:session:" + sessionId, "PRIVATE_GAME_STARTED", NotificationCategory.PRIVATE_GAME,
                NotificationPriority.HIGH, List.of(), "/games/sessions/" + sessionId,
                Instant.now().plusSeconds(60L * 60 * 24),
                Map.of("gameName", session.getSessionName(), "roomName", session.getRoom().getName())), sessionId);
    }

    public void notifyPrivateGameClosed(Long sessionId, List<Long> recipientUserIds, String eventType) {
        if (!Set.of("PRIVATE_GAME_CANCELLED", "PRIVATE_GAME_DISABLED").contains(eventType)
                || recipientUserIds == null || recipientUserIds.isEmpty()) return;
        GameSession session = gameSessionRepository.findById(sessionId)
                .orElseThrow(() -> new NotFoundException("SESSION_NOT_FOUND", "Game session not found"));
        if (!session.getRoom().isPrivateRoom()) return;
        notificationEvents.enqueueTemplated(new TemplatedNotificationEventRequest(
                "private-game:" + eventType.toLowerCase(Locale.ROOT) + ":session:" + sessionId,
                eventType, NotificationCategory.PRIVATE_GAME, NotificationPriority.HIGH,
                recipientUserIds.stream().distinct().sorted().toList(), "/games/sessions/" + sessionId,
                Instant.now().plusSeconds(60L * 60 * 24 * 30),
                Map.of("gameName", session.getSessionName(), "roomName", session.getRoom().getName())));
    }

    public record SpectatorWinningTicket(
            List<List<Integer>> grid, List<BingoPatternType> winningPatterns, String ticketCode) {
        public SpectatorWinningTicket(List<List<Integer>> grid, List<BingoPatternType> winningPatterns) {
            this(grid, winningPatterns, "");
        }
    }

    public record SpectatorBoard(
            List<List<Integer>> grid,
            List<BingoPatternType> winningPatterns,
            List<SpectatorWinningTicket> winningTickets,
            boolean playerClaimSubmitted) {
        public SpectatorBoard(List<List<Integer>> grid, List<BingoPatternType> winningPatterns,
                List<SpectatorWinningTicket> winningTickets) {
            this(grid, winningPatterns, winningTickets, false);
        }
    }

    @Transactional(readOnly = true)
    public SpectatorBoard getSpectatorBoard(Long sessionId, BingoUserPrincipal principal) {
        getPlayerSession(sessionId, principal);
        GameSession session = requireSession(sessionId);
        List<Ticket> sold = ticketRepository.findBySessionIdOrderByIdAsc(sessionId);
        if (sold.isEmpty()) return new SpectatorBoard(List.of(), List.of(), List.of());
        Ticket displayed = sold.get(0);
        List<BingoPatternType> completed = new java.util.ArrayList<>();
        List<SpectatorWinningTicket> winningTickets = new ArrayList<>();
        if (session.getState() == GameSessionState.CLOSED || session.getState() == GameSessionState.SETTLED) {
            Map<Long, Set<BingoPatternType>> patternsByTicket = claimedWinningPatternsByTicket(sessionId);
            if (!patternsByTicket.isEmpty()) {
                Map<Long, Ticket> ticketsById = new LinkedHashMap<>();
                sold.forEach(ticket -> ticketsById.put(ticket.getId(), ticket));
                for (Map.Entry<Long, Set<BingoPatternType>> entry : patternsByTicket.entrySet()) {
                    Ticket ticket = ticketsById.get(entry.getKey());
                    if (ticket == null) {
                        throw new IllegalStateException("Winning ticket " + entry.getKey() + " was not found");
                    }
                    winningTickets.add(new SpectatorWinningTicket(
                            readGrid(ticket.getGridJson()), List.copyOf(entry.getValue()),
                            ticket.getPublicTicketCode()));
                }
                displayed = ticketsById.get(patternsByTicket.keySet().iterator().next());
                completed.addAll(patternsByTicket.get(displayed.getId()));
            }
        }
        boolean playerClaimSubmitted = winClaimRepository
                .existsBySessionIdAndPlayerInitiatedTrueAndServerValidationPassedTrueAndStatusIn(
                        sessionId, List.of(WinClaimStatus.PENDING_REVIEW, WinClaimStatus.APPROVED));
        return new SpectatorBoard(readGrid(displayed.getGridJson()), completed, winningTickets, playerClaimSubmitted);
    }

    @Transactional(readOnly = true)
    @PreAuthorize("hasAuthority('GAME_SESSION_VIEW')")
    public GameSessionResponse getSession(Long sessionId) {
        GameSession session = requireSession(sessionId);
        return toSessionResponse(session);
    }

    @Transactional(readOnly = true)
    @PreAuthorize("hasAuthority('GAME_SESSION_VIEW')")
    public List<SessionWinnerResponse> getSessionWinners(Long sessionId) {
        GameSession session = requireSession(sessionId);
        if (session.getState() != GameSessionState.CLOSED && session.getState() != GameSessionState.SETTLED) {
            return List.of();
        }

        Map<Long, Set<BingoPatternType>> winningPatternsByTicket = claimedWinningPatternsByTicket(sessionId);
        if (winningPatternsByTicket.isEmpty()) return List.of();

        Map<Long, Ticket> ticketsById = new LinkedHashMap<>();
        ticketRepository.findAllById(winningPatternsByTicket.keySet())
                .forEach(ticket -> ticketsById.put(ticket.getId(), ticket));

        Map<Long, String> playerNames = new LinkedHashMap<>();
        Map<Long, Set<BingoPatternType>> winningPatternsByPlayer = new LinkedHashMap<>();
        for (Map.Entry<Long, Set<BingoPatternType>> entry : winningPatternsByTicket.entrySet()) {
            Ticket ticket = ticketsById.get(entry.getKey());
            if (ticket == null) {
                throw new IllegalStateException("Winning ticket " + entry.getKey() + " was not found");
            }
            Long playerId = ticket.getOwner().getId();
            playerNames.putIfAbsent(playerId, ticket.getOwner().getDisplayName());
            winningPatternsByPlayer.computeIfAbsent(playerId, ignored -> new LinkedHashSet<>())
                    .addAll(entry.getValue());
        }

        return winningPatternsByPlayer.entrySet().stream()
                .map(entry -> new SessionWinnerResponse(
                        entry.getKey(), playerNames.get(entry.getKey()), List.copyOf(entry.getValue())))
                .toList();
    }

    private Map<Long, Set<BingoPatternType>> claimedWinningPatternsByTicket(Long sessionId) {
        Map<Long, Set<BingoPatternType>> claimed = new LinkedHashMap<>();
        for (WinClaim claim : winClaimRepository.findBySessionIdOrderByCreatedAtDesc(sessionId)) {
            if (!claim.isServerValidationPassed()
                    || (claim.getStatus() != WinClaimStatus.PENDING_REVIEW
                            && claim.getStatus() != WinClaimStatus.APPROVED)) {
                continue;
            }
            claimed.computeIfAbsent(claim.getTicket().getId(), ignored -> new LinkedHashSet<>())
                    .add(claim.getClaimedPattern());
        }
        return claimed;
    }

    @Transactional(readOnly = true)
    @PreAuthorize("hasAuthority('GAME_TICKET_VIEW')")
    public TicketResponse getAdminTicket(Long ticketId) {
        Ticket ticket = ticketRepository.findById(ticketId)
                .orElseThrow(() -> new NotFoundException("TICKET_NOT_FOUND", "Ticket not found"));
        return toTicketResponse(ticket);
    }

    @Transactional(readOnly = true)
    @PreAuthorize("hasAuthority('GAME_CLAIM_REVIEW')")
    public WinClaimResponse getAdminWinClaim(Long claimId) {
        WinClaim claim = winClaimRepository.findById(claimId)
                .orElseThrow(() -> new NotFoundException("WIN_CLAIM_NOT_FOUND", "Win claim not found"));
        return toWinClaimResponse(claim);
    }

    @Transactional(readOnly = true)
    public Page<TicketResponse> getMyTickets(Long sessionId, BingoUserPrincipal principal, Pageable pageable) {
        User player = requirePlayer(principal);
        GameSession session = requireSession(sessionId);
        gameAccess.requireRoomAccess(session.getRoom().getId(), principal);
        var eligibility = winningTicketsByPattern(session);
        return ticketRepository.findBySessionIdAndOwnerId(sessionId, player.getId(), pageable)
                .map(ticket -> toTicketResponse(ticket, eligibility));
    }

    @Transactional(readOnly = true)
    public Page<PlayerGameHistoryResponse> getPlayerGameHistory(BingoUserPrincipal principal, Pageable pageable) {
        User player = requirePlayer(principal);
        return ticketRepository.findPlayerGameHistory(player.getId(), pageable);
    }

    @Transactional(readOnly = true)
    @PreAuthorize("hasAuthority('GAME_TICKET_VIEW')")
    public Page<TicketResponse> getAdminPlayerTickets(Long playerId, Pageable pageable) {
        requirePlayerTarget(playerId);
        return ticketRepository.findByOwnerIdOrderByPurchasedAtDesc(playerId, pageable)
                .map(this::toTicketResponse);
    }

    @Transactional(readOnly = true)
    @PreAuthorize("hasAuthority('GAME_TICKET_VIEW')")
    public Page<SessionTicketLookupResponse> getAdminSessionTickets(Long sessionId, String query, Pageable pageable) {
        if (!gameSessionRepository.existsById(sessionId)) {
            throw new NotFoundException("SESSION_NOT_FOUND", "Session not found");
        }

        String normalizedQuery = query == null || query.isBlank()
                ? null
                : query.trim().toLowerCase(Locale.ROOT);
        boolean ticketIdQuery = normalizedQuery != null && normalizedQuery.matches("#\\d+");
        String phoneQuery = normalizedQuery == null || ticketIdQuery
                ? null
                : normalizedQuery.replaceAll("\\D", "");
        if (phoneQuery != null && phoneQuery.startsWith("0")) {
            phoneQuery = phoneQuery.substring(1);
        }
        if (phoneQuery != null && phoneQuery.isBlank()) {
            phoneQuery = null;
        }

        Long ticketId = null;
        if (ticketIdQuery) {
            try {
                ticketId = Long.valueOf(normalizedQuery.substring(1));
            } catch (NumberFormatException ignored) {
                ticketId = null;
            }
        }

        return ticketRepository.searchBySessionId(sessionId, normalizedQuery, phoneQuery, ticketId, pageable);
    }

    @Transactional(readOnly = true)
    @PreAuthorize("hasAuthority('GAME_CLAIM_REVIEW')")
    public Page<WinClaimResponse> getAdminPlayerWinClaims(Long playerId, Pageable pageable) {
        requirePlayerTarget(playerId);
        return winClaimRepository.findByClaimantIdOrderByCreatedAtDesc(playerId, pageable)
                .map(this::toWinClaimResponse);
    }

    @Transactional(readOnly = true)
    public List<DrawEventResponse> getDrawsAfter(Long sessionId, Integer afterSequence) {
        gameAccess.requireRoomAccess(requireSession(sessionId).getRoom().getId());
        List<DrawEvent> draws = afterSequence == null
                ? drawEventRepository.findBySessionIdOrderBySequenceNoAsc(sessionId)
                : drawEventRepository.findBySessionIdAndSequenceNoGreaterThanOrderBySequenceNoAsc(sessionId,
                        afterSequence);
        return draws.stream().map(this::toDrawResponse).toList();
    }

    @Transactional
    public BingoRoomResponse createRoom(BingoRoomRequest request) {
        requireSessionStartTicketCutoff(request.ticketSalesCloseOnSessionStart());
        validateRoomPrizeConfiguration(request);
        BingoRoom room = new BingoRoom();
        room.setName(request.name().trim());
        room.setDescription(request.description());
        room.setTicketPrice(MoneyValues.money(request.ticketPrice()));
        room.setPrizePercentage(request.prizePercentage() == null ? BigDecimal.ZERO : request.prizePercentage());
        room.setCurrency(request.currency().trim().toUpperCase());
        room.setTimezone(request.timezone().trim());
        room.setScheduleRule(request.scheduleRule().trim());
        room.setSessionCapacity(
                request.sessionCapacity() > 0 ? request.sessionCapacity() : gameProperties.sessionCapacity());
        room.setMaxTicketsPerPlayer(request.maxTicketsPerPlayer() > 0 ? request.maxTicketsPerPlayer()
                : gameProperties.maxTicketsPerPlayer());
        room.setTicketSalesCloseOnSessionStart(request.ticketSalesCloseOnSessionStart());
        room.setAllowMultipleWinnersPerPrize(request.allowMultipleWinnersPerPrize());
        room.setActive(request.active());
        room.setConfiguredPatternsJson(writePatterns(request.configuredPrizes().stream()
                .map(BingoPrizeConfigRequest::prizeType)
                .toList()));
        room.setConfiguredPrizesJson(writePrizes(request.configuredPrizes()));
        String actorName = currentActorDisplayName();
        room.setCreatedByDisplayName(actorName);
        room.setUpdatedByDisplayName(actorName);
        BingoRoom savedRoom = bingoRoomRepository.saveAndFlush(room);
        if (savedRoom.isActive()) roomSessionCadence.ensureNextSession(savedRoom.getId());
        return toRoomResponse(savedRoom);
    }

    /** Admin-only entry point used by the Admin API. Scheduler-created sessions bypass this API intentionally. */
    @Transactional
    public BingoRoomResponse createRoomForAdmin(BingoUserPrincipal principal, BingoRoomRequest request) {
        requireStaffPermission(principal, "GAME_ROOM_MANAGE");
        return createRoom(request);
    }

    @Transactional
    public BingoRoomResponse updateRoom(Long roomId, BingoRoomRequest request) {
        requireSessionStartTicketCutoff(request.ticketSalesCloseOnSessionStart());
        validateRoomPrizeConfiguration(request);
        BingoRoom room = requireRoom(roomId);
        boolean wasActive = room.isActive();
        if (request.version() == null) {
            throw new BadRequestException("ROOM_VERSION_REQUIRED", "Room version is required when updating configuration");
        }
        if (request.version().longValue() != room.getVersion()) {
            throw new ConflictException("ROOM_VERSION_CONFLICT", "Room configuration has changed; reload before updating");
        }
        room.setName(request.name().trim());
        room.setDescription(request.description());
        room.setTicketPrice(MoneyValues.money(request.ticketPrice()));
        room.setPrizePercentage(request.prizePercentage() == null ? BigDecimal.ZERO : request.prizePercentage());
        room.setCurrency(request.currency().trim().toUpperCase());
        room.setTimezone(request.timezone().trim());
        room.setScheduleRule(request.scheduleRule().trim());
        room.setSessionCapacity(
                request.sessionCapacity() > 0 ? request.sessionCapacity() : gameProperties.sessionCapacity());
        room.setMaxTicketsPerPlayer(request.maxTicketsPerPlayer() > 0 ? request.maxTicketsPerPlayer()
                : gameProperties.maxTicketsPerPlayer());
        room.setTicketSalesCloseOnSessionStart(request.ticketSalesCloseOnSessionStart());
        room.setAllowMultipleWinnersPerPrize(request.allowMultipleWinnersPerPrize());
        room.setActive(request.active());
        room.setConfiguredPatternsJson(writePatterns(request.configuredPrizes().stream()
                .map(BingoPrizeConfigRequest::prizeType)
                .toList()));
        room.setConfiguredPrizesJson(writePrizes(request.configuredPrizes()));
        room.setUpdatedByDisplayName(currentActorDisplayName());
        bingoRoomRepository.saveAndFlush(room);
        if (!wasActive && room.isActive()) roomSessionCadence.ensureNextSession(roomId);
        return toRoomResponse(room);
    }

    @Transactional
    public BingoRoomResponse updateRoomForAdmin(BingoUserPrincipal principal, Long roomId, BingoRoomRequest request) {
        requireStaffPermission(principal, "GAME_ROOM_MANAGE");
        return updateRoom(roomId, request);
    }

    @Transactional
    public GameSessionResponse createSession(Long roomId, GameSessionRequest request) {
        if (Boolean.FALSE.equals(request.ticketSalesCloseOnSessionStart())) {
            throw new BadRequestException("TICKET_SALES_MUST_CLOSE_AT_SESSION_START",
                    "Ticket sales must close when the session starts");
        }
        BingoRoom room = requireRoom(roomId);
        if (!room.isActive()) {
            throw new ConflictException("ROOM_INACTIVE", "Sessions cannot be created for an inactive room");
        }
        if (!request.scheduledStartAt().isAfter(Instant.now())) {
            throw new BadRequestException("SESSION_START_MUST_BE_FUTURE",
                    "Scheduled session start must be in the future");
        }
        if (request.state() != null && request.state() != GameSessionState.DRAFT
                && request.state() != GameSessionState.OPEN) {
            throw new BadRequestException("INVALID_INITIAL_SESSION_STATE",
                    "New sessions must start in DRAFT or OPEN state");
        }
        if (gameSessionRepository.findByRoomIdAndScheduledStartAt(roomId, request.scheduledStartAt()).isPresent()) {
            throw new ConflictException("SESSION_ALREADY_EXISTS",
                    "A session already exists for that room and start time");
        }

        GameSession session = new GameSession();
        session.setMinimumHouseMarginBps(policy.minimumHouseMarginBps());
        session.setSessionCostReserve(MoneyValues.money(policy.sessionCostReserve()));
        session.setClaimWindowSeconds(policy.claimWindow().toSeconds());
        session.setRoom(room);
        session.setSessionName(request.sessionName().trim());
        session.setState(request.state() == null ? GameSessionState.DRAFT : request.state());
        session.setScheduledStartAt(request.scheduledStartAt());
        session.setAutoScheduled(false);
        session.setTicketPriceSnapshot(
                MoneyValues.money(request.ticketPrice() != null ? request.ticketPrice() : room.getTicketPrice()));
        session.setPrizePercentageSnapshot(request.prizePercentage() != null
                ? request.prizePercentage() : room.getPrizePercentage());
        session.setCurrencySnapshot(
                request.currency() != null ? request.currency().trim().toUpperCase() : room.getCurrency());
        int requestedCapacity = request.sessionCapacity() == null
                ? room.getSessionCapacity() : request.sessionCapacity();
        validateRequestedSessionCapacity(room, requestedCapacity);
        session.setSessionCapacitySnapshot(requestedCapacity);
        session.setMaxTicketsPerPlayerSnapshot(
                request.maxTicketsPerPlayer() != null ? request.maxTicketsPerPlayer() : room.getMaxTicketsPerPlayer());
        // New sessions use the owner-approved cutoff even when inheriting from a
        // legacy room whose saved setting is still false.
        session.setTicketSalesCloseOnSessionStart(true);
        session.setAllowMultipleWinnersPerPrize(
                request.allowMultipleWinnersPerPrize() != null ? request.allowMultipleWinnersPerPrize()
                        : false);
        session.setPatternsSnapshotJson(writePatterns(
                request.configuredPatterns() != null ? request.configuredPatterns() : roomPatterns(room)));
        if (request.configuredPrizes() != null) {
            session.setPrizesSnapshotJson(writePrizes(request.configuredPrizes()));
        } else {
            session.setPrizesSnapshotJson(writePrizeConfigs(roomPrizes(room)));
        }
        validateSessionPrizeConfiguration(session);
        try {
            GameSession saved = gameSessionRepository.saveAndFlush(session);
            if (saved.getState() == GameSessionState.OPEN && !room.isPrivateRoom()) {
                enqueuePublicSessionAvailable(saved, "GAME_AVAILABLE", "game-available:session:");
            }
            return toSessionResponse(saved);
        } catch (DataIntegrityViolationException exception) {
            if (isDuplicateRoomScheduleViolation(exception)) {
                throw new ConflictException("SESSION_ALREADY_EXISTS",
                        "A session already exists for that room and start time");
            }
            throw exception;
        }
    }

    @Transactional
    public IdempotentResult<GameSessionResponse> createSessionForAdmin(BingoUserPrincipal principal, Long roomId,
            GameSessionRequest request, String idempotencyKey) {
        requireStaffPermission(principal, "GAME_SESSION_CREATE");
        String path = "/api/v1/admin/rooms/" + roomId + "/sessions";
        String hash = requestHashService.hash("POST", path, request);
        String operationId = UUID.randomUUID().toString();
        return idempotencyService.execute(principal.getUser().getId(), idempotencyKey, hash, operationId,
                HttpStatus.OK.value(), GameSessionResponse.class, () -> createSession(roomId, request));
    }

    @Transactional
    public GameSessionResponse updateSessionState(Long sessionId, GameSessionStateUpdateRequest request) {
        return updateSessionState(sessionId, request, null);
    }

    private GameSessionResponse updateSessionState(Long sessionId, GameSessionStateUpdateRequest request, User actor) {
        GameSession session = gameSessionRepository.findByIdForUpdate(sessionId)
                .orElseThrow(() -> new NotFoundException("SESSION_NOT_FOUND", "Game session not found"));
        if (request.version() != null && request.version() != session.getVersion()) {
            throw new ConflictException("SESSION_VERSION_CONFLICT",
                    "Session has changed since it was loaded; reload before changing its state");
        }
        GameSessionState current = session.getState();
        GameSessionState next = request.state();
        if (!current.canTransitionTo(next)) {
            throw new ConflictException("INVALID_SESSION_STATE_TRANSITION",
                    "Cannot transition session from " + current + " to " + next);
        }
        if (next == GameSessionState.STARTED) {
            if (ticketRepository.countBySessionId(sessionId) == 0) {
                throw new ConflictException("SESSION_NO_TICKETS_SOLD",
                        "This game cannot be started because no tickets have been sold.");
            }
            preparePrivateGamePrizePool(session);
            validateSessionPrizeConfiguration(session);
        }
        if (next == GameSessionState.CANCELLED) {
            if (drawEventRepository.countBySessionId(sessionId) > 0) {
                throw new ConflictException("SESSION_ALREADY_DRAWN", "A game cannot be cancelled after the first draw");
            }
            if (ticketRepository.countBySessionId(sessionId) > 0) {
                refunds.refund(session, actor == null ? null : actor.getId());
            }
            notificationEvents.invalidateGameReminderSchedules(sessionId);
        }
        if (next == GameSessionState.CLOSED) {
            if (drawEventRepository.countBySessionId(sessionId) < 75) {
                throw new ConflictException("SESSION_DRAWS_INCOMPLETE",
                        "All 75 numbers must be drawn before closing the game");
            }
            if (!isCurrentDrawClaimWindowClosed(session)) {
                throw new ConflictException("CLAIM_WINDOW_OPEN",
                        "The final ball claim window must close before closing the game");
            }
        }
        if (next == GameSessionState.SETTLED) {
            if (session.getClaimWindowSeconds() == null || session.getEndedAt() == null
                    || !ClaimDeadlinePolicy.isExpired(
                            session.getEndedAt().plusSeconds(session.getClaimWindowSeconds()), Instant.now())) {
                throw new ConflictException("CLAIM_WINDOW_OPEN", "The claim window must expire before final settlement");
            }
            if (winClaimRepository.countBySessionIdAndStatus(sessionId, WinClaimStatus.PENDING_REVIEW) > 0
                    || winClaimRepository.countBySessionIdAndStatusAndPlayerInitiatedFalse(
                            sessionId, WinClaimStatus.FAILED_SERVER_VALIDATION) > 0) {
                throw new ConflictException("SESSION_HAS_UNRESOLVED_OBLIGATIONS",
                        "Resolve pending or failed claims before settling the session");
            }
            if (!unclaimedWinningTickets(session).isEmpty()) {
                throw new ConflictException("SESSION_HAS_UNCLAIMED_WINS",
                        "Automatic claim processing has not resolved every eligible winning ticket. Retry or investigate claim recovery before settling the session");
            }
            if (prizeEntitlementRepository.countBySessionIdAndStatus(
                    sessionId, PrizeEntitlementStatus.PENDING) > 0) {
                throw new ConflictException("SESSION_HAS_PENDING_PRIZE_ENTITLEMENTS",
                        "Settle approved prizes before finalizing the session");
            }
            GameSettlementReconciliationService.Result reconciliation =
                    settlementReconciliation.inspect(sessionId);
            if (!reconciliation.reconciled()) {
                if (actor != null) {
                    scheduleSettlementReconciliationAudit(actor, sessionId, reconciliation.exceptions());
                }
                throw new ConflictException("SESSION_FINANCIAL_RECONCILIATION_REQUIRED",
                        "Financial reconciliation exceptions must be reviewed and explicitly remediated before settlement");
            }
            if (!historicalClaimReconciliation.assess(session).complete()) {
                throw new ConflictException("SESSION_HAS_UNRESOLVED_OBLIGATIONS",
                        "Historical winning tickets, patterns, or dispositions require reconciliation before settlement");
            }
        }
        session.setState(next);
        if (next == GameSessionState.STARTED) {
            Instant startedAt = Instant.now();
            session.setStartedAt(startedAt);
            gameDrawPolicyService.snapshotForSession(session, startedAt);
        }
        if (session.getEndedAt() == null && (next == GameSessionState.CLOSED || next == GameSessionState.CANCELLED)) {
            session.setEndedAt(Instant.now());
        }
        if (next == GameSessionState.OPEN && current == GameSessionState.DRAFT && !session.getRoom().isPrivateRoom()) {
            enqueuePublicSessionAvailable(session, "GAME_REGISTRATION_OPENED", "game-registration-opened:session:");
        }
        if (next == GameSessionState.STARTED) {
            enqueueSessionParticipants(session, "GAME_STARTED", "game-started:session:",
                    Map.of("gameName", session.getSessionName(), "roomName", session.getRoom().getName()),
                    NotificationPriority.HIGH);
            if (session.isTicketSalesCloseOnSessionStart()) {
                enqueueSessionParticipants(session, "GAME_TICKET_SALES_CLOSED", "game-sales-closed:session:",
                        Map.of("gameName", session.getSessionName(), "roomName", session.getRoom().getName()),
                        NotificationPriority.NORMAL);
            }
        }
        if (next == GameSessionState.CLOSED) {
            enqueueSessionParticipants(session, "GAME_COMPLETED", "game-completed:session:",
                    Map.of("gameName", session.getSessionName(), "roomName", session.getRoom().getName()),
                    NotificationPriority.NORMAL);
        }
        if (next == GameSessionState.SETTLED) {
            enqueueSessionParticipants(session, "GAME_RESULTS_AVAILABLE", "game-results:session:",
                    Map.of("gameName", session.getSessionName(), "roomName", session.getRoom().getName()),
                    NotificationPriority.NORMAL);
        }
        if (next == GameSessionState.CLOSED) {
            roomSessionCadence.scheduleAfterSuccessfulCompletion(session, session.getEndedAt());
        }
        applicationEventPublisher.publishEvent(
                new GameSessionStateChangedEvent(sessionId, session.getState()));
        if (actor != null) {
            auditLogService.record(actor, "UPDATE_SESSION_STATE", "GAME_SESSION", sessionId, null, null,
                    Map.of("fromState", current.name(), "toState", next.name(), "outcome", "SUCCESS"));
        }
        return toSessionResponse(session);
    }

    @Transactional
    public IdempotentResult<GameSessionResponse> updateSessionStateForAdmin(BingoUserPrincipal principal, Long sessionId,
            GameSessionStateUpdateRequest request, String idempotencyKey) {
        if (principal == null || !principal.isEnabled()) {
            throw new AccessDeniedException("An active staff account is required");
        }
        if (request == null || request.state() == null) {
            throw new BadRequestException("SESSION_STATE_REQUIRED", "A target session state is required");
        }
        requireStaffPermission(principal, sessionStatePermission(request.state()));
        String path = "/api/v1/admin/sessions/" + sessionId + "/state";
        String hash = requestHashService.hash("PUT", path, request);
        String operationId = UUID.randomUUID().toString();
        return idempotencyService.execute(principal.getUser().getId(), idempotencyKey, hash, operationId,
                HttpStatus.OK.value(), GameSessionResponse.class,
                () -> updateSessionState(sessionId, request, principal.getUser()));
    }

    /** Starts every due OPEN session under its row lock; repeat sweeps and manual start races are harmless. */
    @AuditLogExcluded
    public int startDueScheduledSessions(Instant now) {
        Instant graceCutoff = now.minus(Duration.ofMinutes(scheduledSessionStartPolicy.gracePeriodMinutes()));
        int minimumTicketSalesPercentage = scheduledSessionStartPolicy.minimumTicketSalesPercentage();
        consecutiveScheduledStartFailures.entrySet().removeIf(
                entry -> entry.getValue().scheduledStartAt().isBefore(graceCutoff));
        List<GameSession> dueSessions = gameSessionRepository
                .findDueScheduledSessionsWithinGrace(GameSessionState.OPEN, graceCutoff, now);
        int started = 0;
        int failed = 0;
        for (GameSession dueSession : dueSessions) {
            Long sessionId = dueSession.getId();
            Instant scheduledStartAt = dueSession.getScheduledStartAt();
            try {
                Boolean didStart = isolatedSessionTransaction.execute(status -> {
                    GameSession session = gameSessionRepository.findByIdForUpdate(sessionId).orElse(null);
                    if (session == null || session.getState() != GameSessionState.OPEN
                            || session.getScheduledStartAt().isAfter(now)
                            || session.getScheduledStartAt().isBefore(graceCutoff)) return false;
                    long ticketCount = ticketRepository.countBySessionId(sessionId);
                    long requiredTicketCount = Math.max(1L, ((long) session.getSessionCapacitySnapshot()
                            * minimumTicketSalesPercentage + 99L) / 100L);
                    if (ticketCount < requiredTicketCount) {
                        boolean deferred = roomSessionCadence.deferSessionToNextCadence(session, now);
                        if (deferred) {
                            log.atInfo().addKeyValue("operation", "scheduled_session_start")
                                    .addKeyValue("outcome", "ticket_sales_below_threshold")
                                    .addKeyValue("sessionId", sessionId)
                                    .addKeyValue("ticketCount", ticketCount)
                                    .addKeyValue("requiredTicketCount", requiredTicketCount)
                                    .addKeyValue("minimumTicketSalesPercentage", minimumTicketSalesPercentage)
                                    .addKeyValue("deferredToNextCadence", true)
                                    .log("Scheduled session did not meet the minimum ticket sales threshold");
                        }
                        return false;
                    }
                    preparePrivateGamePrizePool(session);
                    validateSessionPrizeConfiguration(session);
                    session.setState(GameSessionState.STARTED);
                    session.setStartedAt(session.getScheduledStartAt());
                    gameDrawPolicyService.snapshotForSession(session, session.getScheduledStartAt());
                    enqueueSessionParticipants(session, "GAME_STARTED", "game-started:session:",
                            Map.of("gameName", session.getSessionName(), "roomName", session.getRoom().getName()),
                            NotificationPriority.HIGH);
                    if (session.isTicketSalesCloseOnSessionStart()) {
                        enqueueSessionParticipants(session, "GAME_TICKET_SALES_CLOSED", "game-sales-closed:session:",
                                Map.of("gameName", session.getSessionName(), "roomName", session.getRoom().getName()),
                                NotificationPriority.NORMAL);
                    }
                    applicationEventPublisher.publishEvent(
                            new GameSessionStateChangedEvent(sessionId, session.getState()));
                    auditLogService.record(null, "START_DUE_SCHEDULED_SESSIONS", "GAME_SESSION", sessionId, null,
                            UUID.randomUUID().toString(),
                            Map.of("schemaVersion", 1, "outcome", "SUCCESS",
                                    "service", "BingoGameService", "method", "startDueScheduledSessions",
                                    "scheduledStartAt", session.getScheduledStartAt().toString(),
                                    "trigger", "scheduled-session-start"));
                    return true;
                });
                if (Boolean.TRUE.equals(didStart)) started++;
                consecutiveScheduledStartFailures.remove(sessionId);
            } catch (RuntimeException exception) {
                failed++;
                int consecutiveFailures = consecutiveScheduledStartFailures.compute(sessionId, (ignored, previous) -> {
                    if (previous == null || !previous.scheduledStartAt().equals(scheduledStartAt)) {
                        return new ScheduledStartFailure(scheduledStartAt, new AtomicInteger(1));
                    }
                    previous.count().incrementAndGet();
                    return previous;
                }).count().get();
                log.atError().addKeyValue("operation", "scheduled_session_start")
                        .addKeyValue("outcome", "failed").addKeyValue("sessionId", sessionId)
                        .addKeyValue("consecutiveFailures", consecutiveFailures)
                        .addKeyValue("alert", consecutiveFailures >= 3 ? "REPEATED_SESSION_START_FAILURE" : "NONE")
                        .addKeyValue("failureType", exception.getClass().getSimpleName())
                        .setCause(exception).log("Due session could not start; other sessions will continue");
            }
        }
        if (failed > 0) {
            log.atWarn().addKeyValue("operation", "scheduled_session_start_batch")
                    .addKeyValue("outcome", "partial_failure").addKeyValue("dueSessionCount", dueSessions.size())
                    .addKeyValue("startedSessionCount", started).addKeyValue("failedSessionCount", failed)
                    .log("One or more due sessions need operator attention");
        }
        return started;
    }

    @Transactional
    public GameSessionResponse updateSession(Long sessionId, GameSessionUpdateRequest request) {
        GameSession session = gameSessionRepository.findByIdForUpdate(sessionId)
                .orElseThrow(() -> new NotFoundException("SESSION_NOT_FOUND", "Game session not found"));
        if (request.version() != session.getVersion()) {
            throw new ConflictException("SESSION_VERSION_CONFLICT",
                    "Session has changed since it was loaded; reload before saving your edits");
        }
        GameSessionState current = session.getState();
        if (current != GameSessionState.DRAFT && current != GameSessionState.OPEN) {
            throw new ConflictException("SESSION_NOT_EDITABLE", "Only draft or open sessions can be edited");
        }
        if (request.state() != current && !(current == GameSessionState.DRAFT
                && request.state() == GameSessionState.OPEN)) {
            throw new ConflictException("INVALID_SESSION_STATE_TRANSITION",
                    "Sessions can only be changed from draft to open while editing");
        }
        Instant oldScheduledStartAt = session.getScheduledStartAt();
        session.setSessionName(request.sessionName().trim());
        session.setScheduledStartAt(request.scheduledStartAt());
        session.setState(request.state());
        if (request.ticketPrice() != null) session.setTicketPriceSnapshot(MoneyValues.money(request.ticketPrice()));
        if (request.prizePercentage() != null) {
            session.setPrizePercentageSnapshot(request.prizePercentage());
        }
        if (request.currency() != null) session.setCurrencySnapshot(request.currency().trim().toUpperCase(Locale.ROOT));
        if (request.sessionCapacity() != null) {
            validateRequestedSessionCapacity(session.getRoom(), request.sessionCapacity());
            session.setSessionCapacitySnapshot(request.sessionCapacity());
        }
        if (request.maxTicketsPerPlayer() != null) session.setMaxTicketsPerPlayerSnapshot(request.maxTicketsPerPlayer());
        // Existing session snapshots are historical terms. Preserve them on
        // edits; new sessions always use the required cutoff.
        if (request.allowMultipleWinnersPerPrize() != null) {
            session.setAllowMultipleWinnersPerPrize(request.allowMultipleWinnersPerPrize());
        }
        if (request.configuredPrizes() != null) {
            session.setPatternsSnapshotJson(writePatterns(request.configuredPatterns() != null
                    ? request.configuredPatterns()
                    : request.configuredPrizes().stream().map(BingoPrizeConfigRequest::prizeType).toList()));
            session.setPrizesSnapshotJson(writePrizes(request.configuredPrizes()));
            validateSessionPrizeConfiguration(session);
        }
        if (!oldScheduledStartAt.equals(session.getScheduledStartAt())) {
            notificationEvents.invalidateGameReminderSchedules(sessionId);
            String scheduleEvent = session.getScheduledStartAt().isAfter(oldScheduledStartAt)
                    ? "GAME_DELAYED" : "GAME_RESCHEDULED";
            enqueueSessionParticipants(session, scheduleEvent,
                    scheduleEvent.toLowerCase(Locale.ROOT) + ":session:" + sessionId + ":time:" + session.getScheduledStartAt().toEpochMilli(),
                    Map.of("gameName", session.getSessionName(), "roomName", session.getRoom().getName(),
                            "scheduledStartTime", session.getScheduledStartAt().toString()), NotificationPriority.HIGH);
        }
        if (current == GameSessionState.DRAFT && session.getState() == GameSessionState.OPEN
                && !session.getRoom().isPrivateRoom()) {
            enqueuePublicSessionAvailable(session, "GAME_REGISTRATION_OPENED", "game-registration-opened:session:");
        }
        return toSessionResponse(gameSessionRepository.saveAndFlush(session));
    }

    private void requireSessionStartTicketCutoff(boolean closeAtSessionStart) {
        if (!closeAtSessionStart) {
            throw new BadRequestException("TICKET_SALES_MUST_CLOSE_AT_SESSION_START",
                    "Ticket sales must close when the session starts");
        }
    }

    @Transactional
    public IdempotentResult<GameSessionResponse> updateSessionForAdmin(BingoUserPrincipal principal, Long sessionId,
            GameSessionUpdateRequest request, String idempotencyKey) {
        requireStaffPermission(principal, "GAME_SESSION_UPDATE");
        String path = "/api/v1/admin/sessions/" + sessionId;
        String hash = requestHashService.hash("PUT", path, request);
        String operationId = UUID.randomUUID().toString();
        return idempotencyService.execute(principal.getUser().getId(), idempotencyKey, hash, operationId,
                HttpStatus.OK.value(), GameSessionResponse.class, () -> updateSession(sessionId, request));
    }

    @Transactional
    public IdempotentResult<TicketPurchaseResponse> purchaseTicket(Long sessionId, BingoUserPrincipal principal,
            String idempotencyKey) {
        return purchaseTicket(sessionId, principal, idempotencyKey, null, null);
    }

    @Transactional
    public IdempotentResult<TicketPurchaseResponse> purchaseTicket(Long sessionId, BingoUserPrincipal principal,
            String idempotencyKey, BigDecimal expectedTicketPrice, String expectedCurrency) {
        return purchaseTicketInTransaction(sessionId, principal, idempotencyKey, expectedTicketPrice,
                expectedCurrency);
    }

    private IdempotentResult<TicketPurchaseResponse> purchaseTicketInTransaction(Long sessionId,
            BingoUserPrincipal principal, String idempotencyKey, BigDecimal expectedTicketPrice,
            String expectedCurrency) {
        User player = requirePlayer(principal);
        GameSession session = gameSessionRepository.findByIdForUpdate(sessionId)
                .orElseThrow(() -> new NotFoundException("SESSION_NOT_FOUND", "Game session not found"));
        BingoRoom room = session.getRoom();
        gameAccess.requireRoomAccess(room.getId(), principal);
        String requestHash = requestHashService.hash("POST", "/api/v1/sessions/" + sessionId + "/tickets",
                new TicketPurchaseFingerprint(1, expectedTicketPrice, expectedCurrency));
        String operationId = UUID.randomUUID().toString();

        return idempotencyService.execute(player.getId(), idempotencyKey, requestHash, operationId,
                HttpStatus.CREATED.value(), TicketPurchaseResponse.class, () -> {
                    validateTicketSaleOpen(session);
                    validateTicketPurchaseQuote(session, expectedTicketPrice, expectedCurrency);
                    if (!room.isActive()) {
                        throw new ConflictException("ROOM_INACTIVE", "Ticket sales are closed for this room");
                    }
                    ensureGameCurrency(session, room);
                    enforceSessionCapacity(session);
                    enforcePlayerTicketLimit(session, player);

                    ensureWallet(player);
                    Wallet wallet = walletRepository.findByOwnerIdForUpdate(player.getId())
                            .orElseThrow(() -> new NotFoundException("WALLET_NOT_FOUND", "Player wallet not found"));
                    if (!wallet.getCurrency().equals(session.getCurrencySnapshot())) {
                        throw new ConflictException("CURRENCY_MISMATCH", "Ticket currency must match the funding wallet");
                    }
                    BigDecimal price = MoneyValues.money(session.getTicketPriceSnapshot());
                    BigDecimal transferableBefore = wallet.getAvailableBalance();
                    BigDecimal promotionalBefore = wallet.getPromotionalBalance();
                    if (transferableBefore.add(promotionalBefore).compareTo(price) < 0) {
                        throw new ConflictException("INSUFFICIENT_BALANCE",
                                "Available cash and promotional balance are insufficient to buy this ticket");
                    }

                    BigDecimal promotionalUsed = MoneyValues.money(promotionalBefore.min(price));
                    BigDecimal transferableUsed = MoneyValues.money(price.subtract(promotionalUsed));
                    BigDecimal transferableAfter = MoneyValues.money(transferableBefore.subtract(transferableUsed));
                    BigDecimal promotionalAfter = MoneyValues.money(promotionalBefore.subtract(promotionalUsed));

                    wallet.setAvailableBalance(transferableAfter);
                    wallet.setPromotionalBalance(promotionalAfter);
                    walletRepository.save(wallet);

                    Ticket ticket = new Ticket();
                    ticket.setSession(session);
                    ticket.setOwner(player);
                    ticket.setOperationId(operationId);
                    ticket.setPublicTicketCode(reservePublicTicketCode());
                    ticket.setGridJson(writeGrid(generateValidTicketCard().grid()));
                    ticket.setWalletFundingSnapshotJson(writeFundingSnapshot(transferableUsed, promotionalUsed,
                            transferableBefore, promotionalBefore, transferableAfter, promotionalAfter));
                    ticket = ticketRepository.save(ticket);

                    walletTransactionRepository.save(WalletTransaction.create(
                            wallet,
                            operationId,
                            WalletTransactionType.TICKET_PURCHASE_DEBIT,
                            price,
                            transferableBefore,
                            transferableAfter,
                            promotionalBefore,
                            promotionalAfter,
                            wallet.getCurrency(),
                            "BINGO_TICKET",
                            ticket.getId(),
                            session.getSessionName(),
                            ticket.getWalletFundingSnapshotJson(),
                            Instant.now()));
                    postTicketSaleLedger(ticket, operationId, player.getId(), transferableUsed, promotionalUsed,
                            price, wallet.getCurrency(), Instant.now());
                    enqueueGameNotification("TICKET_PURCHASED", "ticket-purchase:" + operationId,
                            NotificationCategory.TICKET, NotificationPriority.NORMAL, player.getId(),
                            "/tickets/" + ticket.getId(), Map.of("amount", price, "currency", wallet.getCurrency(),
                                    "gameName", session.getSessionName()));
                    scheduleGameReminderAfterCommit(session.getId(), player.getId());

                    return new TicketPurchaseResponse(toTicketResponse(ticket));
                });
    }

    @Transactional
    public IdempotentResult<TicketBulkPurchaseResponse> purchaseTickets(Long sessionId, BingoUserPrincipal principal,
            TicketBulkPurchaseRequest request, String idempotencyKey) {
        return purchaseTickets(sessionId, principal, request, idempotencyKey, null, null);
    }

    @Transactional
    public IdempotentResult<TicketBulkPurchaseResponse> purchaseTickets(Long sessionId, BingoUserPrincipal principal,
            TicketBulkPurchaseRequest request, String idempotencyKey, BigDecimal expectedTicketPrice,
            String expectedCurrency) {
        return purchaseTicketsInTransaction(sessionId, principal, request, idempotencyKey, expectedTicketPrice,
                expectedCurrency);
    }

    private IdempotentResult<TicketBulkPurchaseResponse> purchaseTicketsInTransaction(Long sessionId,
            BingoUserPrincipal principal, TicketBulkPurchaseRequest request, String idempotencyKey,
            BigDecimal expectedTicketPrice, String expectedCurrency) {
        User player = requirePlayer(principal);
        int count = request.count();
        if (count < 1) {
            throw new BadRequestException("INVALID_TICKET_COUNT", "Buy at least 1 ticket per request");
        }
        GameSession session = gameSessionRepository.findByIdForUpdate(sessionId)
                .orElseThrow(() -> new NotFoundException("SESSION_NOT_FOUND", "Game session not found"));
        BingoRoom room = session.getRoom();
        gameAccess.requireRoomAccess(room.getId(), principal);
        String path = "/api/v1/sessions/" + sessionId + "/tickets/bulk";
        String requestHash = requestHashService.hash("POST", path,
                new TicketPurchaseFingerprint(count, expectedTicketPrice, expectedCurrency));
        String idempotencyOperation = UUID.randomUUID().toString();
        return idempotencyService.execute(player.getId(), idempotencyKey, requestHash, idempotencyOperation,
                HttpStatus.CREATED.value(), TicketBulkPurchaseResponse.class, () -> {
                    validateTicketSaleOpen(session);
                    validateTicketPurchaseQuote(session, expectedTicketPrice, expectedCurrency);
                    if (!room.isActive()) throw new ConflictException("ROOM_INACTIVE", "Ticket sales are closed for this room");
                    ensureGameCurrency(session, room);
                    enforceSessionCapacity(session, count);
                    enforcePlayerTicketLimit(session, player, count);
                    Wallet wallet = walletRepository.findByOwnerIdForUpdate(player.getId())
                            .orElseThrow(() -> new NotFoundException("WALLET_NOT_FOUND", "Player wallet not found"));
                    if (!wallet.getCurrency().equals(session.getCurrencySnapshot()))
                        throw new ConflictException("CURRENCY_MISMATCH", "Ticket currency must match the funding wallet");
                    BigDecimal price = MoneyValues.money(session.getTicketPriceSnapshot());
                    BigDecimal total = MoneyValues.money(price.multiply(BigDecimal.valueOf(count)));
                    BigDecimal cash = wallet.getAvailableBalance();
                    BigDecimal promotional = wallet.getPromotionalBalance();
                    if (cash.add(promotional).compareTo(total) < 0)
                        throw new ConflictException("INSUFFICIENT_BALANCE", "Available cash and promotional balance are insufficient to buy these tickets");
                    List<TicketResponse> purchased = new ArrayList<>(count);
                    for (int index = 0; index < count; index++) {
                        BigDecimal cashBefore = cash;
                        BigDecimal promoBefore = promotional;
                        BigDecimal promoUsed = MoneyValues.money(promotional.min(price));
                        BigDecimal cashUsed = MoneyValues.money(price.subtract(promoUsed));
                        cash = MoneyValues.money(cash.subtract(cashUsed));
                        promotional = MoneyValues.money(promotional.subtract(promoUsed));
                        String operationId = UUID.randomUUID().toString();
                        Ticket ticket = new Ticket();
                        ticket.setSession(session);
                        ticket.setOwner(player);
                        ticket.setOperationId(operationId);
                        ticket.setPublicTicketCode(reservePublicTicketCode());
                        ticket.setGridJson(writeGrid(generateValidTicketCard().grid()));
                        ticket.setWalletFundingSnapshotJson(writeFundingSnapshot(cashUsed, promoUsed,
                                cashBefore, promoBefore, cash, promotional));
                        ticket = ticketRepository.save(ticket);
                        walletTransactionRepository.save(WalletTransaction.create(wallet, operationId,
                                WalletTransactionType.TICKET_PURCHASE_DEBIT, price, cashBefore, cash,
                                promoBefore, promotional, wallet.getCurrency(), "BINGO_TICKET", ticket.getId(),
                                session.getSessionName(), count > 1
                                        ? writeBulkPurchaseMetadata(idempotencyOperation, count)
                                        : ticket.getWalletFundingSnapshotJson(),
                                Instant.now()));
                        postTicketSaleLedger(ticket, operationId, player.getId(), cashUsed, promoUsed,
                                price, wallet.getCurrency(), Instant.now());
                        purchased.add(toTicketResponse(ticket));
                    }
                    wallet.setAvailableBalance(cash);
                    wallet.setPromotionalBalance(promotional);
                    walletRepository.save(wallet);
                    enqueueGameNotification("TICKET_PURCHASED", "ticket-purchase:" + idempotencyOperation,
                            NotificationCategory.TICKET, NotificationPriority.NORMAL, player.getId(),
                            "/games/history/" + session.getId(), Map.of("amount", total,
                                    "currency", wallet.getCurrency(), "gameName", session.getSessionName()));
                    scheduleGameReminderAfterCommit(session.getId(), player.getId());
                    return new TicketBulkPurchaseResponse(List.copyOf(purchased), total, session.getCurrencySnapshot());
                });
    }

    @Transactional(readOnly = true)
    public List<BingoPatternType> getConfiguredPatterns(Long sessionId) {
        return readPatterns(requireSession(sessionId).getPatternsSnapshotJson());
    }

    @Transactional(readOnly = true)
    public List<BingoPrizeConfig> getConfiguredPrizes(Long sessionId) {
        return readPrizes(requireSession(sessionId).getPrizesSnapshotJson());
    }

    @Transactional
    public IdempotentResult<DrawEventResponse> triggerAutomaticDraw(Long sessionId, BingoUserPrincipal principal,
            String idempotencyKey) {
        User operator = requireStaffPermission(principal, "GAME_SESSION_START");
        String path = "/api/v1/admin/sessions/" + sessionId + "/draws";
        String hash = requestHashService.hash("POST", path, null);
        String operationId = UUID.randomUUID().toString();
        return idempotencyService.execute(operator.getId(), idempotencyKey, hash, operationId,
                HttpStatus.OK.value(), DrawEventResponse.class,
                () -> gameLiveDrawService.triggerAutomaticDraw(sessionId, Instant.now(), operator));
    }

    @Transactional
    public IdempotentResult<WinClaimResponse> submitWinClaim(Long ticketId, BingoUserPrincipal principal,
            WinClaimRequest request,
            String idempotencyKey) {
        // Capture receipt before waiting for the session row lock. A draw and a
        // same-ball tie claim can race for that lock; the claim should be judged
        // by when the server received it, not by when the lock became available.
        Instant requestReceivedAt = Instant.now().truncatedTo(ChronoUnit.MICROS);
        User player = requirePlayer(principal);
        String path = "/api/v1/tickets/" + ticketId + "/win-claims";
        String hash = requestHashService.hash("POST", path, request);
        String operationId = UUID.randomUUID().toString();
        return idempotencyService.execute(player.getId(), idempotencyKey, hash, operationId,
                HttpStatus.OK.value(), WinClaimResponse.class,
                () -> submitManualWinClaim(ticketId, player, request, operationId, requestReceivedAt));
    }

    private WinClaimResponse submitManualWinClaim(Long ticketId, User player, WinClaimRequest request,
            String operationId, Instant requestReceivedAt) {
        Ticket ticket = ticketRepository.findById(ticketId)
                .orElseThrow(() -> new NotFoundException("TICKET_NOT_FOUND", "Ticket not found"));
        if (!ticket.getOwner().getId().equals(player.getId())) {
            throw new AccessDeniedException("Players can only claim their own tickets");
        }
        GameSession session = gameSessionRepository.findByIdForUpdate(ticket.getSession().getId())
                .orElseThrow(() -> new NotFoundException("SESSION_NOT_FOUND", "Game session not found"));
        winClaimSessionValidator.validate(session.getState());
        if (isTicketDisqualified(ticketId)) {
            throw new ConflictException("TICKET_DISQUALIFIED", "This ticket was disqualified by an invalid Bingo claim");
        }
        BingoPatternType pattern = request.claimedPattern();
        if (!readPatterns(session.getPatternsSnapshotJson()).contains(pattern)) {
            throw new BadRequestException("PRIZE_NOT_CONFIGURED", "Pattern is not configured for this session");
        }
        List<WinClaim> acceptedClaims = winClaimRepository.findBySessionIdOrderByCreatedAtDesc(session.getId())
                .stream()
                .filter(claim -> claim.isServerValidationPassed()
                        && (claim.getStatus() == WinClaimStatus.PENDING_REVIEW
                                || claim.getStatus() == WinClaimStatus.APPROVED))
                .toList();
        WinClaim matchingAcceptedClaim = acceptedClaims.stream()
                .filter(claim -> claim.getTicket().getId().equals(ticketId)
                        && claim.getClaimedPattern() == pattern)
                .findFirst()
                .orElse(null);
        if (matchingAcceptedClaim != null) {
            return toWinClaimResponse(matchingAcceptedClaim);
        }
        int currentSequence = currentDrawSequence(session.getId());
        if (isFinalClaimWindowExpired(session, currentSequence, requestReceivedAt)) {
            throw new ConflictException("WIN_CLAIM_WINDOW_EXPIRED",
                    "The final BINGO claim window has ended");
        }
        List<Integer> calledNumbers = currentCalledNumbers(session.getId());
        BingoCard ticketCard = new BingoCard(readGrid(ticket.getGridJson()));
        boolean matchesPattern = patternEvaluator.matches(ticketCard, new HashSet<>(calledNumbers), pattern,
                pattern == BingoPatternType.BIG_Z && (session.getState() == GameSessionState.CLOSED
                        || session.getState() == GameSessionState.SETTLED));
        GameWinnerService.Winners eligible = winners.eligibleWinners(session.getId(), pattern,
                session.isAllowMultipleWinnersPerPrize());
        if (!matchesPattern) {
            if (session.getState() == GameSessionState.CLOSED) {
                throw new ConflictException("WIN_CLAIM_WINDOW_EXPIRED",
                        "The game has closed and its claim windows are finalized");
            }
            return persistDisqualifiedClaim(session, ticket, player, pattern, operationId, eligible);
        }
        int ticketWinningSequence = winners.winningSequence(ticket, pattern);
        if (ticketWinningSequence == 0 || ticketWinningSequence > currentSequence) {
            throw new ConflictException("WIN_CLAIM_WINDOW_EXPIRED",
                    "This ticket has not completed the claimed pattern on a drawn number");
        }
        // Until the first accepted claim, any ticket that has completed this
        // pattern may claim throughout the session. After the first claim,
        // multiple winners are limited to tickets that completed on that same
        // ball call.
        List<WinClaim> alreadyClaimed = acceptedClaims.stream()
                .filter(claim -> claim.getClaimedPattern() == pattern)
                .toList();
        if (session.getState() == GameSessionState.CLOSED
                && !isClosedSessionClaimAllowed(session, alreadyClaimed, ticketId, ticketWinningSequence,
                        requestReceivedAt)) {
            throw new ConflictException("WIN_CLAIM_WINDOW_EXPIRED",
                    "The game has closed and its claim windows are finalized");
        }
        if (!alreadyClaimed.isEmpty()) {
            boolean sameBall = alreadyClaimed.stream().allMatch(claim -> {
                int existingWinningSequence = claim.getWinningDrawSequence() == null
                        ? winners.winningSequence(claim.getTicket(), pattern)
                        : claim.getWinningDrawSequence();
                return existingWinningSequence == ticketWinningSequence;
            });
            boolean oneWinnerOnly = !session.isAllowMultipleWinnersPerPrize()
                    && alreadyClaimed.stream().anyMatch(claim -> !claim.getTicket().getId().equals(ticketId));
            if (!sameBall || oneWinnerOnly) {
                throw new ConflictException("WIN_ALREADY_CLAIMED",
                        "A winner from another ball call has already claimed this prize");
            }
        }
        // A player's other ticket must not block this ticket from claiming its
        // own valid pattern. Winner-count and tie rules are enforced below from
        // already accepted player claims.
        GameWinnerService.Winners ticketEligibility =
                new GameWinnerService.Winners(ticketWinningSequence, List.of(ticketId));
        WinClaim claim = persistWinClaim(session, ticket, player, pattern, operationId, ticketEligibility);
        claim.setPlayerInitiated(true);
        claim.setWinningDrawSequence(ticketWinningSequence);
        winClaimRepository.save(claim);
        return toWinClaimResponse(claim);
    }

    private WinClaimResponse persistDisqualifiedClaim(GameSession session, Ticket ticket, User player,
            BingoPatternType pattern, String operationId, GameWinnerService.Winners eligible) {
        WinClaim claim = persistWinClaim(session, ticket, player, pattern, operationId, eligible);
        claim.setPlayerInitiated(true);
        claim.setStatus(WinClaimStatus.DISQUALIFIED);
        return toWinClaimResponse(winClaimRepository.saveAndFlush(claim));
    }

    private boolean isClosedSessionClaimAllowed(GameSession session, List<WinClaim> existingClaims,
            Long ticketId, int winningSequence, Instant requestReceivedAt) {
        if (session.getEndedAt() == null) return false;
        // A future endedAt can appear when a scheduler/test advances its draw clock
        // ahead of wall time. A request received after the session is already CLOSED
        // must not be treated as an in-flight claim merely because that synthetic
        // timestamp is in the future.
        if (session.getEndedAt().isAfter(Instant.now())) return false;
        // Preserve a valid request that reached the server before the draw
        // transaction closed the session while this claim waited on its lock.
        if (!requestReceivedAt.isAfter(session.getEndedAt())) return true;
        int claimWindowSeconds = session.getClaimWindowSeconds() == null
                ? session.getDrawIntervalSeconds()
                : Math.toIntExact(Math.min(Integer.MAX_VALUE, session.getClaimWindowSeconds()));
        if (requestReceivedAt.isAfter(session.getEndedAt().plusSeconds(claimWindowSeconds))) return false;
        // Give all players the configured grace period to submit the first
        // valid claim after ball 75. Once a single-winner prize is claimed,
        // its existing winner check below prevents another ticket from taking it.
        if (existingClaims.isEmpty()) return true;
        if (!session.isAllowMultipleWinnersPerPrize()) return false;
        boolean sameBallPeerExists = existingClaims.stream()
                .filter(claim -> !claim.getTicket().getId().equals(ticketId))
                .anyMatch(claim -> {
                    int existingSequence = claim.getWinningDrawSequence() == null
                            ? winners.winningSequence(claim.getTicket(), claim.getClaimedPattern())
                            : claim.getWinningDrawSequence();
                    return existingSequence == winningSequence;
                });
        if (!sameBallPeerExists) return false;
        return true;
    }

    private boolean isFinalClaimWindowExpired(GameSession session, int currentSequence,
            Instant requestReceivedAt) {
        if (currentSequence < 75) return false;
        DrawEvent finalDraw = drawEventRepository.findTopBySessionIdOrderBySequenceNoDesc(session.getId())
                .orElse(null);
        if (finalDraw == null || finalDraw.getSequenceNo() < 75 || finalDraw.getDrawnAt() == null) return false;
        int claimWindowSeconds = session.getClaimWindowSeconds() == null
                ? session.getDrawIntervalSeconds()
                : Math.toIntExact(Math.min(Integer.MAX_VALUE, session.getClaimWindowSeconds()));
        return requestReceivedAt.isAfter(finalDraw.getDrawnAt().plusSeconds(claimWindowSeconds));
    }

    public int submitAutomaticWinClaimsForSweep() {
        return processAutomaticWinClaimsForSweep().automaticClaimsCreated();
    }

    public AutomaticClaimSweepResult processAutomaticWinClaimsForSweep() {
        long startedAtNanos = System.nanoTime();
        int sessionsEvaluated = 0;
        int successfulSessionEvaluations = 0;
        int failedSessionEvaluations = 0;
        int claimsCreated = 0;
        long ticketsEvaluated = 0;
        long eligibleClaimsAwaitingCreation = 0;
        int incompleteClosedSessionSweeps = 0;
        int lastEvaluatedDrawSequence = 0;
        Instant lastSuccessfulProcessingAt = null;
        Long afterId = 0L;

        while (true) {
            List<Long> sessionIds = gameSessionRepository.findAutomaticClaimSessionIds(
                    afterId, PageRequest.of(0, 100));
            if (sessionIds.isEmpty()) {
                break;
            }
            for (Long sessionId : sessionIds) {
                sessionsEvaluated++;
                try {
                    AutomaticClaimSessionResult result = isolatedSessionTransaction.execute(
                            status -> createAutomaticWinClaims(sessionId));
                    successfulSessionEvaluations++;
                    if (result != null) {
                        claimsCreated += result.claimsCreated();
                        ticketsEvaluated += result.ticketsEvaluated();
                        eligibleClaimsAwaitingCreation += result.eligibleClaimsAwaitingCreation();
                        if (result.closedSweepIncomplete()) {
                            incompleteClosedSessionSweeps++;
                        }
                        lastEvaluatedDrawSequence = Math.max(lastEvaluatedDrawSequence, result.drawSequence());
                    }
                    resolveAutomaticClaimFailure(sessionId);
                    lastSuccessfulProcessingAt = Instant.now();
                } catch (RuntimeException failure) {
                    failedSessionEvaluations++;
                    String errorCode = automaticClaimFailureCode(failure);
                    int consecutiveFailures = recordAutomaticClaimFailure(
                            sessionId,
                            readDrawSequenceForFailure(sessionId),
                            countEligibleAutomaticClaimsForFailure(sessionId),
                            errorCode,
                            automaticClaimFailureDescription(errorCode),
                            startedAtNanos);
                    logAutomaticClaimFailure(sessionId, errorCode, consecutiveFailures);
                }
            }
            afterId = sessionIds.getLast();
        }

        if (sessionsEvaluated == 0 || failedSessionEvaluations == 0 || successfulSessionEvaluations > 0) {
            lastSuccessfulProcessingAt = Instant.now();
        }
        return new AutomaticClaimSweepResult(
                sessionsEvaluated,
                successfulSessionEvaluations,
                failedSessionEvaluations,
                claimsCreated,
                ticketsEvaluated,
                eligibleClaimsAwaitingCreation,
                incompleteClosedSessionSweeps,
                lastEvaluatedDrawSequence,
                (System.nanoTime() - startedAtNanos) / 1_000_000L,
                lastSuccessfulProcessingAt);
    }

    private AutomaticClaimSessionResult createAutomaticWinClaims(Long sessionId) {
        GameSession session = gameSessionRepository.findByIdForUpdate(sessionId).orElse(null);
        if (session == null || (session.getState() != GameSessionState.STARTED
                && session.getState() != GameSessionState.DRAWING
                && session.getState() != GameSessionState.CLOSED)) {
            return null;
        }
        boolean closed = session.getState() == GameSessionState.CLOSED;
        if (closed && session.getAutomaticClaimSweepCompletedAt() != null) {
            return null;
        }
        int drawSequence = currentDrawSequence(sessionId);
        long ticketCount = ticketRepository.countBySessionId(sessionId);
        if (!closed
                && session.getAutomaticClaimLastEvaluatedDrawSequence() == drawSequence
                && session.getAutomaticClaimLastEvaluatedTicketCount() == ticketCount) {
            return new AutomaticClaimSessionResult(0, drawSequence, 0, false, 0);
        }
        if (drawSequence == 0) {
            if (closed) {
                session.setAutomaticClaimSweepCompletedAt(Instant.now());
                gameSessionRepository.save(session);
            } else {
                session.setAutomaticClaimLastEvaluatedDrawSequence(drawSequence);
                session.setAutomaticClaimLastEvaluatedTicketCount(ticketCount);
            }
            return new AutomaticClaimSessionResult(0, 0, 0, false, 0);
        }

        int submitted = createMissingAutomaticWinClaims(session);
        long eligibleClaimsAwaitingCreation = 0;
        boolean closedSweepIncomplete = false;
        if (closed) {
            HistoricalClaimReconciliationService.Assessment assessment =
                    historicalClaimReconciliation.assess(session);
            if (assessment.complete() || hasCompletedEarlySessionSweep(session, assessment, drawSequence)) {
                session.setAutomaticClaimSweepCompletedAt(Instant.now());
                gameSessionRepository.save(session);
            } else {
                closedSweepIncomplete = true;
                eligibleClaimsAwaitingCreation = assessment.count(
                        HistoricalClaimReconciliationService.Classification.MISSING_CLAIM);
            }
        } else {
            session.setAutomaticClaimLastEvaluatedDrawSequence(drawSequence);
            session.setAutomaticClaimLastEvaluatedTicketCount(ticketCount);
        }
        return new AutomaticClaimSessionResult(
                submitted, drawSequence, eligibleClaimsAwaitingCreation, closedSweepIncomplete, ticketCount);
    }

    private boolean hasCompletedEarlySessionSweep(
            GameSession session,
            HistoricalClaimReconciliationService.Assessment assessment,
            int drawSequence) {
        List<BingoPatternType> configuredPatterns = readPatterns(session.getPatternsSnapshotJson());
        if (drawSequence <= 0 || drawSequence >= 75 || configuredPatterns.isEmpty()
                || assessment.drawCount() != drawSequence
                || assessment.hasMissingClaims()
                || !assessment.financialExceptions().isEmpty()
                || assessment.count(HistoricalClaimReconciliationService.Classification.INCONSISTENT_RECORDS) > 0
                || assessment.recordIssues().size() != 1
                || !"CLOSED_SESSION_DRAW_COUNT_NOT_75".equals(assessment.recordIssues().getFirst().issueCode())) {
            return false;
        }
        Set<BingoPatternType> claimedPatterns = assessment.eligibleWins().stream()
                .map(HistoricalClaimReconciliationService.EligibleWin::pattern)
                .collect(java.util.stream.Collectors.toSet());
        return claimedPatterns.containsAll(configuredPatterns);
    }

    private int recordAutomaticClaimFailure(Long sessionId, Integer drawSequence, Long eligibleClaims,
            String errorCode, String description, long startedAtNanos) {
        try {
            return automaticClaimSweepFailureStore.recordFailure(
                    sessionId, drawSequence, eligibleClaims, errorCode, description,
                    (System.nanoTime() - startedAtNanos) / 1_000_000L);
        } catch (RuntimeException monitoringFailure) {
            log.warn("Unable to persist automatic-claim failure state for game session {}", sessionId);
            return 1;
        }
    }

    private void resolveAutomaticClaimFailure(Long sessionId) {
        try {
            automaticClaimSweepFailureStore.recordSuccess(sessionId);
        } catch (RuntimeException monitoringFailure) {
            log.warn("Unable to resolve automatic-claim failure state for game session {}", sessionId);
        }
    }

    private void logAutomaticClaimFailure(Long sessionId, String code, int consecutiveFailures) {
        if (consecutiveFailures == 1 || consecutiveFailures % 10 == 0) {
            log.warn("Automatic claim processing needs attention for game session {}: code={}, consecutiveFailures={}",
                    sessionId, code, consecutiveFailures);
        }
    }

    private Integer readDrawSequenceForFailure(Long sessionId) {
        try {
            return isolatedSessionTransaction.execute(status -> currentDrawSequence(sessionId));
        } catch (RuntimeException ignored) {
            return null;
        }
    }

    private Long countEligibleAutomaticClaimsForFailure(Long sessionId) {
        try {
            return isolatedSessionTransaction.execute(status -> {
                GameSession session = gameSessionRepository.findById(sessionId).orElse(null);
                if (session == null || (session.getState() != GameSessionState.STARTED
                        && session.getState() != GameSessionState.DRAWING
                        && session.getState() != GameSessionState.CLOSED)) return 0L;
                long count = 0;
                for (BingoPatternType pattern : readPatterns(session.getPatternsSnapshotJson())) {
                    for (Long ticketId : winners.winners(
                            sessionId, pattern, session.isAllowMultipleWinnersPerPrize()).ticketIds()) {
                        if (!winClaimRepository.existsByTicketIdAndClaimedPattern(ticketId, pattern)
                                && !prizeEntitlementRepository.existsByTicketIdAndPrizeType(ticketId, pattern)) {
                            count++;
                        }
                    }
                }
                return count;
            });
        } catch (RuntimeException ignored) {
            return null;
        }
    }

    private static String automaticClaimFailureCode(RuntimeException failure) {
        if (failure instanceof DataAccessException) return "DATABASE_PROCESSING_ERROR";
        if (failure instanceof IllegalStateException) return "CLAIM_VALIDATION_ERROR";
        return "CLAIM_PROCESSING_ERROR";
    }

    private static String automaticClaimFailureDescription(String errorCode) {
        return switch (errorCode) {
            case "DATABASE_PROCESSING_ERROR" -> "The session claim transaction failed; automatic retry is scheduled.";
            case "CLAIM_VALIDATION_ERROR" -> "A server-side claim validation failed; the session will be retried.";
            default -> "Automatic claim processing failed; the session will be retried.";
        };
    }

    private record AutomaticClaimSessionResult(
            int claimsCreated,
            int drawSequence,
            long eligibleClaimsAwaitingCreation,
            boolean closedSweepIncomplete,
            long ticketsEvaluated) { }

    public record AutomaticClaimSweepResult(
            int sessionsEvaluated,
            int successfulSessionEvaluations,
            int failedSessionEvaluations,
            int automaticClaimsCreated,
            long ticketsEvaluated,
            Long eligibleClaimsAwaitingCreation,
            int incompleteClosedSessionSweeps,
            int lastEvaluatedDrawSequence,
            long durationMillis,
            Instant lastSuccessfulProcessingAt) { }

    @Transactional
    public int createHistoricalAutomaticWinClaims(Long sessionId) {
        GameSession session = gameSessionRepository.findByIdForUpdate(sessionId)
                .orElseThrow(() -> new NotFoundException("SESSION_NOT_FOUND", "Game session not found"));
        if (session.getState() != GameSessionState.CLOSED) {
            throw new ConflictException("HISTORICAL_RECOVERY_SESSION_NOT_CLOSED",
                    "Historical claim recovery is limited to closed sessions");
        }
        HistoricalClaimReconciliationService.Assessment assessment =
                historicalClaimReconciliation.assess(session);
        if (!assessment.safeToRecover()) {
            throw new ConflictException("HISTORICAL_RECOVERY_REQUIRES_INVESTIGATION",
                    "Inconsistent historical records must be investigated before claim creation");
        }
        return createMissingAutomaticWinClaims(session);
    }

    private int createMissingAutomaticWinClaims(GameSession session) {
        int submitted = 0;
        List<BingoPatternType> patterns = readPatterns(session.getPatternsSnapshotJson());
        GameWinnerService.Evaluation evaluation = winners.evaluate(
                session.getId(), patterns, session.isAllowMultipleWinnersPerPrize(),
                session.getState() == GameSessionState.CLOSED || session.getState() == GameSessionState.SETTLED);
        for (BingoPatternType pattern : patterns) {
            GameWinnerService.Winners eligible = evaluation.winners().get(pattern);
            for (Long ticketId : eligible.ticketIds()) {
                if (!winClaimRepository.findByTicketIdAndClaimedPatternForUpdate(ticketId, pattern).isEmpty()
                        || prizeEntitlementRepository.existsByTicketIdAndPrizeType(ticketId, pattern)) {
                    continue;
                }
                Ticket ticket = evaluation.tickets().get(ticketId);
                if (ticket == null) {
                    throw new NotFoundException("TICKET_NOT_FOUND", "Winning ticket not found");
                }
                WinClaim claim = persistWinClaim(
                        session, ticket, ticket.getOwner(), pattern, UUID.randomUUID().toString(), eligible,
                        evaluation, true);
                if (!claim.isServerValidationPassed()) {
                    throw new IllegalStateException(
                            "Automatic win claim failed server validation: " + claim.getServerValidationCode());
                }
                submitted++;
            }
        }
        return submitted;
    }

    private WinClaim persistWinClaim(GameSession session, Ticket ticket, User player,
            BingoPatternType pattern, String operationId, GameWinnerService.Winners eligible) {
        return persistWinClaim(session, ticket, player, pattern, operationId, eligible, null);
    }

    private WinClaim persistWinClaim(GameSession session, Ticket ticket, User player,
            BingoPatternType pattern, String operationId, GameWinnerService.Winners eligible,
            GameWinnerService.Evaluation evaluation) {
        return persistWinClaim(session, ticket, player, pattern, operationId, eligible, evaluation, false);
    }

    private WinClaim persistWinClaim(GameSession session, Ticket ticket, User player,
            BingoPatternType pattern, String operationId, GameWinnerService.Winners eligible,
            GameWinnerService.Evaluation evaluation, boolean automaticInitiation) {
        Long ticketId = ticket.getId();
        Long sessionId = session.getId();
        winClaimSessionValidator.validate(session.getState());
        if (!readPatterns(session.getPatternsSnapshotJson()).contains(pattern)) {
            throw new BadRequestException("PRIZE_NOT_CONFIGURED", "Pattern is not configured for this session");
        }
        if (prizeEntitlementRepository.existsByTicketIdAndPrizeType(ticketId, pattern)) {
            throw new ConflictException("TICKET_PRIZE_ALREADY_AWARDED", "This ticket has already received this prize");
        }
        if (!winClaimRepository.findValidatedByTicketIdAndClaimedPatternForUpdate(ticketId, pattern).isEmpty()
                || winClaimRepository
                        .existsByTicketIdAndClaimedPatternAndDrawSequenceSnapshotAndServerValidationPassedTrue(
                        ticketId, pattern, evaluation == null ? currentDrawSequence(sessionId) : evaluation.drawSequence())) {
            throw new ConflictException("DUPLICATE_WIN_CLAIM",
                    "A claim already exists for this ticket, pattern, and draw snapshot");
        }

        List<Integer> calledNumbers = evaluation == null
                ? currentCalledNumbers(sessionId) : evaluation.calledNumbers();
        BingoCard ticketCard = evaluation == null
                ? new BingoCard(readGrid(ticket.getGridJson())) : evaluation.cards().get(ticketId);
        boolean matches = patternEvaluator.matches(ticketCard, new HashSet<>(calledNumbers), pattern,
                evaluation == null
                        ? pattern == BingoPatternType.BIG_Z && (session.getState() == GameSessionState.CLOSED
                                || session.getState() == GameSessionState.SETTLED)
                        : pattern == BingoPatternType.BIG_Z && evaluation.preserveLegacyBigZ());
        WinClaim claim = new WinClaim();
        claim.setTicket(ticket);
        claim.setSession(session);
        claim.setClaimant(player);
        claim.setClaimedPattern(pattern);
        claim.setDrawSequenceSnapshot(evaluation == null ? currentDrawSequence(sessionId) : evaluation.drawSequence());
        claim.setWinningDrawSequence(winners.winningSequence(ticket, pattern));
        claim.setCalledNumbersSnapshotJson(writeIntegerList(calledNumbers));
        claim.setEvidenceJson(writeEvidence(ticketCard, calledNumbers, pattern));
        claim.setOperationId(operationId);
        String validationCode = null;
        String validationMessage = null;
        boolean valid = matches;
        if (!matches) {
            validationCode = "CLAIM_DOES_NOT_MATCH_DRAWN_NUMBERS";
            validationMessage = "This ticket has not completed the claimed pattern";
        } else {
            try {
                if (!eligible.ticketIds().contains(ticketId)
                        || claim.getDrawSequenceSnapshot() < eligible.sequence()) {
                    throw new ConflictException("NOT_EARLIEST_WINNER", "Ticket is not an earliest winner");
                }
            } catch (ConflictException invalidWin) {
                valid = false;
                validationCode = invalidWin.getCode();
                validationMessage = invalidWin.getMessage();
            }
        }
        claim.setServerValidationPassed(valid);
        claim.setServerValidationCode(validationCode);
        claim.setServerValidationMessage(validationMessage);
        claim.setStatus(valid ? WinClaimStatus.PENDING_REVIEW : WinClaimStatus.FAILED_SERVER_VALIDATION);
        claim = winClaimRepository.saveAndFlush(claim);
        Map<String, Object> claimVariables = Map.of("gameName", session.getSessionName(),
                "claimReference", String.valueOf(claim.getId()));
        if (!valid) {
            enqueueGameNotification("WIN_CLAIM_VALIDATION_FAILED", "win-claim:" + claim.getId() + ":validation-failed",
                    NotificationCategory.WIN_CLAIM, NotificationPriority.HIGH, player.getId(),
                    "/claims/" + claim.getId(), Map.of("gameName", session.getSessionName(),
                            "rejectionReason", publicClaimValidationReason(validationCode)));
        } else {
            enqueueGameNotification(automaticInitiation ? "AUTOMATIC_WIN_CLAIM_SUBMITTED" : "WIN_CLAIM_SUBMITTED",
                    "win-claim:" + claim.getId() + ":submitted",
                    NotificationCategory.WIN_CLAIM, NotificationPriority.NORMAL, player.getId(),
                    "/claims/" + claim.getId(), claimVariables);
        }
        return claim;
    }

    @Transactional(readOnly = true)
    public Page<WinClaimResponse> getMyWinClaims(BingoUserPrincipal principal, Pageable pageable) {
        User player = requirePlayer(principal);
        return winClaimRepository.findByClaimantIdOrderByCreatedAtDesc(player.getId(), pageable)
                .map(claim -> toWinClaimResponse(claim, claim.getEntitlement()));
    }

    @Transactional(readOnly = true)
    public Page<com.bakaroo.bingo.backend.feature.game.dto.PlayerPrizeEntitlementResponse> getMyPrizeEntitlements(
            BingoUserPrincipal principal, Pageable pageable) {
        User player = requirePlayer(principal);
        return prizeEntitlementRepository.findByClaimantIdOrderByCreatedAtDesc(player.getId(), pageable)
                .map(entitlement -> new com.bakaroo.bingo.backend.feature.game.dto.PlayerPrizeEntitlementResponse(
                        entitlement.getId(), entitlement.getSession().getId(), entitlement.getSession().getSessionName(),
                        entitlement.getTicket().getPublicTicketCode(), entitlement.getPrizeType(),
                        entitlement.getStatus(), entitlement.getWinClaim().getStatus(),
                        entitlement.getPrizeAmount(), entitlement.getCurrency(),
                        entitlement.getSettlementPath(), entitlement.getCreatedAt(), entitlement.getSettledAt()));
    }

    @Transactional(readOnly = true)
    @PreAuthorize("hasAuthority('GAME_CLAIM_REVIEW')")
    public Page<WinClaimResponse> getAdminWinClaims(String query, WinClaimStatus status, BingoPatternType pattern,
            Boolean validationPassed, Pageable pageable) {
        String search = query == null || query.isBlank() ? null : query.trim().toLowerCase(Locale.ROOT);
        Long referenceId = null;
        if (search != null) {
            try {
                referenceId = Long.valueOf(search);
            } catch (NumberFormatException ignored) {
                // Text searches still match claimant name and phone.
            }
        }
        return winClaimRepository.searchAdminClaims(search, referenceId, status, pattern, validationPassed, pageable)
                .map(this::toWinClaimResponse);
    }

    @Transactional(readOnly = true)
    @PreAuthorize("hasAuthority('GAME_CLAIM_RECOVERY')")
    public List<UnclaimedWinResponse> getAdminUnclaimedWins() {
        return gameSessionRepository.findByStateInOrderByScheduledStartAtAscIdAsc(
                List.of(GameSessionState.DRAWING, GameSessionState.CLOSED)).stream()
                .flatMap(session -> unclaimedWinningTickets(session).stream())
                .toList();
    }

    @Transactional(readOnly = true)
    public List<UnclaimedWinResponse> getPlayerUnclaimedWins(BingoUserPrincipal principal) {
        User player = requirePlayer(principal);
        Instant now = Instant.now();
        List<UnclaimedWinResponse> result = new ArrayList<>();
        for (GameSession session : ticketRepository.findOwnedClaimableSessions(player.getId())) {
            if (session.getState() != GameSessionState.DRAWING) continue;
            Instant deadline = null;
            boolean processingIncomplete = session.getState() == GameSessionState.CLOSED
                    && isAutomaticClaimProcessingIncomplete(session);
            if (session.getState() == GameSessionState.CLOSED) {
                if (session.getEndedAt() != null && session.getClaimWindowSeconds() != null) {
                    deadline = session.getEndedAt().plusSeconds(session.getClaimWindowSeconds());
                }
                if (!processingIncomplete
                        && (deadline == null || !deadline.isAfter(now))) continue;
            }
            UnclaimedWinResponse.ResultStatus resultStatus =
                    unclaimedWinResultStatus(session, deadline, processingIncomplete);
            Map<Long, Ticket> ownedTickets = ticketRepository
                    .findBySessionIdAndOwnerIdOrderByPurchasedAtDesc(session.getId(), player.getId()).stream()
                    .collect(java.util.stream.Collectors.toMap(Ticket::getId, ticket -> ticket));
            for (BingoPatternType pattern : readPatterns(session.getPatternsSnapshotJson())) {
                List<Long> winnersForPattern = winners.winners(session.getId(), pattern,
                        session.isAllowMultipleWinnersPerPrize()).ticketIds();
                if (winnersForPattern.isEmpty()) continue;
                BigDecimal pool = winners.prizePool(session, pattern);
                for (Long ticketId : winnersForPattern) {
                    Ticket ticket = ownedTickets.get(ticketId);
                    if (ticket == null
                            || winClaimRepository.existsByTicketIdAndClaimedPatternAndServerValidationPassedTrue(
                                    ticketId, pattern)) continue;
                    result.add(new UnclaimedWinResponse(session.getId(), session.getSessionName(), ticketId,
                            ticket.getPublicTicketCode(), player.getId(), player.getDisplayName(), pattern,
                            pool,
                            session.getCurrencySnapshot(), deadline, session.getState(),
                            resultStatus));
                }
            }
        }
        return result;
    }

    @Transactional(readOnly = true)
    public UnclaimedWinSweepCounts countOverdueUnclaimedWinsForSweep() {
        Instant now = Instant.now();
        int overdue = 0;
        int stuckSessions = 0;
        for (GameSession session : gameSessionRepository.findByStateOrderByScheduledStartAtAscIdAsc(GameSessionState.CLOSED)) {
            List<UnclaimedWinResponse> unclaimed = unclaimedWinningTickets(session);
            overdue += (int) unclaimed.stream()
                    .filter(win -> win.resultStatus() == UnclaimedWinResponse.ResultStatus.ACTIONABLE
                            && win.claimDeadline() != null && !win.claimDeadline().isAfter(now))
                    .count();
            if (isAutomaticClaimProcessingIncomplete(session)
                    || !unclaimed.isEmpty()
                    || winClaimRepository.countBySessionIdAndStatus(session.getId(), WinClaimStatus.PENDING_REVIEW) > 0
                    || winClaimRepository.countBySessionIdAndStatusAndPlayerInitiatedFalse(
                            session.getId(), WinClaimStatus.FAILED_SERVER_VALIDATION) > 0
                    || prizeEntitlementRepository.countBySessionIdAndStatus(session.getId(), PrizeEntitlementStatus.PENDING) > 0) {
                stuckSessions++;
            }
        }
        return new UnclaimedWinSweepCounts(overdue, stuckSessions);
    }

    @Transactional
    public PrizeEntitlementResponse expireUnclaimedWin(Long ticketId, BingoPatternType pattern,
            BingoUserPrincipal principal, WinClaimReviewRequest request) {
        User admin = requireClaimPermission(principal, "GAME_CLAIM_REJECT");
        Ticket ticket = ticketRepository.findById(ticketId)
                .orElseThrow(() -> new NotFoundException("TICKET_NOT_FOUND", "Ticket not found"));
        GameSession session = gameSessionRepository.findByIdForUpdate(ticket.getSession().getId())
                .orElseThrow(() -> new NotFoundException("SESSION_NOT_FOUND", "Session not found"));
        List<WinClaim> existingClaims = winClaimRepository.findByTicketIdAndClaimedPatternForUpdate(ticketId, pattern);
        if (!existingClaims.isEmpty()) {
            WinClaim existing = existingClaims.getFirst();
            if (existing.getStatus() == WinClaimStatus.EXPIRED && existing.getEntitlement() != null) {
                return toPrizeEntitlementResponse(existing.getEntitlement());
            }
            throw new ConflictException("WIN_NOT_UNCLAIMED", "This win already has a claim or disposition");
        }
        if (session.getState() != GameSessionState.CLOSED || session.getEndedAt() == null
                || session.getClaimWindowSeconds() == null
                || !ClaimDeadlinePolicy.isExpired(
                        session.getEndedAt().plusSeconds(session.getClaimWindowSeconds()), Instant.now())) {
            throw new ConflictException("CLAIM_WINDOW_OPEN", "An unclaimed win can only be expired after the claim deadline");
        }
        if (isAutomaticClaimProcessingIncomplete(session)) {
            throw new ConflictException("AUTOMATIC_CLAIM_PROCESSING_INCOMPLETE",
                    "Automatic claim processing or historical recovery is incomplete; resolve the system processing exception before recording an expired disposition");
        }
        UnclaimedWinResponse win = unclaimedWinningTickets(session).stream()
                .filter(item -> item.ticketId().equals(ticketId) && item.pattern() == pattern)
                .findFirst().orElseThrow(() -> new ConflictException("WIN_NOT_UNCLAIMED", "This win is already claimed or is not eligible"));
        List<Integer> called = currentCalledNumbers(session.getId());
        WinClaim claim = new WinClaim();
        claim.setTicket(ticket);
        claim.setSession(session);
        claim.setClaimant(ticket.getOwner());
        claim.setClaimedPattern(pattern);
        claim.setDrawSequenceSnapshot(currentDrawSequence(session.getId()));
        claim.setCalledNumbersSnapshotJson(writeIntegerList(called));
        claim.setEvidenceJson(writeEvidence(new BingoCard(readGrid(ticket.getGridJson())), called, pattern));
        claim.setOperationId(UUID.randomUUID().toString());
        claim.setServerValidationPassed(true);
        claim.setServerValidationCode("UNCLAIMED_WIN_EXPIRED");
        claim.setServerValidationMessage("The claim window expired without a player claim");
        claim.setStatus(WinClaimStatus.EXPIRED);
        claim.setReviewedBy(admin);
        claim.setReviewedAt(Instant.now());
        claim.setReviewNote(request.reviewNote());
        claim = winClaimRepository.saveAndFlush(claim);
        PrizeEntitlement entitlement = createEntitlementForClaim(claim, admin, request.reviewNote());
        postPrizeEntitlement(entitlement, admin.getId(), Instant.now());
        entitlement.setStatus(PrizeEntitlementStatus.VOID);
        entitlement.setSettledAt(Instant.now());
        entitlement.setSettledBy(admin);
        entitlement.setSettlementNote("Expired unclaimed win disposition: " + request.reviewNote());
        postPrizeSuspense(entitlement, admin.getId(), Instant.now());
        entitlement = prizeEntitlementRepository.save(entitlement);
        claim.setEntitlement(entitlement);
        enqueueGameNotification("WIN_CLAIM_EXPIRED", "win-claim:" + claim.getId() + ":expired",
                NotificationCategory.WIN_CLAIM, NotificationPriority.HIGH, claim.getClaimant().getId(),
                "/claims/" + claim.getId(), Map.of("gameName", session.getSessionName()));
        return toPrizeEntitlementResponse(entitlement);
    }

    @Transactional
    public IdempotentResult<PrizeEntitlementResponse> expireUnclaimedWin(Long ticketId, BingoPatternType pattern,
            BingoUserPrincipal principal, WinClaimReviewRequest request, String idempotencyKey) {
        User admin = requireClaimPermission(principal, "GAME_CLAIM_REJECT");
        String path = "/api/v1/admin/unclaimed-wins/" + ticketId + "/" + pattern + "/expire";
        String hash = requestHashService.hash("POST", path, request);
        return idempotencyService.execute(admin.getId(), idempotencyKey, hash, UUID.randomUUID().toString(),
                HttpStatus.OK.value(), PrizeEntitlementResponse.class,
                () -> expireUnclaimedWin(ticketId, pattern, principal, request));
    }

    @Transactional
    public WinClaimResponse reviewWinClaim(Long claimId, BingoUserPrincipal principal, WinClaimReviewRequest request,
            boolean approve) {
        User reviewer = requireClaimPermission(principal,
                approve ? "GAME_CLAIM_APPROVE" : "GAME_CLAIM_REJECT");
        Long sessionId = winClaimRepository.findSessionIdById(claimId)
                .orElseThrow(() -> new NotFoundException("WIN_CLAIM_NOT_FOUND", "Win claim not found"));
        GameSession lockedSession = gameSessionRepository.findByIdForUpdate(sessionId)
                .orElseThrow(() -> new NotFoundException("SESSION_NOT_FOUND", "Game session not found"));
        WinClaim claim = winClaimRepository.findByIdForUpdate(claimId)
                .orElseThrow(() -> new NotFoundException("WIN_CLAIM_NOT_FOUND", "Win claim not found"));
        winClaimSessionValidator.validate(lockedSession.getState());
        if (approve && !claim.isServerValidationPassed()) {
            throw new ConflictException("SERVER_VALIDATION_FAILED",
                    "Server validation failed for this claim and cannot be overridden");
        }
        if (approve && !isClaimWindowFinalized(claim, lockedSession)) {
            throw new ConflictException("CLAIM_WINDOW_OPEN",
                    "The claim window must close before this prize can be finalized");
        }
        if (claim.getStatus() == WinClaimStatus.APPROVED || claim.getStatus() == WinClaimStatus.REJECTED) {
            throw new ConflictException("WIN_CLAIM_ALREADY_REVIEWED", "This claim has already been reviewed");
        }
        if (!claim.getStatus().isReviewable()) {
            throw new ConflictException("WIN_CLAIM_TERMINAL", "This claim is terminal and cannot be reviewed again");
        }
        if (claim.getClaimant().getId().equals(reviewer.getId())) {
            throw new ConflictException("CLAIMANT_CANNOT_REVIEW", "A staff member cannot review their own claim");
        }

        if (approve && !prizeCreditControl.lockCurrent().creditingEnabled()) {
            throw new ConflictException("PRIZE_CREDIT_SUSPENDED",
                    "Prize credits are suspended; claims cannot be approved until crediting resumes");
        }

        if (!approve) {
            BigDecimal suspenseAmount = claim.isServerValidationPassed() ? winners.share(claim) : null;
            claim.setStatus(WinClaimStatus.REJECTED);
            claim.setReviewedBy(reviewer);
            claim.setReviewedAt(Instant.now());
            claim.setReviewNote(request.reviewNote());
            if (suspenseAmount != null && suspenseAmount.signum() > 0) {
                financialLedgerService.post(new FinancialLedgerPosting(
                        "WIN_CLAIM",
                        claim.getId().toString(),
                        "VALID_CLAIM_REJECTED",
                        claim.getOperationId(),
                        "PRIZE-SUSPENSE-CLAIM-" + claim.getId(),
                        claim.getSession().getCurrencySnapshot(),
                        "Valid prize claim rejected; amount held in suspense",
                        false,
                        reviewer.getId(),
                        null,
                        Instant.now(),
                        List.of(
                                FinancialLedgerLine.debit("PRIZE_EXPENSE", null, suspenseAmount),
                                FinancialLedgerLine.credit("PRIZE_SUSPENSE", null, suspenseAmount))));
            }
            claim = winClaimRepository.save(claim);
            enqueueGameNotification("WIN_CLAIM_REJECTED", "win-claim:" + claim.getId() + ":rejected",
                    NotificationCategory.WIN_CLAIM, NotificationPriority.HIGH, claim.getClaimant().getId(),
                    "/claims/" + claim.getId(), Map.of("gameName", claim.getSession().getSessionName(),
                            "rejectionReason", "INVALID_DETAILS"));
            return toWinClaimResponse(claim);
        }

        if (prizeEntitlementRepository.existsByTicketIdAndPrizeType(claim.getTicket().getId(), claim.getClaimedPattern())) {
            throw new ConflictException("TICKET_PRIZE_ALREADY_AWARDED", "This ticket has already received this prize");
        }
        winners.share(claim);
        PrizeEntitlement entitlement = createEntitlementForClaim(claim, reviewer, request.reviewNote());
        postPrizeEntitlement(entitlement, reviewer.getId(), Instant.now());
        entitlement.setSettledBy(reviewer);
        entitlement.setSettlementPath(PrizeSettlementPath.PLAYER_WALLET);
        entitlement.setStatus(PrizeEntitlementStatus.SETTLED);
        entitlement.setSettledAt(Instant.now());
        creditPrizeToWallet(entitlement);
        entitlement = prizeEntitlementRepository.save(entitlement);
        claim.setEntitlement(entitlement);
        claim.setStatus(WinClaimStatus.APPROVED);
        claim.setReviewedBy(reviewer);
        claim.setReviewedAt(Instant.now());
        claim.setReviewNote(request.reviewNote());
        winClaimRepository.save(claim);
        enqueuePrizeApprovedNotification(claim, entitlement);
        return toWinClaimResponse(claim, entitlement);
    }

    @Transactional
    public IdempotentResult<WinClaimResponse> reviewWinClaim(Long claimId, BingoUserPrincipal principal,
            WinClaimReviewRequest request, boolean approve, String idempotencyKey) {
        User reviewer = requireClaimPermission(principal,
                approve ? "GAME_CLAIM_APPROVE" : "GAME_CLAIM_REJECT");
        String path = "/api/v1/admin/win-claims/" + claimId + (approve ? "/approve" : "/reject");
        String hash = requestHashService.hash("POST", path, request);
        return idempotencyService.execute(reviewer.getId(), idempotencyKey, hash, UUID.randomUUID().toString(),
                HttpStatus.OK.value(), WinClaimResponse.class,
                () -> reviewWinClaim(claimId, principal, request, approve));
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public IdempotentResult<PrizeEntitlementResponse> recoverHistoricalPrizeCredit(Long entitlementId,
            BingoUserPrincipal principal, PrizeCreditRecoveryRequest request, String idempotencyKey) {
        User admin = requireStaffPermission(principal, "FINANCE_PRIZE_CREDIT_CONTROL");
        String path = "/api/v1/admin/prize-entitlements/" + entitlementId + "/recover-credit";
        String requestHash = requestHashService.hash("POST", path, request);
        String operationId = UUID.randomUUID().toString();
        return idempotencyService.execute(admin.getId(), idempotencyKey, requestHash, operationId,
                HttpStatus.OK.value(), PrizeEntitlementResponse.class,
                () -> recoverHistoricalPrizeCredit(entitlementId, admin, request, operationId));
    }

    private PrizeEntitlementResponse recoverHistoricalPrizeCredit(Long entitlementId, User admin,
            PrizeCreditRecoveryRequest request, String operationId) {
        if (!prizeCreditControl.lockCurrent().creditingEnabled()) {
            throw new ConflictException("PRIZE_CREDIT_SUSPENDED",
                    "Prize credits are suspended; historical recovery is unavailable");
        }
        PrizeEntitlement entitlement = prizeEntitlementRepository.findByIdForUpdate(entitlementId)
                .orElseThrow(() -> new NotFoundException("ENTITLEMENT_NOT_FOUND", "Prize entitlement not found"));
        WinClaim approvedClaim = entitlement.getWinClaim();
        if (approvedClaim.getStatus() != WinClaimStatus.APPROVED
                || !approvedClaim.isServerValidationPassed()
                || !approvedClaim.getClaimant().getId().equals(entitlement.getClaimant().getId())
                || !approvedClaim.getTicket().getId().equals(entitlement.getTicket().getId())
                || !approvedClaim.getSession().getId().equals(entitlement.getSession().getId())
                || approvedClaim.getClaimedPattern() != entitlement.getPrizeType()) {
            throw new ConflictException("PENDING_ENTITLEMENT_CLAIM_NOT_APPROVED",
                    "Historical recovery requires a matching, server-approved claim");
        }
        if (entitlement.getStatus() != PrizeEntitlementStatus.PENDING
                && entitlement.getStatus() != PrizeEntitlementStatus.SETTLED) {
            throw new ConflictException("PRIZE_ENTITLEMENT_NOT_RECOVERABLE",
                    "Only approved pending prize entitlements can be recovered");
        }
        if (entitlement.getSettlementPath() != PrizeSettlementPath.PLAYER_WALLET) {
            throw new ConflictException("PRIZE_CREDIT_RECONCILIATION_REQUIRED",
                    "Historical recovery is limited to player-wallet prize entitlements");
        }

        List<com.bakaroo.bingo.backend.feature.wallet.entity.WalletTransaction> existingTransactions =
                walletTransactionRepository.findByReferenceTypeAndReferenceIdOrderByCreatedAtAscIdAsc(
                        "BINGO_PRIZE", entitlementId);
        User originalReviewer = approvedClaim.getReviewedBy();
        if (originalReviewer == null) {
            throw new ConflictException("PRIZE_CREDIT_RECONCILIATION_REQUIRED",
                    "The approved claim has no recorded reviewer");
        }
        com.bakaroo.bingo.backend.feature.accounting.service.JournalAssessment liabilityAssessment =
                financialLedgerService.assess(prizeEntitlementPosting(
                        entitlement, originalReviewer.getId(), entitlement.getCreatedAt()));
        if (liabilityAssessment.status()
                != com.bakaroo.bingo.backend.feature.accounting.service.JournalAssessment.Status.MATCHED) {
            throw new ConflictException("PRIZE_CREDIT_RECONCILIATION_REQUIRED",
                    "The prize liability journal is missing or inconsistent");
        }
        com.bakaroo.bingo.backend.feature.accounting.service.FinancialLedgerPosting expectedPosting =
                prizeWalletCreditPosting(entitlement, entitlement.getSettledBy() == null
                        ? originalReviewer.getId()
                        : entitlement.getSettledBy().getId());
        com.bakaroo.bingo.backend.feature.accounting.service.JournalAssessment assessment =
                financialLedgerService.assess(expectedPosting);
        if (entitlement.getSettledBy() == null && assessment.existingJournalId() != null) {
            assessment = financialLedgerService.assessWithRecordedActor(expectedPosting);
        }

        if (existingTransactions.size() > 1
                || (!existingTransactions.isEmpty() && !matchesPrizeCredit(
                        existingTransactions.getFirst(), entitlement))
                || assessment.status()
                        == com.bakaroo.bingo.backend.feature.accounting.service.JournalAssessment.Status.CONFLICTING
                || assessment.status()
                        == com.bakaroo.bingo.backend.feature.accounting.service.JournalAssessment.Status.INSUFFICIENT_EVIDENCE
                || (existingTransactions.isEmpty()
                        && assessment.status()
                                == com.bakaroo.bingo.backend.feature.accounting.service.JournalAssessment.Status.MATCHED)
                || (!existingTransactions.isEmpty()
                        && assessment.status()
                                == com.bakaroo.bingo.backend.feature.accounting.service.JournalAssessment.Status.MISSING)) {
            throw new ConflictException("PRIZE_CREDIT_RECONCILIATION_REQUIRED",
                    "Existing wallet or ledger records do not agree; manual reconciliation is required");
        }

        boolean alreadyCredited = !existingTransactions.isEmpty();
        if (entitlement.getStatus() == PrizeEntitlementStatus.PENDING
                && existingTransactions.isEmpty()
                && assessment.status()
                        == com.bakaroo.bingo.backend.feature.accounting.service.JournalAssessment.Status.MISSING
                && (entitlement.getSettledBy() != null || entitlement.getSettledAt() != null)) {
            throw new ConflictException("PRIZE_CREDIT_RECONCILIATION_REQUIRED",
                    "Pending entitlement has settlement metadata but no matching wallet or ledger evidence");
        }
        if (entitlement.getStatus() == PrizeEntitlementStatus.SETTLED && !alreadyCredited) {
            throw new ConflictException("PRIZE_CREDIT_RECONCILIATION_REQUIRED",
                    "A settled entitlement has no matching wallet transaction");
        }
        User recordedSettlementActor = null;
        if (alreadyCredited) {
            Long actorUserId = assessment.existingActorUserId();
            if (actorUserId == null) {
                throw new ConflictException("PRIZE_CREDIT_RECONCILIATION_REQUIRED",
                        "The wallet-credit journal has no recorded settlement actor");
            }
            if (entitlement.getSettledBy() != null
                    && !entitlement.getSettledBy().getId().equals(actorUserId)) {
                throw new ConflictException("PRIZE_CREDIT_RECONCILIATION_REQUIRED",
                        "The entitlement settlement actor differs from its wallet-credit journal");
            }
            recordedSettlementActor = userRepository.findById(actorUserId)
                    .orElseThrow(() -> new ConflictException("PRIZE_CREDIT_RECONCILIATION_REQUIRED",
                            "The wallet-credit journal settlement actor no longer exists"));
        }
        if (!alreadyCredited) {
            entitlement.setSettledBy(admin);
            entitlement.setSettlementPath(PrizeSettlementPath.PLAYER_WALLET);
            entitlement.setSettledAt(Instant.now());
            entitlement.setStatus(PrizeEntitlementStatus.SETTLED);
            creditPrizeToWallet(entitlement);
        } else {
            if (entitlement.getSettledBy() == null) {
                entitlement.setSettledBy(recordedSettlementActor);
            }
            if (entitlement.getSettlementPath() == null) {
                entitlement.setSettlementPath(PrizeSettlementPath.PLAYER_WALLET);
            }
            if (entitlement.getSettledAt() == null) {
                entitlement.setSettledAt(existingTransactions.getFirst().getCreatedAt());
            }
            if (entitlement.getStatus() == PrizeEntitlementStatus.PENDING) {
                entitlement.setStatus(PrizeEntitlementStatus.SETTLED);
            }
        }

        entitlement = prizeEntitlementRepository.saveAndFlush(entitlement);
        enqueuePrizeApprovedNotification(entitlement.getWinClaim(), entitlement);
        auditLogService.record(admin, "RECOVER_HISTORICAL_PRIZE_CREDIT", "PRIZE_ENTITLEMENT", entitlementId,
                request.reason().trim(), operationId, Map.of(
                        "outcome", alreadyCredited ? "RECONCILED" : "CREDITED",
                        "claimId", entitlement.getWinClaim().getId(),
                        "claimReviewerId", originalReviewer.getId(),
                        "settlementActorId", entitlement.getSettledBy().getId(),
                        "recoveryAdminId", admin.getId(),
                        "amount", entitlement.getPrizeAmount(),
                        "currency", entitlement.getCurrency()));
        return toPrizeEntitlementResponse(entitlement);
    }

    private boolean matchesPrizeCredit(
            com.bakaroo.bingo.backend.feature.wallet.entity.WalletTransaction transaction,
            PrizeEntitlement entitlement) {
        BigDecimal prize = entitlement.getPrizeAmount();
        return transaction.getTransactionType() == WalletTransactionType.PRIZE_CREDIT
                && transaction.getWallet().getOwner().getId().equals(entitlement.getClaimant().getId())
                && transaction.getOperationId().equals(entitlement.getOperationId())
                && transaction.getAmount().compareTo(prize) == 0
                && transaction.getCurrency().equals(entitlement.getCurrency())
                && "BINGO_PRIZE".equals(transaction.getReferenceType())
                && entitlement.getId().equals(transaction.getReferenceId())
                && transaction.getBalanceAfter().subtract(transaction.getBalanceBefore()).compareTo(prize) == 0
                && transaction.getTransferableBalanceBefore() != null
                && transaction.getTransferableBalanceAfter() != null
                && transaction.getTransferableBalanceAfter()
                        .subtract(transaction.getTransferableBalanceBefore()).compareTo(prize) == 0
                && transaction.getPromotionalBalanceBefore() != null
                && transaction.getPromotionalBalanceAfter() != null
                && transaction.getPromotionalBalanceAfter()
                        .compareTo(transaction.getPromotionalBalanceBefore()) == 0;
    }

    @Transactional(readOnly = true)
    public PrizeEntitlementResponse getPrizeEntitlement(Long entitlementId) {
        PrizeEntitlement entitlement = prizeEntitlementRepository.findById(entitlementId)
                .orElseThrow(() -> new NotFoundException("ENTITLEMENT_NOT_FOUND", "Prize entitlement not found"));
        return toPrizeEntitlementResponse(entitlement);
    }


    private void enqueueGameNotification(String eventType, String eventKey, NotificationCategory category,
            NotificationPriority priority, Long playerId, String deepLink, Map<String, Object> variables) {
        notificationEvents.enqueueTemplated(new TemplatedNotificationEventRequest(eventKey, eventType,
                category, priority, List.of(playerId), deepLink, null, variables));
    }

    private void scheduleGameReminderAfterCommit(Long sessionId, Long playerId) {
        if (gameReminderScheduler == null) {
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                try {
                    gameReminderScheduler.scheduleParticipant(sessionId, playerId);
                } catch (RuntimeException failure) {
                    log.warn("Could not schedule game reminders after ticket purchase for session {}", sessionId,
                            failure);
                }
            }
        });
    }

    private void scheduleSettlementReconciliationAudit(User actor, Long sessionId, Map<String, Long> exceptions) {
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCompletion(int status) {
                try {
                    auditLogService.recordFailure(actor, "SESSION_SETTLEMENT_BLOCKED_RECONCILIATION",
                            "GAME_SESSION", sessionId, "Financial reconciliation exceptions require audited remediation",
                            null, Map.of("exceptions", exceptions));
                } catch (RuntimeException failure) {
                    log.error("Could not record settlement reconciliation failure for session {}", sessionId, failure);
                }
            }
        });
    }

    private void enqueuePublicSessionAvailable(GameSession session, String eventType, String keyPrefix) {
        if (session.getRoom().isPrivateRoom()) return;
        notificationEvents.enqueueTemplatedForActivePlayers(new TemplatedNotificationEventRequest(
                keyPrefix + session.getId(), eventType, NotificationCategory.GAME, NotificationPriority.NORMAL,
                List.of(), "/games/sessions/" + session.getId(), session.getScheduledStartAt(),
                Map.of("gameName", session.getSessionName(), "roomName", session.getRoom().getName(),
                        "scheduledStartTime", session.getScheduledStartAt().toString())));
    }

    private void enqueueSessionParticipants(GameSession session, String eventType, String keyPrefix,
            Map<String, Object> variables, NotificationPriority priority) {
        notificationEvents.enqueueTemplatedForSessionParticipants(new TemplatedNotificationEventRequest(
                keyPrefix + session.getId(), eventType, NotificationCategory.GAME, priority, List.of(),
                "/games/sessions/" + session.getId(), null, variables), session.getId());
    }

    private static String publicClaimValidationReason(String validationCode) {
        return "INVALID_DETAILS";
    }

    private static String digest(String value) {
        try {
            return java.util.HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is not available", exception);
        }
    }

    private BingoRoom requireRoom(Long roomId) {
        return bingoRoomRepository.findById(roomId)
                .orElseThrow(() -> new NotFoundException("ROOM_NOT_FOUND", "Bingo room not found"));
    }

    private boolean isDuplicateRoomScheduleViolation(DataIntegrityViolationException exception) {
        Throwable cause = exception;
        while (cause != null) {
            if (cause instanceof org.hibernate.exception.ConstraintViolationException constraintViolation) {
                String constraintName = constraintViolation.getConstraintName();
                if (constraintName != null && (constraintName.endsWith("uk_bingo_sessions_room_schedule")
                        || constraintName.endsWith("uk_bingo_sessions_room_start"))) {
                    return true;
                }
            }
            cause = cause.getCause();
        }
        return false;
    }

    private GameSession requireSession(Long sessionId) {
        return gameSessionRepository.findById(sessionId)
                .orElseThrow(() -> new NotFoundException("SESSION_NOT_FOUND", "Game session not found"));
    }

    private void validateTicketSaleOpen(GameSession session) {
        if (session.isTicketSalesCloseOnSessionStart() && !Instant.now().isBefore(session.getScheduledStartAt())) {
            throw new ConflictException("SESSION_SALES_CUTOFF_REACHED",
                    "Ticket sales closed at the scheduled session start time");
        }

        if (session.getState() == GameSessionState.DRAFT
                || session.getState() == GameSessionState.CLOSED
                || session.getState() == GameSessionState.SETTLED
                || session.getState() == GameSessionState.CANCELLED) {
            throw new ConflictException("SESSION_NOT_OPEN", "Ticket sales are closed for this session");
        }
        if (session.getState() != GameSessionState.OPEN || session.getStartedAt() != null) {
            throw new ConflictException("SESSION_ALREADY_STARTED", "Ticket sales close when the session starts");
        }
    }

    private void validateTicketPurchaseQuote(GameSession session, BigDecimal expectedTicketPrice,
            String expectedCurrency) {
        if (expectedTicketPrice == null && expectedCurrency == null) return;
        if (expectedTicketPrice == null || expectedCurrency == null || expectedCurrency.isBlank()) {
            throw new BadRequestException("INVALID_TICKET_QUOTE", "Ticket price and currency must be supplied together");
        }
        if (MoneyValues.money(expectedTicketPrice).compareTo(MoneyValues.money(session.getTicketPriceSnapshot())) != 0
                || !expectedCurrency.equals(session.getCurrencySnapshot())) {
            throw new ConflictException("TICKET_PRICE_CHANGED",
                    "Ticket price or currency changed; review the updated terms before purchasing");
        }
    }

    private void enforceSessionCapacity(GameSession session) {
        enforceSessionCapacity(session, 1);
    }

    private void enforceSessionCapacity(GameSession session, int requestedCount) {
        if (ticketRepository.countBySessionId(session.getId()) + requestedCount > session.getSessionCapacitySnapshot()) {
            throw new ConflictException("SESSION_CAPACITY_REACHED", "Session capacity has been reached");
        }
    }

    private void validateRequestedSessionCapacity(BingoRoom room, int requestedCapacity) {
        if (requestedCapacity > room.getSessionCapacity()) {
            throw new BadRequestException("SESSION_CAPACITY_EXCEEDS_ROOM",
                    "Session capacity cannot exceed the room capacity");
        }
    }

    private void enforcePlayerTicketLimit(GameSession session, User player) {
        enforcePlayerTicketLimit(session, player, 1);
    }

    private void enforcePlayerTicketLimit(GameSession session, User player, int requestedCount) {
        if (ticketRepository.countBySessionIdAndOwnerId(session.getId(), player.getId()) + requestedCount > session
                .getMaxTicketsPerPlayerSnapshot()) {
            throw new ConflictException("PLAYER_TICKET_LIMIT_REACHED",
                    "Player has reached the ticket limit for this session");
        }
    }

    private void ensureGameCurrency(GameSession session, BingoRoom room) {
        if (!session.getCurrencySnapshot().equalsIgnoreCase(room.getCurrency())) {
            throw new ConflictException("SESSION_CURRENCY_MISMATCH", "Session currency does not match room currency");
        }
    }

    private List<BingoPatternType> roomPatterns(BingoRoom room) {
        return roomPrizes(room).stream()
                .map(BingoPrizeConfig::prizeType)
                .distinct()
                .toList();
    }

    private List<BingoPrizeConfig> roomPrizes(BingoRoom room) {
        return readPrizes(room.getConfiguredPrizesJson());
    }

    private User requirePlayer(BingoUserPrincipal principal) {
        User user = principal.getUser();
        if (!user.isPlayerIdentity()) {
            throw new BadRequestException("PLAYER_ROLE_REQUIRED", "This endpoint is available to player accounts only");
        }
        return user;
    }

    private User requirePlayerTarget(Long playerId) {
        return userRepository.findById(playerId)
                .filter(User::isPlayerIdentity)
                .orElseThrow(() -> new NotFoundException("PLAYER_NOT_FOUND", "Player account not found"));
    }

    private User requireClaimPermission(BingoUserPrincipal principal, String permission) {
        if (principal == null || !principal.isEnabled()) {
            throw new AccessDeniedException("An active staff account is required");
        }
        principal.requirePermission(permission);
        staffAuthorization.requireCurrentPermission(principal, permission);
        return principal.getUser();
    }

    private User requireStaffPermission(BingoUserPrincipal principal, String permission) {
        return requireClaimPermission(principal, permission);
    }

    private static String sessionStatePermission(GameSessionState state) {
        return switch (state) {
            case STARTED -> "GAME_SESSION_START";
            case CANCELLED -> "GAME_SESSION_CANCEL";
            default -> "GAME_SESSION_UPDATE";
        };
    }

    private void creditPrizeToWallet(PrizeEntitlement entitlement) {
        ensureWallet(entitlement.getClaimant());
        Wallet wallet = walletRepository.findByOwnerIdForUpdate(entitlement.getClaimant().getId()).orElseThrow();
        if (!wallet.getCurrency().equals(entitlement.getCurrency())) {
            throw new ConflictException("CURRENCY_MISMATCH", "Prize currency must match the destination wallet");
        }
        BigDecimal before = wallet.getAvailableBalance();
        BigDecimal after = MoneyValues.money(before.add(entitlement.getPrizeAmount()));
        wallet.setAvailableBalance(after);
        walletRepository.save(wallet);
        walletTransactionRepository.save(WalletTransaction.create(wallet, entitlement.getOperationId(),
                WalletTransactionType.PRIZE_CREDIT, entitlement.getPrizeAmount(), before, after,
                wallet.getPromotionalBalance(), wallet.getPromotionalBalance(), wallet.getCurrency(),
                "BINGO_PRIZE", entitlement.getId(), "Bingo prize credit", null, Instant.now()));
        financialLedgerService.post(prizeWalletCreditPosting(entitlement, entitlement.getSettledBy().getId()));
    }

    private FinancialLedgerPosting prizeWalletCreditPosting(PrizeEntitlement entitlement, Long actorUserId) {
        return new FinancialLedgerPosting(
                "PRIZE_ENTITLEMENT",
                entitlement.getId().toString(),
                "PRIZE_WALLET_CREDIT",
                entitlement.getOperationId(),
                "PRIZE-SETTLEMENT-" + entitlement.getId(),
                entitlement.getCurrency(),
                "Approved bingo prize credited to player wallet",
                false,
                actorUserId,
                null,
                Instant.now(),
                List.of(
                        FinancialLedgerLine.debit("PRIZE_PAYABLE", null, entitlement.getPrizeAmount()),
                        FinancialLedgerLine.credit("PLAYER_WALLET_LIABILITY",
                                entitlement.getClaimant().getId(), entitlement.getPrizeAmount())));
    }

    private void enqueuePrizeApprovedNotification(WinClaim claim, PrizeEntitlement entitlement) {
        enqueueGameNotification("WIN_CLAIM_APPROVED", "win-claim:" + claim.getId() + ":approved",
                NotificationCategory.WIN_CLAIM, NotificationPriority.HIGH, claim.getClaimant().getId(),
                "/prize-entitlements/" + entitlement.getId(), Map.of("gameName", claim.getSession().getSessionName(),
                        "amount", entitlement.getPrizeAmount(), "currency", entitlement.getCurrency(),
                        "claimReference", String.valueOf(claim.getId())));
    }

    private void postTicketSaleLedger(Ticket ticket, String operationId, Long playerId, BigDecimal cashUsed,
            BigDecimal promotionalUsed, BigDecimal price, String currency, Instant postedAt) {
        List<FinancialLedgerLine> lines = new ArrayList<>();
        if (cashUsed.signum() > 0) {
            lines.add(FinancialLedgerLine.debit("PLAYER_WALLET_LIABILITY", playerId, cashUsed));
        }
        if (promotionalUsed.signum() > 0) {
            lines.add(FinancialLedgerLine.debit("PLAYER_PROMOTIONAL_WALLET_LIABILITY", playerId, promotionalUsed));
        }
        lines.add(FinancialLedgerLine.credit("TICKET_SALES_REVENUE", null, price));
        financialLedgerService.post(new FinancialLedgerPosting(
                "BINGO_TICKET",
                ticket.getId().toString(),
                "TICKET_SALE",
                operationId,
                "TICKET-SALE-" + ticket.getId(),
                currency,
                "Ticket sale for session #" + ticket.getSession().getId() + " ticket #" + ticket.getId(),
                false,
                playerId,
                null,
                postedAt,
                lines));
    }

    private void postPrizeEntitlement(PrizeEntitlement entitlement, Long actorUserId, Instant postedAt) {
        financialLedgerService.post(prizeEntitlementPosting(entitlement, actorUserId, postedAt));
    }

    private FinancialLedgerPosting prizeEntitlementPosting(
            PrizeEntitlement entitlement, Long actorUserId, Instant postedAt) {
        return new FinancialLedgerPosting(
                "PRIZE_ENTITLEMENT",
                entitlement.getId().toString(),
                "PRIZE_ENTITLEMENT_CREATED",
                entitlement.getOperationId(),
                "PRIZE-ENTITLEMENT-" + entitlement.getId(),
                entitlement.getCurrency(),
                "Eligible bingo prize entitlement created",
                false,
                actorUserId,
                null,
                postedAt,
                List.of(
                        FinancialLedgerLine.debit("PRIZE_EXPENSE", null, entitlement.getPrizeAmount()),
                        FinancialLedgerLine.credit("PRIZE_PAYABLE", null, entitlement.getPrizeAmount())));
    }

    private void postPrizeSuspense(PrizeEntitlement entitlement, Long actorUserId, Instant postedAt) {
        financialLedgerService.post(new FinancialLedgerPosting(
                "PRIZE_ENTITLEMENT",
                entitlement.getId().toString(),
                "PRIZE_ENTITLEMENT_SUSPENSE",
                entitlement.getOperationId(),
                "PRIZE-SUSPENSE-" + entitlement.getId(),
                entitlement.getCurrency(),
                "Expired prize entitlement held in suspense",
                false,
                actorUserId,
                null,
                postedAt,
                List.of(
                        FinancialLedgerLine.debit("PRIZE_PAYABLE", null, entitlement.getPrizeAmount()),
                        FinancialLedgerLine.credit("PRIZE_SUSPENSE", null, entitlement.getPrizeAmount()))));
    }

    private Wallet ensureWallet(User owner) {
        return walletRepository.findByOwnerId(owner.getId()).orElseGet(() -> {
            Wallet wallet = Wallet.create(owner, "ETB");
            try {
                return walletRepository.save(wallet);
            } catch (DataIntegrityViolationException exception) {
                return walletRepository.findByOwnerId(owner.getId()).orElseThrow(() -> exception);
            }
        });
    }

    private PrizeEntitlement createEntitlementForClaim(WinClaim claim, User admin, String reviewNote) {
        if (prizeEntitlementRepository.existsByWinClaimId(claim.getId())) {
            throw new ConflictException("ENTITLEMENT_ALREADY_EXISTS", "An entitlement already exists for this claim");
        }

        List<BingoPrizeConfig> configuredPrizes = readPrizes(claim.getSession().getPrizesSnapshotJson());
        BingoPrizeConfig config = configuredPrizes.stream()
                .filter(prize -> prize.prizeType() == claim.getClaimedPattern())
                .findFirst()
                .orElseThrow(() -> new ConflictException("PRIZE_NOT_CONFIGURED",
                        "Prize type is not configured for this session"));

        PrizeEntitlement entitlement = new PrizeEntitlement();
        entitlement.setWinClaim(claim);
        entitlement.setSession(claim.getSession());
        entitlement.setTicket(claim.getTicket());
        entitlement.setClaimant(claim.getClaimant());
        entitlement.setPrizeType(config.prizeType());
        entitlement.setSettlementPath(PrizeSettlementPath.PLAYER_WALLET);
        entitlement.setStatus(PrizeEntitlementStatus.PENDING);
        entitlement.setPrizeAmount(winners.share(claim));
        entitlement.setCurrency(claim.getSession().getCurrencySnapshot());
        entitlement.setOperationId(UUID.randomUUID().toString());
        entitlement.setSettlementNote(reviewNote);
        return prizeEntitlementRepository.save(entitlement);
    }

    private void validateSessionPrizeConfiguration(GameSession session) {
        List<BingoPatternType> patterns = readPatterns(session.getPatternsSnapshotJson());
        List<BingoPrizeConfig> prizes = readPrizes(session.getPrizesSnapshotJson());
        Set<BingoPatternType> selected = new HashSet<>(patterns);
        Set<BingoPatternType> configured = new HashSet<>();
        if (patterns.isEmpty() || prizes.isEmpty() || selected.size() != patterns.size()) {
            throw new BadRequestException("INVALID_SESSION_PRIZE_CONFIGURATION",
                    "Configure unique winning patterns and one valid prize pool per pattern");
        }
        for (BingoPrizeConfig prize : prizes) {
            if (!configured.add(prize.prizeType()) || prize.amount() == null
                    || prize.amount().signum() <= 0 || prize.settlementPath() == null) {
                throw new BadRequestException("INVALID_SESSION_PRIZE_CONFIGURATION",
                        "The session prize must have a valid amount and settlement path");
            }
        }
        if (!selected.equals(configured)) {
            throw new BadRequestException("INVALID_SESSION_PRIZE_CONFIGURATION",
                    "Each configured prize must match a session winning pattern");
        }
        long minimumWinnerCount =
                session.getRoom().isPrivateRoom()
                        && session.getMinimumPlatformFeeSnapshot() != null
                        ? (session.isAllowMultipleWinnersPerPrize()
                                ? ticketRepository.countBySessionId(session.getId())
                                : 1)
                        : session.getSessionCapacitySnapshot();
        BigDecimal minimumPool = BigDecimal.valueOf(minimumWinnerCount, 2);
        if (prizes.stream().anyMatch(prize -> prize.amount().compareTo(minimumPool) < 0)) {
            throw new BadRequestException("PRIZE_POOL_TOO_SMALL", "Prize pools must allow at least one cent per possible tied ticket");
        }
        // Late sales expose already-called numbers and invalidate earliest-completion eligibility.
        if (!session.isTicketSalesCloseOnSessionStart()) {
            throw new BadRequestException("LATE_TICKET_SALES_NOT_ALLOWED", "Ticket sales must close when the game starts");
        }
    }

    private void preparePrivateGamePrizePool(GameSession session) {
        BigDecimal feeFloor = session.getMinimumPlatformFeeSnapshot();
        if (!session.getRoom().isPrivateRoom() || feeFloor == null) {
            return;
        }

        long ticketCount = ticketRepository.countBySessionId(session.getId());
        if (ticketCount < 2) {
            throw new ConflictException(
                    "PRIVATE_GAME_NEEDS_PLAYERS",
                    "At least two members must have tickets before the game starts");
        }

        BigDecimal ticketSales = funding.ticketSalesRevenue(session.getId());
        int marginBps =
                session.getMinimumHouseMarginBps() == null
                        ? 10000
                        : session.getMinimumHouseMarginBps();
        BigDecimal costs =
                session.getSessionCostReserve() == null
                        ? BigDecimal.ZERO
                        : session.getSessionCostReserve();
        long minimumWinners =
                session.isAllowMultipleWinnersPerPrize() ? ticketCount : 1;
        BigDecimal prizePool =
                PrivateGamePayoutCalculator.calculate(
                        ticketSales,
                        session.getPrizePercentageSnapshot(),
                        feeFloor,
                        marginBps,
                        costs,
                        minimumWinners);

        List<BingoPrizeConfig> configured =
                snapshotMapper.readPrizes(session.getPrizesSnapshotJson());
        if (configured.size() != 1) {
            throw new IllegalStateException(
                    "A private-game payout snapshot must contain exactly one prize");
        }
        BingoPrizeConfig previous = configured.get(0);
        session.setPrizesSnapshotJson(
                snapshotMapper.writePrizes(
                        List.of(
                                new BingoPrizeConfig(
                                        previous.prizeType(),
                                        prizePool,
                                        previous.settlementPath(),
                                        previous.maxWinners()))));
        if (!funding.summarize(session).funded()) {
            throw new ConflictException(
                    "PRIVATE_GAME_NOT_FUNDED",
                    "Ticket sales do not cover the configured prize and platform reserves");
        }
    }

    private void validateRoomPrizeConfiguration(BingoRoomRequest request) {
        if (request.configuredPatterns() == null || request.configuredPatterns().isEmpty()
                || request.configuredPrizes() == null || request.configuredPrizes().isEmpty()) {
            throw new BadRequestException("ROOM_PRIZE_CONFIGURATION_REQUIRED",
                    "Select one winning pattern and configure its prize");
        }
        if (request.configuredPatterns().size() != 1 || request.configuredPrizes().size() != 1) {
            throw new BadRequestException("ROOM_SINGLE_PRIZE_REQUIRED",
                    "A room must have exactly one winning pattern and one prize");
        }
        EnumSet<BingoPatternType> selectedPatterns = EnumSet.copyOf(request.configuredPatterns());
        if (selectedPatterns.size() != request.configuredPatterns().size()) {
            throw new BadRequestException("DUPLICATE_ROOM_PATTERN",
                    "Each configured pattern can only be selected once");
        }
        EnumSet<BingoPatternType> prizePatterns = EnumSet.noneOf(BingoPatternType.class);
        for (var prize : request.configuredPrizes()) {
            if (!prizePatterns.add(prize.prizeType())) {
                throw new BadRequestException("DUPLICATE_ROOM_PRIZE_PATTERN",
                        "Only one prize configuration is allowed for each pattern");
            }
        }
        if (!selectedPatterns.equals(prizePatterns)) {
            throw new BadRequestException("ROOM_PRIZES_MUST_MATCH_PATTERNS",
                    "Configure exactly one prize for each selected pattern");
        }
    }

    private int currentDrawSequence(Long sessionId) {
        return (int) drawEventRepository.countBySessionId(sessionId);
    }

    private List<Integer> currentCalledNumbers(Long sessionId) {
        return drawEventRepository.findBySessionIdOrderBySequenceNoAsc(sessionId).stream()
                .map(DrawEvent::getNumberDrawn).toList();
    }

    private java.util.Map<BingoPatternType, List<Long>> winningTicketsByPattern(GameSession session) {
        var result = new java.util.EnumMap<BingoPatternType, List<Long>>(BingoPatternType.class);
        if (session.getState() != GameSessionState.STARTED && session.getState() != GameSessionState.DRAWING
                && session.getState() != GameSessionState.CLOSED && session.getState() != GameSessionState.SETTLED) {
            return result;
        }
        List<WinClaim> accepted = winClaimRepository.findBySessionIdOrderByCreatedAtDesc(session.getId()).stream()
                .filter(claim -> claim.isServerValidationPassed()
                        && (claim.getStatus() == WinClaimStatus.PENDING_REVIEW
                                || claim.getStatus() == WinClaimStatus.APPROVED))
                .toList();
        for (var pattern : readPatterns(session.getPatternsSnapshotJson())) {
            List<WinClaim> patternClaims = accepted.stream()
                    .filter(claim -> claim.getClaimedPattern() == pattern).toList();
            if (patternClaims.stream().anyMatch(claim -> isClaimWindowFinalized(claim, session))) {
                result.put(pattern, patternClaims.stream().map(claim -> claim.getTicket().getId()).distinct().toList());
                continue;
            }
            if (!patternClaims.isEmpty()) {
                WinClaim firstClaim = patternClaims.get(patternClaims.size() - 1);
                int claimedSequence = firstClaim.getWinningDrawSequence() == null
                        ? winners.winningSequence(firstClaim.getTicket(), pattern)
                        : firstClaim.getWinningDrawSequence();
                List<Long> claimedAndTied = new ArrayList<>();
                for (WinClaim claim : patternClaims) {
                    int sequence = claim.getWinningDrawSequence() == null
                            ? winners.winningSequence(claim.getTicket(), pattern)
                            : claim.getWinningDrawSequence();
                    if (!session.isAllowMultipleWinnersPerPrize() || sequence == claimedSequence) {
                        claimedAndTied.add(claim.getTicket().getId());
                    }
                }
                if (session.isAllowMultipleWinnersPerPrize()) {
                    for (Long ticketId : winners.ticketsCompletedOnSequence(
                            session.getId(), pattern, claimedSequence)) {
                        if (!claimedAndTied.contains(ticketId)) claimedAndTied.add(ticketId);
                    }
                }
                result.put(pattern, claimedAndTied);
                if ((session.getState() == GameSessionState.CLOSED
                        || session.getState() == GameSessionState.SETTLED)
                        && session.isAllowMultipleWinnersPerPrize()
                        && !isClosedClaimWindowFinalized(session)) {
                    result.put(pattern, winners.ticketsCompletedOnSequence(
                            session.getId(), pattern, claimedSequence));
                }
                continue;
            }
            // Do not announce candidates before a player submits a claim.
        }
        return result;
    }

    private List<UnclaimedWinResponse> unclaimedWinningTickets(GameSession session) {
        if (session.getState() != GameSessionState.DRAWING) {
            return List.of();
        }
        Instant deadline = session.getState() == GameSessionState.CLOSED
                && session.getEndedAt() != null && session.getClaimWindowSeconds() != null
                        ? session.getEndedAt().plusSeconds(session.getClaimWindowSeconds()) : null;
        UnclaimedWinResponse.ResultStatus resultStatus = unclaimedWinResultStatus(
                session, deadline, session.getState() == GameSessionState.CLOSED
                        && isAutomaticClaimProcessingIncomplete(session));
        List<UnclaimedWinResponse> result = new ArrayList<>();
        for (BingoPatternType pattern : readPatterns(session.getPatternsSnapshotJson())) {
            List<WinClaim> accepted = winClaimRepository.findBySessionIdOrderByCreatedAtDesc(session.getId()).stream()
                    .filter(claim -> claim.isServerValidationPassed() && claim.getClaimedPattern() == pattern
                            && (claim.getStatus() == WinClaimStatus.PENDING_REVIEW
                                    || claim.getStatus() == WinClaimStatus.APPROVED))
                    .toList();
            if (accepted.stream().anyMatch(claim -> isClaimWindowFinalized(claim, session))) continue;
            List<Long> winnersForPattern = winners.winners(session.getId(), pattern,
                    session.isAllowMultipleWinnersPerPrize()).ticketIds();
            if (winnersForPattern.isEmpty()) continue;
            BigDecimal pool = winners.prizePool(session, pattern);
            for (Long winnerId : winnersForPattern) {
                if (winClaimRepository.existsByTicketIdAndClaimedPatternAndServerValidationPassedTrue(
                        winnerId, pattern)) continue;
                Ticket ticket = ticketRepository.findById(winnerId).orElse(null);
                if (ticket == null) continue;
                result.add(new UnclaimedWinResponse(session.getId(), session.getSessionName(), ticket.getId(),
                        ticket.getPublicTicketCode(), ticket.getOwner().getId(), ticket.getOwner().getDisplayName(),
                        pattern, pool,
                        session.getCurrencySnapshot(), deadline, session.getState(), resultStatus));
            }
        }
        return result;
    }

    private boolean isAutomaticClaimProcessingIncomplete(GameSession session) {
        return session.getAutomaticClaimSweepCompletedAt() == null
                || gameSessionRepository.countPendingHistoricalClaimRecoveries(session.getId()) > 0;
    }

    private UnclaimedWinResponse.ResultStatus unclaimedWinResultStatus(
            GameSession session, Instant deadline, boolean processingIncomplete) {
        if (session.getState() == GameSessionState.DRAWING) return UnclaimedWinResponse.ResultStatus.PROVISIONAL;
        if (processingIncomplete) return UnclaimedWinResponse.ResultStatus.BLOCKED;
        return deadline == null ? UnclaimedWinResponse.ResultStatus.BLOCKED
                : UnclaimedWinResponse.ResultStatus.ACTIONABLE;
    }

    private TicketResponse toTicketResponse(Ticket ticket) {
        return toTicketResponse(ticket, winningTicketsByPattern(ticket.getSession()));
    }

    private TicketResponse toTicketResponse(Ticket ticket, java.util.Map<BingoPatternType, List<Long>> eligibility) {
        var amounts = new java.util.EnumMap<BingoPatternType, BigDecimal>(BingoPatternType.class);
        for (var prize : readPrizes(ticket.getSession().getPrizesSnapshotJson())) {
            var winningIds = eligibility.getOrDefault(prize.prizeType(), List.of());
            int index = winningIds.indexOf(ticket.getId());
            if (index >= 0) amounts.put(prize.prizeType(), winners.prizePool(ticket.getSession(), prize.prizeType()));
        }
        return new TicketResponse(
                ticket.getId(), ticket.getSession().getId(), ticket.getOwner().getId(),
                ticket.getPublicTicketCode(), ticket.getOperationId(), readGrid(ticket.getGridJson()),
                ticket.getPurchasedAt(), eligibility.entrySet().stream()
                        .filter(entry -> entry.getValue().contains(ticket.getId()))
                        .map(java.util.Map.Entry::getKey).toList(), amounts, ticket.getSession().getCurrencySnapshot(),
                isTicketDisqualified(ticket.getId()));
    }

    private boolean isTicketDisqualified(Long ticketId) {
        return winClaimRepository.existsPlayerDisqualificationForTicket(
                ticketId, WinClaimStatus.DISQUALIFIED, WinClaimStatus.FAILED_SERVER_VALIDATION,
                "CLAIM_DOES_NOT_MATCH_DRAWN_NUMBERS");
    }

    private DrawEventResponse toDrawResponse(DrawEvent draw) {
        return new DrawEventResponse(draw.getId(), draw.getSession().getId(), draw.getSequenceNo(),
                draw.getNumberDrawn(), draw.getOperationId(), draw.getDrawnAt());
    }

    private WinClaimResponse toWinClaimResponse(WinClaim claim) {
        return toWinClaimResponse(claim, claim.getEntitlement());
    }

    private WinClaimResponse toWinClaimResponse(WinClaim claim, PrizeEntitlement entitlement) {
        BigDecimal prizeAmount = entitlement == null ? null : entitlement.getPrizeAmount();
        String prizeCurrency = entitlement == null ? null : entitlement.getCurrency();
        String nextAction = claimNextAction(claim, entitlement);
        if (entitlement == null && claim.isServerValidationPassed()) {
            prizeCurrency = claim.getSession().getCurrencySnapshot();
            ClaimPrizePreview preview = calculateClaimPrizePreview(claim, winners);
            prizeAmount = preview.amount();
            if (preview.requiresSupport()) nextAction = "CONTACT_SUPPORT";
        }
        return new WinClaimResponse(
                claim.getId(),
                claim.getTicket().getId(),
                claim.getSession().getId(),
                claim.getSession().getSessionName(),
                claim.getClaimant().getId(),
                claim.getClaimant().getDisplayName(),
                claim.getClaimant().getNormalizedPhone(),
                claim.getTicket().getPublicTicketCode(),
                claim.getClaimedPattern(),
                claim.getStatus(),
                claim.isServerValidationPassed(),
                claim.isPlayerInitiated(),
                claim.getWinningDrawSequence(),
                claim.getServerValidationCode(),
                claim.getServerValidationMessage(),
                claim.getDrawSequenceSnapshot(),
                readIntegerList(claim.getCalledNumbersSnapshotJson()),
                claim.getEvidenceJson(),
                claim.getOperationId(),
                claim.getReviewNote(),
                claim.getReviewedBy() == null ? null : claim.getReviewedBy().getId(),
                claim.getReviewedAt(),
                entitlement == null ? null : entitlement.getId(),
                claim.getCreatedAt(),
                claim.getUpdatedAt(),
                prizeAmount,
                prizeCurrency,
                entitlement == null ? null : entitlement.getStatus(),
                entitlement == null ? null : entitlement.getSettlementPath(),
                claim.getSession().getEndedAt() == null || claim.getSession().getClaimWindowSeconds() == null
                        ? null : claim.getSession().getEndedAt().plusSeconds(claim.getSession().getClaimWindowSeconds()),
                nextAction, prizeCreditControl.isEnabled());
    }

    static ClaimPrizePreview calculateClaimPrizePreview(WinClaim claim, GameWinnerService winners) {
        try {
            return new ClaimPrizePreview(winners.share(claim), false);
        } catch (ConflictException conflict) {
            log.warn("Unable to calculate prize preview for win claim {}: {}",
                    claim.getId(), conflict.getCode());
            return new ClaimPrizePreview(null, true);
        }
    }

    private boolean isClaimWindowFinalized(WinClaim claim, GameSession session) {
        if (session.getState() == GameSessionState.SETTLED) return true;
        // A completed single-winner session has no same-ball peers to wait for.
        // Its first accepted claim is final for that prize as soon as the game
        // closes, so staff can review it without an extra post-game delay.
        if (session.getState() == GameSessionState.CLOSED && !session.isAllowMultipleWinnersPerPrize()) {
            return true;
        }
        if (session.isAllowMultipleWinnersPerPrize()) {
            int winningSequence = claimWinningSequence(claim);
            List<Long> sameBallWinners = winners.ticketsCompletedOnSequence(
                    session.getId(), claim.getClaimedPattern(), winningSequence);
            if (winningSequence <= 0 || sameBallWinners.isEmpty()) return false;
            Set<Long> submittedWinnerTickets = winClaimRepository.findBySessionIdOrderByCreatedAtDesc(session.getId())
                    .stream()
                    .filter(existing -> existing.isServerValidationPassed()
                            && existing.getClaimedPattern() == claim.getClaimedPattern()
                            && claimWinningSequence(existing) == winningSequence
                            && (existing.getStatus() == WinClaimStatus.PENDING_REVIEW
                                    || existing.getStatus() == WinClaimStatus.APPROVED
                                    || existing.getStatus() == WinClaimStatus.REJECTED))
                    .map(existing -> existing.getTicket().getId())
                    .collect(java.util.stream.Collectors.toSet());
            if (submittedWinnerTickets.containsAll(sameBallWinners)) {
                return true;
            }
            if (session.getState() == GameSessionState.CLOSED) {
                return isClosedClaimWindowFinalized(session);
            }
            return false;
        }
        if (currentDrawSequence(session.getId()) > claim.getDrawSequenceSnapshot()) {
            return true;
        }
        if (session.getState() == GameSessionState.CLOSED) {
            return isClosedClaimWindowFinalized(session);
        }
        var draw = drawEventRepository.findTopBySessionIdOrderBySequenceNoDesc(session.getId()).orElse(null);
        return draw != null && draw.getSequenceNo() == claim.getDrawSequenceSnapshot()
                && !draw.getDrawnAt().plusSeconds(claimWindowSeconds(session, draw)).isAfter(Instant.now());
    }

    private int claimWinningSequence(WinClaim claim) {
        return claim.getWinningDrawSequence() == null
                ? winners.winningSequence(claim.getTicket(), claim.getClaimedPattern())
                : claim.getWinningDrawSequence();
    }

    private boolean isClosedClaimWindowFinalized(GameSession session) {
        if (session.getEndedAt() == null) return true;
        int closedClaimWindowSeconds = session.getClaimWindowSeconds() == null
                ? session.getDrawIntervalSeconds()
                : Math.toIntExact(Math.min(Integer.MAX_VALUE, session.getClaimWindowSeconds()));
        return !session.getEndedAt().plusSeconds(closedClaimWindowSeconds).isAfter(Instant.now());
    }

    private boolean isCurrentDrawClaimWindowClosed(GameSession session) {
        var draw = drawEventRepository.findTopBySessionIdOrderBySequenceNoDesc(session.getId()).orElse(null);
        return draw != null
                && !draw.getDrawnAt().plusSeconds(claimWindowSeconds(session, draw)).isAfter(Instant.now());
    }

    private int claimWindowSeconds(GameSession session, DrawEvent draw) {
        return session.isPeriodicPauseEnabled() && session.getCallsBetweenPauses() > 0
                && draw.getSequenceNo() % session.getCallsBetweenPauses() == 0
                        ? session.getPeriodicPauseIntervalSeconds()
                        : session.getDrawIntervalSeconds();
    }

    record ClaimPrizePreview(BigDecimal amount, boolean requiresSupport) {
    }

    private String claimNextAction(WinClaim claim, PrizeEntitlement entitlement) {
        if (claim.getStatus() == WinClaimStatus.FAILED_SERVER_VALIDATION) return "CONTACT_SUPPORT";
        if (claim.getStatus() == WinClaimStatus.DISQUALIFIED) return "PRIZE_VOIDED";
        if (claim.getStatus() == WinClaimStatus.EXPIRED || claim.getStatus() == WinClaimStatus.VOID) return "PRIZE_VOIDED";
        if (claim.getStatus() == WinClaimStatus.PENDING_REVIEW) return "WAIT_FOR_REVIEW";
        if (claim.getStatus() == WinClaimStatus.REJECTED) return "REVIEW_REJECTED";
        if (entitlement != null && entitlement.getStatus() == PrizeEntitlementStatus.PENDING) return "WAIT_FOR_PAYOUT";
        if (entitlement != null && entitlement.getStatus() == PrizeEntitlementStatus.SETTLED) return "PRIZE_CREDITED";
        if (entitlement != null && entitlement.getStatus() == PrizeEntitlementStatus.VOID) return "PRIZE_VOIDED";
        return "NO_ACTION";
    }

    private PrizeEntitlementResponse toPrizeEntitlementResponse(PrizeEntitlement entitlement) {
        return new PrizeEntitlementResponse(
                entitlement.getId(),
                entitlement.getWinClaim().getId(),
                entitlement.getSession().getId(),
                entitlement.getTicket().getId(),
                entitlement.getClaimant().getId(),
                entitlement.getClaimant().getDisplayName(),
                entitlement.getWinClaim().getClaimedPattern(),
                entitlement.getWinClaim().getStatus(),
                entitlement.getSession().getSessionName(),
                entitlement.getTicket().getPublicTicketCode(),
                entitlement.getPrizeType(),
                entitlement.getSettlementPath(),
                entitlement.getStatus(),
                entitlement.getPrizeAmount(),
                entitlement.getCurrency(),
                entitlement.getOperationId(),
                entitlement.getCreatedAt(),
                entitlement.getSettledAt(),
                entitlement.getSettledBy() == null ? null : entitlement.getSettledBy().getId(),
                entitlement.getSettlementReference(),
                entitlement.getSettlementNote(), prizeCreditControl.isEnabled());
    }

    private BingoRoomResponse toRoomResponse(BingoRoom room) {
        return new BingoRoomResponse(
                room.getId(),
                room.getName(),
                room.getDescription(),
                room.getTicketPrice(),
                room.getPrizePercentage(),
                room.getCurrency(),
                room.getTimezone(),
                room.getScheduleRule(),
                room.getSessionCapacity(),
                room.getMaxTicketsPerPlayer(),
                room.isTicketSalesCloseOnSessionStart(),
                room.isAllowMultipleWinnersPerPrize(),
                room.isActive(),
                roomPatterns(room),
                readPrizes(room.getConfiguredPrizesJson()),
                room.getCreatedAt(),
                room.getUpdatedAt(),
                room.getCreatedByDisplayName(),
                room.getUpdatedByDisplayName(),
                room.getVersion());
    }

    private String currentActorDisplayName() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || !(authentication.getPrincipal() instanceof BingoUserPrincipal principal)) {
            return null;
        }
        User actor = principal.getUser();
        return actor == null ? null : actor.getDisplayName();
    }

    private PlayerRoomResponse toPlayerRoomResponse(BingoRoom room) {
        return new PlayerRoomResponse(
                room.getId(),
                room.getName(),
                room.getDescription(),
                room.getTicketPrice(),
                room.getCurrency(),
                room.getTimezone(),
                room.getScheduleRule(),
                room.getSessionCapacity(),
                room.isActive(),
                roomPatterns(room),
                room.getCreatedAt(),
                room.getUpdatedAt());
    }

    private GameSessionResponse toSessionResponse(GameSession session) {
        return new GameSessionResponse(
                session.getId(),
                session.getRoom().getId(),
                session.getRoom().getName(),
                session.getSessionName(),
                session.getState(),
                session.getScheduledStartAt(),
                session.isTicketSalesCloseOnSessionStart() ? salesCutoffAt(session) : null,
                session.getStartedAt(),
                session.getEndedAt(),
                session.getTicketPriceSnapshot(),
                effectivePrizePercentage(session),
                session.getCurrencySnapshot(),
                effectiveSessionCapacity(session),
                session.getMaxTicketsPerPlayerSnapshot(),
                session.isTicketSalesCloseOnSessionStart(),
                session.isAllowMultipleWinnersPerPrize(),
                readPatterns(session.getPatternsSnapshotJson()),
                readPrizes(session.getPrizesSnapshotJson()),
                ticketRepository.countBySessionId(session.getId()),
                drawEventRepository.countBySessionId(session.getId()),
                session.getCreatedAt(),
                session.getUpdatedAt(), actualPrizePools(session), session.getMinimumHouseMarginBps(),
                session.getClaimWindowSeconds(), prizeCreditControl.isEnabled(), funding.summarize(session),
                session.getVersion(), session.getDrawPolicyVersion(), session.getDrawIntervalSeconds(),
                session.isPeriodicPauseEnabled(), session.getCallsBetweenPauses(),
                session.getPeriodicPauseIntervalSeconds());
    }

    private List<BingoPrizeConfig> actualPrizePools(GameSession session) {
        return readPrizes(session.getPrizesSnapshotJson()).stream()
                .map(prize -> new BingoPrizeConfig(
                        prize.prizeType(),
                        winners.prizePool(session, prize.prizeType()),
                        prize.settlementPath(),
                        prize.maxWinners()))
                .toList();
    }

    private PlayerGameSessionResponse toPlayerSessionResponse(GameSession session) {
        return new PlayerGameSessionResponse(
                session.getId(),
                session.getRoom().getId(),
                session.getRoom().getName(),
                session.getSessionName(),
                session.getState(),
                session.getScheduledStartAt(),
                session.isTicketSalesCloseOnSessionStart() ? salesCutoffAt(session) : null,
                session.getStartedAt(),
                session.getEndedAt(),
                session.getTicketPriceSnapshot(),
                session.getPrizePercentageSnapshot(),
                session.getCurrencySnapshot(),
                session.getSessionCapacitySnapshot(),
                session.getMaxTicketsPerPlayerSnapshot(),
                readPatterns(session.getPatternsSnapshotJson()),
                ticketRepository.countBySessionId(session.getId()),
                drawEventRepository.countBySessionId(session.getId()),
                session.getCreatedAt(),
                session.getUpdatedAt(), session.getClaimWindowSeconds(),
                readPrizes(session.getPrizesSnapshotJson()), prizeCreditControl.isEnabled(),
                session.getDrawPolicyVersion(), session.getDrawIntervalSeconds(),
                session.isPeriodicPauseEnabled(), session.getCallsBetweenPauses(),
                session.getPeriodicPauseIntervalSeconds(), finalClaimDeadline(session),
                session.getRoom().isPrivateRoom());
    }

    private Instant finalClaimDeadline(GameSession session) {
        DrawEvent lastDraw = drawEventRepository.findTopBySessionIdOrderBySequenceNoDesc(session.getId())
                .orElse(null);
        if (lastDraw == null || lastDraw.getSequenceNo() < 75 || lastDraw.getDrawnAt() == null) {
            return null;
        }
        long claimWindowSeconds = session.getClaimWindowSeconds() == null
                ? session.getDrawIntervalSeconds()
                : session.getClaimWindowSeconds();
        return lastDraw.getDrawnAt().plusSeconds(Math.max(0, claimWindowSeconds));
    }

    private BigDecimal effectivePrizePercentage(GameSession session) {
        BigDecimal snapshot = session.getPrizePercentageSnapshot();
        return snapshot != null && snapshot.signum() > 0 ? snapshot : session.getRoom().getPrizePercentage();
    }

    private int effectiveSessionCapacity(GameSession session) {
        int snapshot = session.getSessionCapacitySnapshot();
        if (snapshot > 0) return snapshot;
        int roomCapacity = session.getRoom().getSessionCapacity();
        return roomCapacity > 0 ? roomCapacity : gameProperties.sessionCapacity();
    }

    private Instant salesCutoffAt(GameSession session) {
        Instant scheduled = session.getScheduledStartAt();
        Instant started = session.getStartedAt();
        return started != null && started.isBefore(scheduled) ? started : scheduled;
    }

    private String writePatterns(List<BingoPatternType> patterns) {
        try {
            return objectMapper.writeValueAsString(patterns == null
                    ? List.of(BingoPatternType.LINE, BingoPatternType.TWO_LINES, BingoPatternType.FULL_HOUSE)
                    : patterns);
        } catch (Exception exception) {
            throw new IllegalStateException("Unable to write patterns snapshot", exception);
        }
    }

    private String writePrizes(List<BingoPrizeConfigRequest> requests) {
        List<BingoPrizeConfig> configs = new ArrayList<>();
        if (requests != null) {
            for (BingoPrizeConfigRequest request : requests) {
                configs.add(new BingoPrizeConfig(request.prizeType(), MoneyValues.money(request.amount()),
                        request.settlementPath(), 1));
            }
        }
        return writePrizeConfigs(configs);
    }

    private String writePrizeConfigs(List<BingoPrizeConfig> configs) {
        try {
            return objectMapper.writeValueAsString(configs);
        } catch (Exception exception) {
            throw new IllegalStateException("Unable to write prizes snapshot", exception);
        }
    }

    private List<BingoPatternType> readPatterns(String value) {
        try {
            return objectMapper.readValue(value, new TypeReference<List<BingoPatternType>>() {
            });
        } catch (Exception exception) {
            throw new IllegalStateException("Unable to read patterns snapshot", exception);
        }
    }

    private List<BingoPrizeConfig> readPrizes(String value) {
        try {
            return objectMapper.readValue(value, new TypeReference<List<BingoPrizeConfig>>() {
            });
        } catch (Exception exception) {
            throw new IllegalStateException("Unable to read prizes snapshot", exception);
        }
    }

    private List<List<Integer>> readGrid(String value) {
        try {
            return objectMapper.readValue(value, new TypeReference<List<List<Integer>>>() {
            });
        } catch (Exception exception) {
            throw new IllegalStateException("Unable to read ticket grid", exception);
        }
    }

    private BingoCard generateValidTicketCard() {
        BingoCard card = cardGenerator.generate();
        cardGenerator.validate(card);
        return card;
    }

    private String writeGrid(List<List<Integer>> grid) {
        try {
            return objectMapper.writeValueAsString(grid);
        } catch (Exception exception) {
            throw new IllegalStateException("Unable to write ticket grid", exception);
        }
    }

    private String writeFundingSnapshot(BigDecimal transferableUsed,
            BigDecimal promotionalUsed,
            BigDecimal transferableBefore,
            BigDecimal promotionalBefore,
            BigDecimal transferableAfter,
            BigDecimal promotionalAfter) {
        try {
            return objectMapper.writeValueAsString(java.util.Map.of(
                    "transferableUsed", transferableUsed,
                    "promotionalUsed", promotionalUsed,
                    "transferableBefore", transferableBefore,
                    "promotionalBefore", promotionalBefore,
                    "transferableAfter", transferableAfter,
                    "promotionalAfter", promotionalAfter));
        } catch (Exception exception) {
            throw new IllegalStateException("Unable to write wallet funding snapshot", exception);
        }
    }

    private String writeBulkPurchaseMetadata(String batchOperationId, int ticketCount) {
        try {
            return objectMapper.writeValueAsString(java.util.Map.of(
                    "ticketPurchaseBatchId", batchOperationId,
                    "ticketCount", ticketCount));
        } catch (Exception exception) {
            throw new IllegalStateException("Unable to write ticket purchase batch metadata", exception);
        }
    }

    private String writeIntegerList(List<Integer> integers) {
        try {
            return objectMapper.writeValueAsString(integers);
        } catch (Exception exception) {
            throw new IllegalStateException("Unable to write number list", exception);
        }
    }

    private List<Integer> readIntegerList(String value) {
        try {
            return objectMapper.readValue(value, INTEGER_LIST);
        } catch (Exception exception) {
            throw new IllegalStateException("Unable to read number list", exception);
        }
    }

    private String writeEvidence(BingoCard card, List<Integer> calledNumbers, BingoPatternType claimedPattern) {
        try {
            return objectMapper.writeValueAsString(new java.util.LinkedHashMap<String, Object>() {
                {
                    put("grid", card.grid());
                    put("calledNumbers", calledNumbers);
                    put("claimedPattern", claimedPattern.name());
                }
            });
        } catch (Exception exception) {
            throw new IllegalStateException("Unable to write claim evidence", exception);
        }
    }

    static String generatePublicTicketCode() {
        char[] digits = new char[12];
        digits[0] = (char) ('1' + PUBLIC_TICKET_CODE_RANDOM.nextInt(9));
        for (int index = 1; index < digits.length; index++) {
            digits[index] = (char) ('0' + PUBLIC_TICKET_CODE_RANDOM.nextInt(10));
        }
        return new String(digits);
    }

    private String reservePublicTicketCode() {
        return reservePublicTicketCode(ticketRepository, BingoGameService::generatePublicTicketCode);
    }

    static String reservePublicTicketCode(TicketRepository repository, Supplier<String> candidateGenerator) {
        for (int attempt = 0; attempt < PUBLIC_TICKET_CODE_RESERVATION_MAX_ATTEMPTS; attempt++) {
            String candidate = candidateGenerator.get();
            if (repository.reservePublicTicketCodeIfAvailable(candidate) == 1) {
                return candidate;
            }
        }
        throw new IllegalStateException("Unable to reserve a unique public ticket code");
    }

}
