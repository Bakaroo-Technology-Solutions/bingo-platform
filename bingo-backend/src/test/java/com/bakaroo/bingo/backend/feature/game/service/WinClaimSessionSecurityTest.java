package com.bakaroo.bingo.backend.feature.game.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.nullable;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.bakaroo.bingo.backend.common.exception.ConflictException;
import com.bakaroo.bingo.backend.common.idempotency.IdempotentResult;
import com.bakaroo.bingo.backend.common.idempotency.IdempotencyService;
import com.bakaroo.bingo.backend.common.request.RequestHashService;
import com.bakaroo.bingo.backend.feature.auth.service.BingoUserPrincipal;
import com.bakaroo.bingo.backend.feature.game.controller.PublicGameController;
import com.bakaroo.bingo.backend.feature.game.dto.WinClaimRequest;
import com.bakaroo.bingo.backend.feature.game.dto.WinClaimResponse;
import com.bakaroo.bingo.backend.feature.game.dto.WinClaimReviewRequest;
import com.bakaroo.bingo.backend.feature.game.entity.WinClaim;
import com.bakaroo.bingo.backend.feature.game.entity.WinClaimStatus;
import com.bakaroo.bingo.backend.feature.game.entity.BingoPatternType;
import com.bakaroo.bingo.backend.feature.game.entity.GameSession;
import com.bakaroo.bingo.backend.feature.game.entity.GameSessionState;
import com.bakaroo.bingo.backend.feature.game.entity.Ticket;
import com.bakaroo.bingo.backend.feature.game.config.GameProperties;
import com.bakaroo.bingo.backend.feature.game.repository.BingoRoomRepository;
import com.bakaroo.bingo.backend.feature.game.repository.DrawEventRepository;
import com.bakaroo.bingo.backend.feature.game.repository.GameSessionRepository;
import com.bakaroo.bingo.backend.feature.game.repository.PrizeEntitlementRepository;
import com.bakaroo.bingo.backend.feature.game.repository.TicketRepository;
import com.bakaroo.bingo.backend.feature.game.repository.WinClaimRepository;
import com.bakaroo.bingo.backend.feature.game.websocket.GameLiveDrawService;
import com.bakaroo.bingo.backend.feature.user.entity.User;
import com.bakaroo.bingo.backend.feature.user.repository.UserRepository;
import com.bakaroo.bingo.backend.feature.wallet.repository.WalletRepository;
import com.bakaroo.bingo.backend.feature.wallet.repository.WalletTransactionRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Instant;
import java.util.Optional;
import java.util.List;
import java.util.Arrays;
import java.util.Set;
import java.util.function.Supplier;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class WinClaimSessionSecurityTest {

    private static final Long PLAYER_ID = 51L;
    private static final Long TICKET_ID = 81L;
    private static final Long SESSION_ID = 91L;

    @Mock private BingoRoomRepository bingoRoomRepository;
    @Mock private GameSessionRepository gameSessionRepository;
    @Mock private TicketRepository ticketRepository;
    @Mock private DrawEventRepository drawEventRepository;
    @Mock private WinClaimRepository winClaimRepository;
    @Mock private PrizeEntitlementRepository prizeEntitlementRepository;
    @Mock private UserRepository userRepository;
    @Mock private WalletRepository walletRepository;
    @Mock private WalletTransactionRepository walletTransactionRepository;
    @Mock private GameProperties gameProperties;
    @Mock private GameSnapshotMapper snapshotMapper;
    @Mock private IdempotencyService idempotencyService;
    @Mock private RequestHashService requestHashService;
    @Mock private ObjectMapper objectMapper;
    @Mock private GameLiveDrawService gameLiveDrawService;
    @Mock private RoomSessionCadenceService roomSessionCadence;
    @Mock private com.bakaroo.bingo.backend.feature.notification.service.NotificationEventService notificationEvents;

    private BingoGameService service;
    private User player;
    private GameSession lockedSession;

    @BeforeEach
    void setUp() {
        service = new BingoGameService(bingoRoomRepository, gameSessionRepository, ticketRepository,
                drawEventRepository, winClaimRepository, prizeEntitlementRepository, userRepository,
                walletRepository, walletTransactionRepository, gameProperties, snapshotMapper,
                idempotencyService, requestHashService, objectMapper,
                org.mockito.Mockito.mock(org.springframework.context.ApplicationEventPublisher.class),
                gameLiveDrawService,
                org.mockito.Mockito.mock(com.bakaroo.bingo.backend.feature.community.service.GameAccessService.class),
                mock(GameFundingService.class), mock(GameWinnerService.class), mock(GameRefundService.class),
                mock(com.bakaroo.bingo.backend.feature.accounting.service.FinancialLedgerService.class),
                new com.bakaroo.bingo.backend.feature.game.config.GamePolicyProperties(1000, java.math.BigDecimal.ZERO,
                        java.time.Duration.ofHours(24)),
                mock(org.springframework.transaction.PlatformTransactionManager.class), roomSessionCadence,
                mock(com.bakaroo.bingo.backend.feature.audit.service.AuditLogService.class),
                mock(com.bakaroo.bingo.backend.feature.game.service.ScheduledSessionStartPolicyService.class),
                notificationEvents, mock(GameDrawPolicyService.class),
                mock(PrizeCreditControlService.class), mock(GameSettlementReconciliationService.class),
                mock(HistoricalClaimReconciliationService.class), mock(AutomaticClaimSweepFailureStore.class),
                mock(com.bakaroo.bingo.backend.feature.auth.service.TransactionalStaffAuthorizationService.class));

    }

    @Test
    void playerClaimSubmissionIsEvaluatedAfterIdempotencyAndTicketLookup() {
        User player = mock(User.class);
        when(player.isPlayerIdentity()).thenReturn(true);
        when(player.getId()).thenReturn(PLAYER_ID);
        doAnswer(invocation -> {
            Supplier<?> action = invocation.getArgument(6);
            return action.get();
        }).when(idempotencyService).execute(anyLong(), anyString(), nullable(String.class), anyString(), anyInt(),
                eq(WinClaimResponse.class), any());

        assertThrows(com.bakaroo.bingo.backend.common.exception.NotFoundException.class,
                () -> submitClaim(new BingoUserPrincipal(player)));
        verify(ticketRepository).findById(TICKET_ID);
    }

    @Test
    void nullSessionStateReturnsControlledDomainConflict() {
        ConflictException failure = assertThrows(ConflictException.class,
                () -> new WinClaimSessionValidator().validate(null));

        assertEquals("SESSION_STATE_INVALID", failure.getCode());
    }

    @Test
    void requestCannotSupplySessionStatusOrDrawHistory() {
        String[] components = Arrays.stream(WinClaimRequest.class.getRecordComponents())
                .map(component -> component.getName())
                .toArray(String[]::new);

        assertArrayEquals(new String[] { "claimedPattern" }, components);
    }

    @Test
    void expiredAndVoidClaimsAreTerminalAndCannotBeReviewedAgain() {
        User admin = mock(User.class);
        when(admin.isActive()).thenReturn(true);
        when(admin.isStaffIdentity()).thenReturn(true);
        when(admin.getEffectiveStaffPermissions()).thenReturn(Set.of("GAME_CLAIM_APPROVE", "GAME_CLAIM_REJECT"));
        GameSession locked = mock(GameSession.class);
        when(gameSessionRepository.findByIdForUpdate(SESSION_ID)).thenReturn(Optional.of(locked));
        when(locked.getState()).thenReturn(GameSessionState.CLOSED);
        for (long id : java.util.List.of(333L, 335L)) {
            WinClaim claim = mock(WinClaim.class);
            when(claim.getStatus()).thenReturn(id == 333L ? WinClaimStatus.EXPIRED : WinClaimStatus.VOID);
            when(winClaimRepository.findSessionIdById(id)).thenReturn(Optional.of(SESSION_ID));
            when(winClaimRepository.findByIdForUpdate(id)).thenReturn(Optional.of(claim));
            ConflictException error = assertThrows(ConflictException.class, () -> service.reviewWinClaim(id,
                    new BingoUserPrincipal(admin), new WinClaimReviewRequest("review"), false));
            assertEquals("WIN_CLAIM_TERMINAL", error.getCode());
        }
        verify(winClaimRepository, never()).save(any());
    }

    @Test
    void expiryDispositionRefusesToCreateAnotherRecordWhenAnyClaimAlreadyExists() {
        User admin = mock(User.class);
        when(admin.isActive()).thenReturn(true);
        when(admin.isStaffIdentity()).thenReturn(true);
        when(admin.getEffectiveStaffPermissions()).thenReturn(Set.of("GAME_CLAIM_APPROVE", "GAME_CLAIM_REJECT"));
        Ticket existingTicket = mock(Ticket.class);
        GameSession ticketSession = mock(GameSession.class);
        when(ticketSession.getId()).thenReturn(SESSION_ID);
        when(existingTicket.getSession()).thenReturn(ticketSession);
        when(ticketRepository.findById(TICKET_ID)).thenReturn(Optional.of(existingTicket));
        lockedSession = mock(GameSession.class);
        when(gameSessionRepository.findByIdForUpdate(SESSION_ID)).thenReturn(Optional.of(lockedSession));
        WinClaim existingClaim = mock(WinClaim.class);
        when(existingClaim.getStatus()).thenReturn(WinClaimStatus.PENDING_REVIEW);
        when(winClaimRepository.findByTicketIdAndClaimedPatternForUpdate(TICKET_ID, BingoPatternType.LINE))
                .thenReturn(List.of(existingClaim));

        ConflictException failure = assertThrows(ConflictException.class, () -> service.expireUnclaimedWin(
                TICKET_ID, BingoPatternType.LINE, new BingoUserPrincipal(admin),
                new WinClaimReviewRequest("Already claimed")));

        assertEquals("WIN_NOT_UNCLAIMED", failure.getCode());
        verify(winClaimRepository, never()).save(any());
        verify(prizeEntitlementRepository, never()).save(any());
    }

    @Test
    void expiryDispositionCannotForfeitAWinBeforeAutomaticProcessingCompletes() {
        User admin = mock(User.class);
        when(admin.isActive()).thenReturn(true);
        when(admin.isStaffIdentity()).thenReturn(true);
        when(admin.getEffectiveStaffPermissions()).thenReturn(Set.of("GAME_CLAIM_APPROVE", "GAME_CLAIM_REJECT"));
        GameSession ticketSession = mock(GameSession.class);
        when(ticketSession.getId()).thenReturn(SESSION_ID);
        Ticket ticket = mock(Ticket.class);
        when(ticket.getSession()).thenReturn(ticketSession);
        when(ticketRepository.findById(TICKET_ID)).thenReturn(Optional.of(ticket));
        lockedSession = mock(GameSession.class);
        when(gameSessionRepository.findByIdForUpdate(SESSION_ID)).thenReturn(Optional.of(lockedSession));
        when(lockedSession.getState()).thenReturn(GameSessionState.CLOSED);
        when(lockedSession.getEndedAt()).thenReturn(Instant.now().minusSeconds(120));
        when(lockedSession.getClaimWindowSeconds()).thenReturn(60L);
        when(winClaimRepository.findByTicketIdAndClaimedPatternForUpdate(TICKET_ID, BingoPatternType.LINE))
                .thenReturn(List.of());

        ConflictException failure = assertThrows(ConflictException.class, () -> service.expireUnclaimedWin(
                TICKET_ID, BingoPatternType.LINE, new BingoUserPrincipal(admin),
                new WinClaimReviewRequest("System claim processing is incomplete")));

        assertEquals("AUTOMATIC_CLAIM_PROCESSING_INCOMPLETE", failure.getCode());
        verify(winClaimRepository, never()).save(any());
        verify(prizeEntitlementRepository, never()).save(any());
    }

    @Test
    void claimantCannotReviewOwnClaim() {
        User admin = mock(User.class);
        when(admin.getId()).thenReturn(700L);
        when(admin.isActive()).thenReturn(true);
        when(admin.isStaffIdentity()).thenReturn(true);
        when(admin.getEffectiveStaffPermissions()).thenReturn(Set.of("GAME_CLAIM_APPROVE", "GAME_CLAIM_REJECT"));
        GameSession locked = mock(GameSession.class);
        WinClaim claim = mock(WinClaim.class);
        when(claim.getStatus()).thenReturn(WinClaimStatus.PENDING_REVIEW);
        when(claim.getClaimant()).thenReturn(admin);
        when(winClaimRepository.findSessionIdById(334L)).thenReturn(Optional.of(SESSION_ID));
        when(winClaimRepository.findByIdForUpdate(334L)).thenReturn(Optional.of(claim));
        when(gameSessionRepository.findByIdForUpdate(SESSION_ID)).thenReturn(Optional.of(locked));
        when(locked.getState()).thenReturn(GameSessionState.CLOSED);

        ConflictException error = assertThrows(ConflictException.class, () -> service.reviewWinClaim(334L,
                new BingoUserPrincipal(admin), new WinClaimReviewRequest("review"), false));

        assertEquals("CLAIMANT_CANNOT_REVIEW", error.getCode());
        verify(winClaimRepository, never()).save(any());
        var lockOrder = inOrder(gameSessionRepository, winClaimRepository);
        lockOrder.verify(winClaimRepository).findSessionIdById(334L);
        lockOrder.verify(gameSessionRepository).findByIdForUpdate(SESSION_ID);
        lockOrder.verify(winClaimRepository).findByIdForUpdate(334L);
    }

    @Test
    void supportCannotRejectClaimsAtTheServiceBoundary() {
        User support = mock(User.class);
        when(support.isActive()).thenReturn(true);
        when(support.isStaffIdentity()).thenReturn(true);
        when(support.getEffectiveStaffPermissions()).thenReturn(Set.of("GAME_CLAIM_REVIEW"));

        assertThrows(org.springframework.security.access.AccessDeniedException.class,
                () -> service.reviewWinClaim(334L, new BingoUserPrincipal(support),
                        new WinClaimReviewRequest("Support rejection is not authorized"), false));

        verify(winClaimRepository, never()).findSessionIdById(any());
    }

    @Test
    void serverValidationFailureCannotBeApproved() {
        User admin = mock(User.class);
        when(admin.isActive()).thenReturn(true);
        when(admin.isStaffIdentity()).thenReturn(true);
        when(admin.getEffectiveStaffPermissions()).thenReturn(Set.of("GAME_CLAIM_APPROVE", "GAME_CLAIM_REJECT"));
        GameSession locked = mock(GameSession.class);
        WinClaim claim = mock(WinClaim.class);
        when(claim.isServerValidationPassed()).thenReturn(false);
        when(winClaimRepository.findSessionIdById(334L)).thenReturn(Optional.of(SESSION_ID));
        when(winClaimRepository.findByIdForUpdate(334L)).thenReturn(Optional.of(claim));
        when(gameSessionRepository.findByIdForUpdate(SESSION_ID)).thenReturn(Optional.of(locked));
        when(locked.getState()).thenReturn(GameSessionState.CLOSED);

        ConflictException error = assertThrows(ConflictException.class, () -> service.reviewWinClaim(334L,
                new BingoUserPrincipal(admin), new WinClaimReviewRequest("Approve invalid claim"), true));

        assertEquals("SERVER_VALIDATION_FAILED", error.getCode());
        verify(winClaimRepository, never()).save(any());
        verify(prizeEntitlementRepository, never()).save(any());
    }

    @Test
    void automaticClaimEndpointRemainsPlayerOnlyAndRequiresAnIdempotencyHeader() throws NoSuchMethodException {
        var method = PublicGameController.class.getDeclaredMethod("submitWinClaim", Long.class,
                BingoUserPrincipal.class, WinClaimRequest.class, String.class);

        assertEquals("hasRole('PLAYER')", method.getAnnotation(PreAuthorize.class).value());
        assertArrayEquals(new String[] { "/tickets/{id}/win-claims" }, method.getAnnotation(PostMapping.class).value());
        assertTrue(Arrays.stream(method.getParameters()[3].getAnnotations())
                .anyMatch(annotation -> annotation instanceof RequestHeader header
                        && header.value().equals("Idempotency-Key")));
    }

    private void submitClaim(BingoUserPrincipal principal) {
        service.submitWinClaim(TICKET_ID, principal, new WinClaimRequest(BingoPatternType.LINE), "unit-key");
    }

}
