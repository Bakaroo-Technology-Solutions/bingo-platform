package com.bakaroo.bingo.backend.feature.admin.service;

import com.bakaroo.bingo.backend.feature.auth.permission.StaffRoleTemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import com.bakaroo.bingo.backend.feature.audit.entity.AuditLogEntry;
import com.bakaroo.bingo.backend.feature.audit.repository.AuditLogRepository;
import com.bakaroo.bingo.backend.feature.config.BusinessProperties;
import com.bakaroo.bingo.backend.feature.game.entity.BingoPatternType;
import com.bakaroo.bingo.backend.feature.game.entity.BingoRoom;
import com.bakaroo.bingo.backend.feature.game.entity.GameSession;
import com.bakaroo.bingo.backend.feature.game.entity.GameSessionState;
import com.bakaroo.bingo.backend.feature.game.entity.PrizeEntitlement;
import com.bakaroo.bingo.backend.feature.game.entity.PrizeEntitlementStatus;
import com.bakaroo.bingo.backend.feature.game.entity.PrizeSettlementPath;
import com.bakaroo.bingo.backend.feature.game.entity.Ticket;
import com.bakaroo.bingo.backend.feature.game.entity.WinClaim;
import com.bakaroo.bingo.backend.feature.game.entity.WinClaimStatus;
import com.bakaroo.bingo.backend.feature.game.repository.DrawEventRepository;
import com.bakaroo.bingo.backend.feature.game.repository.GameSessionRepository;
import com.bakaroo.bingo.backend.feature.game.repository.PrizeEntitlementRepository;
import com.bakaroo.bingo.backend.feature.game.repository.TicketRepository;
import com.bakaroo.bingo.backend.feature.game.repository.WinClaimRepository;
import com.bakaroo.bingo.backend.feature.game.service.GameSnapshotMapper;
import com.bakaroo.bingo.backend.feature.support.entity.SupportTicket;
import com.bakaroo.bingo.backend.feature.support.entity.SupportTicketCategory;
import com.bakaroo.bingo.backend.feature.support.entity.SupportLinkedEntityType;
import com.bakaroo.bingo.backend.feature.support.entity.SupportTicketPriority;
import com.bakaroo.bingo.backend.feature.support.entity.SupportTicketStatus;
import com.bakaroo.bingo.backend.feature.support.repository.SupportTicketRepository;
import com.bakaroo.bingo.backend.feature.user.entity.AccountStatus;
import com.bakaroo.bingo.backend.feature.user.entity.User;
import com.bakaroo.bingo.backend.feature.user.entity.UserRole;
import com.bakaroo.bingo.backend.feature.user.entity.UserIdentityType;
import com.bakaroo.bingo.backend.feature.user.repository.UserRepository;
import com.bakaroo.bingo.backend.feature.wallet.entity.DepositClaim;
import com.bakaroo.bingo.backend.feature.wallet.entity.DepositClaimStatus;
import com.bakaroo.bingo.backend.feature.wallet.entity.WithdrawalStatus;
import com.bakaroo.bingo.backend.feature.wallet.entity.Wallet;
import com.bakaroo.bingo.backend.feature.wallet.repository.DepositClaimRepository;
import com.bakaroo.bingo.backend.feature.wallet.repository.WithdrawalRequestRepository;
import com.bakaroo.bingo.backend.feature.wallet.repository.WalletRepository;
import com.bakaroo.bingo.backend.feature.wallet.repository.WalletTransactionRepository;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.test.util.ReflectionTestUtils;

@ExtendWith(MockitoExtension.class)
class AdminReadServiceTest {

    @Mock
    UserRepository userRepository;
    @Mock
    WalletRepository walletRepository;
        @Mock
        WalletTransactionRepository walletTransactionRepository;
    @Mock
    DepositClaimRepository depositClaimRepository;
    @Mock
    WithdrawalRequestRepository withdrawalRequestRepository;
    @Mock
    TicketRepository ticketRepository;
    @Mock
    DrawEventRepository drawEventRepository;
    @Mock
    GameSessionRepository gameSessionRepository;
    @Mock
    WinClaimRepository winClaimRepository;
    @Mock
    PrizeEntitlementRepository prizeEntitlementRepository;
    @Mock
    SupportTicketRepository supportTicketRepository;
    @Mock
    AuditLogRepository auditLogRepository;

    BusinessProperties businessProperties = new BusinessProperties("Africa/Addis_Ababa");

    AdminReadService service;

    User player;
    User pendingPlayer;
    User adminUser;
    Wallet wallet;
    GameSession session;
    SupportTicket supportTicket;
    SupportTicket waitingSupportTicket;

