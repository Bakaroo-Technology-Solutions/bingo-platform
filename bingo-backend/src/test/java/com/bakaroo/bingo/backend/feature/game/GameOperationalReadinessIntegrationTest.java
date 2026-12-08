package com.bakaroo.bingo.backend.feature.game;

import com.bakaroo.bingo.backend.MySqlIntegrationTest;
import com.bakaroo.bingo.backend.common.exception.*;
import com.bakaroo.bingo.backend.feature.auth.service.BingoUserPrincipal;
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

@SpringBootTest(properties = {"app.game.policy.payouts-enabled=true", "DEPLOY_ENVIRONMENT=prod"})
@ActiveProfiles("test")
@Transactional
class GameOperationalReadinessIntegrationTest extends MySqlIntegrationTest {
    @Autowired BingoGameService games;
    @Autowired com.bakaroo.bingo.backend.feature.game.websocket.GameLiveDrawService liveDraws;
    @Autowired GameWinnerService winners;
    @Autowired UserRepository users;
    @Autowired WalletRepository wallets;
    @Autowired WalletTransactionRepository transactions;
    @Autowired TicketRepository tickets;
    @Autowired GameSessionRepository sessions;
    @Autowired WinClaimRepository claims;
    @Autowired PrizeEntitlementRepository prizes;
    @Autowired DrawEventRepository draws;
    @Autowired PlatformTransactionManager transactionManager;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate jdbc;
    @Autowired PrizeSettlementPolicyService settlementPolicy;
    @Autowired ScheduledSessionStartPolicyService scheduledStartPolicy;
    private User admin;
    private User settler;
    private User one;
    private User two;
    private Long room;
    private Long session;

    @BeforeEach void setup() {
        admin = user(UserRole.ADMIN);
        settler = user(UserRole.ADMIN);
        one = user(UserRole.PLAYER);
        two = user(UserRole.PLAYER);
        jdbc.update("update prize_settlement_policy set enabled=true, reason='Synthetic QA fixture', changed_by_user_id=?, changed_at=now(6), resume_request_id=null, resume_requested_by_user_id=null, resume_reason=null, resume_requested_at=null where id=1", admin.getId());
        room = games.createRoom(new BingoRoomRequest("Test " + UUID.randomUUID(), "Fixture", new BigDecimal("100.00"),
                "ETB", "Africa/Addis_Ababa", "0 0 * * * *", 10, 10, true, true, true,
                List.of(BingoPatternType.LINE), List.of(new BingoPrizeConfigRequest(BingoPatternType.LINE,
                new BigDecimal("10.01"), PrizeSettlementPath.PLAYER_WALLET)), null)).id();
        session = games.createSession(room, request(null, null)).id();
    }

