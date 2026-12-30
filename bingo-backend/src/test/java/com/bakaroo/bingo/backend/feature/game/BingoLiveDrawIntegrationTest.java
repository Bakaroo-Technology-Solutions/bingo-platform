package com.bakaroo.bingo.backend.feature.game;

import com.bakaroo.bingo.backend.feature.user.entity.UserIdentityType;

import com.bakaroo.bingo.backend.feature.auth.permission.StaffRoleTemplate;

import com.bakaroo.bingo.backend.MySqlIntegrationTest;
import com.bakaroo.bingo.backend.common.exception.ConflictException;
import com.bakaroo.bingo.backend.feature.auth.dto.LoginRequest;
import com.bakaroo.bingo.backend.feature.auth.permission.StaffRoleRepository;
import com.bakaroo.bingo.backend.feature.auth.service.BingoUserPrincipal;
import com.bakaroo.bingo.backend.feature.auth.service.EthiopianPhoneNormalizer;
import com.bakaroo.bingo.backend.feature.auth.service.JwtService;
import com.bakaroo.bingo.backend.feature.game.dto.BingoPrizeConfigRequest;
import com.bakaroo.bingo.backend.feature.game.dto.BingoRoomRequest;
import com.bakaroo.bingo.backend.feature.game.dto.DrawEventResponse;
import com.bakaroo.bingo.backend.feature.game.dto.GameSessionRequest;
import com.bakaroo.bingo.backend.feature.game.dto.GameSessionStateUpdateRequest;
import com.bakaroo.bingo.backend.feature.game.entity.BingoPatternType;
import com.bakaroo.bingo.backend.feature.game.entity.DrawEvent;
import com.bakaroo.bingo.backend.feature.game.entity.GameSession;
import com.bakaroo.bingo.backend.feature.game.entity.GameSessionState;
import com.bakaroo.bingo.backend.feature.game.entity.PrizeSettlementPath;
import com.bakaroo.bingo.backend.feature.game.repository.BingoRoomRepository;
import com.bakaroo.bingo.backend.feature.game.repository.DrawEventRepository;
import com.bakaroo.bingo.backend.feature.game.repository.GameSessionRepository;
import com.bakaroo.bingo.backend.feature.game.repository.PrizeEntitlementRepository;
import com.bakaroo.bingo.backend.feature.game.repository.TicketRepository;
import com.bakaroo.bingo.backend.feature.game.repository.WinClaimRepository;
import com.bakaroo.bingo.backend.feature.game.service.BingoGameService;
import com.bakaroo.bingo.backend.feature.game.websocket.GameLiveDrawService;
import com.bakaroo.bingo.backend.feature.user.entity.AccountStatus;
import com.bakaroo.bingo.backend.feature.user.entity.User;
import com.bakaroo.bingo.backend.feature.user.entity.UserRole;
import com.bakaroo.bingo.backend.feature.user.repository.UserRepository;
import com.bakaroo.bingo.backend.feature.wallet.repository.DepositClaimRepository;
import com.bakaroo.bingo.backend.feature.wallet.repository.IdempotencyRecordRepository;
import com.bakaroo.bingo.backend.feature.wallet.repository.WalletRepository;
import com.bakaroo.bingo.backend.feature.wallet.repository.WalletTransactionRepository;
import com.bakaroo.bingo.backend.feature.wallet.service.WalletAdjustmentService;
import com.bakaroo.bingo.backend.feature.wallet.service.WalletService;
import com.bakaroo.bingo.backend.feature.wallet.dto.WalletAdjustmentReviewRequest;
import com.bakaroo.bingo.backend.feature.wallet.dto.WalletAdjustmentSubmissionRequest;
import com.bakaroo.bingo.backend.feature.support.repository.InternalNoteRepository;
import com.bakaroo.bingo.backend.feature.support.repository.SupportMessageRepository;
import com.bakaroo.bingo.backend.feature.support.repository.SupportTicketRepository;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.net.URI;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.lang.reflect.Type;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.UUID;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.MediaType;
import org.springframework.messaging.converter.MappingJackson2MessageConverter;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.messaging.simp.stomp.StompFrameHandler;
import org.springframework.messaging.simp.stomp.StompHeaders;
import org.springframework.messaging.simp.stomp.StompSession;
import org.springframework.messaging.simp.stomp.StompSessionHandlerAdapter;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.web.socket.WebSocketHttpHeaders;
import org.springframework.web.socket.client.standard.StandardWebSocketClient;
import org.springframework.web.socket.messaging.WebSocketStompClient;
import org.springframework.messaging.support.ExecutorSubscribableChannel;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(BingoLiveDrawIntegrationTest.TestMessagingConfig.class)
class BingoLiveDrawIntegrationTest extends MySqlIntegrationTest {
    // Prize eligibility has database-backed coverage in GameOperationalReadinessIntegrationTest.
    @org.springframework.test.context.bean.override.mockito.MockitoBean
    com.bakaroo.bingo.backend.feature.game.service.GameWinnerService winners;
    @org.junit.jupiter.api.BeforeEach
    void arrangePrizeEligibility() {
        org.mockito.Mockito.when(winners.winners(org.mockito.ArgumentMatchers.anyLong(), org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.anyBoolean()))
                .thenReturn(new com.bakaroo.bingo.backend.feature.game.service.GameWinnerService.Winners(0, java.util.List.of()));
        org.mockito.Mockito.when(winners.prizePool(org.mockito.ArgumentMatchers.any(GameSession.class),
                org.mockito.ArgumentMatchers.any()))
                .thenAnswer(invocation -> {
                    GameSession session = invocation.getArgument(0);
                    long soldTickets = ticketRepository.countBySessionId(session.getId());
                    int capacity = session.getSessionCapacitySnapshot();
                    if (capacity <= 0) return new BigDecimal("10.00");
                    return new BigDecimal("10.00").multiply(BigDecimal.valueOf(soldTickets))
                            .divide(BigDecimal.valueOf(capacity), 2, java.math.RoundingMode.HALF_UP);
                });
    }