    @BeforeEach
    void setUp() {
        service = new AdminReadService(userRepository, walletRepository, walletTransactionRepository,
                depositClaimRepository, withdrawalRequestRepository, ticketRepository,
                drawEventRepository, gameSessionRepository, winClaimRepository, prizeEntitlementRepository,
                supportTicketRepository, auditLogRepository,
                businessProperties, new GameSnapshotMapper(new com.fasterxml.jackson.databind.ObjectMapper()),
                new com.bakaroo.bingo.backend.feature.game.config.GamePolicyProperties(1000,
                        BigDecimal.ZERO, java.time.Duration.ofHours(24)));

        Instant now = Instant.parse("2026-01-01T00:00:00Z");
        player = User.create("251911000001", "Player One", "pw", AccountStatus.ACTIVE, UserIdentityType.PLAYER,
        Set.of(UserRole.PLAYER), now);
        ReflectionTestUtils.setField(player, "id", 11L);
        pendingPlayer = User.create("251911000003", "Pending Player", "pw", AccountStatus.PENDING, UserIdentityType.PLAYER,
        Set.of(UserRole.PLAYER), now);
        ReflectionTestUtils.setField(pendingPlayer, "id", 13L);
        adminUser = User.create("251911000002", "Admin One", "pw", AccountStatus.ACTIVE,        UserIdentityType.STAFF,
        Set.of(), now);
        ReflectionTestUtils.setField(adminUser, "id", 12L);

        wallet = Wallet.create(player, "ETB");
        ReflectionTestUtils.setField(wallet, "id", 31L);
        wallet.setAvailableBalance(new BigDecimal("50.00"));

        BingoRoom room = new BingoRoom();
        ReflectionTestUtils.setField(room, "id", 51L);
        room.setName("Main Room");
        room.setTicketPrice(new BigDecimal("5.00"));
        room.setCurrency("ETB");
        room.setTimezone("Africa/Addis_Ababa");
        session = new GameSession();
        ReflectionTestUtils.setField(session, "id", 61L);
        session.setRoom(room);
        session.setSessionName("Morning Session");
        session.setState(GameSessionState.STARTED);
        session.setScheduledStartAt(now.plusSeconds(3600));
        session.setStartedAt(now.plusSeconds(3600));
        session.setTicketPriceSnapshot(new BigDecimal("5.00"));
        session.setPrizesSnapshotJson("[]");
        session.setCurrencySnapshot("ETB");

        supportTicket = SupportTicket.create(player, "Need help", "Body", SupportTicketCategory.WALLET,
                SupportTicketPriority.HIGH, null, null, null, UUID.randomUUID().toString());
        ReflectionTestUtils.setField(supportTicket, "id", 71L);
        supportTicket.setStatus(SupportTicketStatus.OPEN);
        supportTicket.setAssignedTo(adminUser);
        waitingSupportTicket = SupportTicket.create(player, "Waiting for customer", "Body",
                SupportTicketCategory.WALLET, SupportTicketPriority.NORMAL, null, null, null,
                UUID.randomUUID().toString());
        waitingSupportTicket.setStatus(SupportTicketStatus.WAITING_FOR_CUSTOMER);
    }