    private User user(UserRole role) {
        String phone = "2519" + String.format("%08d", new java.security.SecureRandom().nextInt(100000000));
        User u = users.save(User.create(phone, "Readiness " + UUID.randomUUID(), "unused", AccountStatus.ACTIVE, Set.of(role), Instant.now()));
        if (role == UserRole.PLAYER) {
            Wallet w = Wallet.create(u, "ETB"); w.setAvailableBalance(new BigDecimal("1000.00")); wallets.save(w);
        }
        return u;
    }
    private GameSessionRequest request(List<BingoPatternType> patterns, List<BingoPrizeConfigRequest> config) {
        return new GameSessionRequest("Readiness", Instant.now().plusSeconds(3600), GameSessionState.OPEN,
                null, null, null, null, true, true, patterns, config);
    }
    private Long buy(User player) { return games.purchaseTicket(session, new BingoUserPrincipal(player), UUID.randomUUID().toString()).body().ticket().id(); }
    private void state(GameSessionState state) { games.updateSessionState(session, new GameSessionStateUpdateRequest(state)); }
    private void calls(int through) {
        for (int i = 1; i <= through; i++) {
            DrawEvent event = new DrawEvent(); event.setSession(sessions.findById(session).orElseThrow());
            event.setSequenceNo(i); event.setNumberDrawn(i); event.setDrawnAt(Instant.now());
            event.setOperationId(UUID.randomUUID().toString()); draws.save(event);
        }
        draws.flush();
    }
    private WinClaimResponse claim(Long ticket, User player) {
        return games.submitWinClaim(ticket, new BingoUserPrincipal(player), new WinClaimRequest(BingoPatternType.LINE), UUID.randomUUID().toString()).body();
    }
    private void approve(Long claim) { games.reviewWinClaim(claim, new BingoUserPrincipal(admin), new WinClaimReviewRequest("Verified"), true); }
    private WinClaimResponse playerClaim(User player, Long claimId) {
        TransactionTemplate readOnly = new TransactionTemplate(transactionManager);
        readOnly.setPropagationBehavior(org.springframework.transaction.TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        readOnly.setReadOnly(true);
        return readOnly.execute(status -> games.getMyWinClaims(new BingoUserPrincipal(player),
                org.springframework.data.domain.PageRequest.of(0, 20)).getContent().stream()
                .filter(playerClaim -> playerClaim.id().equals(claimId)).findFirst().orElseThrow());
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
    void scheduledStartFailureIsIsolatedAndCutoffStillClosesTicketSales() {
        Instant due = Instant.now().minusSeconds(2);
        jdbc.update("update bingo_sessions set scheduled_start_at=? where id=?",
                java.sql.Timestamp.from(due), session);
        assertEquals(0, games.startDueScheduledSessions(due));
        assertEquals(GameSessionState.OPEN, sessions.findById(session).orElseThrow().getState());
        ConflictException cutoff = assertThrows(ConflictException.class,
                () -> games.purchaseTicket(session, new BingoUserPrincipal(one), UUID.randomUUID().toString()));
        assertEquals("SESSION_SALES_CUTOFF_REACHED", cutoff.getCode());
    }

    @Test
    void adminCanConfigureTheScheduledStartGracePeriod() {
        var current = scheduledStartPolicy.current();
        assertEquals(15, current.gracePeriodMinutes());

        var updated = scheduledStartPolicy.update(new BingoUserPrincipal(admin),
                new ScheduledSessionStartPolicyRequest(20, "Allow more time for delayed starts", current.version()),
                UUID.randomUUID().toString()).body();

        assertEquals(20, updated.gracePeriodMinutes());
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
        buy(one);
        Instant now = Instant.now();
        jdbc.update("update bingo_sessions set scheduled_start_at=? where id=?",
                java.sql.Timestamp.from(now.minusSeconds(14 * 60)), session);

        assertEquals(1, games.startDueScheduledSessions(now));
        assertEquals(GameSessionState.STARTED, sessions.findById(session).orElseThrow().getState());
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

    @Test void automaticLineOnlyGameStopsAtFirstWinningCallAndAllowsClosedClaim() throws Exception {
        Long first = buy(one), second = buy(two);
        Ticket a = tickets.findById(first).orElseThrow(), b = tickets.findById(second).orElseThrow();
        a.setGridJson(grid(1)); b.setGridJson(grid(6)); tickets.saveAndFlush(a); tickets.saveAndFlush(b);
        state(GameSessionState.STARTED);
        Instant anchor = Instant.now();
        for (int n = 1; n <= 75; n++) {
            liveDraws.advanceSessionDrawIfDue(session, anchor.plusSeconds(n * 11L));
            if (sessions.findById(session).orElseThrow().getState() == GameSessionState.CLOSED) break;
        }
        GameSession game = sessions.findById(session).orElseThrow();
        assertEquals(GameSessionState.CLOSED, game.getState());
        long count = draws.countBySessionId(session);
        assertTrue(count < 75);
        assertEquals(winners.winners(session,BingoPatternType.LINE).sequence(),count);
        assertTrue(liveDraws.advanceSessionDrawIfDue(session,anchor.plusSeconds(1000)).isEmpty());
        assertEquals(count,draws.countBySessionId(session));
        Long winner = winners.winners(session,BingoPatternType.LINE).ticketIds().getFirst();
        assertTrue(claim(winner,winner.equals(first) ? one : two).serverValidationPassed());
        assertNotNull(game.getEndedAt());
    }

    @Test void claimEligibilityIsEmptyUntilAnEarliestWinAndLosingClaimsAreRecordedForReview() throws Exception {
        long before = claims.count();
        Long first = buy(one), later = buy(two);
        Ticket a = tickets.findById(first).orElseThrow(), b = tickets.findById(later).orElseThrow();
        a.setGridJson(grid(1)); b.setGridJson(grid(6)); tickets.saveAndFlush(a); tickets.saveAndFlush(b);
        var page = org.springframework.data.domain.PageRequest.of(0, 10);
        assertTrue(games.getMyTickets(session, new BingoUserPrincipal(one), page).getContent().getFirst().eligibleClaimPatterns().isEmpty());
        state(GameSessionState.STARTED);
        assertTrue(games.getMyTickets(session, new BingoUserPrincipal(one), page).getContent().getFirst().eligibleClaimPatterns().isEmpty());
        var failedBeforeDraw = claim(first,one);
        assertFalse(failedBeforeDraw.serverValidationPassed());
        assertEquals("CLAIM_DOES_NOT_MATCH_DRAWN_NUMBERS", failedBeforeDraw.serverValidationCode());
        assertEquals(before + 1,claims.count());
        calls(5);
        assertEquals(List.of(BingoPatternType.LINE), games.getMyTickets(session, new BingoUserPrincipal(one), page).getContent().getFirst().eligibleClaimPatterns());
        assertTrue(games.getMyTickets(session, new BingoUserPrincipal(two), page).getContent().getFirst().eligibleClaimPatterns().isEmpty());
        var failedLater = claim(later,two);
        assertFalse(failedLater.serverValidationPassed());
        assertEquals("CLAIM_DOES_NOT_MATCH_DRAWN_NUMBERS", failedLater.serverValidationCode());
        assertEquals(before + 2,claims.count());
        var validated = claim(first,one);
        assertTrue(validated.serverValidationPassed());
        assertEquals(new BigDecimal("10.01"), validated.prizeAmount());
        assertEquals("ETB", validated.prizeCurrency());
        assertEquals("WAIT_FOR_REVIEW", validated.nextAction());
    }

    @Test void unfundedAndPromotionalOnlyGamesCannotStart() {
        assertEquals("SESSION_UNDERFUNDED", assertThrows(ConflictException.class, () -> state(GameSessionState.STARTED)).getCode());
        Wallet wallet = wallets.findByOwnerId(one.getId()).orElseThrow();
        wallet.setAvailableBalance(BigDecimal.ZERO);
        wallet.setPromotionalBalance(new BigDecimal("1000.00"));
        wallets.save(wallet);
        Long promotionalTicket = buy(one);
        assertNotNull(promotionalTicket);
        Wallet afterPromotionalPurchase = wallets.findByOwnerId(one.getId()).orElseThrow();
        assertEquals(BigDecimal.ZERO.setScale(2), afterPromotionalPurchase.getAvailableBalance());
        assertEquals(new BigDecimal("900.00"), afterPromotionalPurchase.getPromotionalBalance());
        assertEquals("SESSION_UNDERFUNDED", assertThrows(ConflictException.class, () -> state(GameSessionState.STARTED)).getCode());
    }

    @Test void tiesSplitFixedPoolAndWalletCreditIsExactlyOnce() throws Exception {
        Long first = buy(one), second = buy(two);
        // Identical cards ensure the same earliest-completion call without depending on randomness.
        Ticket a = tickets.findById(first).orElseThrow(), b = tickets.findById(second).orElseThrow();
        b.setGridJson(a.getGridJson()); tickets.saveAndFlush(b);
        state(GameSessionState.STARTED); calls(75);
        var page = org.springframework.data.domain.PageRequest.of(0,10);
        var displayA = games.getMyTickets(session,new BingoUserPrincipal(one),page).getContent().getFirst();
        var displayB = games.getMyTickets(session,new BingoUserPrincipal(two),page).getContent().getFirst();
        assertEquals(new BigDecimal("5.01"),displayA.winningPrizeAmounts().get(BingoPatternType.LINE));
        assertEquals(new BigDecimal("5.00"),displayB.winningPrizeAmounts().get(BingoPatternType.LINE));
        assertEquals("ETB",displayA.prizeCurrency());
        WinClaimResponse ca = claim(first, one), cb = claim(second, two);
        assertTrue(ca.serverValidationPassed()); assertTrue(cb.serverValidationPassed());
        // Review the higher ID first. It must receive the same deterministic share.
        approve(cb.id()); approve(ca.id());
        var ea = prizes.findAll().stream().filter(p -> p.getWinClaim().getId().equals(ca.id())).findFirst().orElseThrow();
        var eb = prizes.findAll().stream().filter(p -> p.getWinClaim().getId().equals(cb.id())).findFirst().orElseThrow();
        assertEquals(new BigDecimal("5.01"), ea.getPrizeAmount()); assertEquals(new BigDecimal("5.00"), eb.getPrizeAmount());
        assertEquals("TICKET_PRIZE_ALREADY_AWARDED", assertThrows(ConflictException.class, () -> claim(first, one)).getCode());
        var request = new PrizeEntitlementSettlementRequest("READY-" + ea.getId(), "Verified wallet credit");
        games.settleEntitlement(ea.getId(), new BingoUserPrincipal(settler), request);
        games.settleEntitlement(ea.getId(), new BingoUserPrincipal(settler), request);
        assertEquals("PAYOUT_ALREADY_SETTLED", assertThrows(ConflictException.class,
                () -> games.settleEntitlement(ea.getId(), new BingoUserPrincipal(settler),
                        new PrizeEntitlementSettlementRequest("OTHER-" + ea.getId(), "Different reference"))).getCode());
        assertEquals(new BigDecimal("905.01"), wallets.findByOwnerId(one.getId()).orElseThrow().getAvailableBalance());
        var prizeLedger = transactions.findByReferenceTypeAndReferenceIdOrderByCreatedAtAscIdAsc("BINGO_PRIZE", ea.getId());
        assertEquals(1, prizeLedger.size());
        assertEquals(ea.getPrizeAmount(), prizeLedger.getFirst().getAmount());
        assertEquals(ea.getPrizeAmount(), prizeLedger.getFirst().getTransferableBalanceAfter()
                .subtract(prizeLedger.getFirst().getTransferableBalanceBefore()));
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void concurrentSameReferenceSettlementsCreditTheWalletOnce() throws Exception {
        Long ticket = buy(one);
        state(GameSessionState.STARTED);
        calls(75);
        WinClaimResponse approvedClaim = claim(ticket, one);
        approve(approvedClaim.id());
        var entitlement = prizes.findByWinClaimId(approvedClaim.id()).orElseThrow();
        BigDecimal balanceBeforeSettlement = wallets.findByOwnerId(one.getId()).orElseThrow().getAvailableBalance();
        var request = new PrizeEntitlementSettlementRequest("CONCURRENT-" + entitlement.getId(), "Concurrent payout");
        var principal = new BingoUserPrincipal(settler);

        ExecutorService workers = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        try {
            Future<PrizeEntitlementResponse> first = workers.submit(() -> settleAttempt(
                    entitlement.getId(), principal, request, ready, start));
            Future<PrizeEntitlementResponse> second = workers.submit(() -> settleAttempt(
                    entitlement.getId(), principal, request, ready, start));
            assertTrue(ready.await(5, TimeUnit.SECONDS));
            start.countDown();

            var firstResult = first.get(15, TimeUnit.SECONDS);
            var secondResult = second.get(15, TimeUnit.SECONDS);
            assertEquals("SETTLED", firstResult.status().name());
            assertEquals("SETTLED", secondResult.status().name());
            assertEquals(request.settlementReference(), firstResult.settlementReference());
            assertEquals(request.settlementReference(), secondResult.settlementReference());
        } finally {
            workers.shutdownNow();
        }

        assertEquals(balanceBeforeSettlement.add(entitlement.getPrizeAmount()),
                wallets.findByOwnerId(one.getId()).orElseThrow().getAvailableBalance());
        assertEquals(1, transactions.findByReferenceTypeAndReferenceIdOrderByCreatedAtAscIdAsc(
                "BINGO_PRIZE", entitlement.getId()).size());
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void transactionRollbackRevertsPrizeAndLedgerTogether() throws Exception {
        Long ticket = buy(one);
        state(GameSessionState.STARTED);
        calls(75);
        WinClaimResponse approvedClaim = claim(ticket, one);
        approve(approvedClaim.id());
        PrizeEntitlement entitlement = prizes.findByWinClaimId(approvedClaim.id()).orElseThrow();
        BigDecimal before = wallets.findByOwnerId(one.getId()).orElseThrow().getAvailableBalance();
        new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            games.settleEntitlement(entitlement.getId(), new BingoUserPrincipal(settler),
                    new PrizeEntitlementSettlementRequest("ROLLBACK-" + entitlement.getId(), "Rollback fixture"));
            status.setRollbackOnly();
        });

        assertEquals(before, wallets.findByOwnerId(one.getId()).orElseThrow().getAvailableBalance());
        assertEquals(PrizeEntitlementStatus.PENDING,
                prizes.findById(entitlement.getId()).orElseThrow().getStatus());
        assertTrue(transactions.findByReferenceTypeAndReferenceIdOrderByCreatedAtAscIdAsc(
                "BINGO_PRIZE", entitlement.getId()).isEmpty());
    }

    private PrizeEntitlementResponse settleAttempt(Long entitlementId, BingoUserPrincipal principal,
            PrizeEntitlementSettlementRequest request, CountDownLatch ready, CountDownLatch start) throws Exception {
        ready.countDown();
        if (!start.await(5, TimeUnit.SECONDS)) {
            throw new IllegalStateException("Timed out waiting to start concurrent prize settlements");
        }
        return games.settleEntitlement(entitlementId, principal, request);
    }

    @Test
    @org.springframework.security.test.context.support.WithMockUser(roles = "ADMIN")
    void settledSessionsCannotAcceptClaimsAndEndTimeIsPreserved() {
        Long ticket = buy(one); state(GameSessionState.STARTED); calls(75); state(GameSessionState.CLOSED);
        Instant ended = Instant.now().minusSeconds(86401);
        GameSession game = sessions.findById(session).orElseThrow(); game.setEndedAt(ended); sessions.saveAndFlush(game);
        ConflictException outstanding = assertThrows(ConflictException.class, () -> state(GameSessionState.SETTLED));
        assertEquals("SESSION_HAS_UNCLAIMED_WINS", outstanding.getCode());
        assertEquals(1, games.getAdminUnclaimedWins().size());
        BigDecimal balanceBeforeDisposition = wallets.findByOwnerId(one.getId()).orElseThrow().getAvailableBalance();
        var expiryRequest = new WinClaimReviewRequest("Claim window expired; no player claim was received");
        String expiryKey = "expiry-replay-" + java.util.UUID.randomUUID();
        var expired = games.expireUnclaimedWin(ticket, BingoPatternType.LINE, new BingoUserPrincipal(admin),
                expiryRequest, expiryKey).body();
        var expiryReplay = games.expireUnclaimedWin(ticket, BingoPatternType.LINE, new BingoUserPrincipal(admin),
                expiryRequest, expiryKey).body();
        assertEquals(expired.id(), expiryReplay.id());
        var otherReviewerReplay = games.expireUnclaimedWin(ticket, BingoPatternType.LINE,
                new BingoUserPrincipal(settler), expiryRequest, "expiry-second-reviewer-" + UUID.randomUUID()).body();
        assertEquals(expired.id(), otherReviewerReplay.id());
        assertEquals(0, games.getAdminUnclaimedWins().size());
        assertEquals(1, claims.countBySessionIdAndStatus(session, WinClaimStatus.EXPIRED));
        assertEquals(PrizeEntitlementStatus.VOID,
                games.getMyPrizeEntitlements(new BingoUserPrincipal(one), org.springframework.data.domain.PageRequest.of(0, 10))
                        .getContent().getFirst().status());
        assertTrue(games.getMyPrizeEntitlements(new BingoUserPrincipal(two),
                org.springframework.data.domain.PageRequest.of(0, 10)).isEmpty());
        PrizeEntitlement voidedPrize = prizes.findByStatus(PrizeEntitlementStatus.VOID).stream()
                .filter(prize -> prize.getSession().getId().equals(session)
                        && prize.getTicket().getId().equals(ticket))
                .findFirst().orElseThrow();
        assertEquals(PrizeEntitlementStatus.VOID, voidedPrize.getStatus());
        assertEquals(balanceBeforeDisposition, wallets.findByOwnerId(one.getId()).orElseThrow().getAvailableBalance());
        assertTrue(transactions.findByReferenceTypeAndReferenceIdOrderByCreatedAtAscIdAsc(
                "BINGO_PRIZE", voidedPrize.getId()).isEmpty());
        state(GameSessionState.SETTLED);
        assertEquals(ended, sessions.findById(session).orElseThrow().getEndedAt());
        assertEquals("SESSION_NOT_CLAIMABLE", assertThrows(ConflictException.class, () -> claim(ticket, one)).getCode());
    }

    @Test
    @org.springframework.security.test.context.support.WithMockUser(roles = "ADMIN")
    void drawingWinsAreProvisionalForStaffAndVisibleToTheirPlayerUntilClosure() {
        Long ticket = buy(one);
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
        var closed = games.getAdminUnclaimedWins();
        assertEquals(1, closed.size());
        assertEquals(GameSessionState.CLOSED, closed.getFirst().sessionState());
        assertEquals(UnclaimedWinResponse.ResultStatus.ACTIONABLE, closed.getFirst().resultStatus());
        assertNotNull(closed.getFirst().claimDeadline());
        assertEquals(UnclaimedWinResponse.ResultStatus.ACTIONABLE,
                games.getPlayerUnclaimedWins(new BingoUserPrincipal(one)).getFirst().resultStatus());
    }

    @Test void failedValidationClaimRequiresAnAuditedStaffDecision() throws Exception {
        long existingEntitlements = prizes.count();
        Long ticket = buy(one);
        state(GameSessionState.STARTED);
        WinClaimResponse failed = claim(ticket, one);
        assertFalse(failed.serverValidationPassed());
        assertEquals(WinClaimStatus.FAILED_SERVER_VALIDATION, failed.status());
        var playerHistory = games.getMyWinClaims(new BingoUserPrincipal(one),
                org.springframework.data.domain.PageRequest.of(0, 10)).getContent().getFirst();
        assertEquals("CONTACT_SUPPORT", playerHistory.nextAction());

        assertEquals("SERVER_VALIDATION_FAILED", assertThrows(ConflictException.class,
                () -> games.reviewWinClaim(failed.id(), new BingoUserPrincipal(admin),
                        new WinClaimReviewRequest("Manually approved"), true)).getCode());
        var rejected = games.reviewWinClaim(failed.id(), new BingoUserPrincipal(admin),
                new WinClaimReviewRequest("Reviewed evidence; server pattern validation failed"), false);
        assertEquals(WinClaimStatus.REJECTED, rejected.status());
        assertEquals(admin.getId(), rejected.reviewedBy());
        assertEquals("Reviewed evidence; server pattern validation failed", rejected.reviewNote());
        assertEquals(existingEntitlements, prizes.count());
    }

    @Test void claimReviewerCannotSettleTheirOwnDecision() throws Exception {
        Long ticket = buy(one);
        state(GameSessionState.STARTED);
        calls(75);
        var approved = games.reviewWinClaim(claim(ticket, one).id(), new BingoUserPrincipal(admin),
                new WinClaimReviewRequest("Validated against the draw"), true);
        Long entitlementId = approved.entitlementId();
        assertEquals("CLAIM_REVIEWER_CANNOT_SETTLE", assertThrows(ConflictException.class,
                () -> games.settleEntitlement(entitlementId, new BingoUserPrincipal(admin),
                        new PrizeEntitlementSettlementRequest("SELF-SETTLE", "Must be rejected"))).getCode());
        assertEquals(PrizeEntitlementStatus.PENDING, prizes.findById(entitlementId).orElseThrow().getStatus());
        assertTrue(transactions.findByReferenceTypeAndReferenceIdOrderByCreatedAtAscIdAsc(
                "BINGO_PRIZE", entitlementId).isEmpty());
    }

    @Test void pendingClaimsBlockFinalSettlementAndClosedClaimsExpire() {
        Long ticket = buy(one); state(GameSessionState.STARTED); calls(75); claim(ticket, one); state(GameSessionState.CLOSED);
        assertEquals("CLAIM_WINDOW_OPEN", assertThrows(ConflictException.class, () -> state(GameSessionState.SETTLED)).getCode());
        GameSession game = sessions.findById(session).orElseThrow(); game.setEndedAt(Instant.now().minusSeconds(86401)); sessions.saveAndFlush(game);
        assertEquals("SESSION_HAS_UNRESOLVED_OBLIGATIONS", assertThrows(ConflictException.class, () -> state(GameSessionState.SETTLED)).getCode());
        assertEquals("CLAIM_WINDOW_EXPIRED", assertThrows(ConflictException.class, () -> claim(ticket, one)).getCode());
    }

    @Test void cancellationRefundsOriginalBucketsAndCannotBeRepeated() {
        Wallet w = wallets.findByOwnerId(one.getId()).orElseThrow(); w.setPromotionalBalance(new BigDecimal("25.00")); wallets.save(w);
        Long ticket = buy(one);
        Long secondPlayerTicket = buy(two);
        state(GameSessionState.CANCELLED);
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
        var secondPlayerRefund = transactions.findByReferenceTypeAndReferenceIdOrderByCreatedAtAscIdAsc(
                "CANCELLED_TICKET", secondPlayerTicket);
        assertEquals(1, secondPlayerRefund.size());
        assertEquals(new BigDecimal("100.00"), secondPlayerRefund.getFirst().getAmount());
        assertThrows(ConflictException.class, () -> state(GameSessionState.CANCELLED));
        assertEquals(1, transactions.findByReferenceTypeAndReferenceIdOrderByCreatedAtAscIdAsc(
                "CANCELLED_TICKET", ticket).size());
    }

    @Test void pausedPrizeSettlementDoesNotBlockAtomicUndrawnTicketRefund() {
        Long firstTicket = buy(one);
        Long secondTicket = buy(one);
        settlementPolicy.pause(new BingoUserPrincipal(admin), new PrizeSettlementPolicyRequest("QA pause"), "policy-pause-refund");
        assertFalse(settlementPolicy.isSettlementEnabled());
        state(GameSessionState.CANCELLED);
        assertEquals(new BigDecimal("1000.00"), wallets.findByOwnerId(one.getId()).orElseThrow().getAvailableBalance());
        var firstRefund = transactions.findByReferenceTypeAndReferenceIdOrderByCreatedAtAscIdAsc("CANCELLED_TICKET", firstTicket);
        var secondRefund = transactions.findByReferenceTypeAndReferenceIdOrderByCreatedAtAscIdAsc("CANCELLED_TICKET", secondTicket);
        assertEquals(1, firstRefund.size()); assertEquals(1, secondRefund.size());
        assertEquals(new BigDecimal("100.00"), firstRefund.getFirst().getAmount());
        assertEquals(new BigDecimal("100.00"), secondRefund.getFirst().getAmount());
        assertEquals(new BigDecimal("200.00"), firstRefund.getFirst().getAmount().add(secondRefund.getFirst().getAmount()));
        assertThrows(ConflictException.class, () -> state(GameSessionState.CANCELLED));
        assertEquals(1, transactions.findByReferenceTypeAndReferenceIdOrderByCreatedAtAscIdAsc("CANCELLED_TICKET", firstTicket).size());
        assertEquals(1, transactions.findByReferenceTypeAndReferenceIdOrderByCreatedAtAscIdAsc("CANCELLED_TICKET", secondTicket).size());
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

    @Test void productionResumeNeedsDifferentAdminAndNewPauseInvalidatesOutstandingRequest() {
        int previousPolicyAuditCount = jdbc.queryForObject(
                "select count(*) from audit_log_entries where target_type='PRIZE_SETTLEMENT_POLICY' and target_id=1",
                Integer.class);
        assertThrows(org.springframework.security.access.AccessDeniedException.class,
                () -> settlementPolicy.pause(new BingoUserPrincipal(one), new PrizeSettlementPolicyRequest("Not an admin"), "policy-player-attempt"));
        settlementPolicy.pause(new BingoUserPrincipal(admin), new PrizeSettlementPolicyRequest("Initial pause"), "policy-pause-init");
        var requested = settlementPolicy.resume(new BingoUserPrincipal(admin), new PrizeSettlementPolicyRequest("Resume after review"), "policy-resume-one").body();
        assertTrue(requested.resumePending());
        assertFalse(requested.settlementEnabled());
        assertEquals("PRIZE_SETTLEMENT_SELF_APPROVAL", assertThrows(ConflictException.class,
                () -> settlementPolicy.approveResume(new BingoUserPrincipal(admin), requested.resumeRequestId(),
                        new PrizeSettlementPolicyRequest("Self approval"), "policy-approve-self")).getCode());

        settlementPolicy.pause(new BingoUserPrincipal(admin), new PrizeSettlementPolicyRequest("Superseding safety pause"), "policy-pause-newer");
        assertEquals("PRIZE_SETTLEMENT_RESUME_STALE", assertThrows(ConflictException.class,
                () -> settlementPolicy.approveResume(new BingoUserPrincipal(settler), requested.resumeRequestId(),
                        new PrizeSettlementPolicyRequest("Old approval"), "policy-approve-stale")).getCode());

        var currentRequest = settlementPolicy.resume(new BingoUserPrincipal(admin), new PrizeSettlementPolicyRequest("Reviewed resume"), "policy-resume-two").body();
        var approved = settlementPolicy.approveResume(new BingoUserPrincipal(settler), currentRequest.resumeRequestId(),
                new PrizeSettlementPolicyRequest("Second Admin approved"), "policy-approve-current").body();
        assertTrue(approved.adminEnabled());
        assertTrue(approved.settlementEnabled());
        assertEquals(previousPolicyAuditCount + 5, jdbc.queryForObject(
                "select count(*) from audit_log_entries where target_type='PRIZE_SETTLEMENT_POLICY' and target_id=1",
                Integer.class));
        assertEquals(1, jdbc.queryForObject("select count(*) from audit_log_entries where action='APPROVE_PRIZE_SETTLEMENT_RESUME' and actor_user_id=? and reason='Second Admin approved' and metadata_json like '%previousEnabled%'", Integer.class, settler.getId()));
    }

    @Test void committedSettlementReplaysAfterPauseWithoutAnotherWalletCredit() throws Exception {
        Long ticket = buy(one); state(GameSessionState.STARTED); calls(75);
        WinClaimResponse submitted = claim(ticket, one); approve(submitted.id());
        PrizeEntitlement entitlement = prizes.findByWinClaimId(submitted.id()).orElseThrow();
        var request = new PrizeEntitlementSettlementRequest("REPLAY-" + entitlement.getId(), "Synthetic QA settlement");
        String key = "settle-before-pause-" + entitlement.getId();
        var original = games.settleEntitlement(entitlement.getId(), new BingoUserPrincipal(settler), request, key).body();
        settlementPolicy.pause(new BingoUserPrincipal(admin), new PrizeSettlementPolicyRequest("Pause after commit"), "policy-pause-after-credit");
        var replay = games.settleEntitlement(entitlement.getId(), new BingoUserPrincipal(settler), request, key).body();
        assertEquals(original.id(), replay.id());
        assertEquals("SETTLED", replay.status().name());
        var ledger = transactions.findByReferenceTypeAndReferenceIdOrderByCreatedAtAscIdAsc("BINGO_PRIZE", entitlement.getId());
        assertEquals(1, ledger.size());
        assertEquals(entitlement.getPrizeAmount(), ledger.getFirst().getAmount());
        assertEquals(entitlement.getPrizeAmount(), ledger.getFirst().getTransferableBalanceAfter().subtract(ledger.getFirst().getTransferableBalanceBefore()));
    }

    @Test @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void claimSubmissionRemainsAvailableWhilePrizeSettlementIsPaused() {
        Long ticket = buy(one);
        settlementPolicy.pause(new BingoUserPrincipal(admin), new PrizeSettlementPolicyRequest("Hold prize settlement"), "policy-pause-claims");
        state(GameSessionState.STARTED); calls(75);
        WinClaimResponse submitted = claim(ticket, one);
        assertTrue(submitted.serverValidationPassed());
        assertFalse(submitted.settlementEnabled());
        assertEquals(WinClaimStatus.PENDING_REVIEW, claims.findById(submitted.id()).orElseThrow().getStatus());

        var pausedPlayerClaim = playerClaim(one, submitted.id());
        assertFalse(pausedPlayerClaim.settlementEnabled());
        approve(submitted.id());
        PrizeEntitlement pending = prizes.findByWinClaimId(submitted.id()).orElseThrow();
        assertEquals(PrizeEntitlementStatus.PENDING, pending.getStatus());
        assertEquals("PRIZE_SETTLEMENT_BLOCKED", assertThrows(ConflictException.class,
                () -> games.settleEntitlement(pending.getId(), new BingoUserPrincipal(settler),
                        new PrizeEntitlementSettlementRequest("PAUSED-" + pending.getId(), "Hold while paused")))
                .getCode());

        var resumeRequest = settlementPolicy.resume(new BingoUserPrincipal(admin),
                new PrizeSettlementPolicyRequest("Resume after claim review"), "policy-resume-claims").body();
        var resumed = settlementPolicy.approveResume(new BingoUserPrincipal(settler), resumeRequest.resumeRequestId(),
                new PrizeSettlementPolicyRequest("Second Admin resumed settlement"), "policy-approve-claims").body();
        assertTrue(resumed.settlementEnabled());

        var resumedPlayerClaim = playerClaim(one, submitted.id());
        assertTrue(resumedPlayerClaim.settlementEnabled());
        var settled = games.settleEntitlement(pending.getId(), new BingoUserPrincipal(settler),
                new PrizeEntitlementSettlementRequest("RESUMED-" + pending.getId(), "Settlement resumed"));
        assertEquals(PrizeEntitlementStatus.SETTLED, settled.status());
    }

    @Test void newPrizeCreditIsBlockedWhilePolicyIsPaused() {
        Long ticket = buy(one); state(GameSessionState.STARTED); calls(75);
        WinClaimResponse submitted = claim(ticket, one); approve(submitted.id());
        PrizeEntitlement entitlement = prizes.findByWinClaimId(submitted.id()).orElseThrow();
        settlementPolicy.pause(new BingoUserPrincipal(admin), new PrizeSettlementPolicyRequest("Pause before payout"), "policy-pause-before-payout");
        BigDecimal before = wallets.findByOwnerId(one.getId()).orElseThrow().getAvailableBalance();
        assertEquals("PRIZE_SETTLEMENT_BLOCKED", assertThrows(ConflictException.class,
                () -> games.settleEntitlement(entitlement.getId(), new BingoUserPrincipal(settler),
                        new PrizeEntitlementSettlementRequest("BLOCKED-" + entitlement.getId(), "Must remain pending"))).getCode());
        assertEquals(before, wallets.findByOwnerId(one.getId()).orElseThrow().getAvailableBalance());
        assertEquals(PrizeEntitlementStatus.PENDING, prizes.findById(entitlement.getId()).orElseThrow().getStatus());
        assertTrue(transactions.findByReferenceTypeAndReferenceIdOrderByCreatedAtAscIdAsc("BINGO_PRIZE", entitlement.getId()).isEmpty());
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void concurrentPauseAndSettlementCommitOnlyAnAllowedAtomicOutcome() throws Exception {
        Long ticket = buy(one); state(GameSessionState.STARTED); calls(75);
        WinClaimResponse submitted = claim(ticket, one); approve(submitted.id());
        PrizeEntitlement entitlement = prizes.findByWinClaimId(submitted.id()).orElseThrow();
        BigDecimal before = wallets.findByOwnerId(one.getId()).orElseThrow().getAvailableBalance();
        CountDownLatch ready = new CountDownLatch(2), start = new CountDownLatch(1);
        ExecutorService workers = Executors.newFixedThreadPool(2);
        try {
            Future<Boolean> settle = workers.submit(() -> {
                ready.countDown();
                if (!start.await(5, TimeUnit.SECONDS)) throw new IllegalStateException("Timed out waiting to race policy update");
                try {
                    games.settleEntitlement(entitlement.getId(), new BingoUserPrincipal(settler),
                            new PrizeEntitlementSettlementRequest("POLICY-RACE-" + entitlement.getId(), "Race fixture"));
                    return true;
                } catch (ConflictException blocked) { return false; }
            });
            Future<?> pause = workers.submit(() -> {
                ready.countDown();
                try {
                    if (!start.await(5, TimeUnit.SECONDS)) throw new IllegalStateException("Timed out waiting to race settlement");
                    settlementPolicy.pause(new BingoUserPrincipal(admin), new PrizeSettlementPolicyRequest("Concurrent safety pause"), "policy-race-pause");
                } catch (InterruptedException exception) { Thread.currentThread().interrupt(); throw new IllegalStateException(exception); }
            });
            assertTrue(ready.await(5, TimeUnit.SECONDS)); start.countDown();
            boolean committed = settle.get(15, TimeUnit.SECONDS); pause.get(15, TimeUnit.SECONDS);
            assertFalse(settlementPolicy.isSettlementEnabled());
            var ledger = transactions.findByReferenceTypeAndReferenceIdOrderByCreatedAtAscIdAsc("BINGO_PRIZE", entitlement.getId());
            assertEquals(committed ? 1 : 0, ledger.size());
            assertEquals(before.add(committed ? entitlement.getPrizeAmount() : BigDecimal.ZERO), wallets.findByOwnerId(one.getId()).orElseThrow().getAvailableBalance());
        } finally { workers.shutdownNow(); }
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

    @Test void laterCompletionCannotClaimAnEarlierPatternsPool() throws Exception {
        Long first = buy(one), later = buy(two);
        Ticket a = tickets.findById(first).orElseThrow(), b = tickets.findById(later).orElseThrow();
        a.setGridJson(grid(1)); b.setGridJson(grid(6)); tickets.saveAndFlush(a); tickets.saveAndFlush(b);
        state(GameSessionState.STARTED); calls(75);
        assertTrue(claim(first, one).serverValidationPassed());
        long before = claims.count();
        WinClaimResponse laterClaim = claim(later, two);
        assertFalse(laterClaim.serverValidationPassed());
        assertEquals("NOT_EARLIEST_WINNER", laterClaim.serverValidationCode());
        assertEquals(before + 1, claims.count());
    }

    @Test void aNewDrawDoesNotPermitASecondAwardForTheSameTicketAndPattern() throws Exception {
        Long ticket = buy(one); Ticket card = tickets.findById(ticket).orElseThrow(); card.setGridJson(grid(1)); tickets.saveAndFlush(card);
        state(GameSessionState.STARTED); calls(5); approve(claim(ticket, one).id());
        DrawEvent next = new DrawEvent(); next.setSession(sessions.findById(session).orElseThrow()); next.setSequenceNo(6);
        next.setNumberDrawn(6); next.setOperationId(UUID.randomUUID().toString()); next.setDrawnAt(Instant.now()); draws.saveAndFlush(next);
        assertEquals("TICKET_PRIZE_ALREADY_AWARDED", assertThrows(ConflictException.class, () -> claim(ticket, one)).getCode());
    }

    @Test @org.springframework.security.test.context.support.WithMockUser(roles = "ADMIN")
    void configuredMarginAndCostReserveAreEnforcedAndSnapshotted() {
        buy(one);
        GameSession game = sessions.findById(session).orElseThrow();
        assertEquals(1000, game.getMinimumHouseMarginBps());
        game.setMinimumHouseMarginBps(9000); game.setSessionCostReserve(new BigDecimal("0.01")); sessions.saveAndFlush(game);
        assertEquals("SESSION_UNDERFUNDED", assertThrows(ConflictException.class, () -> state(GameSessionState.STARTED)).getCode());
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

}
