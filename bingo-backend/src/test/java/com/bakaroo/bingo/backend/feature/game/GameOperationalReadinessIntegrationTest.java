package com.bakaroo.bingo.backend.feature.game;

import com.bakaroo.bingo.backend.feature.auth.permission.StaffRoleTemplate;

import com.bakaroo.bingo.backend.MySqlIntegrationTest;
import com.bakaroo.bingo.backend.common.exception.*;
import com.bakaroo.bingo.backend.feature.auth.service.BingoUserPrincipal;
import com.bakaroo.bingo.backend.feature.auth.permission.StaffRoleRepository;
import com.bakaroo.bingo.backend.feature.admin.service.ScheduledProcessHealthRegistry;
import com.bakaroo.bingo.backend.feature.accounting.service.FinancialLedgerLine;
import com.bakaroo.bingo.backend.feature.accounting.service.FinancialLedgerPosting;
import com.bakaroo.bingo.backend.feature.accounting.service.FinancialLedgerService;
import com.bakaroo.bingo.backend.feature.game.dto.*;
import com.bakaroo.bingo.backend.feature.game.entity.*;
import com.bakaroo.bingo.backend.feature.game.model.BingoPrizeConfig;
import com.bakaroo.bingo.backend.feature.game.repository.*;
import com.bakaroo.bingo.backend.feature.game.service.*;
import com.bakaroo.bingo.backend.feature.user.entity.*;
import com.bakaroo.bingo.backend.feature.user.repository.UserRepository;
import com.bakaroo.bingo.backend.feature.wallet.entity.*;
import com.bakaroo.bingo.backend.feature.wallet.repository.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(properties = {"DEPLOY_ENVIRONMENT=prod"})
@ActiveProfiles("test")
@Transactional
class GameOperationalReadinessIntegrationTest extends MySqlIntegrationTest {
    @Autowired BingoGameService games;
    @Autowired com.bakaroo.bingo.backend.feature.game.websocket.GameLiveDrawService liveDraws;
    @Autowired GameWinnerService winners;
    @Autowired UserRepository users;
    @Autowired StaffRoleRepository staffRoleRepository;
    @Autowired WalletRepository wallets;
    @Autowired BingoRoomRepository rooms;
    @Autowired WalletTransactionRepository transactions;
    @Autowired TicketRepository tickets;
    @Autowired GameSessionRepository sessions;
    @Autowired WinClaimRepository claims;
    @Autowired PrizeEntitlementRepository prizes;
    @Autowired DrawEventRepository draws;
    @Autowired PlatformTransactionManager transactionManager;
    private TransactionTemplate transactionTemplate;
    @Autowired FinancialLedgerService financialLedgerService;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate jdbc;
    @Autowired ScheduledSessionStartPolicyService scheduledStartPolicy;
    @Autowired PrizeCreditControlService prizeCreditControl;
    @Autowired HistoricalClaimReconciliationService historicalClaimReconciliation;
    @Autowired HistoricalClaimRecoveryService historicalClaimRecovery;
    @Autowired GameSnapshotMapper snapshotMapper;
    @Autowired com.bakaroo.bingo.backend.feature.auth.service.TransactionalStaffAuthorizationService
            staffAuthorization;
    @Autowired GameDrawPolicyService gameDrawPolicyService;
    @Autowired GameSettlementReconciliationService settlementReconciliation;

    @org.junit.jupiter.api.BeforeEach
    void configureTransactionTemplate() {
        transactionTemplate = new TransactionTemplate(transactionManager);
    }

    private User admin;
    private User settler;
    private User one;
    private User two;
    private Long room;
    private Long session;

    @BeforeEach void setup() {
        jdbc.update("delete from bingo_automatic_claim_sweep_failures");
        admin = user(StaffRoleTemplate.SYSTEM_ADMIN);
        settler = user(StaffRoleTemplate.SYSTEM_ADMIN);
        one = user(UserRole.PLAYER);
        two = user(UserRole.PLAYER);
        jdbc.update("update prize_settlement_control set enabled = true, updated_by_user_id = ?, update_reason = 'Integration test fixture' where id = 1",
                admin.getId());
        room = games.createRoom(new BingoRoomRequest("Test " + UUID.randomUUID(), "Fixture", new BigDecimal("100.00"),
                "ETB", "Africa/Addis_Ababa", "0 0 * * * *", 10, 10, true, true, true,
                List.of(BingoPatternType.LINE), List.of(new BingoPrizeConfigRequest(BingoPatternType.LINE,
                new BigDecimal("10.01"), PrizeSettlementPath.PLAYER_WALLET)), null)).id();
        session = games.createSession(room, request(null, null)).id();
    }

    private User user(UserRole role) {
        return createUser(UserIdentityType.PLAYER, Set.of(), role);
    }

    private User user(StaffRoleTemplate role) {
        Set<String> roleKeys = role == StaffRoleTemplate.SYSTEM_ADMIN
                ? Set.of("SYSTEM_ADMIN", "GAME_OPERATOR", "FINANCE_MANAGER")
                : Set.of(role.name());
        return createUser(UserIdentityType.STAFF, roleKeys, null);
    }

    private User createUser(UserIdentityType identityType, Set<String> roleKeys, UserRole playerRole) {
        String phone = "2519" + String.format("%08d", new java.security.SecureRandom().nextInt(100000000));
        User u = User.create(phone, "Readiness " + UUID.randomUUID(), "unused", AccountStatus.ACTIVE,
                identityType, playerRole == null ? Set.of() : Set.of(playerRole), Instant.now());
        if (identityType == UserIdentityType.STAFF) {
            u.replaceStaffRoles(Set.copyOf(staffRoleRepository.findAllById(roleKeys)));
        }
        User savedUser = users.save(u);
        if (identityType == UserIdentityType.PLAYER) {
            Wallet w = Wallet.create(savedUser, "ETB");
            w.setAvailableBalance(new BigDecimal("1000.00"));
            wallets.save(w);
            new TransactionTemplate(transactionManager).executeWithoutResult(status ->
                    financialLedgerService.post(new FinancialLedgerPosting(
                            "TEST_WALLET_FUNDING", savedUser.getId().toString(), "CREDIT",
                            UUID.randomUUID().toString(), "TEST-WALLET-FUNDING-" + savedUser.getId(), "ETB",
                            "Integration test wallet opening balance", false, savedUser.getId(), null, Instant.now(),
                            List.of(
                                    FinancialLedgerLine.debit("BANK_CASH_ASSET", null, new BigDecimal("1000.00")),
                                    FinancialLedgerLine.credit("PLAYER_WALLET_LIABILITY", savedUser.getId(),
                                            new BigDecimal("1000.00"))))));
        }
        return savedUser;
    }