    @Test
    void dashboardMetricsAndPlayerLookupsAreProjected() {
        when(walletRepository.sumPlayerBalanceByCurrency("ETB")).thenReturn(new BigDecimal("50.00"));
        when(userRepository.countByIdentityTypeAndStatus(UserIdentityType.PLAYER, AccountStatus.ACTIVE)).thenReturn(1L);
        when(supportTicketRepository.countByStatusIn(List.of(
                SupportTicketStatus.OPEN, SupportTicketStatus.IN_PROGRESS))).thenReturn(1L);
        when(depositClaimRepository.countByStatus(DepositClaimStatus.PENDING)).thenReturn(2L);
        when(depositClaimRepository.countByStatus(DepositClaimStatus.COMPLETION_PENDING)).thenReturn(1L);
        when(withdrawalRequestRepository.countByStatus(WithdrawalStatus.PENDING)).thenReturn(3L);
        when(withdrawalRequestRepository.countByStatus(WithdrawalStatus.COMPLETION_PENDING)).thenReturn(4L);
        when(winClaimRepository.countByStatus(WinClaimStatus.PENDING_REVIEW)).thenReturn(0L);
        when(gameSessionRepository.countByStateInAndStartedAtIsNotNullAndEndedAtIsNull(
                List.of(GameSessionState.STARTED, GameSessionState.DRAWING))).thenReturn(1L);

        var metrics = service.dashboardMetrics(Set.of(
                "FINANCE_LEDGER_VIEW", "FINANCE_DEPOSIT_VIEW", "FINANCE_WITHDRAWAL_VIEW",
                "GAME_CLAIM_REVIEW", "SUPPORT_TICKET_VIEW"));
        assertThat(metrics.businessTimezone()).isEqualTo("Africa/Addis_Ababa");
        assertThat(metrics.activePlayers()).isEqualTo(1L);
        assertThat(metrics.pendingDepositReviews()).isEqualTo(2L);
        assertThat(metrics.depositsAwaitingConfirmation()).isEqualTo(1L);
        assertThat(metrics.openDepositReviews()).isEqualTo(3L);
        assertThat(metrics.supportTicketsNeedingResponse()).isEqualTo(1L);
        assertThat(metrics.pendingWithdrawals()).isEqualTo(3L);
        assertThat(metrics.withdrawalsAwaitingConfirmation()).isEqualTo(4L);
        assertThat(metrics.playerWalletBalanceTotal()).isEqualTo(new BigDecimal("50.00"));
        verify(userRepository, never()).findAll();
        verify(supportTicketRepository, never()).findAll();
        verify(winClaimRepository, never()).findAll();
        org.mockito.Mockito.clearInvocations(walletRepository);
        assertThat(service.dashboardMetrics(Set.of()).playerWalletBalanceTotal()).isNull();
        verifyNoInteractions(walletRepository);

        Pageable playersPage = PageRequest.of(0, 20);
        when(userRepository.findUsersByIdentityType(eq(UserIdentityType.PLAYER), isNull(), isNull(), eq(playersPage)))
                .thenReturn(new PageImpl<>(List.of(player)));
        when(userRepository.findUsersByIdentityType(eq(UserIdentityType.PLAYER), eq("player"), isNull(), eq(playersPage)))
                .thenReturn(new PageImpl<>(List.of(player)));
        when(userRepository.findUsersByIdentityType(eq(UserIdentityType.PLAYER), isNull(), eq(AccountStatus.ACTIVE),
                eq(playersPage)))
                .thenReturn(new PageImpl<>(List.of(player)));
        when(walletTransactionRepository.countByOwnerId(player.getId())).thenReturn(15L);
        when(depositClaimRepository.countByPlayerId(player.getId())).thenReturn(3L);
        when(supportTicketRepository.countByRequesterId(player.getId())).thenReturn(1L);
        assertThat(service.searchPlayers(null, null, playersPage)).hasSize(1);
        assertThat(service.searchPlayers(" Player ", null, playersPage)).hasSize(1);
        assertThat(service.searchPlayers(null, AccountStatus.ACTIVE, playersPage)).hasSize(1);

        when(userRepository.findById(anyLong())).thenReturn(Optional.of(player));
        when(walletRepository.findByOwnerId(player.getId())).thenReturn(Optional.of(wallet));
        when(ticketRepository.countByOwnerId(player.getId())).thenReturn(2L);
        when(winClaimRepository.countByClaimantId(player.getId())).thenReturn(1L);
        var playerDetail = service.playerDetail(player.getId());
        assertThat(playerDetail.ticketCount()).isEqualTo(2L);
        assertThat(playerDetail.walletTransactionCount()).isEqualTo(15L);
        assertThat(playerDetail.walletCurrency()).isEqualTo("ETB");
        assertThat(playerDetail.walletAvailableBalance()).isEqualByComparingTo("50.00");
    }

    @Test
    void playerDetailDoesNotExposeStaffAccountResources() {
        when(userRepository.findById(adminUser.getId())).thenReturn(Optional.of(adminUser));

        assertThatThrownBy(() -> service.playerDetail(adminUser.getId()))
                .isInstanceOf(com.bakaroo.bingo.backend.common.exception.NotFoundException.class)
                .hasMessageContaining("Player account not found");

        verifyNoInteractions(walletRepository, walletTransactionRepository, depositClaimRepository,
                supportTicketRepository, ticketRepository, winClaimRepository);
    }