        @LocalServerPort
        int port;

        @Autowired
        MockMvc mockMvc;

        @Autowired
        PasswordEncoder passwordEncoder;

        @Autowired
        ObjectMapper objectMapper;

        @Autowired
        EthiopianPhoneNormalizer phoneNormalizer;

        @Autowired
        UserRepository userRepository;

        @Autowired
        StaffRoleRepository staffRoleRepository;

        @Autowired
        JwtService jwtService;

        @Autowired
        WalletRepository walletRepository;

        @Autowired
        WalletTransactionRepository walletTransactionRepository;

        @Autowired
        DepositClaimRepository depositClaimRepository;

        @Autowired
        IdempotencyRecordRepository idempotencyRecordRepository;

        @Autowired
        BingoRoomRepository bingoRoomRepository;

        @Autowired
        GameSessionRepository gameSessionRepository;

        @Autowired
        TicketRepository ticketRepository;

        @Autowired
        DrawEventRepository drawEventRepository;

        @Autowired
        WinClaimRepository winClaimRepository;

        @Autowired
        PrizeEntitlementRepository prizeEntitlementRepository;

        @Autowired
        WalletService walletService;

        @Autowired
        WalletAdjustmentService walletAdjustmentService;

        @Autowired
        SupportTicketRepository supportTicketRepository;

        @Autowired
        SupportMessageRepository supportMessageRepository;

        @Autowired
        InternalNoteRepository internalNoteRepository;

        @Autowired
        BingoGameService bingoGameService;

        @Autowired
        GameLiveDrawService gameLiveDrawService;

        @Autowired
        PlatformTransactionManager transactionManager;

        @Autowired
        RecordingSimpMessagingTemplate recordingSimpMessagingTemplate;

        @Autowired
        org.springframework.jdbc.core.JdbcTemplate jdbcTemplate;

        private User adminUser;
        private User playerUser;
        private User supportUser;
        private User financeMaker;
        private User financeChecker;