    private void authenticateAs(User user) {
        BingoUserPrincipal principal = new BingoUserPrincipal(user);
        org.springframework.security.core.context.SecurityContextHolder.getContext().setAuthentication(
                new org.springframework.security.authentication.UsernamePasswordAuthenticationToken(
                        principal, null, principal.getAuthorities()));
    }
    private GameSessionRequest request(List<BingoPatternType> patterns, List<BingoPrizeConfigRequest> config) {
        return new GameSessionRequest("Readiness", Instant.now().plusSeconds(3600), GameSessionState.OPEN,
                null, null, null, null, true, true, patterns, config);
    }
    private Long buy(User player) { return games.purchaseTicket(session, new BingoUserPrincipal(player), UUID.randomUUID().toString()).body().ticket().id(); }
    private void state(GameSessionState state) {
        if (state == GameSessionState.CLOSED && draws.countBySessionId(session) >= 75) {
            DrawEvent latest = draws.findTopBySessionIdOrderBySequenceNoDesc(session).orElseThrow();
            latest.setDrawnAt(Instant.now().minusSeconds(30));
            draws.saveAndFlush(latest);
        }
        games.updateSessionState(session, new GameSessionStateUpdateRequest(state));
    }
    private void calls(int through) {
        int firstSequence = (int) draws.countBySessionId(session) + 1;
        for (int i = firstSequence; i <= through; i++) {
            DrawEvent event = new DrawEvent(); event.setSession(sessions.findById(session).orElseThrow());
            event.setSequenceNo(i); event.setNumberDrawn(i); event.setDrawnAt(Instant.now());
            event.setOperationId(UUID.randomUUID().toString()); draws.save(event);
        }
        draws.flush();
    }
    private WinClaimResponse claim(Long ticket, User player) {
        Ticket card = tickets.findById(ticket).orElseThrow();
        card.setGridJson("[[1,16,31,46,61],[2,17,32,47,62],[3,18,0,48,63],[4,19,33,49,64],[5,20,35,50,65]]");
        tickets.saveAndFlush(card);
        return games.submitWinClaim(ticket, new BingoUserPrincipal(player),
                new WinClaimRequest(BingoPatternType.LINE), UUID.randomUUID().toString()).body();
    }
    private void approve(Long claim) {
        closeCurrentClaimWindow();
        games.reviewWinClaim(claim, new BingoUserPrincipal(admin), new WinClaimReviewRequest("Verified"), true);
    }
    private void closeCurrentClaimWindow() {
        DrawEvent latest = draws.findTopBySessionIdOrderBySequenceNoDesc(session).orElseThrow();
        latest.setDrawnAt(Instant.now().minusSeconds(30));
        draws.saveAndFlush(latest);
    }
    private WinClaimResponse playerClaim(User player, Long claimId) {
        TransactionTemplate readOnly = new TransactionTemplate(transactionManager);
        readOnly.setPropagationBehavior(org.springframework.transaction.TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        readOnly.setReadOnly(true);
        return readOnly.execute(status -> games.getMyWinClaims(new BingoUserPrincipal(player),
                org.springframework.data.domain.PageRequest.of(0, 20)).getContent().stream()
                .filter(playerClaim -> playerClaim.id().equals(claimId)).findFirst().orElseThrow());
    }

    private void closeHistoricalSession() {
        jdbc.update("""
                update bingo_sessions
                set state = 'CLOSED',
                    started_at = coalesce(started_at, UTC_TIMESTAMP(6)),
                    ended_at = UTC_TIMESTAMP(6) - interval 2 day,
                    claim_window_seconds = 60,
                    automatic_claim_sweep_completed_at = UTC_TIMESTAMP(6)
                where id = ?
                """, session);
    }

    private void stageHistoricalRecovery() {
        jdbc.update("""
                insert into bingo_historical_claim_recovery_sessions (session_id, status)
                values (?, 'ASSESSMENT_REQUIRED')
                """, session);
    }

    private void makeTicketsIdentical(Long firstId, Long secondId) throws Exception {
        Ticket first = tickets.findById(firstId).orElseThrow();
        Ticket second = tickets.findById(secondId).orElseThrow();
        first.setGridJson(grid(1));
        second.setGridJson(first.getGridJson());
        tickets.saveAllAndFlush(List.of(first, second));
    }

    private void usePatterns(List<BingoPatternType> patterns) {
        if (patterns.size() != 1) {
            throw new IllegalArgumentException("Operational tests use the single-prize game model");
        }
        List<BingoPrizeConfigRequest> prizes = List.of(new BingoPrizeConfigRequest(
                patterns.get(0), new BigDecimal("10.00"), PrizeSettlementPath.PLAYER_WALLET));
        Long multiPatternRoom = games.createRoom(new BingoRoomRequest(
                "Recovery " + UUID.randomUUID(), "Fixture", new BigDecimal("100.00"),
                "ETB", "Africa/Addis_Ababa", "0 0 * * * *", 10, 10, true, true, true,
                patterns, prizes, null)).id();
        session = games.createSession(multiPatternRoom, request(patterns, prizes)).id();
    }

    @Test
    @org.springframework.security.test.context.support.WithMockUser(roles = "ADMIN")
    void prizeCreditControlChangesAreAuditedAndSafeToReplay() {
        var current = prizeCreditControl.current();
        var paused = prizeCreditControl.update(admin,
                new PrizeCreditControlRequest(false, "Pause for financial reconciliation"));

        assertFalse(paused.creditingEnabled());
        assertEquals(current.version() + 1, paused.version());
        assertEquals(admin.getId(), paused.updatedBy());
        assertEquals("Pause for financial reconciliation", paused.updateReason());
        assertEquals(1, jdbc.queryForObject("""
                select count(*) from audit_log_entries
                where action = 'UPDATE_PRIZE_CREDIT_CONTROL' and target_id = 1
                """, Integer.class));
        assertEquals(paused, prizeCreditControl.update(admin,
                new PrizeCreditControlRequest(false, "Retry after uncertain response")));
    }

    @Test void sessionEditRejectsAStaleVersionWithAnActionableConflict() {
        GameSession current = sessions.findById(session).orElseThrow();
        long staleVersion = current.getVersion();
        current.setSessionName("Concurrent edit");
        sessions.saveAndFlush(current);

        GameSessionUpdateRequest staleEdit = new GameSessionUpdateRequest("Stale edit",
                Instant.now().plusSeconds(7200), GameSessionState.OPEN, null, null,
                null, null, null, null, null, null, staleVersion);
        ConflictException error = assertThrows(ConflictException.class,
                () -> games.updateSession(session, staleEdit));
        assertEquals("SESSION_VERSION_CONFLICT", error.getCode());
    }

    @Test @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void scheduledStartClosesTicketSales() {
        for (int sold = 0; sold < 8; sold++) buy(one);
        Instant due = Instant.now().minusSeconds(2);
        jdbc.update("update bingo_sessions set scheduled_start_at=? where id=?",
                java.sql.Timestamp.from(due), session);
        ConflictException cutoff = assertThrows(ConflictException.class,
                () -> games.purchaseTicket(session, new BingoUserPrincipal(one), UUID.randomUUID().toString()));
        assertEquals("SESSION_SALES_CUTOFF_REACHED", cutoff.getCode());
        assertEquals(1, games.startDueScheduledSessions(due.plusSeconds(1)));
        assertEquals(GameSessionState.STARTED, sessions.findById(session).orElseThrow().getState());
        ConflictException afterStart = assertThrows(ConflictException.class,
                () -> games.purchaseTicket(session, new BingoUserPrincipal(one), UUID.randomUUID().toString()));
        assertEquals("SESSION_SALES_CUTOFF_REACHED", afterStart.getCode());
    }

    @Test
    void adminCanConfigureTheScheduledStartGracePeriod() {
        var current = scheduledStartPolicy.current();
        assertEquals(15, current.gracePeriodMinutes());
        assertEquals(80, current.minimumTicketSalesPercentage());

        var updated = scheduledStartPolicy.update(new BingoUserPrincipal(admin),
                new ScheduledSessionStartPolicyRequest(20, 75, "Allow more time for delayed starts",
                        current.version()),
                UUID.randomUUID().toString()).body();

        assertEquals(20, updated.gracePeriodMinutes());
        assertEquals(75, updated.minimumTicketSalesPercentage());
        assertEquals(current.version() + 1, updated.version());
        assertEquals(admin.getId(), updated.changedByUserId());
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void sessionsBeyondTheGracePeriodRemainOpenForAdminAction() {
        buy(one);
        Instant now = Instant.now();
        jdbc.update("update bingo_sessions set scheduled_start_at=? where id=?",
                java.sql.Timestamp.from(now.minusSeconds(16 * 60)), session);

        assertEquals(0, games.startDueScheduledSessions(now));
        assertEquals(GameSessionState.OPEN, sessions.findById(session).orElseThrow().getState());
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void sessionsWithinTheGracePeriodStillStartWhenFunded() {
        for (int sold = 0; sold < 8; sold++) buy(one);
        Instant now = Instant.now();
        jdbc.update("update bingo_sessions set scheduled_start_at=? where id=?",
                java.sql.Timestamp.from(now.minusSeconds(14 * 60)), session);

        assertEquals(1, games.startDueScheduledSessions(now));
        assertEquals(GameSessionState.STARTED, sessions.findById(session).orElseThrow().getState());
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void automaticStartNeverStartsASessionWithNoTicketsEvenWhenMinimumSalesIsZero() {
        var policy = scheduledStartPolicy.current();
        try {
            scheduledStartPolicy.update(new BingoUserPrincipal(admin),
                    new ScheduledSessionStartPolicyRequest(policy.gracePeriodMinutes(), 0,
                            "Do not automatically start sessions without tickets", policy.version()),
                    UUID.randomUUID().toString());
            Instant now = Instant.now();
            jdbc.update("update bingo_sessions set scheduled_start_at=? where id=?",
                    java.sql.Timestamp.from(now.minusSeconds(60)), session);

            assertEquals(0, games.startDueScheduledSessions(now));
            assertEquals(GameSessionState.OPEN, sessions.findById(session).orElseThrow().getState());
        } finally {
            jdbc.update("""
                    update scheduled_session_start_policy
                    set grace_period_minutes = ?, minimum_ticket_sales_percentage = ?, version = ?,
                        reason = ?, changed_by_user_id = null, changed_at = ?
                    where id = 1
                    """, policy.gracePeriodMinutes(), policy.minimumTicketSalesPercentage(),
                    policy.version(), policy.reason(), java.sql.Timestamp.from(policy.changedAt()));
        }
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void belowThresholdSessionMovesToNextRoomCadenceAndCanStillBeStartedManually() {
        buy(one);
        var roomEntity = rooms.findById(room).orElseThrow();
        roomEntity.setScheduleRule("HOURLY");
        rooms.saveAndFlush(roomEntity);
        GameSession scheduledSession = sessions.findById(session).orElseThrow();
        Instant originalStart = scheduledSession.getScheduledStartAt();

        assertEquals(0, games.startDueScheduledSessions(originalStart.plusSeconds(1)));
        GameSession deferred = sessions.findById(session).orElseThrow();
        assertEquals(GameSessionState.OPEN, deferred.getState());
        assertEquals(originalStart.plusSeconds(3600).truncatedTo(ChronoUnit.SECONDS),
                deferred.getScheduledStartAt());
        assertEquals(1, sessions.findByRoomIdOrderByScheduledStartAtDesc(room).size());

        var manuallyStarted = games.updateSessionState(session,
                new GameSessionStateUpdateRequest(GameSessionState.STARTED));
        assertEquals(GameSessionState.STARTED, manuallyStarted.state());
        assertTrue(manuallyStarted.startedAt().isBefore(deferred.getScheduledStartAt()));
    }

    @Test
    void manualStartRejectsASessionWithoutSoldTickets() {
        ConflictException error = assertThrows(ConflictException.class,
                () -> games.updateSessionState(session,
                        new GameSessionStateUpdateRequest(GameSessionState.STARTED)));

        assertEquals("SESSION_NO_TICKETS_SOLD", error.getCode());
        assertEquals(GameSessionState.OPEN, sessions.findById(session).orElseThrow().getState());
    }

    @Test void createSessionHonorsCapacityOverrideWithinRoomLimitAndUsesRoomCutoffDefault() {
        GameSessionRequest override = new GameSessionRequest("Capacity override", Instant.now().plusSeconds(4000),
                GameSessionState.OPEN, null, null, 7, null, null, null, null, null);
        GameSession created = sessions.findById(games.createSession(room, override).id()).orElseThrow();
        assertEquals(7, created.getSessionCapacitySnapshot());
        assertTrue(created.isTicketSalesCloseOnSessionStart());

        GameSessionRequest excessive = new GameSessionRequest("Too large", Instant.now().plusSeconds(5000),
                GameSessionState.OPEN, null, null, 11, null, null, null, null, null);
        BadRequestException error = assertThrows(BadRequestException.class, () -> games.createSession(room, excessive));
        assertEquals("SESSION_CAPACITY_EXCEEDS_ROOM", error.getCode());
    }

    @Test void staleStateTransitionIsRejectedBeforeCancellationOrEditCanBeOverwritten() {
        GameSession current = sessions.findById(session).orElseThrow();
        long staleVersion = current.getVersion();
        current.setSessionName("Changed before stale transition");
        sessions.saveAndFlush(current);
        ConflictException error = assertThrows(ConflictException.class,
                () -> games.updateSessionState(session,
                        new GameSessionStateUpdateRequest(GameSessionState.CANCELLED, staleVersion)));
        assertEquals("SESSION_VERSION_CONFLICT", error.getCode());
        assertEquals(GameSessionState.OPEN, sessions.findById(session).orElseThrow().getState());
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void unclaimedLineOnlyGameDrawsAllBallsAndRejectsLateClaims() throws Exception {
        Long first = buy(one), second = buy(two);
        Ticket a = tickets.findById(first).orElseThrow(), b = tickets.findById(second).orElseThrow();
        a.setGridJson(grid(1)); b.setGridJson(grid(6)); tickets.saveAndFlush(a); tickets.saveAndFlush(b);
        GameSession gameBeforeDraw = sessions.findById(session).orElseThrow();
        gameBeforeDraw.setClaimWindowSeconds(10L);
        sessions.saveAndFlush(gameBeforeDraw);
        state(GameSessionState.STARTED);
        Instant anchor = Instant.now();
        for (int n = 1; n <= 75; n++) {
            liveDraws.advanceSessionDrawIfDue(session, anchor.plusSeconds(n * 21L));
            if (sessions.findById(session).orElseThrow().getState() == GameSessionState.CLOSED) break;
        }
        assertEquals(75, draws.findTopBySessionIdOrderBySequenceNoDesc(session).orElseThrow().getSequenceNo());
        state(GameSessionState.CLOSED);
        GameSession game = sessions.findById(session).orElseThrow();
        assertEquals(GameSessionState.CLOSED, game.getState());
        long count = draws.countBySessionId(session);
        assertEquals(75, count);
        assertTrue(winners.winners(session,BingoPatternType.LINE).sequence() < count);
        assertTrue(liveDraws.advanceSessionDrawIfDue(session,anchor.plusSeconds(1000)).isEmpty());
        assertEquals(count,draws.countBySessionId(session));
        Long winner = winners.winners(session,BingoPatternType.LINE).ticketIds().getFirst();
        ConflictException expired = assertThrows(ConflictException.class,
                () -> claim(winner,winner.equals(first) ? one : two));
        assertEquals("WIN_CLAIM_WINDOW_EXPIRED", expired.getCode());
        assertEquals(0, claims.countBySessionId(session));
        assertNotNull(game.getEndedAt());
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void validClaimDoesNotExpireWhenTheCurrentBallTimerPassesAndFirstClaimIsNotTicketIdOrdered() throws Exception {
        Long first = buy(one), second = buy(two);
        String winningGrid = "[[1,16,31,46,61],[2,17,32,47,62],[3,18,0,48,63],[4,19,33,49,64],[5,20,35,50,65]]";
        Ticket firstTicket = tickets.findById(first).orElseThrow();
        Ticket secondTicket = tickets.findById(second).orElseThrow();
        firstTicket.setGridJson(winningGrid);
        secondTicket.setGridJson(winningGrid);
        tickets.saveAllAndFlush(List.of(firstTicket, secondTicket));
        GameSession game = sessions.findById(session).orElseThrow();
        game.setAllowMultipleWinnersPerPrize(false);
        sessions.saveAndFlush(game);
        state(GameSessionState.STARTED);
        calls(5);
        closeCurrentClaimWindow();

        WinClaimResponse submitted = claim(second, two);

        assertTrue(submitted.serverValidationPassed());
        assertTrue(submitted.playerInitiated());
        assertEquals(5, submitted.winningDrawSequence());
        assertEquals(1, claims.countBySessionIdAndStatus(session, WinClaimStatus.PENDING_REVIEW));
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void sameBallTieClaimRemainsValidAfterTimerUntilAnotherBallIsActuallyDrawn() throws Exception {
        Long first = buy(one), second = buy(two);
        makeTicketsIdentical(first, second);
        state(GameSessionState.STARTED);
        calls(5);

        WinClaimResponse firstClaim = claim(first, one);
        closeCurrentClaimWindow();
        WinClaimResponse tiedClaim = claim(second, two);

        assertTrue(firstClaim.serverValidationPassed());
        assertTrue(tiedClaim.serverValidationPassed());
        assertEquals(firstClaim.winningDrawSequence(), tiedClaim.winningDrawSequence());
        assertEquals(2, claims.countBySessionIdAndStatus(session, WinClaimStatus.PENDING_REVIEW));
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void sameBallTieClaimRemainsOpenForTheWholeSessionAfterLaterNumbersAreDrawn() throws Exception {
        Long first = buy(one), second = buy(two);
        makeTicketsIdentical(first, second);
        GameSession game = sessions.findById(session).orElseThrow();
        game.setAllowMultipleWinnersPerPrize(true);
        sessions.saveAndFlush(game);
        state(GameSessionState.STARTED);
        calls(5);

        assertTrue(claim(first, one).serverValidationPassed());
        calls(6);

        WinClaimResponse lateTieClaim = claim(second, two);
        assertTrue(lateTieClaim.serverValidationPassed());
        assertEquals(5, lateTieClaim.winningDrawSequence());
        assertFalse(games.getMyTickets(session, new BingoUserPrincipal(two),
                org.springframework.data.domain.PageRequest.of(0, 10)).getContent().getFirst().disqualified());
        assertEquals(2, claims.countBySessionIdAndStatus(session, WinClaimStatus.PENDING_REVIEW));
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void firstClaimCanComeFromALaterCompletionAndThenOnlyItsBallCallCanTie() throws Exception {
        Long first = buy(one), later = buy(two);
        Ticket firstTicket = tickets.findById(first).orElseThrow();
        Ticket laterTicket = tickets.findById(later).orElseThrow();
        firstTicket.setGridJson(grid(1));
        laterTicket.setGridJson(grid(6));
        tickets.saveAllAndFlush(List.of(firstTicket, laterTicket));
        GameSession game = sessions.findById(session).orElseThrow();
        game.setAllowMultipleWinnersPerPrize(true);
        sessions.saveAndFlush(game);
        state(GameSessionState.STARTED);
        calls(10);

        WinClaimResponse firstClaim = games.submitWinClaim(later, new BingoUserPrincipal(two),
                new WinClaimRequest(BingoPatternType.LINE), UUID.randomUUID().toString()).body();

        assertTrue(firstClaim.serverValidationPassed());
        assertEquals(winners.winningSequence(laterTicket, BingoPatternType.LINE),
                firstClaim.winningDrawSequence());
        ConflictException differentBall = assertThrows(ConflictException.class,
                () -> claim(first, one));
        assertEquals("WIN_ALREADY_CLAIMED", differentBall.getCode());
        assertFalse(games.getMyTickets(session, new BingoUserPrincipal(one),
                org.springframework.data.domain.PageRequest.of(0, 10)).getContent().getFirst().disqualified());
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void sameBallTieClaimRemainsAvailableAfterTheFinalBallDuringGracePeriod() throws Exception {
        Long first = buy(one), second = buy(two);
        makeTicketsIdentical(first, second);
        GameSession game = sessions.findById(session).orElseThrow();
        game.setAllowMultipleWinnersPerPrize(true);
        sessions.saveAndFlush(game);
        state(GameSessionState.STARTED);
        calls(5);

        WinClaimResponse firstClaim = claim(first, one);
        calls(75);
        var secondPlayerTicket = games.getMyTickets(session, new BingoUserPrincipal(two),
                org.springframework.data.domain.PageRequest.of(0, 10)).getContent().getFirst();
        assertEquals(List.of(BingoPatternType.LINE), secondPlayerTicket.eligibleClaimPatterns(),
                "A same-ball peer must see the claim action during the closed-game tie window");
        ConflictException reviewTooEarly = assertThrows(ConflictException.class,
                () -> games.reviewWinClaim(firstClaim.id(), new BingoUserPrincipal(admin),
                        new WinClaimReviewRequest("Wait for same-ball ties"), true));
        assertEquals("CLAIM_WINDOW_OPEN", reviewTooEarly.getCode());
        WinClaimResponse tiedClaim = claim(second, two);

        assertTrue(firstClaim.serverValidationPassed());
        assertTrue(tiedClaim.serverValidationPassed());
        assertEquals(firstClaim.winningDrawSequence(), tiedClaim.winningDrawSequence());
        assertEquals(2, claims.countBySessionIdAndStatus(session, WinClaimStatus.PENDING_REVIEW));
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void onePlayersOtherWinningTicketDoesNotBlockTheirValidBingoClaim() throws Exception {
        Long first = buy(one), second = buy(one);
        makeTicketsIdentical(first, second);
        GameSession game = sessions.findById(session).orElseThrow();
        game.setAllowMultipleWinnersPerPrize(false);
        sessions.saveAndFlush(game);
        state(GameSessionState.STARTED);
        calls(5);
        closeCurrentClaimWindow();

        var page = org.springframework.data.domain.PageRequest.of(0, 10);
        assertTrue(games.getMyTickets(
                session, new BingoUserPrincipal(one), page).getContent().stream()
                .filter(ticket -> ticket.id().equals(second)).findFirst().orElseThrow().eligibleClaimPatterns().isEmpty(),
                "Unclaimed candidate tickets must not reveal the winning pattern");

        WinClaimResponse submitted = claim(second, one);

        assertTrue(submitted.serverValidationPassed());
        assertTrue(submitted.playerInitiated());
        assertEquals(second, submitted.ticketId());
        assertEquals(5, submitted.winningDrawSequence());
        assertEquals(List.of(second), games.getMyTickets(
                session, new BingoUserPrincipal(one), page).getContent().stream()
                .filter(ticket -> ticket.eligibleClaimPatterns().contains(BingoPatternType.LINE))
                .map(TicketResponse::id).toList(),
                "After the first accepted single-winner claim, peer tickets must no longer appear eligible");
        ConflictException secondTicketClaim = assertThrows(ConflictException.class,
                () -> claim(first, one));
        assertEquals("WIN_ALREADY_CLAIMED", secondTicketClaim.getCode());
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void invalidClaimDisqualifiesOnlyThatTicketAndLeavesPlayersOtherTicketEligible() throws Exception {
        Long invalidTicket = buy(one), winningTicket = buy(one);
        String winningGrid = "[[1,16,31,46,61],[2,17,32,47,62],[3,18,0,48,63],[4,19,33,49,64],[5,20,35,50,65]]";
        Ticket winning = tickets.findById(winningTicket).orElseThrow();
        winning.setGridJson(winningGrid);
        tickets.saveAndFlush(winning);
        GameSession game = sessions.findById(session).orElseThrow();
        game.setAllowMultipleWinnersPerPrize(false);
        sessions.saveAndFlush(game);
        state(GameSessionState.STARTED);
        calls(5);

        Ticket invalid = tickets.findById(invalidTicket).orElseThrow();
        invalid.setGridJson("[[6,16,31,46,61],[7,17,32,47,62],[8,18,0,48,63],[9,19,33,49,64],[10,20,35,50,65]]");
        tickets.saveAndFlush(invalid);
        WinClaimResponse rejected = games.submitWinClaim(invalidTicket, new BingoUserPrincipal(one),
                new WinClaimRequest(BingoPatternType.LINE), UUID.randomUUID().toString()).body();
        WinClaimResponse accepted = claim(winningTicket, one);

        assertFalse(rejected.serverValidationPassed());
        assertEquals(WinClaimStatus.DISQUALIFIED, rejected.status());
        assertTrue(games.getMyTickets(session, new BingoUserPrincipal(one),
                org.springframework.data.domain.PageRequest.of(0, 10)).getContent().stream()
                .filter(ticket -> ticket.id().equals(invalidTicket))
                .findFirst().orElseThrow().disqualified());
        assertTrue(accepted.serverValidationPassed());
        assertEquals(winningTicket, accepted.ticketId());
        assertEquals(List.of(winningTicket), winners.eligibleWinners(session, BingoPatternType.LINE, true).ticketIds());
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void technicalServerValidationFailureDoesNotDisqualifyTheTicket() throws Exception {
        Long ticketId = buy(one);
        state(GameSessionState.STARTED);
        calls(5);
        Ticket ticket = tickets.findById(ticketId).orElseThrow();
        ticket.setGridJson("[[1,16,31,46,61],[2,17,32,47,62],[3,18,0,48,63],[4,19,33,49,64],[5,20,35,50,65]]");
        tickets.saveAndFlush(ticket);
        WinClaim previousTechnicalFailure = new WinClaim();
        previousTechnicalFailure.setTicket(ticket);
        previousTechnicalFailure.setSession(sessions.findById(session).orElseThrow());
        previousTechnicalFailure.setClaimant(one);
        previousTechnicalFailure.setClaimedPattern(BingoPatternType.LINE);
        previousTechnicalFailure.setStatus(WinClaimStatus.FAILED_SERVER_VALIDATION);
        previousTechnicalFailure.setServerValidationPassed(false);
        previousTechnicalFailure.setPlayerInitiated(true);
        previousTechnicalFailure.setServerValidationCode("VALIDATION_UNAVAILABLE");
        previousTechnicalFailure.setDrawSequenceSnapshot(5);
        previousTechnicalFailure.setCalledNumbersSnapshotJson("[1,2,3,4,5]");
        previousTechnicalFailure.setEvidenceJson("{}");
        previousTechnicalFailure.setOperationId(UUID.randomUUID().toString());
        claims.saveAndFlush(previousTechnicalFailure);

        WinClaimResponse recoveredClaim = claim(ticketId, one);

        assertTrue(recoveredClaim.serverValidationPassed());
        assertEquals(WinClaimStatus.PENDING_REVIEW, recoveredClaim.status());
        assertFalse(games.getMyTickets(session, new BingoUserPrincipal(one),
                org.springframework.data.domain.PageRequest.of(0, 10)).getContent().getFirst().disqualified());
        assertEquals(2, claims.findBySessionIdOrderByCreatedAtDesc(session).stream()
                .filter(claim -> claim.getTicket().getId().equals(ticketId)
                        && claim.getClaimedPattern() == BingoPatternType.LINE)
                .count());
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void automaticSweepCreatesTheValidatedClaimWithoutPlayerAction() throws Exception {
        long before = claims.count();
        Long first = buy(one), later = buy(two);
        Ticket a = tickets.findById(first).orElseThrow(), b = tickets.findById(later).orElseThrow();
        a.setGridJson(grid(1)); b.setGridJson(grid(6)); tickets.saveAndFlush(a); tickets.saveAndFlush(b);
        var page = org.springframework.data.domain.PageRequest.of(0, 10);
        assertTrue(games.getMyTickets(session, new BingoUserPrincipal(one), page).getContent().getFirst().eligibleClaimPatterns().isEmpty());
        state(GameSessionState.STARTED);
        assertTrue(games.getMyTickets(session, new BingoUserPrincipal(one), page).getContent().getFirst().eligibleClaimPatterns().isEmpty());
        assertEquals(0, games.submitAutomaticWinClaimsForSweep());
        assertEquals(before, claims.count());
        GameSession checkpointed = sessions.findById(session).orElseThrow();
        assertEquals(0, checkpointed.getAutomaticClaimLastEvaluatedDrawSequence());
        assertEquals(2L, checkpointed.getAutomaticClaimLastEvaluatedTicketCount());
        calls(5);
        assertEquals(1, games.submitAutomaticWinClaimsForSweep());
        WinClaim automaticClaim = claims.findBySessionIdOrderByCreatedAtDesc(session).getFirst();
        assertTrue(automaticClaim.isServerValidationPassed());
        assertFalse(automaticClaim.isPlayerInitiated());
        assertEquals(5, automaticClaim.getWinningDrawSequence());
        var validated = claim(first,one);
        assertTrue(validated.serverValidationPassed());
        assertFalse(validated.playerInitiated());
        assertEquals(new BigDecimal("2.00"), validated.prizeAmount());
        assertEquals("ETB", validated.prizeCurrency());
        assertEquals("WAIT_FOR_REVIEW", validated.nextAction());
        assertEquals(before + 1, claims.count());
        assertTrue(claims.findBySessionIdOrderByCreatedAtDesc(session).stream()
                .noneMatch(existing -> existing.getTicket().getId().equals(later)));
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void automaticClaimSweepCreatesEachTiedWinnerClaimExactlyOnceWithoutCreditingWallets() {
        Long first = buy(one), second = buy(two);
        Ticket firstTicket = tickets.findById(first).orElseThrow();
        Ticket secondTicket = tickets.findById(second).orElseThrow();
        firstTicket.setGridJson("[[1,16,31,46,61],[2,17,32,47,62],[3,18,0,48,63],[4,19,33,49,64],[5,20,35,50,65]]");
        secondTicket.setGridJson(firstTicket.getGridJson());
        tickets.save(firstTicket);
        tickets.saveAndFlush(secondTicket);
        state(GameSessionState.STARTED);
        calls(5);
        BigDecimal oneBalanceBeforeClaims = wallets.findByOwnerId(one.getId()).orElseThrow().getAvailableBalance();
        BigDecimal twoBalanceBeforeClaims = wallets.findByOwnerId(two.getId()).orElseThrow().getAvailableBalance();
        assertEquals(new BigDecimal("900.00"), oneBalanceBeforeClaims);
        assertEquals(new BigDecimal("900.00"), twoBalanceBeforeClaims);

        games.submitAutomaticWinClaimsForSweep();
        var createdClaims = claims.findBySessionIdOrderByCreatedAtDesc(session);
        assertEquals(2, createdClaims.size());
        assertTrue(createdClaims.stream().allMatch(claim ->
                !claim.isPlayerInitiated() && claim.isServerValidationPassed()
                        && claim.getStatus() == WinClaimStatus.PENDING_REVIEW));
        assertEquals(oneBalanceBeforeClaims,
                wallets.findByOwnerId(one.getId()).orElseThrow().getAvailableBalance());
        assertEquals(twoBalanceBeforeClaims,
                wallets.findByOwnerId(two.getId()).orElseThrow().getAvailableBalance());
        games.submitAutomaticWinClaimsForSweep();
        assertEquals(2, claims.countBySessionId(session));
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void automaticClaimSweepCreatesOneClaimPerConfiguredWinningPattern() {
        Long ticketId = buy(one);
        GameSession configured = sessions.findById(session).orElseThrow();
        configured.setPatternsSnapshotJson(snapshotMapper.writePatterns(
                List.of(BingoPatternType.LINE, BingoPatternType.FULL_HOUSE)));
        configured.setPrizesSnapshotJson(snapshotMapper.writePrizes(List.of(
                new BingoPrizeConfig(BingoPatternType.LINE, new BigDecimal("10.01"),
                        PrizeSettlementPath.PLAYER_WALLET, 1),
                new BingoPrizeConfig(BingoPatternType.FULL_HOUSE, new BigDecimal("20.00"),
                        PrizeSettlementPath.PLAYER_WALLET, 1))));
        sessions.saveAndFlush(configured);
        state(GameSessionState.STARTED);
        calls(75);

        assertEquals(2, games.submitAutomaticWinClaimsForSweep());
        var createdClaims = claims.findBySessionIdOrderByCreatedAtDesc(session);
        assertEquals(2, createdClaims.size());
        assertEquals(Set.of(BingoPatternType.LINE, BingoPatternType.FULL_HOUSE),
                createdClaims.stream().map(WinClaim::getClaimedPattern).collect(java.util.stream.Collectors.toSet()));
        assertTrue(createdClaims.stream().allMatch(claim ->
                claim.getTicket().getId().equals(ticketId)
                        && !claim.isPlayerInitiated()
                        && claim.isServerValidationPassed()));
        assertEquals(0, games.submitAutomaticWinClaimsForSweep());
        assertEquals(2, claims.countBySessionId(session));
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void earlyClosedWinningSessionCompletesAutomaticSweepWithoutHistoricalDrawCountFailure() {
        Long ticketId = buy(one);
        Ticket card = tickets.findById(ticketId).orElseThrow();
        card.setGridJson("[[1,16,31,46,61],[2,17,32,47,62],[3,18,0,48,63],[4,19,33,49,64],[5,20,35,50,65]]");
        tickets.saveAndFlush(card);
        state(GameSessionState.STARTED);
        calls(5);

        games.submitAutomaticWinClaimsForSweep();
        assertEquals(1, claims.countBySessionId(session));
        assertTrue(liveDraws.advanceSessionDrawIfDue(session, Instant.now().plusSeconds(100)).isEmpty());
        assertEquals(GameSessionState.CLOSED, sessions.findById(session).orElseThrow().getState());

        games.processAutomaticWinClaimsForSweep();
        assertNotNull(sessions.findById(session).orElseThrow().getAutomaticClaimSweepCompletedAt());
    }

    @Test void automaticClaimCandidatesIncludeExpiredClosedSessionsUntilTheirSweepCompletes() {
        GameSession game = sessions.findById(session).orElseThrow();
        game.setState(GameSessionState.CLOSED);
        game.setClaimWindowSeconds(60L);
        Instant now = Instant.now();
        game.setEndedAt(now.minusSeconds(120));
        game.setAutomaticClaimSweepCompletedAt(null);
        sessions.saveAndFlush(game);
        var page = org.springframework.data.domain.PageRequest.of(0, 100);
        assertTrue(sessions.findAutomaticClaimSessionIds(0L, page).contains(session));
        game.setAutomaticClaimSweepCompletedAt(now);
        sessions.saveAndFlush(game);
        assertFalse(sessions.findAutomaticClaimSessionIds(0L, page).contains(session));
        assertFalse(sessions.findAutomaticClaimSessionIds(session - 1, page).contains(session));
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    @org.springframework.security.test.context.support.WithMockUser(roles = "ADMIN")
    void automaticSweepDoesNotReplaceManualClaimAndSuspendedCreditStillBlocksApproval() {
        Long ticket = buy(one);
        state(GameSessionState.STARTED);
        calls(5);
        WinClaimResponse playerClaim = claim(ticket, one);
        closeCurrentClaimWindow();
        jdbc.update("update prize_settlement_control set enabled = false where id = 1");
        BigDecimal balanceBefore = wallets.findByOwnerId(one.getId()).orElseThrow().getAvailableBalance();

        GameScheduledJobs restartedScheduler = new GameScheduledJobs(
                games, liveDraws, gameDrawPolicyService, new ScheduledProcessHealthRegistry(),
                true, true, true, true, true);
        restartedScheduler.runAutomaticClaimSweep();
        assertEquals(1, claims.countBySessionId(session));
        assertEquals(WinClaimStatus.PENDING_REVIEW, claims.findById(playerClaim.id()).orElseThrow().getStatus());
        assertTrue(prizes.findBySessionId(session).isEmpty());
        assertEquals(balanceBefore, wallets.findByOwnerId(one.getId()).orElseThrow().getAvailableBalance());
        ConflictException suspended = assertThrows(ConflictException.class,
                () -> games.reviewWinClaim(playerClaim.id(), new BingoUserPrincipal(admin),
                        new WinClaimReviewRequest("Credit remains suspended"), true));
        assertEquals("PRIZE_CREDIT_SUSPENDED", suspended.getCode());
        assertEquals(WinClaimStatus.PENDING_REVIEW,
                claims.findById(playerClaim.id()).orElseThrow().getStatus());
        assertTrue(prizes.findBySessionId(session).isEmpty());
        assertEquals(balanceBefore, wallets.findByOwnerId(one.getId()).orElseThrow().getAvailableBalance());
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    @org.springframework.security.test.context.support.WithMockUser(roles = "ADMIN")
    void concurrentExpirationAndAutomaticClaimCreationCannotForfeitTheWin() throws Exception {
        Long ticket = buy(one);
        state(GameSessionState.STARTED);
        calls(75);
        WinClaimResponse playerClaim = claim(ticket, one);
        state(GameSessionState.CLOSED);
        GameSession game = sessions.findById(session).orElseThrow();
        game.setEndedAt(Instant.now().minusSeconds(86_401));
        game.setClaimWindowSeconds(60L);
        game.setAutomaticClaimSweepCompletedAt(null);
        sessions.saveAndFlush(game);
        BigDecimal balanceBefore = wallets.findByOwnerId(one.getId()).orElseThrow().getAvailableBalance();
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService workers = Executors.newFixedThreadPool(2);

        try {
            Future<String> expiration = workers.submit(() -> {
                ready.countDown();
                start.await();
                try {
                    games.expireUnclaimedWin(ticket, BingoPatternType.LINE, new BingoUserPrincipal(admin),
                            new WinClaimReviewRequest("Concurrent system processing"), UUID.randomUUID().toString());
                    return "EXPIRED";
                } catch (ConflictException failure) {
                    return failure.getCode();
                }
            });
            Future<Integer> sweep = workers.submit(() -> {
                ready.countDown();
                start.await();
                return games.submitAutomaticWinClaimsForSweep();
            });
            assertTrue(ready.await(5, TimeUnit.SECONDS));
            start.countDown();
            String expirationResult = expiration.get(30, TimeUnit.SECONDS);
            sweep.get(30, TimeUnit.SECONDS);

            assertEquals("WIN_NOT_UNCLAIMED", expirationResult);
            Integer matchingClaimCount = transactionTemplate.execute(status ->
                    claims.findByTicketIdAndClaimedPatternForUpdate(ticket, BingoPatternType.LINE).size());
            assertEquals(1, matchingClaimCount.intValue());
            assertEquals(0, claims.countBySessionIdAndStatus(session, WinClaimStatus.EXPIRED));
            assertTrue(prizes.findBySessionId(session).isEmpty());
            assertEquals(WinClaimStatus.PENDING_REVIEW,
                    claims.findById(playerClaim.id()).orElseThrow().getStatus());
            assertEquals(balanceBefore, wallets.findByOwnerId(one.getId()).orElseThrow().getAvailableBalance());
        } finally {
            workers.shutdownNow();
        }
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    @org.springframework.security.test.context.support.WithMockUser(roles = "ADMIN")
    void historicalRecoveryAssessesReadOnlyAndResumesAfterAnInterruptedTransaction() throws Exception {
        authenticateAs(admin);
        Long first = buy(one), second = buy(two);
        makeTicketsIdentical(first, second);
        calls(75);
        closeHistoricalSession();
        stageHistoricalRecovery();
        ConflictException prematureExpiry = assertThrows(ConflictException.class,
                () -> games.expireUnclaimedWin(first, BingoPatternType.LINE, new BingoUserPrincipal(admin),
                        new WinClaimReviewRequest("Historical recovery is still pending")));
        assertEquals("AUTOMATIC_CLAIM_PROCESSING_INCOMPLETE", prematureExpiry.getCode());
        Instant markerBeforeAssessment = sessions.findById(session).orElseThrow()
                .getAutomaticClaimSweepCompletedAt();
        BigDecimal oneBalance = wallets.findByOwnerId(one.getId()).orElseThrow().getAvailableBalance();
        BigDecimal twoBalance = wallets.findByOwnerId(two.getId()).orElseThrow().getAvailableBalance();

        HistoricalClaimRecoveryAssessmentSummary summary = historicalClaimRecovery
                .assessNextBatch(new BingoUserPrincipal(admin), session - 1, 1).getFirst();
        var storedAssessment = historicalClaimRecovery.getAssessment(summary.assessmentId());
        assertEquals(2, storedAssessment.report().count(
                HistoricalClaimReconciliationService.Classification.MISSING_CLAIM));
        assertEquals(HistoricalClaimRecoveryStatus.READY_FOR_RECOVERY, summary.status());
        assertEquals(markerBeforeAssessment,
                sessions.findById(session).orElseThrow().getAutomaticClaimSweepCompletedAt());
        assertEquals(0, claims.countBySessionId(session));
        assertEquals(oneBalance, wallets.findByOwnerId(one.getId()).orElseThrow().getAvailableBalance());
        assertEquals(twoBalance, wallets.findByOwnerId(two.getId()).orElseThrow().getAvailableBalance());

        TransactionTemplate interruptedTransaction = new TransactionTemplate(transactionManager);
        assertThrows(IllegalStateException.class, () -> interruptedTransaction.executeWithoutResult(status -> {
            assertEquals(2, games.createHistoricalAutomaticWinClaims(session));
            throw new IllegalStateException("Simulated recovery worker interruption");
        }));
        assertEquals(0, claims.countBySessionId(session));
        assertEquals(markerBeforeAssessment,
                sessions.findById(session).orElseThrow().getAutomaticClaimSweepCompletedAt());

        HistoricalClaimRecoveryService restartedService = new HistoricalClaimRecoveryService(
                jdbc, sessions, historicalClaimReconciliation, games, json, transactionManager,
                staffAuthorization);
        var processed = restartedService.processAssessment(
                summary.assessmentId(), new BingoUserPrincipal(admin), summary.reportSha256());
        assertEquals(HistoricalClaimRecoveryStatus.COMPLETED, processed.status());
        assertEquals(2, processed.claimsCreated());
        assertTrue(processed.finalReport().complete());
        assertEquals(2, claims.countBySessionId(session));
        assertEquals(0, prizes.findBySessionId(session).size());
        assertEquals(oneBalance, wallets.findByOwnerId(one.getId()).orElseThrow().getAvailableBalance());
        assertEquals(twoBalance, wallets.findByOwnerId(two.getId()).orElseThrow().getAvailableBalance());

        var replay = restartedService.processAssessment(
                summary.assessmentId(), new BingoUserPrincipal(admin), summary.reportSha256());
        assertEquals(2, replay.claimsCreated());
        assertEquals(2, claims.countBySessionId(session));
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    @org.springframework.security.test.context.support.WithMockUser(roles = "ADMIN")
    void historicalRecoveryPreservesPendingApprovedAndRejectedDispositions() throws Exception {
        authenticateAs(admin);
        User three = user(UserRole.PLAYER);
        Long first = buy(one), second = buy(two), third = buy(three);
        makeTicketsIdentical(first, second);
        Ticket firstTicket = tickets.findById(first).orElseThrow();
        Ticket thirdTicket = tickets.findById(third).orElseThrow();
        thirdTicket.setGridJson(firstTicket.getGridJson());
        tickets.saveAndFlush(thirdTicket);
        state(GameSessionState.STARTED);
        calls(75);
        claim(first, one);
        claim(second, two);
        claim(third, three);
        WinClaim approved = claims.findFirstByTicketIdAndClaimedPatternAndStatusOrderByCreatedAtDesc(
                first, BingoPatternType.LINE, WinClaimStatus.PENDING_REVIEW).orElseThrow();
        WinClaim rejected = claims.findFirstByTicketIdAndClaimedPatternAndStatusOrderByCreatedAtDesc(
                second, BingoPatternType.LINE, WinClaimStatus.PENDING_REVIEW).orElseThrow();
        approve(approved.getId());
        games.reviewWinClaim(rejected.getId(), new BingoUserPrincipal(admin),
                new WinClaimReviewRequest("Historical claim was reviewed and rejected"), false);
        closeHistoricalSession();
        stageHistoricalRecovery();
        BigDecimal oneBalance = wallets.findByOwnerId(one.getId()).orElseThrow().getAvailableBalance();
        BigDecimal twoBalance = wallets.findByOwnerId(two.getId()).orElseThrow().getAvailableBalance();

        var summary = historicalClaimRecovery.assessNextBatch(
                new BingoUserPrincipal(admin), session - 1, 1).getFirst();
        var report = historicalClaimRecovery.getAssessment(summary.assessmentId()).report();
        assertEquals(1, report.count(HistoricalClaimReconciliationService.Classification.PENDING_REVIEW_CLAIM));
        assertEquals(1, report.count(
                HistoricalClaimReconciliationService.Classification.APPROVED_AND_CREDITED_CLAIM));
        assertEquals(1, report.count(HistoricalClaimReconciliationService.Classification.REJECTED_CLAIM));
        assertEquals(HistoricalClaimRecoveryStatus.READY_FOR_COMPLETION, summary.status());

        var processed = historicalClaimRecovery.processAssessment(
                summary.assessmentId(), new BingoUserPrincipal(admin), summary.reportSha256());
        assertEquals(0, processed.claimsCreated());
        assertEquals(3, claims.countBySessionId(session));
        assertEquals(oneBalance, wallets.findByOwnerId(one.getId()).orElseThrow().getAvailableBalance());
        assertEquals(twoBalance, wallets.findByOwnerId(two.getId()).orElseThrow().getAvailableBalance());
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    @org.springframework.security.test.context.support.WithMockUser(roles = "ADMIN")
    void closedUnclaimedTicketsAreNotConvertedIntoWinningClaimsDuringRecovery() throws Exception {
        Long ticket = buy(one);
        calls(75);
        closeHistoricalSession();

        ConflictException rejected = assertThrows(ConflictException.class,
                () -> games.expireUnclaimedWin(ticket, BingoPatternType.LINE, new BingoUserPrincipal(admin),
                        new WinClaimReviewRequest("No player claimed Bingo before the final ball"),
                        UUID.randomUUID().toString()));
        assertEquals("WIN_NOT_UNCLAIMED", rejected.getCode());
        assertTrue(claims.findBySessionIdOrderByCreatedAtDesc(session).isEmpty());
        assertTrue(prizes.findBySessionId(session).isEmpty());
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    @org.springframework.security.test.context.support.WithMockUser(roles = "ADMIN")
    void historicalRecoveryReconstructsEveryEligibleTicketForTheConfiguredPrize() throws Exception {
        authenticateAs(admin);
        usePatterns(List.of(BingoPatternType.LINE));
        Long first = buy(one), second = buy(two);
        makeTicketsIdentical(first, second);
        calls(75);
        closeHistoricalSession();
        stageHistoricalRecovery();

        var summary = historicalClaimRecovery.assessNextBatch(
                new BingoUserPrincipal(admin), session - 1, 1).getFirst();
        assertEquals(2, summary.missingClaims());
        var processed = historicalClaimRecovery.processAssessment(
                summary.assessmentId(), new BingoUserPrincipal(admin), summary.reportSha256());
        assertEquals(2, processed.claimsCreated());
        assertEquals(2, claims.countBySessionIdAndClaimedPatternAndStatus(
                session, BingoPatternType.LINE, WinClaimStatus.PENDING_REVIEW));
        assertTrue(processed.finalReport().complete());
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void concurrentAutomaticClaimWorkersCreateEachWinningClaimOnlyOnce() throws Exception {
        Long ticketId = buy(one);
        BigDecimal balanceBeforeClaims = wallets.findByOwnerId(one.getId()).orElseThrow().getAvailableBalance();
        Ticket ticket = tickets.findById(ticketId).orElseThrow();
        ticket.setGridJson(grid(1));
        tickets.saveAndFlush(ticket);
        state(GameSessionState.STARTED);
        calls(75);

        CountDownLatch start = new CountDownLatch(1);
        ExecutorService workers = Executors.newFixedThreadPool(2);
        try {
            Future<Integer> first = workers.submit(() -> {
                start.await();
                return games.submitAutomaticWinClaimsForSweep();
            });
            Future<Integer> second = workers.submit(() -> {
                start.await();
                return games.submitAutomaticWinClaimsForSweep();
            });
            start.countDown();
            int firstCreated = first.get(30, TimeUnit.SECONDS);
            int secondCreated = second.get(30, TimeUnit.SECONDS);
            assertTrue(firstCreated + secondCreated > 0);
        } finally {
            workers.shutdownNow();
        }

        var automaticClaims = claims.findBySessionIdOrderByCreatedAtDesc(session);
        assertTrue(automaticClaims.size() > 0);
        assertTrue(automaticClaims.stream().allMatch(claim ->
                !claim.isPlayerInitiated() && claim.isServerValidationPassed()));
        assertEquals(automaticClaims.size(), automaticClaims.stream()
                .map(claim -> claim.getTicket().getId() + ":" + claim.getClaimedPattern())
                .distinct().count());
        assertFalse(prizes.existsByTicketIdAndPrizeType(ticketId, BingoPatternType.LINE));
        assertEquals(balanceBeforeClaims,
                wallets.findByOwnerId(one.getId()).orElseThrow().getAvailableBalance());
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void inconsistentApprovedWinBlocksFinalSettlement() throws Exception {
        Long ticketId = buy(one);
        Ticket ticket = tickets.findById(ticketId).orElseThrow();
        ticket.setGridJson(grid(1));
        tickets.saveAndFlush(ticket);
        state(GameSessionState.STARTED);
        calls(75);
        WinClaimResponse submitted = claim(ticketId, one);
        approve(submitted.id());
        closeHistoricalSession();
        jdbc.update("delete from bingo_prize_entitlements where win_claim_id = ?", submitted.id());

        ConflictException failure = assertThrows(ConflictException.class,
                () -> state(GameSessionState.SETTLED));
        assertEquals("SESSION_HAS_UNRESOLVED_OBLIGATIONS", failure.getCode());
        assertEquals(GameSessionState.CLOSED, sessions.findById(session).orElseThrow().getState());
    }

    @Test void manuallyStartingAFutureSessionDoesNotWaitForItsScheduledStart() {
        buy(one);
        state(GameSessionState.STARTED);
        assertEquals(GameSessionState.STARTED, sessions.findById(session).orElseThrow().getState());
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void sameWindowManualClaimsTieAndSplitPrizeWithoutIncludingUnclaimedTickets() throws Exception {
        Long first = buy(one), second = buy(two);
        // Identical cards ensure the same earliest-completion call without depending on randomness.
        Ticket a = tickets.findById(first).orElseThrow(), b = tickets.findById(second).orElseThrow();
        a.setGridJson(grid(1));
        b.setGridJson(a.getGridJson()); tickets.saveAndFlush(b);
        tickets.saveAndFlush(a);
        state(GameSessionState.STARTED); calls(5);
        var page = org.springframework.data.domain.PageRequest.of(0,10);
        var displayA = games.getMyTickets(session,new BingoUserPrincipal(one),page).getContent().getFirst();
        var displayB = games.getMyTickets(session,new BingoUserPrincipal(two),page).getContent().getFirst();
        assertTrue(displayA.eligibleClaimPatterns().isEmpty());
        assertTrue(displayB.eligibleClaimPatterns().isEmpty());
        assertFalse(displayA.winningPrizeAmounts().containsKey(BingoPatternType.LINE));
        assertFalse(displayB.winningPrizeAmounts().containsKey(BingoPatternType.LINE));
        assertEquals("ETB",displayA.prizeCurrency());
        WinClaimResponse cb = claim(second, two);
        assertTrue(cb.serverValidationPassed());
        WinClaimResponse ca = claim(first, one);
        assertTrue(ca.serverValidationPassed());
        approve(ca.id());
        var ea = prizes.findAll().stream().filter(p -> p.getWinClaim().getId().equals(ca.id())).findFirst().orElseThrow();
        assertEquals(new BigDecimal("1.00"), ea.getPrizeAmount());
        assertEquals(PrizeEntitlementStatus.SETTLED, ea.getStatus());
        assertNotNull(ea.getSettledAt());
        assertEquals(admin.getId(), ea.getSettledBy().getId());
        approve(cb.id());
        var eb = prizes.findAll().stream().filter(p -> p.getWinClaim().getId().equals(cb.id())).findFirst().orElseThrow();
        assertEquals(new BigDecimal("1.00"), eb.getPrizeAmount());
        assertEquals(2, claims.countBySessionId(session));
        assertTrue(prizes.existsByTicketIdAndPrizeType(first, BingoPatternType.LINE));
        assertEquals(new BigDecimal("901.00"), wallets.findByOwnerId(one.getId()).orElseThrow().getAvailableBalance());
        assertEquals(new BigDecimal("901.00"), wallets.findByOwnerId(two.getId()).orElseThrow().getAvailableBalance());
        var prizeLedger = transactions.findByReferenceTypeAndReferenceIdOrderByCreatedAtAscIdAsc("BINGO_PRIZE", ea.getId());
        assertEquals(1, prizeLedger.size());
        assertEquals(ea.getPrizeAmount(), prizeLedger.getFirst().getAmount());
        assertEquals(ea.getPrizeAmount(), prizeLedger.getFirst().getTransferableBalanceAfter()
                .subtract(prizeLedger.getFirst().getTransferableBalanceBefore()));
    }

    @Test
    @org.springframework.security.test.context.support.WithMockUser(roles = "ADMIN")
    void unclaimedSessionAfterAllBallsAllowsManualClaimDuringGracePeriod() {
        authenticateAs(admin);
        Long ticket = buy(one);
        GameSession beforeDraw = sessions.findById(session).orElseThrow();
        beforeDraw.setClaimWindowSeconds(60L);
        sessions.saveAndFlush(beforeDraw);
        state(GameSessionState.STARTED);
        calls(75);
        assertTrue(games.getAdminUnclaimedWins().stream().noneMatch(win -> win.sessionId().equals(session)));
        assertTrue(games.getPlayerUnclaimedWins(new BingoUserPrincipal(one)).isEmpty());
        assertEquals(0, claims.countBySessionId(session));
        assertTrue(prizes.findBySessionId(session).isEmpty());
        state(GameSessionState.DRAWING);

        WinClaimResponse submitted = claim(ticket, one);

        assertTrue(submitted.serverValidationPassed());
        assertTrue(submitted.playerInitiated());
        assertEquals(WinClaimStatus.PENDING_REVIEW, submitted.status());
        assertEquals(1, claims.countBySessionId(session));
        assertTrue(prizes.findBySessionId(session).isEmpty());
    }

    @Test
    @org.springframework.security.test.context.support.WithMockUser(roles = "ADMIN")
    void drawingWinsAreProvisionalUntilUnclaimedGameClosesWithoutAWinner() throws Exception {
        authenticateAs(admin);
        Long ticket = buy(one);
        Ticket card = tickets.findById(ticket).orElseThrow();
        card.setGridJson(grid(1));
        tickets.saveAndFlush(card);
        state(GameSessionState.STARTED);
        calls(75);
        state(GameSessionState.DRAWING);

        var staffView = games.getAdminUnclaimedWins();
        assertEquals(1, staffView.size());
        assertEquals(GameSessionState.DRAWING, staffView.getFirst().sessionState());
        assertEquals(UnclaimedWinResponse.ResultStatus.PROVISIONAL, staffView.getFirst().resultStatus());
        assertNull(staffView.getFirst().claimDeadline());
        var playerView = games.getPlayerUnclaimedWins(new BingoUserPrincipal(one));
        assertEquals(1, playerView.size());
        assertEquals(ticket, playerView.getFirst().ticketId());
        assertEquals(UnclaimedWinResponse.ResultStatus.PROVISIONAL, playerView.getFirst().resultStatus());

        state(GameSessionState.CLOSED);
        assertEquals(0, notificationCount("WINNING_TICKET_IDENTIFIED", one.getId()));
        assertTrue(games.getAdminUnclaimedWins().isEmpty());
        assertTrue(games.getPlayerUnclaimedWins(new BingoUserPrincipal(one)).isEmpty());

        GameSession closedSession = sessions.findById(session).orElseThrow();
        closedSession.setClaimWindowSeconds(null);
        sessions.saveAndFlush(closedSession);
        assertTrue(games.getAdminUnclaimedWins().isEmpty());
        assertEquals(0, games.countOverdueUnclaimedWinsForSweep().overdueWins());
    }

    @Test void falseClaimAfterGameStartsBeforeFirstBallDisqualifiesOnlyTheTicket() {
        long existingClaims = claims.count();
        long existingEntitlements = prizes.count();
        Long ticket = buy(one);
        BigDecimal balanceBefore = wallets.findByOwnerId(one.getId()).orElseThrow().getAvailableBalance();
        state(GameSessionState.STARTED);
        WinClaimResponse claim = games.submitWinClaim(ticket, new BingoUserPrincipal(one),
                new WinClaimRequest(BingoPatternType.LINE), UUID.randomUUID().toString()).body();
        assertEquals(WinClaimStatus.DISQUALIFIED, claim.status());
        assertEquals("CLAIM_DOES_NOT_MATCH_DRAWN_NUMBERS", claim.serverValidationCode());
        assertEquals(existingClaims + 1, claims.count());
        assertTrue(games.getMyTickets(session, new BingoUserPrincipal(one),
                org.springframework.data.domain.PageRequest.of(0, 10)).getContent().getFirst().disqualified());
        assertEquals(existingEntitlements, prizes.count());
        assertEquals(balanceBefore, wallets.findByOwnerId(one.getId()).orElseThrow().getAvailableBalance());
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void playerClaimHistorySurvivesAnUnavailablePrizePreview() {
        Long ticket = buy(one);
        state(GameSessionState.STARTED);
        calls(5);
        WinClaimResponse submitted = claim(ticket, one);
        assertTrue(submitted.serverValidationPassed());
        assertNull(submitted.entitlementId());

        GameSession changedSession = sessions.findById(session).orElseThrow();
        changedSession.setPrizesSnapshotJson("[]");
        sessions.saveAndFlush(changedSession);

        WinClaimResponse history = games.getMyWinClaims(
                new BingoUserPrincipal(one),
                org.springframework.data.domain.PageRequest.of(0, 10))
                .getContent().getFirst();
        assertEquals(submitted.id(), history.id());
        assertNull(history.prizeAmount());
        assertEquals("CONTACT_SUPPORT", history.nextAction());
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void playerClaimHistoryIsScopedToTheAuthenticatedPlayer() throws Exception {
        Long firstTicket = buy(one);
        Long secondTicket = buy(two);
        makeTicketsIdentical(firstTicket, secondTicket);
        state(GameSessionState.STARTED);
        calls(75);
        WinClaimResponse firstClaim = claim(firstTicket, one);
        WinClaimResponse secondClaim = claim(secondTicket, two);

        var firstHistory = games.getMyWinClaims(
                new BingoUserPrincipal(one), org.springframework.data.domain.PageRequest.of(0, 10))
                .getContent().stream().map(WinClaimResponse::id).toList();
        var secondHistory = games.getMyWinClaims(
                new BingoUserPrincipal(two), org.springframework.data.domain.PageRequest.of(0, 10))
                .getContent().stream().map(WinClaimResponse::id).toList();

        assertEquals(java.util.List.of(firstClaim.id()), firstHistory);
        assertEquals(java.util.List.of(secondClaim.id()), secondHistory);
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void pendingClaimsBlockFinalSettlementAndClosedClaimsExpire() {
        Long ticket = buy(one); state(GameSessionState.STARTED); calls(75); claim(ticket, one); state(GameSessionState.CLOSED);
        assertEquals("CLAIM_WINDOW_OPEN", assertThrows(ConflictException.class, () -> state(GameSessionState.SETTLED)).getCode());
        GameSession game = sessions.findById(session).orElseThrow(); game.setEndedAt(Instant.now().minusSeconds(86401)); sessions.saveAndFlush(game);
        assertEquals("SESSION_HAS_UNRESOLVED_OBLIGATIONS", assertThrows(ConflictException.class, () -> state(GameSessionState.SETTLED)).getCode());
        assertEquals(1, claims.countBySessionIdAndStatus(session, WinClaimStatus.PENDING_REVIEW));
    }

    @Test void cancellationRefundsOriginalBucketsAndCannotBeRepeated() {
        Wallet w = wallets.findByOwnerId(one.getId()).orElseThrow(); w.setPromotionalBalance(new BigDecimal("25.00")); wallets.save(w);
        Long ticket = buy(one);
        Long secondPlayerTicket = buy(two);
        games.updateSessionStateForAdmin(new BingoUserPrincipal(admin), session,
                new GameSessionStateUpdateRequest(GameSessionState.CANCELLED), UUID.randomUUID().toString());
        Wallet after = wallets.findByOwnerId(one.getId()).orElseThrow();
        assertEquals(new BigDecimal("1000.00"), after.getAvailableBalance()); assertEquals(new BigDecimal("25.00"), after.getPromotionalBalance());
        assertEquals(new BigDecimal("1000.00"),
                wallets.findByOwnerId(two.getId()).orElseThrow().getAvailableBalance());
        var refundLedger = transactions.findByReferenceTypeAndReferenceIdOrderByCreatedAtAscIdAsc(
                "CANCELLED_TICKET", ticket);
        assertEquals(1, refundLedger.size());
        assertEquals(new BigDecimal("100.00"), refundLedger.getFirst().getAmount());
        assertEquals(WalletTransactionType.TICKET_REFUND_CREDIT, refundLedger.getFirst().getTransactionType());
        assertEquals("CANCELLED_TICKET", refundLedger.getFirst().getReferenceType());
        assertTrue(refundLedger.getFirst().getNote().contains("Cancelled session #" + session));
        assertEquals(refundLedger.getFirst().getAmount(), refundLedger.getFirst().getBalanceAfter()
                .subtract(refundLedger.getFirst().getBalanceBefore()));
        Long ticketSaleJournalId = jdbc.queryForObject("""
                select id from financial_ledger_journals
                where source_type='BINGO_TICKET' and source_id=? and event_type='TICKET_SALE'
                """, Long.class, ticket.toString());
        assertEquals(admin.getId(), jdbc.queryForObject("""
                select actor_user_id from financial_ledger_journals where reversal_of_journal_id=?
                """, Long.class, ticketSaleJournalId));
        var secondPlayerRefund = transactions.findByReferenceTypeAndReferenceIdOrderByCreatedAtAscIdAsc(
                "CANCELLED_TICKET", secondPlayerTicket);
        assertEquals(1, secondPlayerRefund.size());
        assertEquals(new BigDecimal("100.00"), secondPlayerRefund.getFirst().getAmount());
        assertThrows(ConflictException.class, () -> state(GameSessionState.CANCELLED));
        assertEquals(1, notificationCount("GAME_CANCELLED", one.getId()));
        assertEquals(1, notificationCount("GAME_CANCELLED", two.getId()));
        assertEquals(1, transactions.findByReferenceTypeAndReferenceIdOrderByCreatedAtAscIdAsc(
                "CANCELLED_TICKET", ticket).size());
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void supportCannotApproveAClaimButFinanceApproverCanCreditTheWalletOnce() throws Exception {
        Long ticket = buy(one);
        state(GameSessionState.STARTED);
        calls(5);
        WinClaimResponse submitted = claim(ticket, one);
        closeCurrentClaimWindow();
        User support = user(StaffRoleTemplate.CUSTOMER_SUPPORT);
        assertThrows(org.springframework.security.access.AccessDeniedException.class,
                () -> games.reviewWinClaim(submitted.id(), new BingoUserPrincipal(support),
                        new WinClaimReviewRequest("Support cannot approve claims"), true));
        User financeApprover = user(StaffRoleTemplate.SYSTEM_ADMIN);
        var reviewed = games.reviewWinClaim(submitted.id(), new BingoUserPrincipal(financeApprover),
                new WinClaimReviewRequest("Verified by finance"), true);
        PrizeEntitlement entitlement = prizes.findByWinClaimId(submitted.id()).orElseThrow();

        assertEquals(WinClaimStatus.APPROVED, reviewed.status());
        assertEquals(financeApprover.getId(), reviewed.reviewedBy());
        assertEquals(PrizeEntitlementStatus.SETTLED, entitlement.getStatus());
        assertEquals(financeApprover.getId(), entitlement.getSettledBy().getId());
        assertEquals(new BigDecimal("901.00"), wallets.findByOwnerId(one.getId()).orElseThrow().getAvailableBalance());
        assertEquals(1, transactions.findByReferenceTypeAndReferenceIdOrderByCreatedAtAscIdAsc(
                "BINGO_PRIZE", entitlement.getId()).size());
        assertEquals("WIN_CLAIM_ALREADY_REVIEWED", assertThrows(ConflictException.class,
                () -> games.reviewWinClaim(submitted.id(), new BingoUserPrincipal(financeApprover),
                        new WinClaimReviewRequest("Duplicate review"), true)).getCode());
        assertEquals(1, transactions.findByReferenceTypeAndReferenceIdOrderByCreatedAtAscIdAsc(
                "BINGO_PRIZE", entitlement.getId()).size());
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void suspendedPrizeCreditBlocksApprovalUntilCreditCanBePostedAtomically() {
        Long ticket = buy(one);
        state(GameSessionState.STARTED);
        calls(5);
        WinClaimResponse submitted = claim(ticket, one);
        closeCurrentClaimWindow();
        jdbc.update("update prize_settlement_control set enabled = false where id = 1");
        BigDecimal balanceBefore = wallets.findByOwnerId(one.getId()).orElseThrow().getAvailableBalance();

        ConflictException suspended = assertThrows(ConflictException.class,
                () -> games.reviewWinClaim(submitted.id(), new BingoUserPrincipal(admin),
                        new WinClaimReviewRequest("Approval blocked while crediting is suspended"), true));
        assertEquals("PRIZE_CREDIT_SUSPENDED", suspended.getCode());
        assertEquals(WinClaimStatus.PENDING_REVIEW, claims.findById(submitted.id()).orElseThrow().getStatus());
        assertTrue(prizes.findByWinClaimId(submitted.id()).isEmpty());
        assertEquals(balanceBefore, wallets.findByOwnerId(one.getId()).orElseThrow().getAvailableBalance());

        jdbc.update("update prize_settlement_control set enabled = true where id = 1");
        WinClaimResponse approved = games.reviewWinClaim(submitted.id(), new BingoUserPrincipal(admin),
                new WinClaimReviewRequest("Credit enabled; approve the verified claim"), true);
        PrizeEntitlement settled = prizes.findByWinClaimId(submitted.id()).orElseThrow();
        assertEquals(WinClaimStatus.APPROVED, approved.status());
        assertEquals(PrizeEntitlementStatus.SETTLED, settled.getStatus());
        assertEquals(balanceBefore.add(settled.getPrizeAmount()),
                wallets.findByOwnerId(one.getId()).orElseThrow().getAvailableBalance());
        assertEquals(1, transactions.findByReferenceTypeAndReferenceIdOrderByCreatedAtAscIdAsc(
                "BINGO_PRIZE", settled.getId()).size());
        assertEquals(1, jdbc.queryForObject("""
                select count(*) from financial_ledger_journals
                where source_type = 'PRIZE_ENTITLEMENT' and source_id = ? and event_type = 'PRIZE_WALLET_CREDIT'
                """, Integer.class, settled.getId().toString()));
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void historicalPendingCreditRecoveryIsAuditedAndIdempotentAfterReconciliation() {
        PrizeEntitlement legacyEntitlement = createLegacyPendingEntitlement(admin);
        Wallet walletBefore = wallets.findByOwnerId(one.getId()).orElseThrow();
        BigDecimal balanceBefore = walletBefore.getAvailableBalance();
        BigDecimal promotionalBefore = walletBefore.getPromotionalBalance();
        PrizeCreditRecoveryRequest request = new PrizeCreditRecoveryRequest("Reconciled legacy entitlement");
        String recoveryKey = "legacy-recovery-" + UUID.randomUUID();
        var recovered = games.recoverHistoricalPrizeCredit(legacyEntitlement.getId(),
                new BingoUserPrincipal(settler), request, recoveryKey);
        var replay = games.recoverHistoricalPrizeCredit(legacyEntitlement.getId(),
                new BingoUserPrincipal(settler), request, recoveryKey);
        games.recoverHistoricalPrizeCredit(legacyEntitlement.getId(),
                new BingoUserPrincipal(settler), request, "legacy-recovery-retry-" + UUID.randomUUID());
        games.recoverHistoricalPrizeCredit(legacyEntitlement.getId(),
                new BingoUserPrincipal(admin), request, "legacy-recovery-reviewer-" + UUID.randomUUID());
        User thirdAdmin = user(StaffRoleTemplate.SYSTEM_ADMIN);
        games.recoverHistoricalPrizeCredit(legacyEntitlement.getId(),
                new BingoUserPrincipal(thirdAdmin), request, "legacy-recovery-third-" + UUID.randomUUID());

        PrizeEntitlement settled = prizes.findById(legacyEntitlement.getId()).orElseThrow();
        WinClaim reviewedClaim = claims.findById(settled.getWinClaim().getId()).orElseThrow();
        Wallet walletAfter = wallets.findByOwnerId(one.getId()).orElseThrow();
        var payoutJournal = jdbc.queryForMap("""
                select id, actor_user_id, operation_id, posting_reference, currency
                from financial_ledger_journals
                where source_type = 'PRIZE_ENTITLEMENT' and source_id = ? and event_type = 'PRIZE_WALLET_CREDIT'
                """, settled.getId().toString());
        var liabilityJournal = jdbc.queryForMap("""
                select id, actor_user_id, operation_id, posting_reference, currency
                from financial_ledger_journals
                where source_type = 'PRIZE_ENTITLEMENT' and source_id = ?
                    and event_type = 'PRIZE_ENTITLEMENT_CREATED'
                """, settled.getId().toString());
        var payoutTotals = jdbc.queryForObject("""
                select sum(debit_amount), sum(credit_amount)
                from financial_ledger_journal_lines where journal_id = ?
                """, (result, row) -> List.of(result.getBigDecimal(1), result.getBigDecimal(2)),
                ((Number) payoutJournal.get("id")).longValue());
        var liabilityTotals = jdbc.queryForObject("""
                select sum(debit_amount), sum(credit_amount)
                from financial_ledger_journal_lines where journal_id = ?
                """, (result, row) -> List.of(result.getBigDecimal(1), result.getBigDecimal(2)),
                ((Number) liabilityJournal.get("id")).longValue());
        List<Map<String, Object>> recoveryAudits = jdbc.queryForList("""
                select actor_user_id, metadata_json from audit_log_entries
                where action = 'RECOVER_HISTORICAL_PRIZE_CREDIT' and target_id = ?
                order by id
                """, settled.getId());

        assertEquals(PrizeEntitlementStatus.SETTLED, settled.getStatus());
        assertEquals(WinClaimStatus.APPROVED, reviewedClaim.getStatus());
        assertEquals(admin.getId(), reviewedClaim.getReviewedBy().getId());
        assertEquals(admin.getId(), ((Number) liabilityJournal.get("actor_user_id")).longValue());
        assertEquals(settled.getOperationId(), liabilityJournal.get("operation_id"));
        assertEquals("PRIZE-ENTITLEMENT-" + settled.getId(), liabilityJournal.get("posting_reference"));
        assertEquals(settled.getCurrency(), liabilityJournal.get("currency"));
        assertEquals(0, liabilityTotals.get(0).compareTo(liabilityTotals.get(1)));
        assertEquals(0, liabilityTotals.get(0).compareTo(settled.getPrizeAmount()));
        assertEquals(settler.getId(), settled.getSettledBy().getId());
        assertEquals(settler.getId(), ((Number) payoutJournal.get("actor_user_id")).longValue());
        assertEquals(settled.getOperationId(), payoutJournal.get("operation_id"));
        assertEquals("PRIZE-SETTLEMENT-" + settled.getId(), payoutJournal.get("posting_reference"));
        assertEquals(settled.getCurrency(), payoutJournal.get("currency"));
        assertEquals(0, payoutTotals.get(0).compareTo(payoutTotals.get(1)));
        assertEquals(0, payoutTotals.get(0).compareTo(settled.getPrizeAmount()));
        assertEquals(balanceBefore.add(settled.getPrizeAmount()), walletAfter.getAvailableBalance());
        assertEquals(promotionalBefore, walletAfter.getPromotionalBalance());
        assertEquals(1, transactions.findByReferenceTypeAndReferenceIdOrderByCreatedAtAscIdAsc(
                "BINGO_PRIZE", settled.getId()).size());
        var walletCredit = transactions.findByReferenceTypeAndReferenceIdOrderByCreatedAtAscIdAsc(
                "BINGO_PRIZE", settled.getId()).getFirst();
        assertEquals(settled.getOperationId(), walletCredit.getOperationId());
        assertEquals(settled.getCurrency(), walletCredit.getCurrency());
        assertEquals(0, walletCredit.getAmount().compareTo(settled.getPrizeAmount()));
        assertEquals(0, walletCredit.getPromotionalBalanceBefore().compareTo(promotionalBefore));
        assertEquals(0, walletCredit.getPromotionalBalanceAfter().compareTo(promotionalBefore));
        assertEquals(4, jdbc.queryForObject("""
                select count(*) from audit_log_entries
                where action = 'RECOVER_HISTORICAL_PRIZE_CREDIT' and target_id = ?
                """, Integer.class, settled.getId()));
        assertEquals(4, recoveryAudits.size());
        assertEquals(settler.getId(), ((Number) recoveryAudits.get(0).get("actor_user_id")).longValue());
        assertEquals(admin.getId(), ((Number) recoveryAudits.get(2).get("actor_user_id")).longValue());
        assertEquals(thirdAdmin.getId(), ((Number) recoveryAudits.get(3).get("actor_user_id")).longValue());
        assertTrue(recoveryAudits.get(0).get("metadata_json").toString().contains("\"claimReviewerId\":" + admin.getId()));
        assertTrue(recoveryAudits.get(0).get("metadata_json").toString().contains("\"settlementActorId\":" + settler.getId()));
        assertTrue(recoveryAudits.get(0).get("metadata_json").toString().contains("\"recoveryAdminId\":" + settler.getId()));
        assertFalse(settlementReconciliation.inspect(session).exceptions()
                .containsKey("MISMATCHED_PRIZE_JOURNAL_ACTOR"));
        assertEquals(recovered.body().id(), replay.body().id());
        assertEquals(1, notificationCount("WIN_CLAIM_APPROVED", one.getId()));
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void normalApprovalByOneAdminCreditsImmediatelyAndAnotherAdminReconcilesWithoutAnotherCredit() {
        Long ticketId = buy(one);
        state(GameSessionState.STARTED);
        calls(75);
        WinClaimResponse submitted = claim(ticketId, one);
        BigDecimal balanceBeforeApproval = wallets.findByOwnerId(one.getId()).orElseThrow().getAvailableBalance();

        approve(submitted.id());

        PrizeEntitlement entitlement = prizes.findByWinClaimId(submitted.id()).orElseThrow();
        BigDecimal balanceAfterApproval = wallets.findByOwnerId(one.getId()).orElseThrow().getAvailableBalance();
        games.recoverHistoricalPrizeCredit(entitlement.getId(), new BingoUserPrincipal(settler),
                new PrizeCreditRecoveryRequest("Verify completed historical payout"),
                "completed-payout-" + UUID.randomUUID());

        PrizeEntitlement reconciled = prizes.findById(entitlement.getId()).orElseThrow();
        assertEquals(PrizeEntitlementStatus.SETTLED, reconciled.getStatus());
        assertEquals(admin.getId(), jdbc.queryForObject(
                "select reviewed_by_user_id from bingo_win_claims where id = ?",
                Long.class, submitted.id()));
        assertEquals(admin.getId(), reconciled.getSettledBy().getId());
        assertEquals(balanceBeforeApproval.add(reconciled.getPrizeAmount()), balanceAfterApproval);
        assertEquals(balanceAfterApproval, wallets.findByOwnerId(one.getId()).orElseThrow().getAvailableBalance());
        assertEquals(1, transactions.findByReferenceTypeAndReferenceIdOrderByCreatedAtAscIdAsc(
                "BINGO_PRIZE", entitlement.getId()).size());
        assertEquals(admin.getId(), jdbc.queryForObject("""
                select actor_user_id from financial_ledger_journals
                where source_type = 'PRIZE_ENTITLEMENT' and source_id = ? and event_type = 'PRIZE_WALLET_CREDIT'
                """, Long.class, entitlement.getId().toString()));
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void recoveryBlocksWalletCreditWhenItsJournalIsMissing() {
        PrizeEntitlement entitlement = createLegacyPendingEntitlement(admin);
        recordLegacyWalletCredit(entitlement);
        BigDecimal balanceAfterLegacyCredit = wallets.findByOwnerId(one.getId()).orElseThrow().getAvailableBalance();

        ConflictException conflict = assertThrows(ConflictException.class, () -> recover(entitlement, settler));

        assertEquals("PRIZE_CREDIT_RECONCILIATION_REQUIRED", conflict.getCode());
        assertEquals(balanceAfterLegacyCredit, wallets.findByOwnerId(one.getId()).orElseThrow().getAvailableBalance());
        assertEquals(1, transactions.findByReferenceTypeAndReferenceIdOrderByCreatedAtAscIdAsc(
                "BINGO_PRIZE", entitlement.getId()).size());
        assertEquals(0, payoutJournalCount(entitlement));
        assertEquals(PrizeEntitlementStatus.PENDING, prizes.findById(entitlement.getId()).orElseThrow().getStatus());
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void recoveryBlocksWalletCreditJournalWhenItsWalletTransactionIsMissing() {
        PrizeEntitlement entitlement = createLegacyPendingEntitlement(admin);
        postLegacyWalletCreditJournal(entitlement, settler, entitlement.getPrizeAmount(),
                entitlement.getCurrency(), entitlement.getOperationId());
        BigDecimal balanceBefore = wallets.findByOwnerId(one.getId()).orElseThrow().getAvailableBalance();

        ConflictException conflict = assertThrows(ConflictException.class, () -> recover(entitlement, settler));

        assertEquals("PRIZE_CREDIT_RECONCILIATION_REQUIRED", conflict.getCode());
        assertEquals(balanceBefore, wallets.findByOwnerId(one.getId()).orElseThrow().getAvailableBalance());
        assertEquals(0, transactions.findByReferenceTypeAndReferenceIdOrderByCreatedAtAscIdAsc(
                "BINGO_PRIZE", entitlement.getId()).size());
        assertEquals(1, payoutJournalCount(entitlement));
        assertEquals(PrizeEntitlementStatus.PENDING, prizes.findById(entitlement.getId()).orElseThrow().getStatus());
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void recoveryUsesRecordedPayoutActorWhenLegacyEntitlementHasNoSettlementActor() {
        PrizeEntitlement entitlement = createLegacyPendingEntitlement(admin);
        recordLegacyWalletCredit(entitlement);
        postLegacyWalletCreditJournal(entitlement, settler, entitlement.getPrizeAmount(),
                entitlement.getCurrency(), entitlement.getOperationId());
        User recoveryAdmin = user(StaffRoleTemplate.SYSTEM_ADMIN);
        BigDecimal creditedBalance = wallets.findByOwnerId(one.getId()).orElseThrow().getAvailableBalance();

        recover(entitlement, recoveryAdmin);

        PrizeEntitlement reconciled = prizes.findById(entitlement.getId()).orElseThrow();
        assertEquals(PrizeEntitlementStatus.SETTLED, reconciled.getStatus());
        assertEquals(settler.getId(), reconciled.getSettledBy().getId());
        assertEquals(creditedBalance, wallets.findByOwnerId(one.getId()).orElseThrow().getAvailableBalance());
        assertEquals(1, transactions.findByReferenceTypeAndReferenceIdOrderByCreatedAtAscIdAsc(
                "BINGO_PRIZE", entitlement.getId()).size());
        assertEquals(1, payoutJournalCount(entitlement));
        assertEquals(recoveryAdmin.getId(), jdbc.queryForObject("""
                select actor_user_id from audit_log_entries
                where action = 'RECOVER_HISTORICAL_PRIZE_CREDIT' and target_id = ?
                order by id desc limit 1
                """, Long.class, entitlement.getId()));
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void recoveryBlocksWhenPersistedSettlementActorConflictsWithPayoutJournal() {
        PrizeEntitlement entitlement = createLegacyPendingEntitlement(admin);
        recordLegacyWalletCredit(entitlement);
        postLegacyWalletCreditJournal(entitlement, settler, entitlement.getPrizeAmount(),
                entitlement.getCurrency(), entitlement.getOperationId());
        User conflictingSettlementActor = user(StaffRoleTemplate.SYSTEM_ADMIN);
        jdbc.update("update bingo_prize_entitlements set settled_by_user_id = ? where id = ?",
                conflictingSettlementActor.getId(), entitlement.getId());

        ConflictException conflict = assertThrows(ConflictException.class,
                () -> recover(entitlement, settler));

        assertEquals("PRIZE_CREDIT_RECONCILIATION_REQUIRED", conflict.getCode());
        assertEquals(conflictingSettlementActor.getId(), jdbc.queryForObject(
                "select settled_by_user_id from bingo_prize_entitlements where id = ?",
                Long.class, entitlement.getId()));
        assertEquals(settler.getId(), jdbc.queryForObject("""
                select actor_user_id from financial_ledger_journals
                where source_type = 'PRIZE_ENTITLEMENT' and source_id = ? and event_type = 'PRIZE_WALLET_CREDIT'
                """, Long.class, entitlement.getId().toString()));
        assertEquals(1, transactions.findByReferenceTypeAndReferenceIdOrderByCreatedAtAscIdAsc(
                "BINGO_PRIZE", entitlement.getId()).size());
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void recoveryBlocksMismatchedPayoutAmountAndCurrency() {
        PrizeEntitlement amountMismatch = createLegacyPendingEntitlement(admin);
        postLegacyWalletCreditJournal(amountMismatch, settler,
                amountMismatch.getPrizeAmount().add(new BigDecimal("1.00")),
                amountMismatch.getCurrency(), amountMismatch.getOperationId());
        ConflictException amountConflict = assertThrows(ConflictException.class,
                () -> recover(amountMismatch, settler));
        assertEquals("PRIZE_CREDIT_RECONCILIATION_REQUIRED", amountConflict.getCode());
        assertEquals(0, transactions.findByReferenceTypeAndReferenceIdOrderByCreatedAtAscIdAsc(
                "BINGO_PRIZE", amountMismatch.getId()).size());

        usePatterns(List.of(BingoPatternType.LINE));
        PrizeEntitlement currencyMismatch = createLegacyPendingEntitlement(admin);
        postLegacyWalletCreditJournal(currencyMismatch, settler, currencyMismatch.getPrizeAmount(),
                "USD", currencyMismatch.getOperationId());
        ConflictException currencyConflict = assertThrows(ConflictException.class,
                () -> recover(currencyMismatch, settler));
        assertEquals("PRIZE_CREDIT_RECONCILIATION_REQUIRED", currencyConflict.getCode());
        assertEquals(0, transactions.findByReferenceTypeAndReferenceIdOrderByCreatedAtAscIdAsc(
                "BINGO_PRIZE", currencyMismatch.getId()).size());
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void recoveryRollbackDoesNotPersistWalletOrEntitlementChangesWhenJournalPostingFails() {
        PrizeEntitlement entitlement = createLegacyPendingEntitlement(admin);
        BigDecimal balanceBefore = wallets.findByOwnerId(one.getId()).orElseThrow().getAvailableBalance();
        boolean accountWasActive = Boolean.TRUE.equals(jdbc.queryForObject(
                "select active from financial_ledger_accounts where account_code = 'PRIZE_PAYABLE'",
                Boolean.class));
        jdbc.update("update financial_ledger_accounts set active = false where account_code = 'PRIZE_PAYABLE'");
        try {
            assertThrows(ConflictException.class, () -> recover(entitlement, settler));
        } finally {
            jdbc.update("update financial_ledger_accounts set active = ? where account_code = 'PRIZE_PAYABLE'",
                    accountWasActive);
        }

        assertEquals(balanceBefore, wallets.findByOwnerId(one.getId()).orElseThrow().getAvailableBalance());
        assertEquals(0, transactions.findByReferenceTypeAndReferenceIdOrderByCreatedAtAscIdAsc(
                "BINGO_PRIZE", entitlement.getId()).size());
        PrizeEntitlement unchanged = prizes.findById(entitlement.getId()).orElseThrow();
        assertEquals(PrizeEntitlementStatus.PENDING, unchanged.getStatus());
        assertNull(unchanged.getSettledBy());
        assertNull(unchanged.getSettledAt());
        assertEquals(0, payoutJournalCount(entitlement));
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void concurrentRecoveryByDifferentAdminsCreatesOneWalletCreditAndUsesTheRecordedActor() throws Exception {
        PrizeEntitlement entitlement = createLegacyPendingEntitlement(admin);
        BigDecimal balanceBefore = wallets.findByOwnerId(one.getId()).orElseThrow().getAvailableBalance();
        User thirdAdmin = user(StaffRoleTemplate.SYSTEM_ADMIN);
        var ready = new CountDownLatch(2);
        var start = new CountDownLatch(1);
        try (var executor = Executors.newFixedThreadPool(2)) {
            var first = executor.submit(() -> {
                recoverAfterBarrier(entitlement, settler, ready, start);
                return null;
            });
            var second = executor.submit(() -> {
                recoverAfterBarrier(entitlement, thirdAdmin, ready, start);
                return null;
            });
            assertTrue(ready.await(10, TimeUnit.SECONDS));
            start.countDown();
            first.get(30, TimeUnit.SECONDS);
            second.get(30, TimeUnit.SECONDS);
        } finally {
            start.countDown();
        }

        PrizeEntitlement settled = prizes.findById(entitlement.getId()).orElseThrow();
        assertEquals(PrizeEntitlementStatus.SETTLED, settled.getStatus());
        assertEquals(balanceBefore.add(settled.getPrizeAmount()),
                wallets.findByOwnerId(one.getId()).orElseThrow().getAvailableBalance());
        assertEquals(1, transactions.findByReferenceTypeAndReferenceIdOrderByCreatedAtAscIdAsc(
                "BINGO_PRIZE", entitlement.getId()).size());
        assertEquals(1, payoutJournalCount(entitlement));
        assertNotNull(settled.getSettledBy());
        assertEquals(settled.getSettledBy().getId(), jdbc.queryForObject("""
                select actor_user_id from financial_ledger_journals
                where source_type = 'PRIZE_ENTITLEMENT' and source_id = ? and event_type = 'PRIZE_WALLET_CREDIT'
                """, Long.class, entitlement.getId().toString()));
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void settlementReconciliationReportFlagsSettlementActorMismatchWithoutChangingJournal() {
        PrizeEntitlement entitlement = createLegacyPendingEntitlement(admin);
        recordLegacyWalletCredit(entitlement);
        postLegacyWalletCreditJournal(entitlement, settler, entitlement.getPrizeAmount(),
                entitlement.getCurrency(), entitlement.getOperationId());
        jdbc.update("""
                update bingo_prize_entitlements
                set status = 'SETTLED', settlement_path = 'PLAYER_WALLET',
                    settled_by_user_id = ?, settled_at = UTC_TIMESTAMP(6)
                where id = ?
                """, admin.getId(), entitlement.getId());
        Long journalActorBefore = jdbc.queryForObject("""
                select actor_user_id from financial_ledger_journals
                where source_type = 'PRIZE_ENTITLEMENT' and source_id = ? and event_type = 'PRIZE_WALLET_CREDIT'
                """, Long.class, entitlement.getId().toString());

        var report = settlementReconciliation.inspect(session);

        assertTrue(report.exceptions().getOrDefault("MISMATCHED_PRIZE_JOURNAL_ACTOR", 0L) > 0);
        assertEquals(journalActorBefore, jdbc.queryForObject("""
                select actor_user_id from financial_ledger_journals
                where source_type = 'PRIZE_ENTITLEMENT' and source_id = ? and event_type = 'PRIZE_WALLET_CREDIT'
                """, Long.class, entitlement.getId().toString()));
    }

    private PrizeEntitlement createLegacyPendingEntitlement(User reviewer) {
        Long ticketId = buy(one);
        state(GameSessionState.STARTED);
        calls(5);
        WinClaimResponse generated = claim(ticketId, one);
        WinClaim legacyClaim = claims.findById(generated.id()).orElseThrow();
        legacyClaim.setStatus(WinClaimStatus.APPROVED);
        legacyClaim.setReviewedBy(reviewer);
        legacyClaim.setReviewedAt(Instant.now());
        legacyClaim.setReviewNote("Legacy approved claim");
        claims.saveAndFlush(legacyClaim);

        PrizeEntitlement entitlement = new PrizeEntitlement();
        entitlement.setWinClaim(legacyClaim);
        entitlement.setSession(legacyClaim.getSession());
        entitlement.setTicket(legacyClaim.getTicket());
        entitlement.setClaimant(one);
        entitlement.setPrizeType(BingoPatternType.LINE);
        entitlement.setSettlementPath(PrizeSettlementPath.PLAYER_WALLET);
        entitlement.setStatus(PrizeEntitlementStatus.PENDING);
        entitlement.setPrizeAmount(generated.prizeAmount());
        entitlement.setCurrency(generated.prizeCurrency());
        entitlement.setOperationId(UUID.randomUUID().toString());
        entitlement.setSettlementNote("Legacy approved claim");
        prizes.saveAndFlush(entitlement);
        legacyClaim.setEntitlement(entitlement);
        claims.saveAndFlush(legacyClaim);
        transactionTemplate.executeWithoutResult(status -> financialLedgerService.post(new FinancialLedgerPosting(
                "PRIZE_ENTITLEMENT", entitlement.getId().toString(), "PRIZE_ENTITLEMENT_CREATED",
                entitlement.getOperationId(), "PRIZE-ENTITLEMENT-" + entitlement.getId(),
                entitlement.getCurrency(), "Eligible bingo prize entitlement created", false,
                reviewer.getId(), null, Instant.now(),
                List.of(
                        FinancialLedgerLine.debit("PRIZE_EXPENSE", null, entitlement.getPrizeAmount()),
                        FinancialLedgerLine.credit("PRIZE_PAYABLE", null, entitlement.getPrizeAmount())))));
        return entitlement;
    }

    private void postLegacyWalletCreditJournal(
            PrizeEntitlement entitlement, User settlementActor, BigDecimal amount, String currency, String operationId) {
        transactionTemplate.executeWithoutResult(status -> financialLedgerService.post(new FinancialLedgerPosting(
                "PRIZE_ENTITLEMENT", entitlement.getId().toString(), "PRIZE_WALLET_CREDIT",
                operationId, "PRIZE-SETTLEMENT-" + entitlement.getId(), currency,
                "Approved bingo prize credited to player wallet", false,
                settlementActor.getId(), null, Instant.now(),
                List.of(
                        FinancialLedgerLine.debit("PRIZE_PAYABLE", null, amount),
                        FinancialLedgerLine.credit("PLAYER_WALLET_LIABILITY",
                                entitlement.getClaimant().getId(), amount)))));
    }

    private void recordLegacyWalletCredit(PrizeEntitlement entitlement) {
        Wallet wallet = wallets.findByOwnerId(one.getId()).orElseThrow();
        BigDecimal transferableBefore = wallet.getAvailableBalance();
        BigDecimal transferableAfter = transferableBefore.add(entitlement.getPrizeAmount());
        BigDecimal promotional = wallet.getPromotionalBalance();
        wallet.setAvailableBalance(transferableAfter);
        wallets.saveAndFlush(wallet);
        transactions.saveAndFlush(WalletTransaction.create(
                wallet, entitlement.getOperationId(), WalletTransactionType.PRIZE_CREDIT,
                entitlement.getPrizeAmount(), transferableBefore, transferableAfter,
                promotional, promotional, entitlement.getCurrency(),
                "BINGO_PRIZE", entitlement.getId(), "Historical test credit", null, Instant.now()));
    }

    private com.bakaroo.bingo.backend.common.idempotency.IdempotentResult<PrizeEntitlementResponse> recover(
            PrizeEntitlement entitlement, User recoveryAdmin) {
        return games.recoverHistoricalPrizeCredit(
                entitlement.getId(), new BingoUserPrincipal(recoveryAdmin),
                new PrizeCreditRecoveryRequest("Historical actor reconciliation"),
                "historical-recovery-" + UUID.randomUUID());
    }

    private void recoverAfterBarrier(
            PrizeEntitlement entitlement, User recoveryAdmin, CountDownLatch ready, CountDownLatch start)
            throws InterruptedException {
        ready.countDown();
        if (!start.await(10, TimeUnit.SECONDS)) {
            throw new IllegalStateException("Concurrent prize recovery start was not released");
        }
        recover(entitlement, recoveryAdmin);
    }

    private int payoutJournalCount(PrizeEntitlement entitlement) {
        return jdbc.queryForObject("""
                select count(*) from financial_ledger_journals
                where source_type = 'PRIZE_ENTITLEMENT' and source_id = ? and event_type = 'PRIZE_WALLET_CREDIT'
                """, Integer.class, entitlement.getId().toString());
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    @org.springframework.security.test.context.support.WithMockUser(roles = "ADMIN")
    void finalSettlementIsBlockedAndAuditedWhenItsSessionJournalIsUnbalanced() {
        Long ticket = buy(one);
        state(GameSessionState.STARTED);
        calls(75);
        approve(claim(ticket, one).id());
        state(GameSessionState.CLOSED);
        GameSession game = sessions.findById(session).orElseThrow();
        game.setEndedAt(Instant.now().minusSeconds(86_401));
        sessions.saveAndFlush(game);
        jdbc.update("""
                delete from financial_ledger_journal_lines
                where journal_id in (
                    select id from financial_ledger_journals
                    where source_type = 'BINGO_TICKET' and source_id = ? and event_type = 'TICKET_SALE'
                )
                """, ticket.toString());

        ConflictException failure = assertThrows(ConflictException.class,
                () -> games.updateSessionStateForAdmin(new BingoUserPrincipal(admin), session,
                        new GameSessionStateUpdateRequest(GameSessionState.SETTLED), UUID.randomUUID().toString()));

        assertEquals("SESSION_FINANCIAL_RECONCILIATION_REQUIRED", failure.getCode());
        assertEquals(GameSessionState.CLOSED, sessions.findById(session).orElseThrow().getState());
        assertEquals(1, jdbc.queryForObject("""
                select count(*) from audit_log_entries
                where action = 'SESSION_SETTLEMENT_BLOCKED_RECONCILIATION' and target_id = ?
                """, Integer.class, session));
    }

    @Test void sessionCannotBeCancelledAfterFirstDrawOrReceiveRefund() {
        Long ticket = buy(one); state(GameSessionState.STARTED); calls(1);
        BigDecimal before = wallets.findByOwnerId(one.getId()).orElseThrow().getAvailableBalance();
        assertEquals("SESSION_ALREADY_DRAWN", assertThrows(ConflictException.class,
                () -> state(GameSessionState.CANCELLED)).getCode());
        assertEquals(GameSessionState.STARTED, sessions.findById(session).orElseThrow().getState());
        assertEquals(before, wallets.findByOwnerId(one.getId()).orElseThrow().getAvailableBalance());
        assertTrue(transactions.findByReferenceTypeAndReferenceIdOrderByCreatedAtAscIdAsc("CANCELLED_TICKET", ticket).isEmpty());
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void cancellationRollbackRevertsWalletAndRefundEntryTogether() {
        Long ticket = buy(one);
        BigDecimal cashBefore = wallets.findByOwnerId(one.getId()).orElseThrow().getAvailableBalance();
        new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            games.updateSessionState(session, new GameSessionStateUpdateRequest(GameSessionState.CANCELLED));
            status.setRollbackOnly();
        });

        assertEquals(GameSessionState.OPEN, sessions.findById(session).orElseThrow().getState());
        assertEquals(cashBefore, wallets.findByOwnerId(one.getId()).orElseThrow().getAvailableBalance());
        assertTrue(transactions.findByReferenceTypeAndReferenceIdOrderByCreatedAtAscIdAsc(
                "CANCELLED_TICKET", ticket).isEmpty());
        assertEquals(0, notificationCount("TICKET_REFUNDED", one.getId()));
    }

    @Test void sessionOverridesMustMatchPatternsAndLateSalesAreRejected() {
        assertThrows(BadRequestException.class, () -> games.createSession(room, request(List.of(), List.of())));
        assertThrows(BadRequestException.class, () -> games.createSession(room, request(List.of(BingoPatternType.FULL_HOUSE), null)));
        buy(one); state(GameSessionState.STARTED);
        assertThrows(ConflictException.class, () -> buy(two));
    }
    private String grid(int offset) throws Exception {
        List<List<Integer>> rows = new ArrayList<>();
        for (int row = 0; row < 5; row++) {
            List<Integer> values = new ArrayList<>();
            for (int column = 0; column < 5; column++) values.add(row == 2 && column == 2 ? 0 : offset + row + 15 * column);
            rows.add(values);
        }
        return json.writeValueAsString(rows);
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void automaticClaimsAreLimitedToTheEarliestPatternWinners() throws Exception {
        Long first = buy(one), later = buy(two);
        Ticket a = tickets.findById(first).orElseThrow(), b = tickets.findById(later).orElseThrow();
        a.setGridJson(grid(1)); b.setGridJson(grid(6)); tickets.saveAndFlush(a); tickets.saveAndFlush(b);
        state(GameSessionState.STARTED); calls(5);
        assertTrue(claim(first, one).serverValidationPassed());
        assertEquals(1, claims.countBySessionId(session));
        assertTrue(claims.findBySessionIdOrderByCreatedAtDesc(session).stream()
                .noneMatch(existing -> existing.getTicket().getId().equals(later)));
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void automaticSweepDoesNotCreateAnotherClaimAfterThePrizeWasAwarded() throws Exception {
        Long ticket = buy(one); Ticket card = tickets.findById(ticket).orElseThrow(); card.setGridJson(grid(1)); tickets.saveAndFlush(card);
        state(GameSessionState.STARTED); calls(5); approve(claim(ticket, one).id());
        DrawEvent next = new DrawEvent(); next.setSession(sessions.findById(session).orElseThrow()); next.setSequenceNo(6);
        next.setNumberDrawn(6); next.setOperationId(UUID.randomUUID().toString()); next.setDrawnAt(Instant.now()); draws.saveAndFlush(next);
        assertEquals(0, games.submitAutomaticWinClaimsForSweep());
        assertEquals(1, claims.countBySessionId(session));
        assertTrue(prizes.findByWinClaimId(
                claims.findBySessionIdOrderByCreatedAtDesc(session).getFirst().getId()).isPresent());
    }

    @Test @org.springframework.security.test.context.support.WithMockUser(roles = "ADMIN")
    void promotionalTicketFundingDoesNotBlockStartAndFundingSummaryIsPreserved() {
        authenticateAs(admin);
        Wallet wallet = wallets.findByOwnerId(one.getId()).orElseThrow();
        wallet.setAvailableBalance(BigDecimal.ZERO.setScale(2));
        wallet.setPromotionalBalance(new BigDecimal("100.00"));
        wallets.saveAndFlush(wallet);
        buy(one);
        GameSession game = sessions.findById(session).orElseThrow();
        assertEquals(1000, game.getMinimumHouseMarginBps());
        var promotionalFunding = games.getSession(session).funding();
        assertEquals(new BigDecimal("100.00"), promotionalFunding.ticketSalesRevenue());
        assertTrue(promotionalFunding.funded());
        game.setMinimumHouseMarginBps(9000); game.setSessionCostReserve(new BigDecimal("10.01")); sessions.saveAndFlush(game);
        assertFalse(games.getSession(session).funding().funded());
        state(GameSessionState.STARTED);
        assertEquals(GameSessionState.STARTED, sessions.findById(session).orElseThrow().getState());
        assertEquals(new BigDecimal("90.00"), games.getSession(session).funding().requiredHouseRetention());
    }

    @Test void ticketPurchaseCannotDebitAWalletInAnotherCurrency() {
        Long otherRoom = games.createRoom(new BingoRoomRequest("Currency " + UUID.randomUUID(), "Fixture", new BigDecimal("100.00"),
                "USD", "Africa/Addis_Ababa", "0 0 * * * *", 10, 10, true, true, true,
                List.of(BingoPatternType.LINE), List.of(new BingoPrizeConfigRequest(BingoPatternType.LINE,
                new BigDecimal("10.00"), PrizeSettlementPath.PLAYER_WALLET)), null)).id();
        session = games.createSession(otherRoom, request(null, null)).id();
        assertEquals("CURRENCY_MISMATCH", assertThrows(ConflictException.class, () -> buy(one)).getCode());
        assertEquals(new BigDecimal("1000.00"), wallets.findByOwnerId(one.getId()).orElseThrow().getAvailableBalance());
        assertEquals(0, tickets.countBySessionId(session));
    }

    private int notificationCount(String eventType, Long playerId) {
        Integer count = jdbc.queryForObject("""
                select count(*) from notification_events e
                join notifications n on n.event_id=e.id
                join notification_recipients r on r.notification_id=n.id
                where e.event_type=? and r.user_id=?
                """, Integer.class, eventType, playerId);
        return count == null ? 0 : count;
    }

}
