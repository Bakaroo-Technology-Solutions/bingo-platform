package com.bakaroo.bingo.backend.feature.game;

import com.bakaroo.bingo.backend.feature.user.entity.UserIdentityType;

import com.bakaroo.bingo.backend.feature.auth.permission.StaffRoleTemplate;

import com.bakaroo.bingo.backend.MySqlIntegrationTest;
import com.bakaroo.bingo.backend.common.exception.ConflictException;
import com.bakaroo.bingo.backend.common.exception.BadRequestException;
import com.bakaroo.bingo.backend.common.idempotency.IdempotentResult;
import com.bakaroo.bingo.backend.feature.auth.dto.LoginRequest;
import com.bakaroo.bingo.backend.feature.auth.service.BingoUserPrincipal;
import com.bakaroo.bingo.backend.feature.auth.service.EthiopianPhoneNormalizer;
import com.bakaroo.bingo.backend.feature.auth.service.JwtService;
import com.bakaroo.bingo.backend.feature.auth.permission.StaffRoleRepository;
import com.bakaroo.bingo.backend.feature.game.dto.BingoPrizeConfigRequest;
import com.bakaroo.bingo.backend.feature.game.dto.BingoRoomRequest;
import com.bakaroo.bingo.backend.feature.game.dto.GameSessionRequest;
import com.bakaroo.bingo.backend.feature.game.dto.GameSessionUpdateRequest;
import com.bakaroo.bingo.backend.feature.game.dto.GameSessionStateUpdateRequest;
import com.bakaroo.bingo.backend.feature.game.dto.TicketPurchaseResponse;
import com.bakaroo.bingo.backend.feature.game.dto.WinClaimRequest;
import com.bakaroo.bingo.backend.feature.game.dto.WinClaimReviewRequest;
import com.bakaroo.bingo.backend.feature.game.entity.BingoPatternType;
import com.bakaroo.bingo.backend.feature.game.entity.DrawEvent;
import com.bakaroo.bingo.backend.feature.game.entity.GameSessionState;
import com.bakaroo.bingo.backend.feature.game.entity.PrizeEntitlementStatus;
import com.bakaroo.bingo.backend.feature.game.entity.PrizeSettlementPath;
import com.bakaroo.bingo.backend.feature.game.entity.Ticket;
import com.bakaroo.bingo.backend.feature.game.entity.WinClaimStatus;
import com.bakaroo.bingo.backend.feature.game.repository.DrawEventRepository;
import com.bakaroo.bingo.backend.feature.game.repository.BingoRoomRepository;
import com.bakaroo.bingo.backend.feature.game.repository.GameSessionRepository;
import com.bakaroo.bingo.backend.feature.game.repository.PrizeEntitlementRepository;
import com.bakaroo.bingo.backend.feature.game.repository.TicketRepository;
import com.bakaroo.bingo.backend.feature.game.repository.WinClaimRepository;
import com.bakaroo.bingo.backend.feature.game.service.BingoGameService;
import com.bakaroo.bingo.backend.feature.user.entity.AccountStatus;
import com.bakaroo.bingo.backend.feature.user.entity.User;
import com.bakaroo.bingo.backend.feature.user.entity.UserRole;
import com.bakaroo.bingo.backend.feature.user.repository.UserRepository;
import com.bakaroo.bingo.backend.feature.wallet.entity.Wallet;
import com.bakaroo.bingo.backend.feature.wallet.entity.WalletTransaction;
import com.bakaroo.bingo.backend.feature.wallet.entity.WalletTransactionType;
import com.bakaroo.bingo.backend.feature.support.repository.InternalNoteRepository;
import com.bakaroo.bingo.backend.feature.support.repository.SupportMessageRepository;
import com.bakaroo.bingo.backend.feature.support.repository.SupportTicketRepository;
import com.bakaroo.bingo.backend.feature.wallet.repository.IdempotencyRecordRepository;
import com.bakaroo.bingo.backend.feature.wallet.repository.WalletRepository;
import com.bakaroo.bingo.backend.feature.wallet.repository.WalletTransactionRepository;
import com.bakaroo.bingo.backend.feature.wallet.service.WalletAdjustmentService;
import com.bakaroo.bingo.backend.feature.wallet.service.WalletService;
import com.bakaroo.bingo.backend.feature.wallet.dto.WalletAdjustmentReviewRequest;
import com.bakaroo.bingo.backend.feature.wallet.dto.WalletAdjustmentSubmissionRequest;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import jakarta.persistence.EntityManager;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.dao.OptimisticLockingFailureException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class BingoGameIntegrationTest extends MySqlIntegrationTest {

        @Autowired
        MockMvc mockMvc;

        @Autowired
        ObjectMapper objectMapper;

        @Autowired
        PasswordEncoder passwordEncoder;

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
        TicketRepository ticketRepository;

        @Autowired
        DrawEventRepository drawEventRepository;

        @Autowired
        WinClaimRepository winClaimRepository;

        @Autowired
        PrizeEntitlementRepository prizeEntitlementRepository;
        @Autowired
        IdempotencyRecordRepository idempotencyRecordRepository;

        @Autowired
        BingoGameService bingoGameService;

        @Autowired
        GameSessionRepository gameSessionRepository;

        @Autowired
        BingoRoomRepository bingoRoomRepository;

        @Autowired
        WalletService walletService;

        @Autowired
        WalletAdjustmentService walletAdjustmentService;

        @Autowired
        PlatformTransactionManager transactionManager;

        @Autowired
        EntityManager entityManager;

        @Autowired
        SupportTicketRepository supportTicketRepository;

        @Autowired
        SupportMessageRepository supportMessageRepository;

        @Autowired
        InternalNoteRepository internalNoteRepository;

        @Autowired
        org.springframework.jdbc.core.JdbcTemplate jdbcTemplate;

        private User adminUser;
        private User playerOne;
        private User playerTwo;
        private User financeMaker;
        private User financeChecker;

        @BeforeEach
        void setUp() {
                org.springframework.security.core.context.SecurityContextHolder.clearContext();
                jdbcTemplate.update("update prize_settlement_control set enabled = false, updated_by_user_id = null where id = 1");
                jdbcTemplate.update("delete from notification_events");
                jdbcTemplate.update("delete from audit_log_entries");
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
                walletTransactionRepository.deleteAll();
                jdbcTemplate.update("delete from signup_reward_eligibilities");
                jdbcTemplate.update("delete from signup_reward_grants");
                jdbcTemplate.update("delete from wallet_transfers");
                jdbcTemplate.update("delete from signup_reward_policies");
                jdbcTemplate.update("delete from wallet_transfer_policies");
                prizeEntitlementRepository.deleteAll();
                winClaimRepository.deleteAll();
                drawEventRepository.deleteAll();
                ticketRepository.deleteAll();
                jdbcTemplate.update("delete from bingo_historical_claim_recovery_assessments");
                jdbcTemplate.update("delete from bingo_historical_claim_recovery_sessions");
                jdbcTemplate.update("delete from bingo_automatic_claim_sweep_failures");
                gameSessionRepository.deleteAll();
                bingoRoomRepository.deleteAll();
                walletRepository.deleteAll();
                idempotencyRecordRepository.deleteAll();
                userRepository.deleteAll();

                Instant now = Instant.now();
                adminUser = User.create(
                                phoneNormalizer.normalize("0911000201"),
                                "Admin User",
                                passwordEncoder.encode("123456"),
                                AccountStatus.ACTIVE,                                UserIdentityType.STAFF,
                                Set.of(),
                                now);
                adminUser = saveWithStaffRoles(adminUser, Set.of("SYSTEM_ADMIN", "GAME_OPERATOR"));
                jdbcTemplate.update("""
                        update prize_settlement_control
                        set enabled = true, updated_by_user_id = ?, update_reason = 'Integration test fixture'
                        where id = 1
                        """, adminUser.getId());
                playerOne = userRepository.save(User.create(
                                phoneNormalizer.normalize("0911000202"),
                                "Player One",
                                passwordEncoder.encode("123456"),
                                AccountStatus.ACTIVE, UserIdentityType.PLAYER,
                                Set.of(UserRole.PLAYER),
                                now));
                playerTwo = userRepository.save(User.create(
                                phoneNormalizer.normalize("0911000203"),
                                "Player Two",
                                passwordEncoder.encode("123456"),
                                AccountStatus.ACTIVE, UserIdentityType.PLAYER,
                                Set.of(UserRole.PLAYER),
                                now));
                financeMaker = financeUser("0911000204", StaffRoleTemplate.FINANCE_OFFICER, now);
                financeChecker = financeUser("0911000205", StaffRoleTemplate.FINANCE_APPROVER, now);

                walletService.createWalletIfMissing(playerOne);
                walletService.createWalletIfMissing(playerTwo);
                fundWallet(playerOne, "GAME-PLAYER-ONE");
                fundWallet(playerTwo, "GAME-PLAYER-TWO");
        }

        private User financeUser(String phone, StaffRoleTemplate role, Instant now) {
                User user = User.create(
                                phoneNormalizer.normalize(phone),
                                "Finance " + role.name(),
                                passwordEncoder.encode("123456"),
                                AccountStatus.ACTIVE, UserIdentityType.STAFF,
                                Set.of(),
                                now);
                user.replaceStaffRoles(Set.copyOf(staffRoleRepository.findAllById(
                                Set.of(role.name()))));
                return userRepository.save(user);
        }

        private User saveWithStaffRoles(User user, Set<String> roleKeys) {
                user.replaceStaffRoles(Set.copyOf(staffRoleRepository.findAllById(roleKeys)));
                return userRepository.save(user);
        }

        private void fundWallet(User player, String reference) {
                var request = walletAdjustmentService.submit(player.getId(), new BingoUserPrincipal(financeMaker),
                                new WalletAdjustmentSubmissionRequest(new BigDecimal("1000.00"), "ETB",
                                                "Approved integration fixture funding", reference), "fixture-funding-" + reference).body();
                walletAdjustmentService.approve(request.id(), new BingoUserPrincipal(financeChecker),
                                new WalletAdjustmentReviewRequest("Independent integration fixture approval"));
        }

        @Test
        void roomAndSessionEndpointsExposeSnapshots() throws Exception {
                BingoRoomRequest roomRequest = roomRequest("Main Hall A", 1, 10, true);
                var room = bingoGameService.createRoom(roomRequest);
                var session = bingoGameService.createSession(room.id(), sessionRequest(GameSessionState.OPEN));
                String playerToken = loginToken("0911000202", "123456");

                mockMvc.perform(get("/api/v1/rooms")
                                .header("Authorization", "Bearer " + playerToken))
                                .andExpect(status().isOk())
                                .andExpect(jsonPath("$[0].name").value("Main Hall A"));

                mockMvc.perform(get("/api/v1/rooms/" + room.id())
                                .header("Authorization", "Bearer " + playerToken))
                                .andExpect(status().isOk())
                                .andExpect(jsonPath("$.sessionCapacity").value(1))
                                .andExpect(jsonPath("$.configuredPrizes").doesNotExist())
                                .andExpect(jsonPath("$.maxTicketsPerPlayer").doesNotExist());

                mockMvc.perform(get("/api/v1/rooms/" + room.id() + "/sessions")
                                .header("Authorization", "Bearer " + playerToken))
                                .andExpect(status().isOk())
                                .andExpect(jsonPath("$[0].id").value(session.id()))
                                .andExpect(jsonPath("$[0].scheduledStartAt").isNotEmpty())
                                .andExpect(jsonPath("$[0].maxTicketsPerPlayer").value(10))
                                .andExpect(jsonPath("$[0].configuredPrizes").isArray())
                                .andExpect(jsonPath("$[0].prizePercentage").value(0.0))
                                .andExpect(jsonPath("$[0].ticketSalesCloseOnSessionStart").doesNotExist());

                mockMvc.perform(get("/api/v1/sessions/" + session.id())
                                .header("Authorization", "Bearer " + playerToken))
                                .andExpect(status().isOk())
                                .andExpect(jsonPath("$.state").value("OPEN"))
                                .andExpect(jsonPath("$.ticketPrice").value(4.0))
                                .andExpect(jsonPath("$.currency").value("ETB"))
                                .andExpect(jsonPath("$.sessionCapacity").value(1))
                                .andExpect(jsonPath("$.ticketCount").value(0))
                                .andExpect(jsonPath("$.configuredPatterns[0]").value("LINE"))
                                .andExpect(jsonPath("$.configuredPrizes").isArray())
                                .andExpect(jsonPath("$.maxTicketsPerPlayer").value(10));
        }

        @Test
        void playerCanOpenOwnedCompletedSessionAfterPublicRoomIsDeactivated() throws Exception {
                var room = bingoGameService.createRoom(roomRequest("Archived Public Hall", 4, 10, true));
                var session = bingoGameService.createSession(room.id(), sessionRequest(GameSessionState.OPEN));
                bingoGameService.purchaseTicket(
                                session.id(),
                                new BingoUserPrincipal(playerOne),
                                "archived-public-session-ticket");

                var completedSession = gameSessionRepository.findById(session.id()).orElseThrow();
                completedSession.setState(GameSessionState.CLOSED);
                completedSession.setEndedAt(Instant.now());
                gameSessionRepository.saveAndFlush(completedSession);
                var inactiveRoom = bingoRoomRepository.findById(room.id()).orElseThrow();
                inactiveRoom.setActive(false);
                bingoRoomRepository.saveAndFlush(inactiveRoom);

                mockMvc.perform(get("/api/v1/sessions/" + session.id())
                                .header("Authorization", "Bearer " + loginToken("0911000202", "123456")))
                                .andExpect(status().isOk())
                                .andExpect(jsonPath("$.id").value(session.id()))
                                .andExpect(jsonPath("$.state").value("CLOSED"));
                mockMvc.perform(get("/api/v1/sessions/" + session.id())
                                .header("Authorization", "Bearer " + loginToken("0911000203", "123456")))
                                .andExpect(status().isNotFound())
                                .andExpect(jsonPath("$.code").value("SESSION_NOT_FOUND"));
        }

        @Test
        void playerDiscoveryRequiresActivePlayerAndDoesNotMutateGameOrWalletData() throws Exception {
                var room = bingoGameService.createRoom(roomRequest("Discovery Room", 8, 10, true));
                var session = bingoGameService.createSession(room.id(), sessionRequest(GameSessionState.OPEN));
                String playerToken = loginToken("0911000202", "123456");
                String adminToken = loginToken("0911000201", "123456");
                User suspendedPlayer = userRepository.save(User.create(
                                phoneNormalizer.normalize("0911000997"), "Suspended Player",
                                passwordEncoder.encode("123456"), AccountStatus.SUSPENDED, UserIdentityType.PLAYER,
                                Set.of(UserRole.PLAYER), Instant.now()));
                String suspendedToken = jwtService.generateToken(suspendedPlayer);

                long ticketsBefore = ticketRepository.count();
                long transactionsBefore = walletTransactionRepository.count();

                mockMvc.perform(get("/api/v1/rooms"))
                                .andExpect(status().isUnauthorized());
                mockMvc.perform(get("/api/v1/rooms")
                                .header("Authorization", "Bearer " + adminToken))
                                .andExpect(status().isForbidden());
                mockMvc.perform(get("/api/v1/rooms")
                                .header("Authorization", "Bearer " + suspendedToken))
                                .andExpect(status().isForbidden());
                mockMvc.perform(post("/api/v1/sessions/" + session.id() + "/tickets")
                                .header("Idempotency-Key", "anonymous-ticket"))
                                .andExpect(status().isUnauthorized());
                mockMvc.perform(post("/api/v1/sessions/" + session.id() + "/tickets")
                                .header("Authorization", "Bearer " + adminToken)
                                .header("Idempotency-Key", "admin-ticket"))
                                .andExpect(status().isForbidden());
                mockMvc.perform(get("/api/v1/sessions/" + session.id()))
                                .andExpect(status().isUnauthorized());
                mockMvc.perform(get("/api/v1/sessions/" + session.id())
                                .header("Authorization", "Bearer " + adminToken))
                                .andExpect(status().isForbidden());
                mockMvc.perform(get("/api/v1/sessions/" + session.id())
                                .header("Authorization", "Bearer " + suspendedToken))
                                .andExpect(status().isForbidden());
                mockMvc.perform(post("/api/v1/sessions/" + session.id() + "/tickets")
                                .header("Authorization", "Bearer " + suspendedToken)
                                .header("Idempotency-Key", "suspended-player-ticket")
                                .contentType(MediaType.APPLICATION_JSON))
                                .andExpect(status().isForbidden());

                mockMvc.perform(get("/api/v1/rooms")
                                .header("Authorization", "Bearer " + playerToken))
                                .andExpect(status().isOk())
                                .andExpect(jsonPath("$[0].id").value(room.id()));
                mockMvc.perform(get("/api/v1/rooms/999999")
                                .header("Authorization", "Bearer " + playerToken))
                                .andExpect(status().isNotFound())
                                .andExpect(jsonPath("$.code").value("ROOM_NOT_FOUND"))
                                .andExpect(jsonPath("$.trace").doesNotExist());
                mockMvc.perform(get("/api/v1/rooms/999999/sessions")
                                .header("Authorization", "Bearer " + playerToken))
                                .andExpect(status().isNotFound());
                mockMvc.perform(get("/api/v1/sessions/999999")
                                .header("Authorization", "Bearer " + playerToken))
                                .andExpect(status().isNotFound());
                mockMvc.perform(get("/api/v1/rooms/" + room.id() + "/sessions")
                                .header("Authorization", "Bearer " + playerToken))
                                .andExpect(status().isOk())
                                .andExpect(jsonPath("$[0].id").value(session.id()))
                                .andExpect(jsonPath("$[0].state").value("OPEN"));

                var inactiveRoom = bingoGameService.createRoom(roomRequest("Hidden Inactive Room", 2, 1, false));
                mockMvc.perform(get("/api/v1/rooms/" + inactiveRoom.id())
                                .header("Authorization", "Bearer " + playerToken))
                                .andExpect(status().isNotFound());
                mockMvc.perform(get("/api/v1/rooms/" + inactiveRoom.id() + "/sessions")
                                .header("Authorization", "Bearer " + playerToken))
                                .andExpect(status().isNotFound());

                var roomEntity = bingoRoomRepository.findById(room.id()).orElseThrow();
                roomEntity.setActive(false);
                bingoRoomRepository.saveAndFlush(roomEntity);
                mockMvc.perform(get("/api/v1/sessions/" + session.id())
                                .header("Authorization", "Bearer " + playerToken))
                                .andExpect(status().isNotFound())
                                .andExpect(jsonPath("$.code").value("SESSION_NOT_FOUND"));

                assertEquals(ticketsBefore, ticketRepository.count());
                assertEquals(transactionsBefore, walletTransactionRepository.count());
        }

        @Test
        void supportCanSearchTicketsBySessionAndPlayer() throws Exception {
                var room = bingoGameService.createRoom(roomRequest("Ticket Lookup Hall", 4, 10, true));
                var session = bingoGameService.createSession(room.id(), sessionRequest(GameSessionState.OPEN));
                var otherRoom = bingoGameService.createRoom(roomRequest("Other Ticket Lookup Hall", 4, 10, true));
                var otherSession = bingoGameService.createSession(otherRoom.id(), sessionRequest(GameSessionState.OPEN));
                bingoGameService.purchaseTicket(
                                session.id(),
                                new BingoUserPrincipal(userRepository.findById(playerOne.getId()).orElseThrow()),
                                java.util.UUID.randomUUID().toString());
                Ticket ticket = ticketRepository.findBySessionIdAndOwnerIdOrderByPurchasedAtDesc(
                                session.id(), playerOne.getId()).get(0);
                User support = User.create(
                                phoneNormalizer.normalize("0911000206"),
                                "Support User",
                                passwordEncoder.encode("123456"),
                                AccountStatus.ACTIVE,                                UserIdentityType.STAFF,
                                Set.of(),
                                Instant.now());
                support = saveWithStaffRoles(support, Set.of("CUSTOMER_SUPPORT"));
                String supportToken = jwtService.generateToken(support);
                String playerToken = loginToken("0911000202", "123456");

                mockMvc.perform(get("/api/v1/admin/support/session-tickets/sessions")
                                .param("query", String.valueOf(session.id()))
                                .header("Authorization", "Bearer " + supportToken))
                                .andExpect(status().isOk())
                                .andExpect(jsonPath("$.totalElements").value(1))
                                .andExpect(jsonPath("$.content[0].id").value(session.id()));

                mockMvc.perform(get("/api/v1/admin/support/session-tickets/sessions/" + session.id() + "/tickets")
                                .param("query", "Player One")
                                .header("Authorization", "Bearer " + supportToken))
                                .andExpect(status().isOk())
                                .andExpect(jsonPath("$.totalElements").value(1))
                                .andExpect(jsonPath("$.content[0].ticketId").value(ticket.getId()))
                                .andExpect(jsonPath("$.content[0].sessionId").value(session.id()))
                                .andExpect(jsonPath("$.content[0].playerName").value("Player One"))
                                .andExpect(jsonPath("$.content[0].publicTicketCode").value(ticket.getPublicTicketCode()));

                mockMvc.perform(get("/api/v1/admin/support/session-tickets/sessions/" + session.id() + "/tickets")
                                .param("query", "0911000202")
                                .header("Authorization", "Bearer " + supportToken))
                                .andExpect(status().isOk())
                                .andExpect(jsonPath("$.totalElements").value(1))
                                .andExpect(jsonPath("$.content[0].playerPhone").value("251911000202"));

                mockMvc.perform(get("/api/v1/admin/support/session-tickets/sessions/" + session.id() + "/tickets")
                                .param("query", ticket.getPublicTicketCode())
                                .header("Authorization", "Bearer " + supportToken))
                                .andExpect(status().isOk())
                                .andExpect(jsonPath("$.totalElements").value(1))
                                .andExpect(jsonPath("$.content[0].ticketId").value(ticket.getId()));

                mockMvc.perform(get("/api/v1/admin/support/session-tickets/sessions/" + session.id() + "/tickets")
                                .param("query", "#" + ticket.getId())
                                .header("Authorization", "Bearer " + supportToken))
                                .andExpect(status().isOk())
                                .andExpect(jsonPath("$.totalElements").value(1))
                                .andExpect(jsonPath("$.content[0].ticketId").value(ticket.getId()));

                mockMvc.perform(get("/api/v1/admin/support/session-tickets/sessions/" + otherSession.id() + "/tickets")
                                .header("Authorization", "Bearer " + supportToken))
                                .andExpect(status().isOk())
                                .andExpect(jsonPath("$.totalElements").value(0))
                                .andExpect(jsonPath("$.content").isEmpty());

                mockMvc.perform(get("/api/v1/admin/support/session-tickets/sessions/" + session.id() + "/tickets")
                                .header("Authorization", "Bearer " + playerToken))
                                .andExpect(status().isForbidden());
        }

        @Test
        void supportCannotManageRoomsOrCreateSessions() throws Exception {
                User support = User.create(
                                phoneNormalizer.normalize("0911000208"),
                                "Room Support User",
                                passwordEncoder.encode("123456"),
                                AccountStatus.ACTIVE,                                UserIdentityType.STAFF,
                                Set.of(),
                                Instant.now());
                support = saveWithStaffRoles(support, Set.of("CUSTOMER_SUPPORT"));
                String supportToken = jwtService.generateToken(support);
                var room = bingoGameService.createRoom(roomRequest("Admin Managed Room", 4, 5, true));

                mockMvc.perform(post("/api/v1/admin/rooms")
                                .header("Authorization", "Bearer " + supportToken)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(roomRequest("Support Managed Room", 4, 5, true))))
                                .andExpect(status().isForbidden());

                mockMvc.perform(get("/api/v1/admin/rooms")
                                .header("Authorization", "Bearer " + supportToken))
                                .andExpect(status().isForbidden());
                mockMvc.perform(get("/api/v1/admin/rooms/" + room.id())
                                .header("Authorization", "Bearer " + supportToken))
                                .andExpect(status().isForbidden());

                var update = roomUpdateRequest(bingoGameService.getRoom(room.id()), new BigDecimal("5.00"));
                mockMvc.perform(put("/api/v1/admin/rooms/" + room.id())
                                .header("Authorization", "Bearer " + supportToken)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(update)))
                                .andExpect(status().isForbidden());

                mockMvc.perform(post("/api/v1/admin/rooms/" + room.id() + "/sessions")
                                .header("Authorization", "Bearer " + supportToken)
                                .header("Idempotency-Key", "support-create-session-forbidden")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(sessionRequest(GameSessionState.DRAFT))))
                                .andExpect(status().isForbidden());
        }

        @Test
        void purchaseClaimReviewAndSingleSettlementWork() throws Exception {
                var room = bingoGameService.createRoom(roomRequest("Main Hall B", 4, 10, true));
                var session = bingoGameService.createSession(room.id(), sessionRequest(GameSessionState.OPEN));
                BingoUserPrincipal adminPrincipal = new BingoUserPrincipal(
                                userRepository.findById(adminUser.getId()).orElseThrow());
                String playerToken = loginToken("0911000202", "123456");
                String adminToken = loginToken("0911000201", "123456");

                Wallet ticketWalletBefore = walletRepository.findByOwnerId(playerOne.getId()).orElseThrow();
                long ticketsBeforeStaleQuote = ticketRepository.countBySessionId(session.id());
                ticketWalletBefore.setPromotionalBalance(new BigDecimal("1.00"));
                walletRepository.save(ticketWalletBefore);
                BigDecimal transferableBeforeTicket = ticketWalletBefore.getAvailableBalance();
                BigDecimal promotionalBeforeTicket = ticketWalletBefore.getPromotionalBalance();
                BigDecimal totalBeforeTicket = transferableBeforeTicket.add(promotionalBeforeTicket);

                mockMvc.perform(post("/api/v1/sessions/" + session.id() + "/tickets/bulk")
                                .header("Authorization", "Bearer " + playerToken)
                                .header("Idempotency-Key", "stale-ticket-quote")
                                .header("X-Expected-Ticket-Price", "4.01")
                                .header("X-Expected-Currency", "ETB")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"count\":1}"))
                                .andExpect(status().isConflict())
                                .andExpect(jsonPath("$.code").value("TICKET_PRICE_CHANGED"));
                Wallet walletAfterStaleQuote = walletRepository.findByOwnerId(playerOne.getId()).orElseThrow();
                assertEquals(transferableBeforeTicket, walletAfterStaleQuote.getAvailableBalance());
                assertEquals(promotionalBeforeTicket, walletAfterStaleQuote.getPromotionalBalance());
                assertEquals(ticketsBeforeStaleQuote, ticketRepository.countBySessionId(session.id()));

                String purchaseResponseJson = mockMvc.perform(post("/api/v1/sessions/" + session.id() + "/tickets")
                                .header("Authorization", "Bearer " + playerToken)
                                .header("Idempotency-Key", "ticket-1")
                                .header("X-Expected-Ticket-Price", "4.00")
                                .header("X-Expected-Currency", "ETB")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"ticketPrice\":0.01,\"amount\":0.01}"))
                                .andExpect(status().isCreated())
                                .andReturn().getResponse().getContentAsString();
                TicketPurchaseResponse purchase = objectMapper.readValue(purchaseResponseJson,
                                TicketPurchaseResponse.class);
                Ticket ticket = ticketRepository.findById(purchase.ticket().id()).orElseThrow();
                Wallet ticketWalletAfter = walletRepository.findByOwnerId(playerOne.getId()).orElseThrow();
                WalletTransaction ticketTransaction = walletTransactionRepository.findAll().stream()
                                .filter(transaction -> transaction.getTransactionType()
                                                == WalletTransactionType.TICKET_PURCHASE_DEBIT)
                                .findFirst().orElseThrow();
                assertEquals(new BigDecimal("4.00"), ticketTransaction.getAmount());
                assertEquals(transferableBeforeTicket, ticketTransaction.getTransferableBalanceBefore());
                assertEquals(ticketWalletAfter.getAvailableBalance(),
                                ticketTransaction.getTransferableBalanceAfter());
                assertEquals(promotionalBeforeTicket, ticketTransaction.getPromotionalBalanceBefore());
                assertEquals(ticketWalletAfter.getPromotionalBalance(),
                                ticketTransaction.getPromotionalBalanceAfter());
                assertEquals(BigDecimal.ZERO.setScale(2), ticketWalletAfter.getPromotionalBalance());
                assertEquals(transferableBeforeTicket.subtract(new BigDecimal("3.00")),
                                ticketWalletAfter.getAvailableBalance());
                assertEquals(totalBeforeTicket, ticketTransaction.getBalanceBefore());
                assertEquals(ticketWalletAfter.getTotalBalance(), ticketTransaction.getBalanceAfter());

                String purchaseAgainJson = mockMvc.perform(post("/api/v1/sessions/" + session.id() + "/tickets")
                                .header("Authorization", "Bearer " + playerToken)
                                .header("Idempotency-Key", "ticket-1")
                                .header("X-Expected-Ticket-Price", "4.00")
                                .header("X-Expected-Currency", "ETB")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"ticketPrice\":0.01,\"amount\":0.01}"))
                                .andExpect(status().isCreated())
                                .andReturn().getResponse().getContentAsString();
                assertTrue(purchaseAgainJson.contains(ticket.getPublicTicketCode()));
                assertTrue(jdbcTemplate.queryForObject(
                                "select count(*) from audit_log_entries where action = 'PURCHASE_TICKET'",
                                Integer.class) > 0);
                mockMvc.perform(get("/api/v1/sessions/" + session.id() + "/my-tickets")
                                .header("Authorization", "Bearer " + playerToken))
                                .andExpect(status().isOk())
                                .andExpect(jsonPath("$.totalElements").value(1))
                                .andExpect(jsonPath("$.content[0].id").value(ticket.getId()));
                String otherPlayerToken = loginToken("0911000203", "123456");
                mockMvc.perform(get("/api/v1/sessions/" + session.id() + "/my-tickets")
                                .header("Authorization", "Bearer " + otherPlayerToken))
                                .andExpect(status().isOk())
                                .andExpect(jsonPath("$.totalElements").value(0))
                                .andExpect(jsonPath("$.content").isEmpty());
                mockMvc.perform(post("/api/v1/auth/logout")
                                .header("Authorization", "Bearer " + otherPlayerToken))
                                .andExpect(status().isNoContent());

                List<Integer> winningNumbers = winningLineNumbers(ticket.getGridJson());
                bingoGameService.updateSessionState(session.id(),
                                new GameSessionStateUpdateRequest(GameSessionState.STARTED));
                var drawSession = gameSessionRepository.findById(session.id()).orElseThrow();
                int sequenceNo = 1;
                for (Integer number : winningNumbers) {
                        DrawEvent fixtureDraw = new DrawEvent();
                        fixtureDraw.setSession(drawSession);
                        fixtureDraw.setSequenceNo(sequenceNo);
                        fixtureDraw.setNumberDrawn(number);
                        fixtureDraw.setDrawnBy(adminPrincipal.getUser());
                        fixtureDraw.setOperationId(java.util.UUID.randomUUID().toString());
                        fixtureDraw.setDrawnAt(Instant.now().plusMillis(sequenceNo));
                        drawEventRepository.save(fixtureDraw);
                        sequenceNo++;
                }
                drawSession.setState(GameSessionState.DRAWING);
                gameSessionRepository.saveAndFlush(drawSession);

                mockMvc.perform(get("/api/v1/me/unclaimed-wins")
                                .header("Authorization", "Bearer " + playerToken))
                                .andExpect(status().isOk())
                                .andExpect(jsonPath("$[0].ticketId").value(ticket.getId()));

                mockMvc.perform(post("/api/v1/tickets/" + ticket.getId() + "/win-claims")
                                .header("Authorization", "Bearer " + playerToken)
                                .header("Idempotency-Key", "claim-1")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(new WinClaimRequest(BingoPatternType.LINE))))
                                .andExpect(status().isOk())
                                .andExpect(jsonPath("$.serverValidationPassed").value(true));

                bingoGameService.submitAutomaticWinClaimsForSweep();
                assertEquals(1, winClaimRepository.countBySessionId(session.id()));

                mockMvc.perform(get("/api/v1/me/unclaimed-wins")
                                .header("Authorization", "Bearer " + playerToken))
                                .andExpect(status().isOk())
                                .andExpect(jsonPath("$").isEmpty());

                mockMvc.perform(post("/api/v1/tickets/" + ticket.getId() + "/win-claims")
                                .header("Authorization", "Bearer " + playerToken)
                                .header("Idempotency-Key", "claim-2")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(new WinClaimRequest(BingoPatternType.LINE))))
                                .andExpect(status().isOk())
                                .andExpect(jsonPath("$.serverValidationPassed").value(true));

                int additionalNumber = java.util.stream.IntStream.rangeClosed(1, 75)
                                .filter(number -> !winningNumbers.contains(number))
                                .findFirst().orElseThrow();
                DrawEvent laterDraw = new DrawEvent();
                laterDraw.setSession(drawSession);
                laterDraw.setSequenceNo(sequenceNo);
                laterDraw.setNumberDrawn(additionalNumber);
                laterDraw.setDrawnBy(adminPrincipal.getUser());
                laterDraw.setOperationId(java.util.UUID.randomUUID().toString());
                laterDraw.setDrawnAt(Instant.now().plusMillis(sequenceNo));
                laterDraw = drawEventRepository.save(laterDraw);
                mockMvc.perform(post("/api/v1/tickets/" + ticket.getId() + "/win-claims")
                                .header("Authorization", "Bearer " + playerToken)
                                .header("Idempotency-Key", "claim-3")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(new WinClaimRequest(BingoPatternType.LINE))))
                                .andExpect(status().isOk())
                                .andExpect(jsonPath("$.serverValidationPassed").value(true));
                drawEventRepository.delete(laterDraw);
                DrawEvent latestDraw = drawEventRepository.findTopBySessionIdOrderBySequenceNoDesc(session.id())
                                .orElseThrow();
                latestDraw.setDrawnAt(Instant.now().minusSeconds(30));
                drawEventRepository.saveAndFlush(latestDraw);

                WinClaimRequest fullHouseBeforeDraws = new WinClaimRequest(BingoPatternType.FULL_HOUSE);
                mockMvc.perform(post("/api/v1/tickets/" + ticket.getId() + "/win-claims")
                                .header("Authorization", "Bearer " + loginToken("0911000203", "123456"))
                                .header("Idempotency-Key", "claim-invalid")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(fullHouseBeforeDraws)))
                                .andExpect(status().isForbidden());

                var claim = winClaimRepository.findBySessionIdOrderByCreatedAtDesc(session.id()).getFirst();
                Wallet walletBeforePrize = walletRepository.findByOwnerId(playerOne.getId()).orElseThrow();
                BigDecimal transferableBeforePrize = walletBeforePrize.getAvailableBalance();
                BigDecimal promotionalBeforePrize = walletBeforePrize.getPromotionalBalance();
                User supportReviewer = userRepository.save(User.create(
                                phoneNormalizer.normalize("0911000206"),
                                "Support Claim Reviewer",
                                passwordEncoder.encode("123456"),
                                AccountStatus.ACTIVE,                                UserIdentityType.STAFF,
                                Set.of(),
                                Instant.now()));
                String supportToken = jwtService.generateToken(supportReviewer);
                mockMvc.perform(post("/api/v1/admin/win-claims/" + claim.getId() + "/reject")
                                .header("Authorization", "Bearer " + supportToken)
                                .header("Idempotency-Key", "support-claim-rejection")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(
                                                new WinClaimReviewRequest("Support cannot reject claims"))))
                                .andExpect(status().isForbidden());
                var reviewSession = gameSessionRepository.findById(session.id()).orElseThrow();
                reviewSession.setMinimumHouseMarginBps(10_000);
                gameSessionRepository.saveAndFlush(reviewSession);
                mockMvc.perform(post("/api/v1/admin/win-claims/" + claim.getId() + "/approve")
                                .header("Authorization", "Bearer " + supportToken)
                                .header("Idempotency-Key", "support-claim-approval")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(new WinClaimReviewRequest("approved"))))
                                .andExpect(status().isForbidden());
                User financeApprover = saveWithStaffRoles(User.create(
                                phoneNormalizer.normalize("0911000207"),
                                "Finance Claim Reviewer",
                                passwordEncoder.encode("123456"),
                                AccountStatus.ACTIVE,                                UserIdentityType.STAFF,
                                Set.of(),
                                Instant.now()), Set.of("FINANCE_APPROVER"));
                String financeApproverToken = jwtService.generateToken(financeApprover);
                mockMvc.perform(post("/api/v1/admin/win-claims/" + claim.getId() + "/approve")
                                .header("Authorization", "Bearer " + financeApproverToken)
                                .header("Idempotency-Key", "finance-claim-approval")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(new WinClaimReviewRequest("approved"))))
                                .andExpect(status().isOk())
                                .andExpect(jsonPath("$.status").value("APPROVED"));
                var entitlement = prizeEntitlementRepository.findAll().get(0);
                assertEquals(PrizeEntitlementStatus.SETTLED, entitlement.getStatus());
                mockMvc.perform(get("/api/v1/admin/prize-entitlements/" + entitlement.getId())
                                .header("Authorization", "Bearer " + adminToken))
                                .andExpect(status().isOk())
                                .andExpect(jsonPath("$.id").value(entitlement.getId()))
                                .andExpect(jsonPath("$.status").value("SETTLED"))
                                .andExpect(jsonPath("$.payoutsEnabled").value(true))
                                .andExpect(jsonPath("$.settlementReference").value(org.hamcrest.Matchers.nullValue()));
                var duplicateReview = assertThrows(ConflictException.class,
                                () -> bingoGameService.reviewWinClaim(claim.getId(),
                                                new BingoUserPrincipal(financeApprover),
                                                new WinClaimReviewRequest("duplicate review"), true));
                assertEquals("WIN_CLAIM_ALREADY_REVIEWED", duplicateReview.getCode());
                assertEquals(1, prizeEntitlementRepository.findAll().size());

                Wallet walletAfterPrize = walletRepository.findByOwnerId(playerOne.getId()).orElseThrow();
                assertEquals(transferableBeforePrize.add(entitlement.getPrizeAmount()),
                                walletAfterPrize.getAvailableBalance());
                assertEquals(promotionalBeforePrize, walletAfterPrize.getPromotionalBalance());
                assertEquals(1, walletTransactionRepository.findAll().stream().filter(transaction ->
                                transaction.getTransactionType() == WalletTransactionType.PRIZE_CREDIT).count());
        }

        @Test
        void ticketPurchaseRejectsDraftSessionsAndRoomsDeactivatedAfterScheduling() {
                var room = bingoGameService.createRoom(roomRequest("Lifecycle purchase guard", 2, 2, true));
                var session = bingoGameService.createSession(room.id(), sessionRequest(GameSessionState.DRAFT));
                var player = new BingoUserPrincipal(userRepository.findById(playerOne.getId()).orElseThrow());
                Wallet walletBefore = walletRepository.findByOwnerId(playerOne.getId()).orElseThrow();
                BigDecimal transferableBefore = walletBefore.getAvailableBalance();
                BigDecimal promotionalBefore = walletBefore.getPromotionalBalance();
                long ticketsBefore = ticketRepository.count();
                long transactionsBefore = walletTransactionRepository.count();
                long idempotencyBefore = idempotencyRecordRepository.count();
                int accountingJournalsBefore = jdbcTemplate.queryForObject(
                                "select (select count(*) from deposit_accounting_journals)"
                                                + " + (select count(*) from wallet_adjustment_accounting_journals)",
                                Integer.class);

                var draftFailure = assertThrows(ConflictException.class,
                                () -> bingoGameService.purchaseTicket(session.id(), player, "draft-ticket"));
                assertEquals("SESSION_NOT_OPEN", draftFailure.getCode());

                bingoGameService.updateSessionState(session.id(),
                                new GameSessionStateUpdateRequest(GameSessionState.OPEN));
                var persistedRoom = bingoRoomRepository.findById(room.id()).orElseThrow();
                persistedRoom.setActive(false);
                bingoRoomRepository.saveAndFlush(persistedRoom);

                var inactiveFailure = assertThrows(ConflictException.class,
                                () -> bingoGameService.purchaseTicket(session.id(), player, "inactive-room-ticket"));
                assertEquals("ROOM_INACTIVE", inactiveFailure.getCode());
                assertEquals(ticketsBefore, ticketRepository.count());
                assertEquals(transactionsBefore, walletTransactionRepository.count());
                assertEquals(idempotencyBefore, idempotencyRecordRepository.count());
                assertEquals(0, notificationCount("TICKET_PURCHASED", playerOne.getId()));
                assertEquals(accountingJournalsBefore, jdbcTemplate.queryForObject(
                                "select (select count(*) from deposit_accounting_journals)"
                                                + " + (select count(*) from wallet_adjustment_accounting_journals)",
                                Integer.class));
                Wallet walletAfter = walletRepository.findByOwnerId(playerOne.getId()).orElseThrow();
                assertEquals(transferableBefore, walletAfter.getAvailableBalance());
                assertEquals(promotionalBefore, walletAfter.getPromotionalBalance());
        }

        @Test
        void ticketSalesCloseAfterConfiguredActualSessionStartAndScheduleSnapshotIsStable() {
                var room = bingoGameService.createRoom(roomRequest("Actual start sale cutoff", 4, 4, true));
                var session = bingoGameService.createSession(room.id(), sessionRequest(GameSessionState.OPEN));
                Instant scheduledStart = gameSessionRepository.findById(session.id()).orElseThrow()
                                .getScheduledStartAt();
                assertTrue(scheduledStart.isAfter(Instant.now()));
                assertTrue(gameSessionRepository.findById(session.id()).orElseThrow()
                                .isTicketSalesCloseOnSessionStart());
                var player = new BingoUserPrincipal(userRepository.findById(playerOne.getId()).orElseThrow());

                var beforeStart = bingoGameService.purchaseTicket(session.id(), player, "before-actual-start");
                assertEquals(1, ticketRepository.countBySessionId(session.id()));
                assertEquals(new BigDecimal("4.00"), walletTransactionRepository.findAll().stream()
                                .filter(transaction -> transaction.getOperationId()
                                                .equals(beforeStart.body().ticket().operationId()))
                                .findFirst().orElseThrow().getAmount());

                var changedRoom = bingoRoomRepository.findById(room.id()).orElseThrow();
                changedRoom.setTicketSalesCloseOnSessionStart(false);
                bingoRoomRepository.saveAndFlush(changedRoom);
                var sessionSnapshot = gameSessionRepository.findById(session.id()).orElseThrow();
                assertEquals(scheduledStart, sessionSnapshot.getScheduledStartAt());
                assertTrue(sessionSnapshot.isTicketSalesCloseOnSessionStart());

                bingoGameService.updateSessionState(session.id(),
                                new GameSessionStateUpdateRequest(GameSessionState.STARTED));
                assertTrue(gameSessionRepository.findById(session.id()).orElseThrow().getStartedAt() != null);
                long ticketsBeforeDeniedPurchase = ticketRepository.count();
                long transactionsBeforeDeniedPurchase = walletTransactionRepository.count();
                Wallet walletBeforeDeniedPurchase = walletRepository.findByOwnerId(playerOne.getId()).orElseThrow();

                var failure = assertThrows(ConflictException.class,
                                () -> bingoGameService.purchaseTicket(session.id(), player, "after-actual-start"));

                assertEquals("SESSION_ALREADY_STARTED", failure.getCode());
                assertEquals(ticketsBeforeDeniedPurchase, ticketRepository.count());
                assertEquals(transactionsBeforeDeniedPurchase, walletTransactionRepository.count());
                Wallet walletAfterDeniedPurchase = walletRepository.findByOwnerId(playerOne.getId()).orElseThrow();
                assertEquals(walletBeforeDeniedPurchase.getAvailableBalance(),
                                walletAfterDeniedPurchase.getAvailableBalance());
                assertEquals(walletBeforeDeniedPurchase.getPromotionalBalance(),
                                walletAfterDeniedPurchase.getPromotionalBalance());
        }

        @Test
        void ticketPurchaseWritesRollbackAtomicallyWhenOuterTransactionFails() {
                var room = bingoGameService.createRoom(roomRequest("Ticket rollback atomicity", 2, 2, true));
                var session = bingoGameService.createSession(room.id(), sessionRequest(GameSessionState.OPEN));
                var player = new BingoUserPrincipal(userRepository.findById(playerOne.getId()).orElseThrow());
                Wallet walletBefore = walletRepository.findByOwnerId(playerOne.getId()).orElseThrow();
                long ticketsBefore = ticketRepository.count();
                long codeReservationsBefore = ((Number) entityManager.createNativeQuery(
                                "select count(*) from bingo_ticket_code_reservations")
                        .getSingleResult()).longValue();
                long transactionsBefore = walletTransactionRepository.count();
                long idempotencyBefore = idempotencyRecordRepository.count();
                TransactionTemplate template = new TransactionTemplate(transactionManager);

                assertThrows(IllegalStateException.class, () -> template.executeWithoutResult(status -> {
                        bingoGameService.purchaseTicket(session.id(), player, "forced-rollback-ticket");
                        entityManager.flush();
                        throw new IllegalStateException("Force rollback after ticket and debit have been flushed");
                }));

                entityManager.clear();
                assertEquals(ticketsBefore, ticketRepository.count());
                assertEquals(codeReservationsBefore, ((Number) entityManager.createNativeQuery(
                                "select count(*) from bingo_ticket_code_reservations")
                        .getSingleResult()).longValue());
                assertEquals(transactionsBefore, walletTransactionRepository.count());
                assertEquals(idempotencyBefore, idempotencyRecordRepository.count());
                Wallet walletAfter = walletRepository.findByOwnerId(playerOne.getId()).orElseThrow();
                assertEquals(walletBefore.getAvailableBalance(), walletAfter.getAvailableBalance());
                assertEquals(walletBefore.getPromotionalBalance(), walletAfter.getPromotionalBalance());
        }

        @Test
        void cancelledAndCompletedSessionsRejectTicketPurchase() {
                var room = bingoGameService.createRoom(roomRequest("Terminal purchase guard", 3, 3, true));
                var cancelled = bingoGameService.createSession(room.id(), sessionRequest(GameSessionState.DRAFT));
                var completed = bingoGameService.createSession(
                                bingoGameService.createRoom(roomRequest("Completed purchase guard", 2, 2, true)).id(),
                                sessionRequest(GameSessionState.DRAFT));
                bingoGameService.updateSessionState(cancelled.id(),
                                new GameSessionStateUpdateRequest(GameSessionState.CANCELLED));
                bingoGameService.updateSessionState(completed.id(),
                                new GameSessionStateUpdateRequest(GameSessionState.OPEN));
                // Direct terminal-state fixture: closing eligibility is exercised by readiness tests.
                var completedFixture = gameSessionRepository.findById(completed.id()).orElseThrow();
                completedFixture.setState(GameSessionState.CLOSED);
                completedFixture.setEndedAt(Instant.now());
                gameSessionRepository.saveAndFlush(completedFixture);
                var player = new BingoUserPrincipal(userRepository.findById(playerOne.getId()).orElseThrow());
                long ticketsBefore = ticketRepository.count();
                long transactionsBefore = walletTransactionRepository.count();

                var cancelledFailure = assertThrows(ConflictException.class,
                                () -> bingoGameService.purchaseTicket(cancelled.id(), player, "cancelled-ticket"));
                var completedFailure = assertThrows(ConflictException.class,
                                () -> bingoGameService.purchaseTicket(completed.id(), player, "completed-ticket"));

                assertEquals("SESSION_NOT_OPEN", cancelledFailure.getCode());
                assertEquals("SESSION_NOT_OPEN", completedFailure.getCode());
                assertEquals(ticketsBefore, ticketRepository.count());
                assertEquals(transactionsBefore, walletTransactionRepository.count());
        }

        @Test
        void insufficientWalletBalanceRejectsPurchaseWithoutIssuanceOrDebit() {
                var room = bingoGameService.createRoom(roomRequest("Insufficient ticket purchase", 2, 2, true));
                var session = bingoGameService.createSession(room.id(), sessionRequest(GameSessionState.OPEN));
                var player = new BingoUserPrincipal(userRepository.findById(playerOne.getId()).orElseThrow());
                Wallet walletBefore = walletRepository.findByOwnerId(playerOne.getId()).orElseThrow();
                walletBefore.setAvailableBalance(BigDecimal.ZERO.setScale(2));
                walletBefore.setPromotionalBalance(BigDecimal.ZERO.setScale(2));
                walletRepository.saveAndFlush(walletBefore);
                long ticketsBefore = ticketRepository.count();
                long transactionsBefore = walletTransactionRepository.count();

                var failure = assertThrows(ConflictException.class,
                                () -> bingoGameService.purchaseTicket(session.id(), player, "insufficient-ticket"));

                assertEquals("INSUFFICIENT_BALANCE", failure.getCode());
                assertEquals(ticketsBefore, ticketRepository.count());
                assertEquals(transactionsBefore, walletTransactionRepository.count());
                Wallet walletAfter = walletRepository.findByOwnerId(playerOne.getId()).orElseThrow();
                assertEquals(BigDecimal.ZERO.setScale(2), walletAfter.getAvailableBalance());
                assertEquals(BigDecimal.ZERO.setScale(2), walletAfter.getPromotionalBalance());
        }

        @Test
        void sessionStateTransitionsAndCapacityRulesAreEnforced() throws Exception {
                var transitionRoom = bingoGameService.createRoom(roomRequest("Main Hall C", 1, 1, true));
                var transitionSession = bingoGameService.createSession(transitionRoom.id(),
                                sessionRequest(GameSessionState.DRAFT));
                BingoUserPrincipal playerPrincipal = new BingoUserPrincipal(
                                userRepository.findById(playerOne.getId()).orElseThrow());
                BingoUserPrincipal adminPrincipal = new BingoUserPrincipal(
                                userRepository.findById(adminUser.getId()).orElseThrow());

                bingoGameService.updateSessionState(transitionSession.id(),
                                new GameSessionStateUpdateRequest(GameSessionState.OPEN));
                bingoGameService.purchaseTicket(transitionSession.id(), playerPrincipal, "fund-transition");
                bingoGameService.updateSessionState(transitionSession.id(),
                                new GameSessionStateUpdateRequest(GameSessionState.STARTED));

                var transitionFailure = assertThrows(ConflictException.class,
                                () -> bingoGameService.updateSessionState(transitionSession.id(),
                                                new GameSessionStateUpdateRequest(GameSessionState.OPEN)));
                assertEquals("INVALID_SESSION_STATE_TRANSITION", transitionFailure.getCode());
                assertEquals(GameSessionState.STARTED,
                                gameSessionRepository.findById(transitionSession.id()).orElseThrow().getState());

                var capacityRoom = bingoGameService.createRoom(roomRequest("Main Hall D", 1, 1, true));
                var capacitySession = bingoGameService.createSession(capacityRoom.id(),
                                sessionRequest(GameSessionState.OPEN));

                ExecutorService executorService = Executors.newFixedThreadPool(2);
                CountDownLatch ready = new CountDownLatch(2);
                CountDownLatch start = new CountDownLatch(1);
                Future<String> first = executorService
                                .submit(() -> purchaseAttempt(capacitySession.id(), playerPrincipal, "cap-a", ready,
                                                start));
                Future<String> second = executorService
                                .submit(() -> purchaseAttempt(capacitySession.id(), new BingoUserPrincipal(playerTwo),
                                                "cap-b", ready,
                                                start));
                ready.await(10, TimeUnit.SECONDS);
                start.countDown();
                List<String> results = List.of(first.get(10, TimeUnit.SECONDS), second.get(10, TimeUnit.SECONDS));
                executorService.shutdownNow();

                assertTrue(results.contains("OK"));
                assertTrue(results.contains("CONFLICT"));
        }

        @Test
        void concurrentPurchasesAcrossSessionsSerializeThePlayerWallet() throws Exception {
                var firstRoom = bingoGameService.createRoom(roomRequest("Wallet lock room one", 2, 2, true));
                var secondRoom = bingoGameService.createRoom(roomRequest("Wallet lock room two", 2, 2, true));
                var firstSession = bingoGameService.createSession(firstRoom.id(), sessionRequest(GameSessionState.OPEN));
                var secondSession = bingoGameService.createSession(secondRoom.id(), sessionRequest(GameSessionState.OPEN));
                Wallet wallet = walletRepository.findByOwnerId(playerOne.getId()).orElseThrow();
                wallet.setAvailableBalance(new BigDecimal("4.00"));
                wallet.setPromotionalBalance(BigDecimal.ZERO.setScale(2));
                walletRepository.saveAndFlush(wallet);
                var player = new BingoUserPrincipal(userRepository.findById(playerOne.getId()).orElseThrow());

                ExecutorService executor = Executors.newFixedThreadPool(2);
                CountDownLatch ready = new CountDownLatch(2);
                CountDownLatch start = new CountDownLatch(1);
                Future<String> first = executor.submit(() -> purchaseAttempt(
                                firstSession.id(), player, "wallet-lock-a", ready, start));
                Future<String> second = executor.submit(() -> purchaseAttempt(
                                secondSession.id(), player, "wallet-lock-b", ready, start));
                ready.await(10, TimeUnit.SECONDS);
                start.countDown();
                List<String> outcomes = List.of(first.get(15, TimeUnit.SECONDS), second.get(15, TimeUnit.SECONDS));
                executor.shutdownNow();

                assertEquals(1, outcomes.stream().filter("OK"::equals).count());
                assertEquals(1, outcomes.stream().filter("CONFLICT"::equals).count());
                assertEquals(new BigDecimal("0.00"),
                                walletRepository.findByOwnerId(playerOne.getId()).orElseThrow().getTotalBalance());
                assertEquals(1, ticketRepository.countByOwnerId(playerOne.getId()));
                assertEquals(1, walletTransactionRepository.findAll().stream().filter(transaction ->
                                transaction.getTransactionType() == WalletTransactionType.TICKET_PURCHASE_DEBIT).count());
                assertEquals(1, ticketSaleJournalSummaryForOwner(playerOne.getId()).journalCount());
                assertEquals(1, notificationCount("TICKET_PURCHASED", playerOne.getId()));
        }

        @Test
        void singleTicketPurchaseSchedulesParticipantReminderAfterCommit() {
                enableGameReminders();
                var room = bingoGameService.createRoom(roomRequest("Single purchase reminder", 4, 4, true));
                var session = bingoGameService.createSession(room.id(), sessionRequest(GameSessionState.OPEN, 4));
                var player = new BingoUserPrincipal(userRepository.findById(playerOne.getId()).orElseThrow());

                bingoGameService.purchaseTicket(session.id(), player, "single-reminder");

                assertEquals(1, reminderScheduleCount(session.id(), playerOne.getId()));
        }

        @Test
        void concurrentSingleAndBulkPurchasesCannotSellTheFinalTicketTwice() throws Exception {
                var room = bingoGameService.createRoom(roomRequest("Final ticket concurrency", 1, 1, true));
                var session = bingoGameService.createSession(room.id(), sessionRequest(GameSessionState.OPEN, 1));
                enableGameReminders();
                BigDecimal playerOneBefore = walletRepository.findByOwnerId(playerOne.getId()).orElseThrow().getTotalBalance();
                BigDecimal playerTwoBefore = walletRepository.findByOwnerId(playerTwo.getId()).orElseThrow().getTotalBalance();
                var singlePlayer = new BingoUserPrincipal(userRepository.findById(playerOne.getId()).orElseThrow());
                var bulkPlayer = new BingoUserPrincipal(userRepository.findById(playerTwo.getId()).orElseThrow());
                ExecutorService executor = Executors.newFixedThreadPool(2);
                CountDownLatch ready = new CountDownLatch(2);
                CountDownLatch start = new CountDownLatch(1);
                try {
                        Future<PurchaseOutcome> single = executor.submit(() -> purchaseSingleAttempt(
                                        session.id(), singlePlayer, "final-single", ready, start));
                        Future<PurchaseOutcome> bulk = executor.submit(() -> purchaseBulkAttempt(
                                        session.id(), bulkPlayer, "final-bulk", 1, ready, start));
                        assertTrue(ready.await(10, TimeUnit.SECONDS));
                        start.countDown();
                        List<PurchaseOutcome> outcomes = List.of(
                                        single.get(20, TimeUnit.SECONDS), bulk.get(20, TimeUnit.SECONDS));

                        assertEquals(1, outcomes.stream().filter(PurchaseOutcome::succeeded).count());
                        assertEquals(1, outcomes.stream().filter(outcome -> !outcome.succeeded()).count());
                        assertEquals("SESSION_CAPACITY_REACHED",
                                        outcomes.stream().filter(outcome -> !outcome.succeeded()).findFirst()
                                                        .orElseThrow().errorCode());
                        assertEquals(1, ticketRepository.countBySessionId(session.id()));
                        Ticket sold = ticketRepository.findBySessionIdOrderByIdAsc(session.id()).getFirst();
                        assertEquals(1, ticketPurchaseTransactionCount(session.id()));
                        TicketLedgerSummary ledger = ticketSaleJournalSummary(session.id());
                        assertEquals(1, ledger.journalCount());
                        assertEquals(new BigDecimal("4.00"), ledger.debits());
                        assertEquals(new BigDecimal("4.00"), ledger.credits());
                        assertEquals(1, notificationEventCount("TICKET_PURCHASED"));
                        assertEquals(1, notificationCount("TICKET_PURCHASED", sold.getOwner().getId()));
                        assertEquals(1, reminderScheduleCount(session.id(), sold.getOwner().getId()));
                        assertEquals(
                                        playerOneBefore.subtract(sold.getOwner().getId().equals(playerOne.getId())
                                                        ? new BigDecimal("4.00") : BigDecimal.ZERO),
                                        walletRepository.findByOwnerId(playerOne.getId()).orElseThrow().getTotalBalance());
                        assertEquals(
                                        playerTwoBefore.subtract(sold.getOwner().getId().equals(playerTwo.getId())
                                                        ? new BigDecimal("4.00") : BigDecimal.ZERO),
                                        walletRepository.findByOwnerId(playerTwo.getId()).orElseThrow().getTotalBalance());
                } finally {
                        start.countDown();
                        executor.shutdownNow();
                }
        }

        @Test
        void concurrentSamePlayerSingleAndBulkPurchasesRespectThePlayerLimit() throws Exception {
                enableGameReminders();
                var room = bingoGameService.createRoom(roomRequest("Player limit concurrency", 4, 2, true));
                Instant scheduledStart = Instant.now().plusSeconds(3600);
                var request = new GameSessionRequest("Limited session", scheduledStart, GameSessionState.OPEN,
                                new BigDecimal("4.00"), "ETB", 4, 2, true, true,
                                List.of(BingoPatternType.LINE),
                                List.of(new BingoPrizeConfigRequest(BingoPatternType.LINE, new BigDecimal("0.10"),
                                                PrizeSettlementPath.PLAYER_WALLET)));
                var session = bingoGameService.createSession(room.id(), request);
                var player = new BingoUserPrincipal(userRepository.findById(playerOne.getId()).orElseThrow());
                ExecutorService executor = Executors.newFixedThreadPool(2);
                CountDownLatch ready = new CountDownLatch(2);
                CountDownLatch start = new CountDownLatch(1);
                try {
                        Future<PurchaseOutcome> single = executor.submit(() -> purchaseSingleAttempt(
                                        session.id(), player, "player-limit-single", ready, start));
                        Future<PurchaseOutcome> bulk = executor.submit(() -> purchaseBulkAttempt(
                                        session.id(), player, "player-limit-bulk", 2, ready, start));
                        assertTrue(ready.await(10, TimeUnit.SECONDS));
                        start.countDown();
                        List<PurchaseOutcome> outcomes = List.of(
                                        single.get(20, TimeUnit.SECONDS), bulk.get(20, TimeUnit.SECONDS));

                        assertEquals(1, outcomes.stream().filter(PurchaseOutcome::succeeded).count());
                        assertEquals(1, outcomes.stream().filter(outcome -> !outcome.succeeded()).count());
                        assertEquals("PLAYER_TICKET_LIMIT_REACHED",
                                        outcomes.stream().filter(outcome -> !outcome.succeeded()).findFirst()
                                                        .orElseThrow().errorCode());
                        long ticketCount = ticketRepository.countBySessionIdAndOwnerId(session.id(), playerOne.getId());
                        assertTrue(ticketCount >= 1 && ticketCount <= 2);
                        assertEquals(ticketCount, ticketPurchaseTransactionCount(session.id()));
                        TicketLedgerSummary ledger = ticketSaleJournalSummary(session.id());
                        assertEquals(ticketCount, ledger.journalCount());
                        assertEquals(new BigDecimal("4.00").multiply(BigDecimal.valueOf(ticketCount)), ledger.debits());
                        assertEquals(ledger.debits(), ledger.credits());
                        assertEquals(1, notificationEventCount("TICKET_PURCHASED"));
                        assertEquals(1, notificationCount("TICKET_PURCHASED", playerOne.getId()));
                        assertEquals(1, reminderScheduleCount(session.id(), playerOne.getId()));
                } finally {
                        start.countDown();
                        executor.shutdownNow();
                }
        }

        @Test
        void concurrentReplayWithTheSameKeyProducesOnePurchaseAndOneJournal() throws Exception {
                var room = bingoGameService.createRoom(roomRequest("Concurrent idempotent purchase", 4, 4, true));
                var session = bingoGameService.createSession(room.id(), sessionRequest(GameSessionState.OPEN, 4));
                var player = new BingoUserPrincipal(userRepository.findById(playerOne.getId()).orElseThrow());
                ExecutorService executor = Executors.newFixedThreadPool(2);
                CountDownLatch ready = new CountDownLatch(2);
                CountDownLatch start = new CountDownLatch(1);
                try {
                        Future<Long> first = executor.submit(() -> purchaseSingleReplay(
                                        session.id(), player, "same-concurrent-key", ready, start));
                        Future<Long> second = executor.submit(() -> purchaseSingleReplay(
                                        session.id(), player, "same-concurrent-key", ready, start));
                        assertTrue(ready.await(10, TimeUnit.SECONDS));
                        start.countDown();
                        assertEquals(first.get(20, TimeUnit.SECONDS), second.get(20, TimeUnit.SECONDS));

                        assertEquals(1, ticketRepository.countBySessionIdAndOwnerId(session.id(), playerOne.getId()));
                        assertEquals(1, ticketPurchaseTransactionCount(session.id()));
                        assertEquals(1, ticketSaleJournalSummary(session.id()).journalCount());
                        assertEquals(1, notificationEventCount("TICKET_PURCHASED"));
                        assertEquals(1, notificationCount("TICKET_PURCHASED", playerOne.getId()));
                } finally {
                        start.countDown();
                        executor.shutdownNow();
                }
        }

        @Test
        void bulkPurchaseRollbackLeavesNoFinancialEffectsAndAllowsRetry() {
                enableGameReminders();
                var room = bingoGameService.createRoom(roomRequest("Atomic bulk purchase", 4, 4, true));
                var session = bingoGameService.createSession(room.id(), sessionRequest(GameSessionState.OPEN, 4));
                Wallet wallet = walletRepository.findByOwnerId(playerOne.getId()).orElseThrow();
                wallet.setAvailableBalance(new BigDecimal("3.00"));
                wallet.setPromotionalBalance(new BigDecimal("5.00"));
                walletRepository.saveAndFlush(wallet);
                BigDecimal initialBalance = wallet.getTotalBalance();
                var player = new BingoUserPrincipal(userRepository.findById(playerOne.getId()).orElseThrow());
                var request = new com.bakaroo.bingo.backend.feature.game.dto.TicketBulkPurchaseRequest(2);
                long idempotencyCountBefore = idempotencyRecordRepository.count();
                TransactionTemplate transaction = new TransactionTemplate(transactionManager);

                assertThrows(IllegalStateException.class, () -> transaction.executeWithoutResult(status -> {
                        bingoGameService.purchaseTickets(session.id(), player, request, "atomic-bulk-retry",
                                        new BigDecimal("4.00"), "ETB");
                        entityManager.flush();
                        throw new IllegalStateException("Force transaction rollback after bulk ticket writes");
                }));

                assertEquals(0, ticketRepository.countBySessionId(session.id()));
                assertEquals(0, ticketPurchaseTransactionCount(session.id()));
                assertEquals(0, ticketSaleJournalSummary(session.id()).journalCount());
                assertEquals(0, notificationEventCount("TICKET_PURCHASED"));
                assertEquals(0, reminderScheduleCount(session.id(), playerOne.getId()));
                assertEquals(idempotencyCountBefore, idempotencyRecordRepository.count());
                assertEquals(initialBalance,
                                walletRepository.findByOwnerId(playerOne.getId()).orElseThrow().getTotalBalance());

                var retried = bingoGameService.purchaseTickets(session.id(), player, request, "atomic-bulk-retry",
                                new BigDecimal("4.00"), "ETB");

                assertEquals(2, retried.body().tickets().size());
                assertEquals(2, ticketRepository.countBySessionIdAndOwnerId(session.id(), playerOne.getId()));
                assertEquals(2, ticketPurchaseTransactionCount(session.id()));
                TicketLedgerSummary ledger = ticketSaleJournalSummary(session.id());
                assertEquals(2, ledger.journalCount());
                assertEquals(new BigDecimal("8.00"), ledger.debits());
                assertEquals(new BigDecimal("8.00"), ledger.credits());
                assertEquals(new BigDecimal("0.00"), walletRepository.findByOwnerId(playerOne.getId())
                                .orElseThrow().getTotalBalance());
                List<WalletTransaction> transactions = retried.body().tickets().stream()
                                .map(ticket -> walletTransactionRepository
                                                .findByReferenceTypeAndReferenceIdOrderByCreatedAtAscIdAsc(
                                                                "BINGO_TICKET", ticket.id())
                                                .getFirst())
                                .toList();
                assertEquals(new BigDecimal("4.00"), transactions.get(0).getPromotionalBalanceBefore()
                                .subtract(transactions.get(0).getPromotionalBalanceAfter()));
                assertEquals(new BigDecimal("1.00"), transactions.get(1).getPromotionalBalanceBefore()
                                .subtract(transactions.get(1).getPromotionalBalanceAfter()));
                assertEquals(new BigDecimal("3.00"), transactions.get(1).getTransferableBalanceBefore()
                                .subtract(transactions.get(1).getTransferableBalanceAfter()));
                assertEquals(1, notificationEventCount("TICKET_PURCHASED"));
                assertEquals(1, notificationCount("TICKET_PURCHASED", playerOne.getId()));
                assertEquals(1, reminderScheduleCount(session.id(), playerOne.getId()));
        }

        @Test
        void purchaseAndCancellationRaceCannotLeaveAnUnrefundedTicket() throws Exception {
                var room = bingoGameService.createRoom(roomRequest("Purchase cancel race", 4, 4, true));
                var session = bingoGameService.createSession(room.id(), sessionRequest(GameSessionState.OPEN, 4));
                BigDecimal initialBalance = walletRepository.findByOwnerId(playerOne.getId()).orElseThrow()
                                .getTotalBalance();
                var player = new BingoUserPrincipal(userRepository.findById(playerOne.getId()).orElseThrow());
                ExecutorService executor = Executors.newFixedThreadPool(2);
                CountDownLatch ready = new CountDownLatch(2);
                CountDownLatch start = new CountDownLatch(1);
                try {
                        Future<PurchaseOutcome> purchase = executor.submit(() -> purchaseSingleAttempt(
                                        session.id(), player, "purchase-cancel-race", ready, start));
                        Future<?> cancel = executor.submit(() -> {
                                ready.countDown();
                                if (!start.await(10, TimeUnit.SECONDS)) {
                                        throw new IllegalStateException("Cancellation race did not start");
                                }
                                bingoGameService.updateSessionState(
                                                session.id(),
                                                new GameSessionStateUpdateRequest(GameSessionState.CANCELLED));
                                return null;
                        });
                        assertTrue(ready.await(10, TimeUnit.SECONDS));
                        start.countDown();
                        PurchaseOutcome outcome = purchase.get(20, TimeUnit.SECONDS);
                        cancel.get(20, TimeUnit.SECONDS);

                        assertEquals(GameSessionState.CANCELLED,
                                        gameSessionRepository.findById(session.id()).orElseThrow().getState());
                        long ticketCount = ticketRepository.countBySessionId(session.id());
                        assertTrue(ticketCount == 0 || ticketCount == 1);
                        assertEquals(initialBalance,
                                        walletRepository.findByOwnerId(playerOne.getId()).orElseThrow().getTotalBalance());
                        assertEquals(ticketCount == 0 ? 0 : 1,
                                        notificationCount("TICKET_PURCHASED", playerOne.getId()));
                        assertEquals(ticketCount == 0 ? 0 : 2, ticketPurchaseTransactionCount(session.id())
                                        + ticketRefundTransactionCount(session.id()));
                        TicketLedgerSummary ledger = ticketLifecycleJournalSummary(session.id());
                        assertEquals(ticketCount == 0 ? 0 : 2, ledger.journalCount());
                        assertEquals(ledger.debits(), ledger.credits());
                        assertEquals(outcome.succeeded(), ticketCount == 1);
                } finally {
                        start.countDown();
                        executor.shutdownNow();
                }
        }

        @Test
        void purchaseAndGameStartRaceCannotAdmitTicketsAfterTheStartTransition() throws Exception {
                var room = bingoGameService.createRoom(roomRequest("Purchase start race", 4, 4, true));
                var session = bingoGameService.createSession(room.id(), sessionRequest(GameSessionState.OPEN, 4));
                bingoGameService.purchaseTicket(
                                session.id(),
                                new BingoUserPrincipal(userRepository.findById(playerTwo.getId()).orElseThrow()),
                                "purchase-start-race-seed");
                BigDecimal initialBalance = walletRepository.findByOwnerId(playerOne.getId()).orElseThrow()
                                .getTotalBalance();
                var player = new BingoUserPrincipal(userRepository.findById(playerOne.getId()).orElseThrow());
                ExecutorService executor = Executors.newFixedThreadPool(2);
                CountDownLatch ready = new CountDownLatch(2);
                CountDownLatch start = new CountDownLatch(1);
                try {
                        Future<PurchaseOutcome> purchase = executor.submit(() -> purchaseSingleAttempt(
                                        session.id(), player, "purchase-start-race", ready, start));
                        Future<?> gameStart = executor.submit(() -> {
                                ready.countDown();
                                if (!start.await(10, TimeUnit.SECONDS)) {
                                        throw new IllegalStateException("Start race did not begin");
                                }
                                bingoGameService.updateSessionState(
                                                session.id(),
                                                new GameSessionStateUpdateRequest(GameSessionState.STARTED));
                                return null;
                        });
                        assertTrue(ready.await(10, TimeUnit.SECONDS));
                        start.countDown();
                        PurchaseOutcome outcome = purchase.get(20, TimeUnit.SECONDS);
                        gameStart.get(20, TimeUnit.SECONDS);

                        var started = gameSessionRepository.findById(session.id()).orElseThrow();
                        assertEquals(GameSessionState.STARTED, started.getState());
                        long ticketCount = ticketRepository.countBySessionId(session.id());
                        assertTrue(ticketCount == 1 || ticketCount == 2);
                        assertEquals(outcome.succeeded(), ticketCount == 2);
                        assertEquals(initialBalance.subtract(outcome.succeeded()
                                        ? new BigDecimal("4.00") : BigDecimal.ZERO),
                                        walletRepository.findByOwnerId(playerOne.getId()).orElseThrow().getTotalBalance());
                        assertEquals(ticketCount, ticketPurchaseTransactionCount(session.id()));
                        assertEquals(ticketCount, ticketSaleJournalSummary(session.id()).journalCount());
                        assertEquals(outcome.succeeded() ? 1 : 0,
                                        notificationCount("TICKET_PURCHASED", playerOne.getId()));
                        if (ticketCount == 1) {
                                assertTrue(ticketRepository.findBySessionIdOrderByIdAsc(session.id()).getFirst()
                                                .getPurchasedAt().isBefore(started.getStartedAt()));
                        }
                } finally {
                        start.countDown();
                        executor.shutdownNow();
                }
        }

        @Test
        void inactiveRoomCannotBeScheduledForANewSession() {
                var inactiveRoom = bingoGameService.createRoom(roomRequest("Inactive room scheduling guard", 1, 1, false));

                var failure = assertThrows(ConflictException.class, () -> bingoGameService.createSession(inactiveRoom.id(),
                                sessionRequest(GameSessionState.DRAFT)));

                assertEquals("ROOM_INACTIVE", failure.getCode());
                assertTrue(gameSessionRepository.findByRoomIdOrderByScheduledStartAtDesc(inactiveRoom.id()).isEmpty());
        }

        @Test
        void sessionPrizePercentageIsInheritedAndCanBeOverriddenIndependently() {
                var roomRequest = roomRequest("Prize percentage room", 2, 2, true);
                var configuredRoom = new BingoRoomRequest(roomRequest.name(), roomRequest.description(),
                                roomRequest.ticketPrice(), roomRequest.currency(), roomRequest.timezone(),
                                roomRequest.scheduleRule(), roomRequest.sessionCapacity(),
                                roomRequest.maxTicketsPerPlayer(), roomRequest.ticketSalesCloseOnSessionStart(),
                                roomRequest.allowMultipleWinnersPerPrize(), roomRequest.active(),
                                roomRequest.configuredPatterns(), roomRequest.configuredPrizes(),
                                new BigDecimal("12.50"), null);
                var room = bingoGameService.createRoom(configuredRoom);

                var inherited = bingoGameService.createSession(room.id(), sessionRequest(GameSessionState.DRAFT));
                assertEquals(new BigDecimal("12.50"), inherited.prizePercentage());

                var overrideRequest = sessionRequest(GameSessionState.DRAFT);
                var overridden = bingoGameService.createSession(room.id(), new GameSessionRequest(
                                overrideRequest.sessionName(), overrideRequest.scheduledStartAt(),
                                overrideRequest.state(), overrideRequest.ticketPrice(), overrideRequest.currency(),
                                overrideRequest.sessionCapacity(), overrideRequest.maxTicketsPerPlayer(),
                                overrideRequest.ticketSalesCloseOnSessionStart(),
                                overrideRequest.allowMultipleWinnersPerPrize(), overrideRequest.configuredPatterns(),
                                overrideRequest.configuredPrizes(), new BigDecimal("35.25")));
                assertEquals(new BigDecimal("35.25"), overridden.prizePercentage());

                var changedRoom = new BingoRoomRequest(room.name(), room.description(), room.ticketPrice(),
                                room.currency(), room.timezone(), room.scheduleRule(), room.sessionCapacity(),
                                room.maxTicketsPerPlayer(), room.ticketSalesCloseOnSessionStart(),
                                room.allowMultipleWinnersPerPrize(), room.active(), room.configuredPatterns(),
                                room.configuredPrizes().stream().map(prize -> new BingoPrizeConfigRequest(
                                                prize.prizeType(), prize.amount(), prize.settlementPath())).toList(),
                                new BigDecimal("45.00"), room.version());
                bingoGameService.updateRoom(room.id(), changedRoom);
                assertEquals(new BigDecimal("12.50"), gameSessionRepository.findById(inherited.id()).orElseThrow()
                                .getPrizePercentageSnapshot());
                assertEquals(new BigDecimal("35.25"), gameSessionRepository.findById(overridden.id()).orElseThrow()
                                .getPrizePercentageSnapshot());

                var sessionUpdate = new GameSessionUpdateRequest(inherited.sessionName(),
                                inherited.scheduledStartAt(), GameSessionState.DRAFT, inherited.configuredPatterns(),
                                inherited.configuredPrizes().stream().map(prize -> new BingoPrizeConfigRequest(
                                                prize.prizeType(), prize.amount(), prize.settlementPath())).toList(),
                                inherited.ticketPrice(), inherited.currency(), inherited.sessionCapacity(),
                                inherited.maxTicketsPerPlayer(), true, inherited.allowMultipleWinnersPerPrize(),
                                new BigDecimal("22.00"), inherited.version());
                var updatedSession = bingoGameService.updateSession(inherited.id(), sessionUpdate);
                assertEquals(new BigDecimal("22.00"), updatedSession.prizePercentage());
        }

        @Test
        void roomConfigurationRejectsStaleVersionsWithoutOverwritingTheLatestValues() {
                var room = bingoGameService.createRoom(roomRequest("Versioned room configuration", 2, 2, true));
                var firstUpdate = new BingoRoomRequest(room.name(), room.description(), new BigDecimal("5.00"),
                                room.currency(), room.timezone(), room.scheduleRule(), room.sessionCapacity(),
                                room.maxTicketsPerPlayer(), room.ticketSalesCloseOnSessionStart(),
                                room.allowMultipleWinnersPerPrize(), room.active(), room.configuredPatterns(),
                                room.configuredPrizes().stream().map(prize -> new BingoPrizeConfigRequest(
                                                prize.prizeType(), prize.amount(), prize.settlementPath()))
                                                .toList(),
                                room.version());
                var updated = bingoGameService.updateRoom(room.id(), firstUpdate);
                assertEquals(room.version() + 1, updated.version());
                assertEquals(new BigDecimal("5.00"), updated.ticketPrice());

                var staleUpdate = new BingoRoomRequest(room.name(), room.description(), new BigDecimal("8.00"),
                                room.currency(), room.timezone(), room.scheduleRule(), room.sessionCapacity(),
                                room.maxTicketsPerPlayer(), room.ticketSalesCloseOnSessionStart(),
                                room.allowMultipleWinnersPerPrize(), room.active(), room.configuredPatterns(),
                                firstUpdate.configuredPrizes(), room.version());
                var failure = assertThrows(ConflictException.class,
                                () -> bingoGameService.updateRoom(room.id(), staleUpdate));

                assertEquals("ROOM_VERSION_CONFLICT", failure.getCode());
                var persisted = bingoGameService.getRoom(room.id());
                assertEquals(updated.version(), persisted.version());
                assertEquals(new BigDecimal("5.00"), persisted.ticketPrice());
        }

        @Test
        void roomsCannotDisableSessionStartTicketCutoffAndLegacyRoomCreatesCurrentSessions() {
                var createRequest = roomRequest("Cutoff required room", 2, 2, true);
                var invalidCreate = new BingoRoomRequest(createRequest.name(), createRequest.description(),
                                createRequest.ticketPrice(), createRequest.currency(), createRequest.timezone(),
                                createRequest.scheduleRule(), createRequest.sessionCapacity(),
                                createRequest.maxTicketsPerPlayer(), false, createRequest.allowMultipleWinnersPerPrize(),
                                createRequest.active(), createRequest.configuredPatterns(), createRequest.configuredPrizes(),
                                null);
                var createFailure = assertThrows(BadRequestException.class,
                                () -> bingoGameService.createRoom(invalidCreate));
                assertEquals("TICKET_SALES_MUST_CLOSE_AT_SESSION_START", createFailure.getCode());

                var room = bingoGameService.createRoom(createRequest);
                var invalidUpdate = new BingoRoomRequest(room.name(), room.description(), room.ticketPrice(),
                                room.currency(), room.timezone(), room.scheduleRule(), room.sessionCapacity(),
                                room.maxTicketsPerPlayer(), false, room.allowMultipleWinnersPerPrize(), room.active(),
                                room.configuredPatterns(), room.configuredPrizes().stream().map(prize ->
                                                new BingoPrizeConfigRequest(prize.prizeType(), prize.amount(),
                                                                prize.settlementPath())).toList(),
                                room.version());
                var updateFailure = assertThrows(BadRequestException.class,
                                () -> bingoGameService.updateRoom(room.id(), invalidUpdate));
                assertEquals("TICKET_SALES_MUST_CLOSE_AT_SESSION_START", updateFailure.getCode());
                assertTrue(bingoGameService.getRoom(room.id()).ticketSalesCloseOnSessionStart());

                jdbcTemplate.update("update bingo_rooms set ticket_sales_close_on_session_start = false where id = ?",
                                room.id());
                entityManager.clear();
                assertFalse(bingoGameService.getRoom(room.id()).ticketSalesCloseOnSessionStart());
                var requestedOpenSales = new GameSessionRequest("Open sales request", Instant.now().plusSeconds(7200),
                                GameSessionState.DRAFT, new BigDecimal("4.00"), "ETB", 1, 10, false, true,
                                List.of(BingoPatternType.LINE), List.of(new BingoPrizeConfigRequest(
                                                BingoPatternType.LINE, new BigDecimal("0.10"),
                                                PrizeSettlementPath.PLAYER_WALLET)));
                var sessionFailure = assertThrows(BadRequestException.class,
                                () -> bingoGameService.createSession(room.id(), requestedOpenSales));
                assertEquals("TICKET_SALES_MUST_CLOSE_AT_SESSION_START", sessionFailure.getCode());
                var newSession = bingoGameService.createSession(room.id(), sessionRequest(GameSessionState.DRAFT));
                assertTrue(newSession.ticketSalesCloseOnSessionStart());

                var updateWithSalesOpen = new GameSessionUpdateRequest(newSession.sessionName(),
                                newSession.scheduledStartAt(), GameSessionState.DRAFT,
                                newSession.configuredPatterns(), newSession.configuredPrizes().stream().map(prize ->
                                                new BingoPrizeConfigRequest(prize.prizeType(), prize.amount(),
                                                                prize.settlementPath())).toList(),
                                newSession.ticketPrice(), newSession.currency(), newSession.sessionCapacity(),
                                newSession.maxTicketsPerPlayer(), false,
                                newSession.allowMultipleWinnersPerPrize(), newSession.version());
                var updated = bingoGameService.updateSession(newSession.id(), updateWithSalesOpen);
                assertTrue(updated.ticketSalesCloseOnSessionStart());
        }

        @Test
        void roomMoneyMustFitTheTwoDecimalEtbMinorUnit() throws Exception {
                String adminToken = loginToken("0911000201", "123456");
                ObjectNode invalidRoom = (ObjectNode) objectMapper.valueToTree(roomRequest(
                                "Invalid precision room", 2, 2, true));
                invalidRoom.put("ticketPrice", new BigDecimal("1.001"));
                ((ObjectNode) invalidRoom.withArray("configuredPrizes").get(0)).put("amount", new BigDecimal("0.001"));

                mockMvc.perform(post("/api/v1/admin/rooms")
                                .header("Authorization", "Bearer " + adminToken)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(invalidRoom)))
                                .andExpect(status().isBadRequest())
                                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
                assertTrue(bingoRoomRepository.findAll().stream()
                                .noneMatch(room -> room.getName().equals("Invalid precision room")));
        }

        @Test
        void concurrentRoomConfigurationUpdatesCannotSilentlyOverwriteEachOther() throws Exception {
                var room = bingoGameService.createRoom(roomRequest("Concurrent room update", 2, 2, true));
                var updateA = roomUpdateRequest(room, new BigDecimal("5.00"));
                var updateB = roomUpdateRequest(room, new BigDecimal("7.00"));
                ExecutorService executor = Executors.newFixedThreadPool(2);
                CountDownLatch ready = new CountDownLatch(2);
                CountDownLatch start = new CountDownLatch(1);
                Future<String> first = executor.submit(() -> updateRoomAttempt(room.id(), updateA, ready, start));
                Future<String> second = executor.submit(() -> updateRoomAttempt(room.id(), updateB, ready, start));
                ready.await(10, TimeUnit.SECONDS);
                start.countDown();
                List<String> outcomes = List.of(first.get(20, TimeUnit.SECONDS), second.get(20, TimeUnit.SECONDS));
                executor.shutdownNow();

                assertEquals(1, outcomes.stream().filter("UPDATED"::equals).count());
                assertEquals(1, outcomes.stream().filter("CONFLICT"::equals).count());
                var persisted = bingoGameService.getRoom(room.id());
                assertEquals(1, persisted.version());
                assertTrue(persisted.ticketPrice().compareTo(new BigDecimal("5.00")) == 0
                                || persisted.ticketPrice().compareTo(new BigDecimal("7.00")) == 0);
        }

        private String updateRoomAttempt(Long roomId, BingoRoomRequest request, CountDownLatch ready,
                        CountDownLatch start) throws Exception {
                ready.countDown();
                start.await(10, TimeUnit.SECONDS);
                try {
                        bingoGameService.updateRoom(roomId, request);
                        return "UPDATED";
                } catch (ConflictException | OptimisticLockingFailureException exception) {
                        return "CONFLICT";
                }
        }

        private BingoRoomRequest roomUpdateRequest(com.bakaroo.bingo.backend.feature.game.dto.BingoRoomResponse room,
                        BigDecimal ticketPrice) {
                return new BingoRoomRequest(room.name(), room.description(), ticketPrice, room.currency(),
                                room.timezone(), room.scheduleRule(), room.sessionCapacity(), room.maxTicketsPerPlayer(),
                                room.ticketSalesCloseOnSessionStart(), room.allowMultipleWinnersPerPrize(), room.active(),
                                room.configuredPatterns(), room.configuredPrizes().stream().map(prize ->
                                                new BingoPrizeConfigRequest(prize.prizeType(), prize.amount(),
                                                                prize.settlementPath())).toList(),
                                room.version());
        }

        @Test
        void sessionCreationCannotSkipIntoAnOperationalState() throws Exception {
                var room = bingoGameService.createRoom(roomRequest("Initial state guard room", 2, 2, true));
                String adminToken = loginToken("0911000201", "123456");
                var request = sessionRequest(GameSessionState.DRAWING);

                mockMvc.perform(post("/api/v1/admin/rooms/" + room.id() + "/sessions")
                                .header("Authorization", "Bearer " + adminToken)
                                .header("Idempotency-Key", "invalid-initial-state")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(request)))
                                .andExpect(status().isBadRequest())
                                .andExpect(jsonPath("$.code").value("INVALID_INITIAL_SESSION_STATE"));
                assertTrue(gameSessionRepository.findByRoomIdOrderByScheduledStartAtDesc(room.id()).isEmpty());
        }

        @Test
        void sessionCreationRejectsMissingRequiredFields() throws Exception {
                var room = bingoGameService.createRoom(roomRequest("Required session fields room", 2, 2, true));
                String adminToken = loginToken("0911000201", "123456");

                mockMvc.perform(post("/api/v1/admin/rooms/" + room.id() + "/sessions")
                                .header("Authorization", "Bearer " + adminToken)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"sessionName\":\"\",\"state\":\"DRAFT\"}"))
                                .andExpect(status().isBadRequest())
                                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
                assertTrue(gameSessionRepository.findByRoomIdOrderByScheduledStartAtDesc(room.id()).isEmpty());
        }

        @Test
        void nonAdminCannotChangeSessionState() throws Exception {
                var room = bingoGameService.createRoom(roomRequest("Session authorization room", 2, 2, true));
                var session = bingoGameService.createSession(room.id(), sessionRequest(GameSessionState.DRAFT));
                String playerToken = loginToken("0911000202", "123456");

                mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                                .put("/api/v1/admin/sessions/" + session.id() + "/state")
                                .header("Authorization", "Bearer " + playerToken)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(
                                                new GameSessionStateUpdateRequest(GameSessionState.OPEN, session.version()))))
                                .andExpect(status().isForbidden());
                assertEquals(GameSessionState.DRAFT,
                                gameSessionRepository.findById(session.id()).orElseThrow().getState());
        }

        @Test
        void roomChangesDoNotRewriteHistoricalSessionRulesOrTicketPrice() {
                var principal = new BingoUserPrincipal(adminUser);
                org.springframework.security.core.context.SecurityContextHolder.getContext().setAuthentication(
                                new org.springframework.security.authentication.UsernamePasswordAuthenticationToken(
                                                principal, null, principal.getAuthorities()));
                var room = bingoGameService.createRoom(roomRequest("Historical snapshot room", 5, 2, true));
                var session = bingoGameService.createSession(room.id(), sessionRequest(GameSessionState.DRAFT));
                var updatedRoom = bingoGameService.updateRoom(room.id(), roomUpdateRequest(room, new BigDecimal("9.00")));

                assertEquals(new BigDecimal("9.00"), updatedRoom.ticketPrice());
                var historical = bingoGameService.getSession(session.id());
                assertEquals(new BigDecimal("4.00"), historical.ticketPrice());
                assertEquals(List.of(BingoPatternType.LINE),
                                historical.configuredPatterns());
                assertEquals(0, historical.ticketCount());
        }

        @Test
        void falseClaimAfterGameStartsDisqualifiesTicketBeforeAnyBallAndDoesNotAwardPrize() {
                var room = bingoGameService.createRoom(roomRequest("Unverified claim room", 5, 2, true));
                var session = bingoGameService.createSession(room.id(), sessionRequest(GameSessionState.OPEN));
                var player = new BingoUserPrincipal(userRepository.findById(playerOne.getId()).orElseThrow());
                var admin = new BingoUserPrincipal(userRepository.findById(adminUser.getId()).orElseThrow());
                var purchased = bingoGameService.purchaseTicket(session.id(), player, "unverified-claim-ticket");
                bingoGameService.updateSessionState(session.id(), new GameSessionStateUpdateRequest(GameSessionState.STARTED));
                var claim = bingoGameService.submitWinClaim(purchased.body().ticket().id(), player,
                                new WinClaimRequest(BingoPatternType.LINE), "unverified-claim-key").body();
                assertEquals(WinClaimStatus.DISQUALIFIED, claim.status());
                assertEquals("CLAIM_DOES_NOT_MATCH_DRAWN_NUMBERS", claim.serverValidationCode());
                assertEquals(1, winClaimRepository.count());
                assertEquals(1, notificationCount("WIN_CLAIM_VALIDATION_FAILED", playerOne.getId()));
                assertTrue(prizeEntitlementRepository.findAll().isEmpty());
                assertTrue(walletTransactionRepository.findAll().stream().noneMatch(transaction ->
                                transaction.getTransactionType() == WalletTransactionType.PRIZE_CREDIT));
        }

        @Test
        void concurrentCreationForTheSameRoomAndStartTimeProducesOnlyOneSession() throws Exception {
                var room = bingoGameService.createRoom(roomRequest("Concurrent schedule room", 2, 2, true));
                Instant scheduledStart = Instant.now().plusSeconds(7200);
                var request = new GameSessionRequest("Concurrent schedule session", scheduledStart,
                                GameSessionState.DRAFT, null, null, null, null, null, null, null, null);
                ExecutorService executor = Executors.newFixedThreadPool(2);
                CountDownLatch ready = new CountDownLatch(2);
                CountDownLatch start = new CountDownLatch(1);
                Future<String> first = executor.submit(() -> createSessionAttempt(room.id(), request, ready, start));
                Future<String> second = executor.submit(() -> createSessionAttempt(room.id(), request, ready, start));
                ready.await(10, TimeUnit.SECONDS);
                start.countDown();
                List<String> outcomes = List.of(first.get(20, TimeUnit.SECONDS), second.get(20, TimeUnit.SECONDS));
                executor.shutdownNow();

                assertEquals(1, outcomes.stream().filter("CREATED"::equals).count());
                assertEquals(1, outcomes.stream().filter("CONFLICT"::equals).count());
                assertEquals(1, gameSessionRepository.findByRoomIdOrderByScheduledStartAtDesc(room.id()).size());
        }

        private String createSessionAttempt(Long roomId, GameSessionRequest request, CountDownLatch ready,
                        CountDownLatch start) throws Exception {
                ready.countDown();
                start.await(10, TimeUnit.SECONDS);
                try {
                        bingoGameService.createSession(roomId, request);
                        return "CREATED";
                } catch (ConflictException exception) {
                        return "CONFLICT";
                }
        }

        private String purchaseAttempt(Long sessionId, BingoUserPrincipal principal, String key, CountDownLatch ready,
                        CountDownLatch start) throws Exception {
                ready.countDown();
                start.await(10, TimeUnit.SECONDS);
                try {
                        bingoGameService.purchaseTicket(sessionId, principal, key);
                        return "OK";
                } catch (Exception exception) {
                        return "CONFLICT";
                }
        }

        private PurchaseOutcome purchaseSingleAttempt(Long sessionId, BingoUserPrincipal principal, String key,
                        CountDownLatch ready, CountDownLatch start) throws Exception {
                ready.countDown();
                if (!start.await(10, TimeUnit.SECONDS)) {
                        throw new IllegalStateException("Purchase race did not begin");
                }
                try {
                        var result = bingoGameService.purchaseTicket(
                                        sessionId, principal, key, new BigDecimal("4.00"), "ETB");
                        return new PurchaseOutcome(true, List.of(result.body().ticket().id()), null);
                } catch (ConflictException failure) {
                        return new PurchaseOutcome(false, List.of(), failure.getCode());
                }
        }

        private PurchaseOutcome purchaseBulkAttempt(Long sessionId, BingoUserPrincipal principal, String key,
                        int count, CountDownLatch ready, CountDownLatch start) throws Exception {
                ready.countDown();
                if (!start.await(10, TimeUnit.SECONDS)) {
                        throw new IllegalStateException("Purchase race did not begin");
                }
                try {
                        var result = bingoGameService.purchaseTickets(
                                        sessionId,
                                        principal,
                                        new com.bakaroo.bingo.backend.feature.game.dto.TicketBulkPurchaseRequest(count),
                                        key,
                                        new BigDecimal("4.00"),
                                        "ETB");
                        return new PurchaseOutcome(true,
                                        result.body().tickets().stream().map(ticket -> ticket.id()).toList(), null);
                } catch (ConflictException failure) {
                        return new PurchaseOutcome(false, List.of(), failure.getCode());
                }
        }

        private Long purchaseSingleReplay(Long sessionId, BingoUserPrincipal principal, String key,
                        CountDownLatch ready, CountDownLatch start) throws Exception {
                ready.countDown();
                if (!start.await(10, TimeUnit.SECONDS)) {
                        throw new IllegalStateException("Idempotency race did not begin");
                }
                return bingoGameService.purchaseTicket(
                                sessionId, principal, key, new BigDecimal("4.00"), "ETB")
                                .body().ticket().id();
        }

        private long ticketPurchaseTransactionCount(Long sessionId) {
                Long count = jdbcTemplate.queryForObject("""
                        select count(*)
                        from wallet_transactions w
                        join bingo_tickets t on t.id=w.reference_id
                        where w.reference_type='BINGO_TICKET'
                          and w.transaction_type='TICKET_PURCHASE_DEBIT'
                          and t.session_id=?
                        """, Long.class, sessionId);
                return count == null ? 0 : count;
        }

        private long ticketRefundTransactionCount(Long sessionId) {
                Long count = jdbcTemplate.queryForObject("""
                        select count(*)
                        from wallet_transactions w
                        join bingo_tickets t on t.id=w.reference_id
                        where w.reference_type='CANCELLED_TICKET'
                          and w.transaction_type='TICKET_REFUND_CREDIT'
                          and t.session_id=?
                        """, Long.class, sessionId);
                return count == null ? 0 : count;
        }

        private TicketLedgerSummary ticketSaleJournalSummary(Long sessionId) {
                return jdbcTemplate.queryForObject("""
                        select count(distinct j.id), coalesce(sum(l.debit_amount),0.00),
                               coalesce(sum(l.credit_amount),0.00)
                        from financial_ledger_journals j
                        join financial_ledger_journal_lines l on l.journal_id=j.id
                        where j.source_type='BINGO_TICKET' and j.event_type='TICKET_SALE'
                          and j.source_id in (select cast(t.id as char) from bingo_tickets t where t.session_id=?)
                        """, (rs, row) -> new TicketLedgerSummary(
                                rs.getLong(1), rs.getBigDecimal(2), rs.getBigDecimal(3)), sessionId);
        }

        private TicketLedgerSummary ticketSaleJournalSummaryForOwner(Long ownerId) {
                return jdbcTemplate.queryForObject("""
                        select count(distinct j.id), coalesce(sum(l.debit_amount),0.00),
                               coalesce(sum(l.credit_amount),0.00)
                        from financial_ledger_journals j
                        join financial_ledger_journal_lines l on l.journal_id=j.id
                        where j.source_type='BINGO_TICKET' and j.event_type='TICKET_SALE'
                          and j.source_id in (select cast(t.id as char) from bingo_tickets t where t.owner_id=?)
                        """, (rs, row) -> new TicketLedgerSummary(
                                rs.getLong(1), rs.getBigDecimal(2), rs.getBigDecimal(3)), ownerId);
        }

        private TicketLedgerSummary ticketLifecycleJournalSummary(Long sessionId) {
                return jdbcTemplate.queryForObject("""
                        select count(distinct j.id), coalesce(sum(l.debit_amount),0.00),
                               coalesce(sum(l.credit_amount),0.00)
                        from financial_ledger_journals j
                        join financial_ledger_journal_lines l on l.journal_id=j.id
                        where (j.source_type='BINGO_TICKET' and j.event_type='TICKET_SALE'
                               and j.source_id in
                                   (select cast(t.id as char) from bingo_tickets t where t.session_id=?))
                           or (j.source_type='LEDGER_REVERSAL' and j.event_type='FULL_REVERSAL'
                               and j.reversal_of_journal_id in
                                   (select original.id from financial_ledger_journals original
                                    where original.source_type='BINGO_TICKET' and original.event_type='TICKET_SALE'
                                      and original.source_id in
                                          (select cast(t.id as char) from bingo_tickets t where t.session_id=?)))
                        """, (rs, row) -> new TicketLedgerSummary(
                                rs.getLong(1), rs.getBigDecimal(2), rs.getBigDecimal(3)), sessionId, sessionId);
        }

        private long notificationEventCount(String eventType) {
                Long count = jdbcTemplate.queryForObject(
                                "select count(*) from notification_events where event_type=?",
                                Long.class, eventType);
                return count == null ? 0 : count;
        }

        private long reminderScheduleCount(Long sessionId, Long playerId) {
                Long count = jdbcTemplate.queryForObject("""
                        select count(*) from game_notification_schedules
                        where game_session_id=? and user_id=? and notification_type='GAME_UPCOMING_REMINDER'
                        """, Long.class, sessionId, playerId);
                return count == null ? 0 : count;
        }

        private void enableGameReminders() {
                jdbcTemplate.update("update game_reminder_settings set enabled=1,scheduling_range_days=30 where id=1");
                jdbcTemplate.update("update game_reminder_intervals set enabled=1 where minutes_before=10");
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

        @Test
        void concurrentApprovalCannotDuplicateAnAward() throws Exception {
                var room = bingoGameService.createRoom(roomRequest("Concurrent review", 2, 2, true));
                var session = bingoGameService.createSession(room.id(), sessionRequest(GameSessionState.OPEN));
                var player = new BingoUserPrincipal(playerOne);
                var financeApprover = new BingoUserPrincipal(financeChecker);
                var purchase = bingoGameService.purchaseTicket(session.id(), player, "review-fixture");
                assertEquals(1, notificationCount("TICKET_PURCHASED", playerOne.getId()));
                Ticket ticket = ticketRepository.findById(purchase.body().ticket().id()).orElseThrow();
                bingoGameService.updateSessionState(session.id(), new GameSessionStateUpdateRequest(GameSessionState.STARTED));
                int sequence = 0;
                for (Integer number : winningLineNumbers(ticket.getGridJson())) {
                        DrawEvent draw = new DrawEvent(); draw.setSession(gameSessionRepository.findById(session.id()).orElseThrow());
                        draw.setSequenceNo(++sequence); draw.setNumberDrawn(number); draw.setDrawnAt(Instant.now());
                        draw.setOperationId(java.util.UUID.randomUUID().toString()); drawEventRepository.save(draw);
                }
                var claim = bingoGameService.submitWinClaim(ticket.getId(), player,
                                new WinClaimRequest(BingoPatternType.LINE), UUID.randomUUID().toString()).body();
                DrawEvent latestDraw = drawEventRepository.findTopBySessionIdOrderBySequenceNoDesc(session.id())
                                .orElseThrow();
                latestDraw.setDrawnAt(Instant.now().minusSeconds(30));
                drawEventRepository.saveAndFlush(latestDraw);
                assertTrue(claim.serverValidationPassed());
                assertEquals(1, notificationCount("WIN_CLAIM_SUBMITTED", playerOne.getId()));
                ExecutorService workers = Executors.newFixedThreadPool(2);
                CountDownLatch ready = new CountDownLatch(2), go = new CountDownLatch(1);
                java.util.concurrent.Callable<String> decision = () -> {
                        ready.countDown(); go.await(5, TimeUnit.SECONDS);
                        try { bingoGameService.reviewWinClaim(claim.id(), financeApprover, new WinClaimReviewRequest("Verified"), true); return "APPROVED"; }
                        catch (ConflictException failure) { return failure.getCode(); }
                };
                try {
                        Future<String> first = workers.submit(decision), second = workers.submit(decision);
                        assertTrue(ready.await(5, TimeUnit.SECONDS)); go.countDown();
                        var results = List.of(first.get(15, TimeUnit.SECONDS), second.get(15, TimeUnit.SECONDS));
                        assertTrue(results.contains("APPROVED")); assertTrue(results.contains("WIN_CLAIM_ALREADY_REVIEWED"));
                        assertEquals(1, prizeEntitlementRepository.count());
                        assertEquals(1, notificationCount("WIN_CLAIM_APPROVED", playerOne.getId()));
                } finally { workers.shutdownNow(); }
        }

        @Test
        void bulkTicketPurchaseCreatesOneSummarizedNotificationAndRetriesDoNotDuplicateIt() {
                var room = bingoGameService.createRoom(roomRequest("Bulk notice", 2, 4, true));
                var session = bingoGameService.createSession(room.id(), sessionRequest(GameSessionState.OPEN, 2));
                var player = new BingoUserPrincipal(playerOne);
                var request = new com.bakaroo.bingo.backend.feature.game.dto.TicketBulkPurchaseRequest(2);
                bingoGameService.purchaseTickets(session.id(), player, request, "bulk-notice-key");
                bingoGameService.purchaseTickets(session.id(), player, request, "bulk-notice-key");
                assertEquals(2, ticketRepository.countBySessionIdAndOwnerId(session.id(), playerOne.getId()));
                assertEquals(1, notificationCount("TICKET_PURCHASED", playerOne.getId()));
        }

        @Test
        void ticketPurchaseFingerprintsIncludeExpectedQuoteHeaders() {
                var room = bingoGameService.createRoom(roomRequest("Quote fingerprint", 4, 4, true));
                var singleSession = bingoGameService.createSession(room.id(), sessionRequest(GameSessionState.OPEN));
                var player = new BingoUserPrincipal(playerOne);
                var firstSingle = bingoGameService.purchaseTicket(singleSession.id(), player, "single-quote-key",
                                new BigDecimal("4.00"), "ETB");
                var singleReplay = bingoGameService.purchaseTicket(singleSession.id(), player, "single-quote-key",
                                new BigDecimal("4.00"), "ETB");
                assertEquals(firstSingle.body().ticket().id(), singleReplay.body().ticket().id());
                assertEquals("IDEMPOTENCY_KEY_REUSED", assertThrows(ConflictException.class,
                                () -> bingoGameService.purchaseTicket(singleSession.id(), player, "single-quote-key",
                                                new BigDecimal("5.00"), "ETB")).getCode());
                assertEquals("IDEMPOTENCY_KEY_REUSED", assertThrows(ConflictException.class,
                                () -> bingoGameService.purchaseTicket(singleSession.id(), player, "single-quote-key",
                                                new BigDecimal("4.00"), "USD")).getCode());
                assertEquals(1, ticketRepository.countBySessionId(singleSession.id()));

                var bulkSession = bingoGameService.createSession(room.id(), sessionRequest(GameSessionState.OPEN, 4));
                var bulkRequest = new com.bakaroo.bingo.backend.feature.game.dto.TicketBulkPurchaseRequest(2);
                var firstBulk = bingoGameService.purchaseTickets(bulkSession.id(), player, bulkRequest,
                                "bulk-quote-key", new BigDecimal("4.00"), "ETB");
                var bulkReplay = bingoGameService.purchaseTickets(bulkSession.id(), player, bulkRequest,
                                "bulk-quote-key", new BigDecimal("4.00"), "ETB");
                assertEquals(firstBulk.body().tickets().stream().map(ticket -> ticket.id()).toList(),
                                bulkReplay.body().tickets().stream().map(ticket -> ticket.id()).toList());
                assertEquals("IDEMPOTENCY_KEY_REUSED", assertThrows(ConflictException.class,
                                () -> bingoGameService.purchaseTickets(bulkSession.id(), player, bulkRequest,
                                                "bulk-quote-key", new BigDecimal("5.00"), "ETB")).getCode());
                assertEquals("IDEMPOTENCY_KEY_REUSED", assertThrows(ConflictException.class,
                                () -> bingoGameService.purchaseTickets(bulkSession.id(), player, bulkRequest,
                                                "bulk-quote-key", new BigDecimal("4.00"), "USD")).getCode());
                assertEquals(2, ticketRepository.countBySessionId(bulkSession.id()));
        }

        private int notificationCount(String eventType, Long playerId) {
                Integer count = jdbcTemplate.queryForObject("""
                        select count(*) from notification_events e
                        join notifications n on n.event_id=e.id
                        join notification_recipients r on r.notification_id=n.id
                        where e.event_type=? and r.user_id=?
                        """, Integer.class, eventType, playerId);
                return count == null ? 0 : count;
        }

        private BingoRoomRequest roomRequest(String name, int sessionCapacity, int maxTicketsPerPlayer,
                        boolean active) {
                return new BingoRoomRequest(
                                name,
                                "Primary room",
                                new BigDecimal("4.00"),
                                "ETB",
                                "Africa/Addis_Ababa",
                                "0 0/30 * * * *",
                                sessionCapacity,
                                maxTicketsPerPlayer,
                                true,
                                true,
                                active,
                                List.of(BingoPatternType.LINE),
                                List.of(new BingoPrizeConfigRequest(BingoPatternType.LINE,
                                                new BigDecimal("10.00"), PrizeSettlementPath.PLAYER_WALLET)),
                                null);
        }

        private GameSessionRequest sessionRequest(GameSessionState state) {
                return sessionRequest(state, 1);
        }

        private GameSessionRequest sessionRequest(GameSessionState state, int sessionCapacity) {
                return new GameSessionRequest(
                                "Session One",
                                Instant.now().plusSeconds(3600),
                                state,
                                new BigDecimal("4.00"),
                                "ETB",
                                sessionCapacity,
                                10,
                                true,
                                true,
                                List.of(BingoPatternType.LINE),
                                List.of(new BingoPrizeConfigRequest(BingoPatternType.LINE,
                                                new BigDecimal("0.10"), PrizeSettlementPath.PLAYER_WALLET)));
        }

        private List<Integer> winningLineNumbers(String gridJson) throws Exception {
                List<List<Integer>> grid = objectMapper.readValue(gridJson,
                                new com.fasterxml.jackson.core.type.TypeReference<>() {
                                });
                return new ArrayList<>(
                                List.of(grid.get(0).get(0), grid.get(0).get(1), grid.get(0).get(2), grid.get(0).get(3),
                                                grid.get(0).get(4)));
        }

        private record PurchaseOutcome(boolean succeeded, List<Long> ticketIds, String errorCode) { }

        private record TicketLedgerSummary(long journalCount, BigDecimal debits, BigDecimal credits) { }
}