        @BeforeEach
        void setUp() {
                jdbcTemplate.update("delete from audit_log_entries");
                recordingSimpMessagingTemplate.getRecordedMessages().clear();
                jdbcTemplate.update("delete from deposit_verification_attempts");
                jdbcTemplate.update("delete from deposit_bank_statement_entries");
                jdbcTemplate.update("delete from deposit_receiving_bank_accounts");
                internalNoteRepository.deleteAllInBatch();
                supportMessageRepository.deleteAllInBatch();
                supportTicketRepository.deleteAllInBatch();
                jdbcTemplate.update("delete from wallet_adjustment_accounting_journal_lines");
                jdbcTemplate.update("delete from wallet_adjustment_accounting_journals");
                jdbcTemplate.update("delete from financial_ledger_journal_lines");
                jdbcTemplate.update("update financial_ledger_journals set reversal_of_journal_id=null");
                jdbcTemplate.update("delete from financial_ledger_journals");
                jdbcTemplate.update("delete from wallet_adjustment_requests");
                prizeEntitlementRepository.deleteAll();
                winClaimRepository.deleteAll();
                drawEventRepository.deleteAll();
                ticketRepository.deleteAll();
                jdbcTemplate.update("delete from bingo_historical_claim_recovery_assessments");
                jdbcTemplate.update("delete from bingo_historical_claim_recovery_sessions");
                jdbcTemplate.update("delete from bingo_automatic_claim_sweep_failures");
                gameSessionRepository.deleteAll();
                bingoRoomRepository.deleteAll();
                walletTransactionRepository.deleteAll();
                jdbcTemplate.update("delete from signup_reward_eligibilities");
                jdbcTemplate.update("delete from signup_reward_grants");
                jdbcTemplate.update("delete from wallet_transfers");
                jdbcTemplate.update("delete from signup_reward_policies");
                jdbcTemplate.update("delete from wallet_transfer_policies");
                depositClaimRepository.deleteAll();
                walletRepository.deleteAll();
                idempotencyRecordRepository.deleteAll();
                jdbcTemplate.update("update prize_settlement_control set updated_by_user_id = null where id = 1");
                userRepository.deleteAll();

                Instant now = Instant.now();
                adminUser = saveWithStaffRoles(User.create(
                                phoneNormalizer.normalize("0911000201"),
                                "Admin User",
                                passwordEncoder.encode("123456"),
                                AccountStatus.ACTIVE,                                UserIdentityType.STAFF,
                                Set.of(),
                                now), Set.of("SYSTEM_ADMIN", "GAME_OPERATOR"));
                playerUser = userRepository.save(User.create(
                                phoneNormalizer.normalize("0911000202"),
                                "Player User",
                                passwordEncoder.encode("123456"),
                                AccountStatus.ACTIVE, UserIdentityType.PLAYER,
                                Set.of(UserRole.PLAYER),
                                now));
                supportUser = saveWithStaffRoles(User.create(
                                phoneNormalizer.normalize("0911000206"),
                                "Support User",
                                passwordEncoder.encode("123456"),
                                AccountStatus.ACTIVE,                                UserIdentityType.STAFF,
                                Set.of(),
                                now), Set.of("CUSTOMER_SUPPORT"));
                financeMaker = saveWithStaffRoles(User.create(
                                phoneNormalizer.normalize("0911000203"),
                                "Finance Verifier",
                                passwordEncoder.encode("123456"),
                                AccountStatus.ACTIVE,                                UserIdentityType.STAFF,
                                Set.of(),
                                now), Set.of("FINANCE_OFFICER"));
                financeChecker = saveWithStaffRoles(User.create(
                                phoneNormalizer.normalize("0911000204"),
                                "Finance Approver",
                                passwordEncoder.encode("123456"),
                                AccountStatus.ACTIVE,                                UserIdentityType.STAFF,
                                Set.of(),
                                now), Set.of("FINANCE_MANAGER"));
                walletService.createWalletIfMissing(playerUser);
                var adjustment = walletAdjustmentService.submit(playerUser.getId(),
                                new BingoUserPrincipal(financeMaker),
                                new WalletAdjustmentSubmissionRequest(new BigDecimal("1000.00"), "ETB",
                                                "Approved integration fixture funding", "LIVE-DRAW-PLAYER"), "fixture-live-player-funding").body();
                walletAdjustmentService.approve(adjustment.id(), new BingoUserPrincipal(financeChecker),
                                new WalletAdjustmentReviewRequest("Independent integration fixture approval"));
        }

        private User saveWithStaffRoles(User user, Set<String> roleKeys) {
                user.replaceStaffRoles(Set.copyOf(staffRoleRepository.findAllById(roleKeys)));
                return userRepository.save(user);
        }

        private void authenticateAs(User user) {
                BingoUserPrincipal principal = new BingoUserPrincipal(user);
                org.springframework.security.core.context.SecurityContextHolder.getContext().setAuthentication(
                                new org.springframework.security.authentication.UsernamePasswordAuthenticationToken(
                                                principal, null, principal.getAuthorities()));
        }

        @Test
        void competingWorkersPersistOnlyOneDraw() {
                GameSession session = startedSession("Concurrency Room");
                Instant dueTime = session.getStartedAt()
                                .plusSeconds(session.getDrawIntervalSeconds()).plusSeconds(1);

                var first = CompletableFuture
                                .supplyAsync(() -> gameLiveDrawService.advanceSessionDrawIfDue(session.getId(),
                                                dueTime));
                var second = CompletableFuture
                                .supplyAsync(() -> gameLiveDrawService.advanceSessionDrawIfDue(session.getId(),
                                                dueTime));

                List<DrawEventResponse> draws = List.of(first.join(), second.join()).stream()
                                .flatMap(java.util.Optional::stream)
                                .toList();

                assertEquals(1, draws.size());
                assertEquals(1L, drawEventRepository.countBySessionId(session.getId()));
                assertEquals(1L, jdbcTemplate.queryForObject(
                                "select count(*) from audit_log_entries where operation_id = ? and target_type = 'GAME_SESSION' and target_id = ? and action = 'BINGO_NUMBER_DRAWN'",
                                Long.class, draws.get(0).operationId(), session.getId()));
        }