    @Test
    void sessionAuditAndReviewQueueViewsAreProjected() {
        when(gameSessionRepository.searchAdminSessions(isNull(), isNull(), isNull(), isNull(), isNull(),
                any(Instant.class), eq(PageRequest.of(0, 20))))
                .thenReturn(new PageImpl<>(List.of(session)));
        when(ticketRepository.countBySessionId(session.getId())).thenReturn(1L);
        when(drawEventRepository.countBySessionId(session.getId())).thenReturn(2L);
        when(gameSessionRepository.findByStateInAndStartedAtIsNotNullAndEndedAtIsNullOrderByScheduledStartAtAsc(
                List.of(GameSessionState.STARTED, GameSessionState.DRAWING))).thenReturn(List.of(session));

        assertThat(service.sessions(null, null, null, null, PageRequest.of(0, 20))).hasSize(1);
        assertThat(service.liveSessions()).hasSize(1);

        verify(ticketRepository, never()).findAll();

        AuditLogEntry entry = AuditLogEntry.create(adminUser, "LOGIN", "USER", player.getId(), "reason",
                UUID.randomUUID().toString(), "{}");
        ReflectionTestUtils.setField(entry, "id", 81L);
        when(auditLogRepository.findAll(PageRequest.of(0, 20))).thenReturn(new PageImpl<>(List.of(entry)));
        assertThat(service.auditLogs(PageRequest.of(0, 20)))
                .singleElement()
                .satisfies(summary -> assertThat(summary.actorDisplayName()).isEqualTo(adminUser.getDisplayName()));
        when(auditLogRepository.findById(81L)).thenReturn(Optional.of(entry));
        assertThat(service.auditLogDetail(81L))
                .satisfies(detail -> {
                    assertThat(detail.actorUserId()).isEqualTo(adminUser.getId());
                    assertThat(detail.actorDisplayName()).isEqualTo(adminUser.getDisplayName());
                    assertThat(detail.metadataJson()).isEqualTo("{}");
                });

        when(supportTicketRepository.findAll(any(Pageable.class))).thenReturn(new PageImpl<>(List.of(supportTicket)));
        assertThat(service.reviewQueue(PageRequest.of(0, 20))).hasSize(1);
    }

    @Test
    void sessionReportAppliesSearchAndStateInDatabaseQuery() {
        Instant from = Instant.parse("2026-01-01T00:00:00Z");
        Instant to = Instant.parse("2026-02-01T00:00:00Z");
        Pageable pageable = PageRequest.of(
                0, 100, Sort.by(Sort.Order.desc("scheduledStartAt"), Sort.Order.desc("id")));
        when(gameSessionRepository.reportAdminSessions(
                eq(from),
                eq(to),
                eq("morning"),
                isNull(),
                eq(GameSessionState.CLOSED),
                eq(SupportLinkedEntityType.GAME_SESSION),
                eq(pageable)))
                .thenReturn(new PageImpl<>(List.of()));

        assertThat(service.sessionsReport(from, to, " Morning ", GameSessionState.CLOSED, pageable)).isEmpty();
    }

    @Test
    void searchesAuditLogsUsingServerFiltersAndReturnsActorNames() {
        Pageable pageable = PageRequest.of(
                0, 20, Sort.by(Sort.Order.desc("createdAt"), Sort.Order.desc("id")));
        AuditLogEntry entry = AuditLogEntry.create(
                adminUser,
                "UPDATE_SESSION_STATE",
                "GAME_SESSION",
                91L,
                "Operator closed the draw",
                UUID.randomUUID().toString(),
                "{}");
        ReflectionTestUtils.setField(entry, "id", 81L);
        Instant from = Instant.parse("2026-01-01T00:00:00Z");
        Instant to = Instant.parse("2026-01-02T00:00:00Z");
        when(auditLogRepository.searchAuditLogs(
                eq("session"),
                eq(12L),
                eq(81L),
                eq("update_session_state"),
                eq("game_session"),
                eq(91L),
                eq("operation-"),
                eq(from),
                eq(to),
                eq(pageable)))
                .thenReturn(new PageImpl<>(List.of(entry), pageable, 1));

        var result = service.searchAuditLogs(
                " Session ",
                12L,
                81L,
                " UPDATE_SESSION_STATE ",
                " GAME_SESSION ",
                91L,
                " Operation- ",
                from,
                to,
                pageable);

        assertThat(result.getTotalElements()).isEqualTo(1);
        assertThat(result.getContent().get(0).actorDisplayName()).isEqualTo("Admin One");
        assertThatThrownBy(() -> service.searchAuditLogs(
                null, null, null, null, null, null, null, from, from, pageable))
                .isInstanceOf(com.bakaroo.bingo.backend.common.exception.BadRequestException.class);
    }

    private WinClaim makeWinClaim(User claimant) {
        Ticket ticket = new Ticket();
        ReflectionTestUtils.setField(ticket, "id", 91L);
        ticket.setOwner(claimant);
        ticket.setSession(session);

        WinClaim claim = new WinClaim();
        ReflectionTestUtils.setField(claim, "id", 92L);
        claim.setTicket(ticket);
        claim.setSession(session);
        claim.setClaimant(claimant);
        claim.setClaimedPattern(BingoPatternType.LINE);
        claim.setStatus(WinClaimStatus.PENDING_REVIEW);
        claim.setDrawSequenceSnapshot(3);
        claim.setOperationId(UUID.randomUUID().toString());
        return claim;
    }

    private Ticket makeTicket(User owner, GameSession owningSession) {
        Ticket ticket = new Ticket();
        ReflectionTestUtils.setField(ticket, "id", 101L);
        ticket.setOwner(owner);
        ticket.setSession(owningSession);
        ticket.setPublicTicketCode("T-101");
        return ticket;
    }
}