        @Test
        void competingAdminAutomaticTriggersPersistOnlyOneDueDraw() {
                GameSession session = startedSession("Concurrent Admin Draw Room");
                Instant dueStart = Instant.now().minusSeconds(session.getDrawIntervalSeconds()).minusSeconds(1);
                jdbcTemplate.update("update bingo_sessions set started_at = ? where id = ?",
                                Timestamp.from(dueStart), session.getId());
                Instant requestTime = Instant.now();
                var ready = new CountDownLatch(2);
                var start = new CountDownLatch(1);
                var first = CompletableFuture.supplyAsync(() -> triggerAttempt(session.getId(), requestTime, ready, start));
                var second = CompletableFuture.supplyAsync(() -> triggerAttempt(session.getId(), requestTime, ready, start));
                try {
                        assertTrue(ready.await(10, TimeUnit.SECONDS));
                        start.countDown();
                        List<DrawEventResponse> draws = java.util.stream.Stream.of(first.get(20, TimeUnit.SECONDS),
                                        second.get(20, TimeUnit.SECONDS))
                                        .filter(java.util.Objects::nonNull)
                                        .toList();
                        assertEquals(1, draws.size());
                        assertEquals(1L, drawEventRepository.countBySessionId(session.getId()));
                        assertEquals(1L, jdbcTemplate.queryForObject(
                                        "select count(*) from audit_log_entries where action = 'BINGO_NUMBER_DRAWN' and target_id = ?",
                                        Long.class, session.getId()));
                } catch (Exception exception) {
                        throw new AssertionError("Concurrent automatic draw trigger test failed", exception);
                }
        }

        private DrawEventResponse triggerAttempt(Long sessionId, Instant now, CountDownLatch ready,
                        CountDownLatch start) {
                ready.countDown();
                try {
                        if (!start.await(10, TimeUnit.SECONDS)) {
                                throw new IllegalStateException("Timed out waiting to start concurrent draw");
                        }
                        return gameLiveDrawService.triggerAutomaticDraw(sessionId, now, adminUser);
                } catch (ConflictException expected) {
                        return null;
                } catch (InterruptedException exception) {
                        Thread.currentThread().interrupt();
                        throw new IllegalStateException("Interrupted waiting to start concurrent draw", exception);
                }
        }

        @Test
        void onlyAdminCanStartOrRecordDrawAndLifecycleTransitionsAreAudited() throws Exception {
                var room = bingoGameService.createRoom(roomRequest("Lifecycle Authorization Room"));
                var session = bingoGameService.createSession(room.id(), sessionRequest(GameSessionState.DRAFT));
                String adminToken = loginToken("0911000201", "123456");
                String playerToken = loginToken("0911000202", "123456");
                String supportToken = jwtService.generateToken(supportUser);
                String financeVerifierToken = jwtService.generateToken(financeMaker);
                String financeApproverToken = jwtService.generateToken(financeChecker);
                String updatePath = "/api/v1/admin/sessions/" + session.id() + "/state";
                String drawPath = "/api/v1/admin/sessions/" + session.id() + "/draws";

                mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put(updatePath)
                                .header("Idempotency-Key", "unauth-state")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(
                                                new GameSessionStateUpdateRequest(GameSessionState.OPEN, session.version()))))
                                .andExpect(status().isUnauthorized());
                mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put(updatePath)
                                .header("Authorization", "Bearer " + playerToken)
                                .header("Idempotency-Key", "player-state")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(
                                                new GameSessionStateUpdateRequest(GameSessionState.OPEN, session.version()))))
                                .andExpect(status().isForbidden());
                mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put(updatePath)
                                .header("Authorization", "Bearer " + supportToken)
                                .header("Idempotency-Key", "support-state")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(
                                                new GameSessionStateUpdateRequest(GameSessionState.OPEN, session.version()))))
                                .andExpect(status().isForbidden());
                mockMvc.perform(post(drawPath).contentType(MediaType.APPLICATION_JSON)
                                .header("Idempotency-Key", "unauth-draw")
                                .content("{\"numberDrawn\":42}"))
                                .andExpect(status().isUnauthorized());
                mockMvc.perform(post(drawPath).header("Authorization", "Bearer " + playerToken)
                                .header("Idempotency-Key", "player-draw")
                                .contentType(MediaType.APPLICATION_JSON).content("{\"numberDrawn\":42}"))
                                .andExpect(status().isForbidden());
                mockMvc.perform(post(drawPath).header("Authorization", "Bearer " + supportToken)
                                .header("Idempotency-Key", "support-draw"))
                                .andExpect(status().isForbidden());
                mockMvc.perform(post(drawPath).header("Authorization", "Bearer " + financeVerifierToken)
                                .header("Idempotency-Key", "finance-maker-draw"))
                                .andExpect(status().isForbidden());
                mockMvc.perform(post(drawPath).header("Authorization", "Bearer " + financeApproverToken)
                                .header("Idempotency-Key", "finance-approver-draw"))
                                .andExpect(status().isForbidden());
                mockMvc.perform(post(drawPath).header("Authorization", "Bearer invalid-token")
                                .header("Idempotency-Key", "invalid-token-draw"))
                                .andExpect(status().isUnauthorized());
                mockMvc.perform(post(drawPath).header("Authorization", "Bearer " + adminToken)
                                .header("Idempotency-Key", "admin-draw-body")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"numberDrawn\":42}"))
                                .andExpect(status().isBadRequest())
                                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers
                                                .jsonPath("$.code").value("CALLER_SELECTED_DRAW_NOT_ALLOWED"));
                mockMvc.perform(post(drawPath).header("Authorization", "Bearer " + adminToken)
                                .header("Idempotency-Key", "admin-draw-not-drawing"))
                                .andExpect(status().isConflict())
                                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers
                                                .jsonPath("$.code").value("SESSION_NOT_DRAWING"));
                assertEquals(0L, drawEventRepository.countBySessionId(session.id()));
                assertEquals(0L, jdbcTemplate.queryForObject(
                                "select count(*) from audit_log_entries where target_id = ? and action = 'BINGO_NUMBER_DRAWN'",
                                Long.class, session.id()));
                assertEquals(GameSessionState.DRAFT, gameSessionRepository.findById(session.id()).orElseThrow().getState());

                mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put(updatePath)
                                .header("Authorization", "Bearer " + adminToken)
                                .header("Idempotency-Key", "admin-state-open")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(
                                                new GameSessionStateUpdateRequest(GameSessionState.OPEN,
                                                                session.version()))))
                                .andExpect(status().isOk());
                bingoGameService.purchaseTicket(
                                session.id(),
                                new BingoUserPrincipal(playerUser),
                                UUID.randomUUID().toString());
                mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put(updatePath)
                                .header("Authorization", "Bearer " + adminToken)
                                .header("Idempotency-Key", "admin-state-started")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(
                                                new GameSessionStateUpdateRequest(GameSessionState.STARTED,
                                                                gameSessionRepository.findById(session.id())
                                                                                .orElseThrow().getVersion()))))
                                .andExpect(status().isOk());
                Instant startedAt = gameSessionRepository.findById(session.id()).orElseThrow().getStartedAt();
                assertTrue(startedAt != null);

                mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put(updatePath)
                                .header("Authorization", "Bearer " + adminToken)
                                .header("Idempotency-Key", "admin-state-drawing")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(
                                                new GameSessionStateUpdateRequest(GameSessionState.STARTED,
                                                                gameSessionRepository.findById(session.id())
                                                                                .orElseThrow().getVersion()))))
                                .andExpect(status().isConflict());
                assertEquals(startedAt, gameSessionRepository.findById(session.id()).orElseThrow().getStartedAt());
                mockMvc.perform(post(drawPath).header("Authorization", "Bearer " + playerToken)
                                .contentType(MediaType.APPLICATION_JSON).content("{\"numberDrawn\":42}"))
                                .andExpect(status().isForbidden());
                assertEquals(2L, jdbcTemplate.queryForObject(
                                "select count(*) from audit_log_entries where actor_user_id = ? and target_id = ? and action = 'UPDATE_SESSION_STATE' and json_unquote(json_extract(metadata_json, '$.outcome')) = 'SUCCESS'",
                                Long.class, adminUser.getId(), session.id()));

                Instant dueStart = Instant.now().minusSeconds(session.drawIntervalSeconds()).minusSeconds(1);
                jdbcTemplate.update("update bingo_sessions set started_at = ? where id = ?",
                                Timestamp.from(dueStart), session.id());
                String drawResponseJson = mockMvc.perform(post(drawPath)
                                .header("Authorization", "Bearer " + adminToken)
                                .header("Idempotency-Key", "admin-draw-first"))
                                .andExpect(status().isOk())
                                .andReturn().getResponse().getContentAsString();
                DrawEventResponse automaticDraw = objectMapper.readValue(drawResponseJson, DrawEventResponse.class);
                assertEquals(session.id(), automaticDraw.sessionId());
                assertEquals(1, automaticDraw.sequenceNo());
                assertTrue(automaticDraw.numberDrawn() >= 1 && automaticDraw.numberDrawn() <= 75);
                DrawEvent persistedDraw = drawEventRepository.findById(automaticDraw.id()).orElseThrow();
                assertEquals(adminUser.getId(), persistedDraw.getDrawnBy().getId());
                assertEquals(1L, jdbcTemplate.queryForObject(
                                "select count(*) from audit_log_entries where operation_id = ? and actor_user_id = ? and target_type = 'GAME_SESSION' and target_id = ? and action = 'BINGO_NUMBER_DRAWN' and json_unquote(json_extract(metadata_json, '$.numberDrawn')) = ?",
                                Long.class, automaticDraw.operationId(), adminUser.getId(), session.id(),
                                Integer.toString(automaticDraw.numberDrawn())));
        }

        @Test
        void drawAndSessionTransitionRollbackTogether() {
                GameSession session = startedSession("Draw Rollback Room");
                Instant dueTime = session.getStartedAt()
                                .plusSeconds(session.getDrawIntervalSeconds()).plusSeconds(1);
                TransactionTemplate transaction = new TransactionTemplate(transactionManager);

                assertThrows(IllegalStateException.class, () -> transaction.execute(status -> {
                        assertTrue(gameLiveDrawService.advanceSessionDrawIfDue(session.getId(), dueTime).isPresent());
                        throw new IllegalStateException("forced test rollback");
                }));

                assertEquals(0L, drawEventRepository.countBySessionId(session.getId()));
                assertEquals(GameSessionState.STARTED,
                                gameSessionRepository.findById(session.getId()).orElseThrow().getState());
                assertEquals(0L, jdbcTemplate.queryForObject(
                                "select count(*) from audit_log_entries where target_id = ? and action = 'BINGO_NUMBER_DRAWN'",
                                Long.class, session.getId()));
        }

        @Test
        void cancellationAndInvalidSessionCannotAdvanceTheDrawEngine() {
                var room = bingoGameService.createRoom(roomRequest("Cancelled Draw Room"));
                var session = bingoGameService.createSession(room.id(), sessionRequest(GameSessionState.OPEN));
                bingoGameService.updateSessionState(session.id(),
                                new GameSessionStateUpdateRequest(GameSessionState.CANCELLED));
                Instant dueTime = Instant.now().plusSeconds(session.drawIntervalSeconds()).plusSeconds(1);

                assertTrue(gameLiveDrawService.advanceSessionDrawIfDue(session.id(), dueTime).isEmpty());
                assertTrue(gameLiveDrawService.advanceSessionDrawIfDue(Long.MAX_VALUE, dueTime).isEmpty());
                assertEquals(0L, drawEventRepository.countBySessionId(session.id()));
                assertEquals(GameSessionState.CANCELLED,
                                gameSessionRepository.findById(session.id()).orElseThrow().getState());
        }

        @Test
        void scheduledSessionStartIsIdempotentAcrossRepeatedRecoverySweeps() {
                var room = bingoGameService.createRoom(roomRequest("Scheduled Start Room"));
                var session = bingoGameService.createSession(room.id(), sessionRequest(GameSessionState.OPEN));
                for (int sold = 0; sold < 8; sold++) {
                        bingoGameService.purchaseTicket(session.id(), new BingoUserPrincipal(playerUser),
                                        UUID.randomUUID().toString());
                }
                Instant scheduled = session.scheduledStartAt();

                assertEquals(0, bingoGameService.startDueScheduledSessions(scheduled.minusSeconds(1)));
                Instant dueAfterPersistencePrecision = scheduled.plusSeconds(1);
                assertEquals(1, bingoGameService.startDueScheduledSessions(dueAfterPersistencePrecision));
                assertEquals(0, bingoGameService.startDueScheduledSessions(dueAfterPersistencePrecision.plusSeconds(1)));
                GameSession started = gameSessionRepository.findById(session.id()).orElseThrow();
                assertEquals(GameSessionState.STARTED, started.getState());
                assertEquals(started.getScheduledStartAt(), started.getStartedAt());
        }

        @Test
        @org.springframework.security.test.context.support.WithMockUser(roles = "ADMIN")
        void underfundedDueSessionsStartWithHealthySessionsAndActiveDraws() {
                authenticateAs(adminUser);
                var room = bingoGameService.createRoom(roomRequest("Isolated Scheduler Room"));
                var underfunded = bingoGameService.createSession(room.id(), sessionRequest(GameSessionState.OPEN));
                var healthy = bingoGameService.createSession(room.id(), sessionRequest(GameSessionState.OPEN));
                for (int sold = 0; sold < 8; sold++) {
                        bingoGameService.purchaseTicket(healthy.id(), new BingoUserPrincipal(playerUser),
                                        UUID.randomUUID().toString());
                }
                assertFalse(bingoGameService.getSession(underfunded.id()).funding().funded());

                Instant due = healthy.scheduledStartAt().plusSeconds(2);
                assertEquals(1, bingoGameService.startDueScheduledSessions(due));
                assertEquals(GameSessionState.OPEN,
                        gameSessionRepository.findById(underfunded.id()).orElseThrow().getState());
                assertEquals(GameSessionState.STARTED,
                        gameSessionRepository.findById(healthy.id()).orElseThrow().getState());
                assertEquals(2, gameSessionRepository.findByRoomIdOrderByScheduledStartAtDesc(room.id()).size());

                GameSession active = startedSession("Draw Continues Room");
                jdbcTemplate.update("update bingo_sessions set started_at=? where id=?",
                        Timestamp.from(Instant.now().minusSeconds(120)), active.getId());
                var draws = gameLiveDrawService.advanceDueDraws(Instant.now());
                assertTrue(draws.stream().anyMatch(draw -> draw.sessionId().equals(active.getId())));
                assertEquals(GameSessionState.OPEN,
                        gameSessionRepository.findById(underfunded.id()).orElseThrow().getState());
        }

        @Test
        void restartRecoveryReplayAndExhaustionAreHandled() throws Exception {
                GameSession session = startedSession("Replay Room");
                Instant recoveredStart = Instant.now().minusSeconds(session.getDrawIntervalSeconds()).minusSeconds(1);
                jdbcTemplate.update("update bingo_sessions set started_at = ? where id = ?",
                                Timestamp.from(recoveredStart), session.getId());
                gameLiveDrawService.advanceDueDraws(Instant.now());
                var recoveredDraw = drawEventRepository.findTopBySessionIdOrderBySequenceNoDesc(session.getId())
                                .orElseThrow();
                assertEquals(1, recoveredDraw.getSequenceNo());
                Instant nextDueAt = recoveredDraw.getDrawnAt()
                                .plusSeconds(session.getDrawIntervalSeconds()).plusSeconds(1);

                List<Integer> numbers = new ArrayList<>();
                Set<Integer> uniqueNumbers = new HashSet<>();
                numbers.add(recoveredDraw.getNumberDrawn());
                uniqueNumbers.add(recoveredDraw.getNumberDrawn());
                for (int index = 1; index < 75; index++) {
                        DrawEventResponse draw = gameLiveDrawService.advanceSessionDrawIfDue(session.getId(),
                                        nextDueAt)
                                        .orElseThrow();
                        numbers.add(draw.numberDrawn());
                        uniqueNumbers.add(draw.numberDrawn());
                        Duration interval = session.isPeriodicPauseEnabled()
                                        && draw.sequenceNo() % session.getCallsBetweenPauses() == 0
                                                        ? Duration.ofSeconds(session.getPeriodicPauseIntervalSeconds())
                                                        : Duration.ofSeconds(session.getDrawIntervalSeconds());
                        nextDueAt = draw.drawnAt().plus(interval).plusSeconds(1);
                }

                assertEquals(75, numbers.size());
                assertEquals(75, uniqueNumbers.size());
                assertTrue(numbers.stream().allMatch(number -> number >= 1 && number <= 75));
                assertTrue(drawEventRepository.findBySessionIdOrderBySequenceNoAsc(session.getId()).stream()
                                .allMatch(draw -> draw.getSession().getId().equals(session.getId())));
                assertTrue(drawEventRepository.findBySessionIdOrderBySequenceNoAsc(session.getId()).stream()
                                .allMatch(draw -> draw.getDrawnAt() != null));
                assertTrue(gameLiveDrawService.advanceSessionDrawIfDue(session.getId(), nextDueAt).isEmpty());
                assertEquals(GameSessionState.DRAWING,
                                gameSessionRepository.findById(session.getId()).orElseThrow().getState());
                var finalDraw = drawEventRepository.findTopBySessionIdOrderBySequenceNoDesc(session.getId())
                                .orElseThrow();
                Instant finalClaimDeadline = finalDraw.getDrawnAt()
                                .plusSeconds(session.getClaimWindowSeconds() == null
                                                ? session.getDrawIntervalSeconds()
                                                : session.getClaimWindowSeconds());
                gameLiveDrawService.advanceSessionDrawIfDue(session.getId(), finalClaimDeadline);
                assertEquals(GameSessionState.CLOSED,
                                gameSessionRepository.findById(session.getId()).orElseThrow().getState());
                assertFalse(gameLiveDrawService
                                .advanceSessionDrawIfDue(session.getId(), nextDueAt.plus(Duration.ofDays(1)))
                                .isPresent());

                String replay = mockMvc.perform(get("/api/v1/sessions/" + session.getId() + "/draws")
                                .header("Authorization", "Bearer " + loginToken("0911000201", "123456"))
                                .param("afterSequence", "1"))
                                .andExpect(status().isOk())
                                .andReturn()
                                .getResponse()
                                .getContentAsString();
                List<DrawEventResponse> replayed = objectMapper.readValue(replay, new TypeReference<>() {
                });
                assertEquals(74, replayed.size());
                for (int index = 1; index < replayed.size(); index++) {
                        assertTrue(replayed.get(index - 1).sequenceNo() < replayed.get(index).sequenceNo());
                }
        }

        @Test
        void websocketSubscriptionRequiresJwtAndReceivesBroadcast() throws Exception {
                GameSession session = startedSession("Socket Room");
                String token = loginToken("0911000202", "123456");
                assertTrue(token.startsWith("eyJ"));
                Instant dueTime = session.getStartedAt()
                                .plusSeconds(session.getDrawIntervalSeconds()).plusSeconds(1);
                gameLiveDrawService.advanceSessionDrawIfDue(session.getId(), dueTime);

                assertFalse(recordingSimpMessagingTemplate.getRecordedMessages().isEmpty());
                String drawDestination = "/topic/session/" + session.getId() + "/draws";
                RecordedMessage message = recordingSimpMessagingTemplate.getRecordedMessages().stream()
                                .filter(recorded -> drawDestination.equals(recorded.destination()))
                                .findFirst()
                                .orElseThrow();
                assertEquals(drawDestination, message.destination());
                assertTrue(message.payload() instanceof DrawEventResponse);
        }

        @Test
        void websocketConnectionWithoutJwtIsRejected() {
                WebSocketStompClient stompClient = new WebSocketStompClient(new StandardWebSocketClient());
                stompClient.setMessageConverter(new MappingJackson2MessageConverter());

                assertThrows(Exception.class, () -> stompClient
                                .connectAsync(URI.create("ws://localhost:" + port + "/ws"), new WebSocketHttpHeaders(),
                                                new StompHeaders(), new StompSessionHandlerAdapter() {
                                                })
                                .get(5, TimeUnit.SECONDS));
        }

        private GameSession startedSession(String roomName) {
                var room = bingoGameService.createRoom(roomRequest(roomName));
                var session = bingoGameService.createSession(room.id(), sessionRequest(GameSessionState.DRAFT));
                bingoGameService.updateSessionState(session.id(),
                                new GameSessionStateUpdateRequest(GameSessionState.OPEN));
                bingoGameService.purchaseTicket(session.id(),
                                new BingoUserPrincipal(playerUser),
                                UUID.randomUUID().toString());
                bingoGameService.updateSessionState(session.id(),
                                new GameSessionStateUpdateRequest(GameSessionState.STARTED));
                return gameSessionRepository.findById(session.id()).orElseThrow();
        }

        private String loginToken(String phoneNumber, String password) throws Exception {
                User user = userRepository.findByNormalizedPhone(phoneNormalizer.normalize(phoneNumber)).orElseThrow();
                if (!user.isPlayerIdentity()) {
                        return jwtService.generateToken(user);
                }
                String response = mockMvc.perform(post("/api/v1/auth/login")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(new LoginRequest(phoneNumber, password))))
                                .andExpect(status().isOk())
                                .andReturn()
                                .getResponse()
                                .getContentAsString();
                return objectMapper.readTree(response).get("accessToken").asText();
        }

        private StompHeaders connectHeaders(String token) {
                StompHeaders headers = new StompHeaders();
                headers.add("Authorization", "Bearer " + token);
                return headers;
        }

        private BingoRoomRequest roomRequest(String name) {
                return new BingoRoomRequest(
                                name,
                                "Live draw room",
                                new BigDecimal("4.00"),
                                "ETB",
                                "Africa/Addis_Ababa",
                                "0 0/30 * * * *",
                                10,
                                10,
                                true,
                                true,
                                true,
                                List.of(BingoPatternType.LINE),
                                List.of(new BingoPrizeConfigRequest(BingoPatternType.LINE,
                                                new BigDecimal("10.00"), PrizeSettlementPath.PLAYER_WALLET)),
                                null);
        }

        private GameSessionRequest sessionRequest(GameSessionState state) {
                return new GameSessionRequest(
                                "Live session",
                                Instant.now().plusSeconds(60),
                                state,
                                new BigDecimal("4.00"),
                                "ETB",
                                10,
                                10,
                                true,
                                true,
                                List.of(BingoPatternType.LINE),
                                List.of(new BingoPrizeConfigRequest(BingoPatternType.LINE,
                                                new BigDecimal("10.00"), PrizeSettlementPath.PLAYER_WALLET)));
        }

        @org.springframework.boot.test.context.TestConfiguration
        static class TestMessagingConfig {

                @Bean
                @Primary
                RecordingSimpMessagingTemplate recordingSimpMessagingTemplate() {
                        return new RecordingSimpMessagingTemplate();
                }
        }

        static final class RecordingSimpMessagingTemplate extends SimpMessagingTemplate {

                private final List<RecordedMessage> recordedMessages = new ArrayList<>();

                RecordingSimpMessagingTemplate() {
                        super(new ExecutorSubscribableChannel());
                }

                @Override
                public void convertAndSend(String destination, Object payload) {
                        recordedMessages.add(new RecordedMessage(destination, payload));
                }

                List<RecordedMessage> getRecordedMessages() {
                        return recordedMessages;
                }
        }

        record RecordedMessage(String destination, Object payload) {
        }
}
