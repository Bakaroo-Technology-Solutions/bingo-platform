package com.bakaroo.bingo.backend.feature.auth;

import com.bakaroo.bingo.backend.MySqlIntegrationTest;
import com.bakaroo.bingo.backend.feature.auth.dto.LoginRequest;
import com.bakaroo.bingo.backend.feature.auth.dto.RegisterRequest;
import com.bakaroo.bingo.backend.feature.auth.service.EthiopianPhoneNormalizer;
import com.bakaroo.bingo.backend.feature.auth.service.JwtService;
import com.bakaroo.bingo.backend.feature.game.repository.BingoRoomRepository;
import com.bakaroo.bingo.backend.feature.game.repository.DrawEventRepository;
import com.bakaroo.bingo.backend.feature.game.repository.GameSessionRepository;
import com.bakaroo.bingo.backend.feature.game.repository.PrizeEntitlementRepository;
import com.bakaroo.bingo.backend.feature.game.repository.TicketRepository;
import com.bakaroo.bingo.backend.feature.game.repository.WinClaimRepository;
import com.bakaroo.bingo.backend.feature.user.entity.AccountStatus;
import com.bakaroo.bingo.backend.feature.user.entity.User;
import com.bakaroo.bingo.backend.feature.user.entity.UserRole;
import com.bakaroo.bingo.backend.feature.user.repository.UserRepository;
import com.bakaroo.bingo.backend.feature.agent.repository.AgentFloatRepository;
import com.bakaroo.bingo.backend.feature.agent.repository.AgentRepository;
import com.bakaroo.bingo.backend.feature.agent.repository.AgentFloatTransactionRepository;
import com.bakaroo.bingo.backend.feature.agent.repository.PayoutVerificationRecordRepository;
import com.bakaroo.bingo.backend.feature.agent.entity.Agent;
import com.bakaroo.bingo.backend.feature.agent.entity.AgentFloat;
import com.bakaroo.bingo.backend.feature.agent.entity.AgentStatus;
import com.bakaroo.bingo.backend.feature.agent.dto.CommissionRuleRequest;
import com.bakaroo.bingo.backend.feature.agent.dto.AgentApplicationRequest;
import com.bakaroo.bingo.backend.feature.agent.dto.AgentLoginRequest;
import com.bakaroo.bingo.backend.feature.agent.repository.CommissionRuleRepository;
import com.bakaroo.bingo.backend.feature.support.repository.InternalNoteRepository;
import com.bakaroo.bingo.backend.feature.support.repository.SupportMessageRepository;
import com.bakaroo.bingo.backend.feature.support.repository.SupportTicketRepository;
import com.bakaroo.bingo.backend.feature.wallet.repository.DepositClaimRepository;
import com.bakaroo.bingo.backend.feature.wallet.repository.IdempotencyRecordRepository;
import com.bakaroo.bingo.backend.feature.wallet.repository.WalletRepository;
import com.bakaroo.bingo.backend.feature.wallet.repository.WalletTransactionRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Instant;
import java.util.Base64;
import java.util.Date;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import javax.crypto.SecretKey;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.test.web.servlet.MockMvc;

import static org.hamcrest.Matchers.hasSize;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
                "CORS_ALLOWED_ORIGINS=http://localhost:5174",
                "app.security.authentication.account-attempt-limit=3",
                "app.security.authentication.network-attempt-limit=100",
                "app.security.authentication.window=PT5S",
                "app.security.authentication.lockout=PT1S"
})
@AutoConfigureMockMvc
@ActiveProfiles("test")
class AuthSecurityIntegrationTest extends MySqlIntegrationTest {

        @Autowired
        MockMvc mockMvc;

        @Autowired
        ObjectMapper objectMapper;

        @Autowired
        UserRepository userRepository;

        @Autowired
        PasswordEncoder passwordEncoder;

        @Autowired
        @org.springframework.beans.factory.annotation.Qualifier("agentPinEncoder")
        PasswordEncoder agentPinEncoder;

        @Autowired
        EthiopianPhoneNormalizer phoneNormalizer;

        @Autowired
        JwtService jwtService;

        @Value("${app.security.jwt.secret}")
        String jwtSecret;

        @Autowired
        WalletTransactionRepository walletTransactionRepository;

        @Autowired
        DepositClaimRepository depositClaimRepository;

        @Autowired
        WalletRepository walletRepository;

        @Autowired
        IdempotencyRecordRepository idempotencyRecordRepository;
        @Autowired
        AgentFloatRepository agentFloatRepository;
        @Autowired
        AgentRepository agentRepository;

        @Autowired
        CommissionRuleRepository commissionRuleRepository;

        @Autowired
        SupportTicketRepository supportTicketRepository;

        @Autowired
        SupportMessageRepository supportMessageRepository;

        @Autowired
        InternalNoteRepository internalNoteRepository;

        @Autowired
        AgentFloatTransactionRepository agentFloatTransactionRepository;

        @Autowired
        PayoutVerificationRecordRepository payoutVerificationRecordRepository;

        @Autowired
        PrizeEntitlementRepository prizeEntitlementRepository;

        @Autowired
        WinClaimRepository winClaimRepository;

        @Autowired
        TicketRepository ticketRepository;

        @Autowired
        DrawEventRepository drawEventRepository;

        @Autowired
        GameSessionRepository gameSessionRepository;

        @Autowired
        BingoRoomRepository bingoRoomRepository;

        @Autowired
        org.springframework.jdbc.core.JdbcTemplate jdbcTemplate;

        @Autowired
        com.bakaroo.bingo.backend.feature.auth.service.AuthenticationAttemptThrottleService throttleService;

        @BeforeEach
        void setUp() {
                jdbcTemplate.update("delete from authentication_attempt_buckets");
                jdbcTemplate.update("delete from audit_log_entries");
                jdbcTemplate.update("delete from float_accounting_journal_lines");
                jdbcTemplate.update("delete from float_accounting_journals");
                jdbcTemplate.update("delete from float_top_up_verification_attempts");
                jdbcTemplate.update("delete from float_bank_statement_entries");
                jdbcTemplate.update("delete from agent_float_top_up_requests");
                jdbcTemplate.update("delete from float_receiving_bank_accounts");
                internalNoteRepository.deleteAllInBatch();
                supportMessageRepository.deleteAllInBatch();
                supportTicketRepository.deleteAllInBatch();
                walletTransactionRepository.deleteAllInBatch();
                jdbcTemplate.update("delete from signup_reward_grants");
                // Wallet adjustment rows reference users directly and must be cleared
                // before the shared integration fixture removes its user records.
                jdbcTemplate.update("delete from wallet_adjustment_accounting_journal_lines");
                jdbcTemplate.update("delete from wallet_adjustment_accounting_journals");
                jdbcTemplate.update("delete from wallet_adjustment_requests");
                jdbcTemplate.update("delete from wallet_transfers");
                jdbcTemplate.update("delete from signup_reward_policies");
                jdbcTemplate.update("delete from wallet_transfer_policies");
                depositClaimRepository.deleteAllInBatch();
                walletRepository.deleteAllInBatch();
                idempotencyRecordRepository.deleteAllInBatch();
                payoutVerificationRecordRepository.deleteAllInBatch();
                jdbcTemplate.update("delete from commission_accruals");
                commissionRuleRepository.deleteAllInBatch();
                agentFloatTransactionRepository.deleteAllInBatch();
                agentFloatRepository.deleteAllInBatch();
                agentRepository.deleteAllInBatch();
                prizeEntitlementRepository.deleteAllInBatch();
                winClaimRepository.deleteAllInBatch();
                drawEventRepository.deleteAllInBatch();
                ticketRepository.deleteAllInBatch();
                gameSessionRepository.deleteAllInBatch();
                bingoRoomRepository.deleteAllInBatch();
                userRepository.deleteAllInBatch();

                Instant now = Instant.now();
                User admin = User.create(
                                phoneNormalizer.normalize("0911000001"),
                                "Admin User",
                                passwordEncoder.encode("123456"),
                                AccountStatus.ACTIVE,
                                Set.of(UserRole.ADMIN),
                                now);
                admin.setEmail("qa-admin@example.test");
                userRepository.save(admin);

                userRepository.save(User.create(
                                phoneNormalizer.normalize("0911000002"),
                                "Agent User",
                                passwordEncoder.encode("AgentPass123!"),
                                AccountStatus.ACTIVE,
                                Set.of(UserRole.AGENT),
                                now));

                userRepository.save(User.create(
                                phoneNormalizer.normalize("0911000004"),
                                "Player User",
                                passwordEncoder.encode("123456"),
                                AccountStatus.ACTIVE,
                                Set.of(UserRole.PLAYER),
                                now));
        }

        @Test
        void registerLoginAndProtectionWork() throws Exception {
                String registerJson = """
                                {"displayName":" Player One ","phoneNumber":" 09 11 00 00 03 ","password":"123456","roles":["ADMIN"],"status":"SUSPENDED"}
                                """;

                String registrationJson = mockMvc.perform(post("/api/v1/auth/register")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(registerJson))
                                .andExpect(status().isCreated())
                                .andExpect(jsonPath("$.accessToken").exists())
                                .andExpect(jsonPath("$.user.displayName").value("Player One"))
                                .andExpect(jsonPath("$.user.phoneNumber").value("251911000003"))
                                .andExpect(jsonPath("$.user.roles[0]").value("PLAYER"))
                                .andExpect(jsonPath("$.user.status").value("ACTIVE"))
                                .andReturn().getResponse().getContentAsString();
                String registrationToken = objectMapper.readTree(registrationJson).path("accessToken").asText();

                String loginJson = objectMapper.writeValueAsString(new LoginRequest(
                                "0911000003",
                                "123456"));

                mockMvc.perform(post("/api/v1/auth/login")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(loginJson))
                                .andExpect(status().isConflict())
                                .andExpect(jsonPath("$.code").value("PLAYER_ALREADY_LOGGED_IN"));
                mockMvc.perform(post("/api/v1/auth/logout")
                                .header("Authorization", "Bearer " + registrationToken))
                                .andExpect(status().isNoContent());
                mockMvc.perform(get("/api/v1/auth/me")
                                .header("Authorization", "Bearer " + registrationToken))
                                .andExpect(status().isUnauthorized())
                                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));

                String loginResponse = mockMvc.perform(post("/api/v1/auth/login")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(loginJson))
                                .andExpect(status().isOk())
                                .andExpect(jsonPath("$.accessToken").exists())
                                .andExpect(jsonPath("$.tokenType").value("Bearer"))
                                .andExpect(jsonPath("$.expiresInSeconds").isNumber())
                                .andExpect(jsonPath("$.refreshToken").doesNotExist())
                                .andExpect(jsonPath("$.user.password").doesNotExist())
                                .andExpect(jsonPath("$.user.passwordHash").doesNotExist())
                                .andReturn()
                                .getResponse()
                                .getContentAsString();

                String playerToken = objectMapper.readTree(loginResponse).get("accessToken").asText();
                Long playerId = objectMapper.readTree(loginResponse).path("user").path("id").asLong();
                String loginAudit = jdbcTemplate.queryForObject("""
                                select metadata_json from audit_log_entries
                                where action = 'LOGIN' and target_id = ? order by id desc limit 1
                                """, String.class, playerId);
                org.junit.jupiter.api.Assertions.assertFalse(loginAudit.contains("123456"));
                org.junit.jupiter.api.Assertions.assertFalse(loginAudit.contains("eyJ"));
                org.junit.jupiter.api.Assertions.assertTrue(loginAudit.contains("[REDACTED]"));

                assertEquals(1, jdbcTemplate.queryForObject(
                                "select count(*) from wallets where owner_id = ?", Integer.class, playerId));
                assertEquals("ETB", jdbcTemplate.queryForObject(
                                "select currency from wallets where owner_id = ?", String.class, playerId));
                assertEquals(0, jdbcTemplate.queryForObject(
                                "select count(*) from wallet_transactions wt join wallets w on w.id = wt.wallet_id where w.owner_id = ?",
                                Integer.class, playerId));
                assertEquals(0, jdbcTemplate.queryForObject(
                                "select count(*) from wallets where owner_id = ? and (available_balance <> 0 or promotional_balance <> 0)",
                                Integer.class, playerId));
                assertEquals(0, jdbcTemplate.queryForObject(
                                "select count(*) from signup_reward_grants where player_id = ?", Integer.class, playerId));
                assertEquals(1, jdbcTemplate.queryForObject(
                                "select count(*) from audit_log_entries where target_id = ? and action = 'REGISTER'",
                                Integer.class, playerId));
                assertEquals(0, jdbcTemplate.queryForObject(
                                "select count(*) from users where id = ? and password_hash = ?",
                                Integer.class, playerId, "123456"));
                assertEquals(0, jdbcTemplate.queryForObject(
                                "select count(*) from audit_log_entries where target_id = ? and metadata_json like ?",
                                Integer.class, playerId, "%123456%"));

                mockMvc.perform(get("/api/v1/me")
                                .header("Authorization", "Bearer " + playerToken))
                                .andExpect(status().isOk())
                                .andExpect(jsonPath("$.user.phoneNumber").value("251911000003"));

                mockMvc.perform(get("/api/v1/admin/users")
                                .header("Authorization", "Bearer " + playerToken))
                                .andExpect(status().isForbidden())
                                .andExpect(jsonPath("$.correlationId").exists());
        }

        @Test
        void playerCanExplicitlyReplaceAnInaccessibleDeviceSession() throws Exception {
                String request = objectMapper.writeValueAsString(new LoginRequest("0911000004", "123456"));
                String firstToken = objectMapper.readTree(mockMvc.perform(post("/api/v1/auth/login")
                                .contentType(MediaType.APPLICATION_JSON).content(request))
                                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString())
                                .path("accessToken").asText();

                mockMvc.perform(post("/api/v1/auth/login")
                                .contentType(MediaType.APPLICATION_JSON).content(request))
                                .andExpect(status().isConflict())
                                .andExpect(jsonPath("$.code").value("PLAYER_ALREADY_LOGGED_IN"));

                String replacementToken = objectMapper.readTree(mockMvc.perform(
                                post("/api/v1/auth/login/replace-session")
                                        .contentType(MediaType.APPLICATION_JSON).content(request))
                                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString())
                                .path("accessToken").asText();

                mockMvc.perform(get("/api/v1/auth/me").header("Authorization", "Bearer " + firstToken))
                                .andExpect(status().isUnauthorized())
                                .andExpect(jsonPath("$.code").value("PLAYER_SESSION_REPLACED"));
                mockMvc.perform(get("/api/v1/auth/me").header("Authorization", "Bearer " + replacementToken))
                                .andExpect(status().isOk());
        }

        @Test
        void invalidRegistrationInputsAreRejectedWithoutPartialAccounts() throws Exception {
                mockMvc.perform(post("/api/v1/auth/register")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{}"))
                                .andExpect(status().isBadRequest());

                mockMvc.perform(post("/api/v1/auth/register")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("""
                                                {"displayName":"Malformed Phone","phoneNumber":"09x11-000-003","password":"123456"}
                                                """))
                                .andExpect(status().isBadRequest());

                mockMvc.perform(post("/api/v1/auth/register")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("""
                                                {"displayName":" ","phoneNumber":"0911000003","password":"123456"}
                                                """))
                                .andExpect(status().isBadRequest());

                mockMvc.perform(post("/api/v1/auth/register")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(new RegisterRequest(
                                                "A".repeat(121), "0911000003", "123456"))))
                                .andExpect(status().isBadRequest());

                mockMvc.perform(post("/api/v1/auth/register")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(new RegisterRequest(
                                                "Long Phone", "0".repeat(31), "123456"))))
                                .andExpect(status().isBadRequest());

                mockMvc.perform(post("/api/v1/auth/register")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("""
                                                {"displayName":"Invalid PIN","phoneNumber":"0911000003","password":"12345"}
                                                """))
                                .andExpect(status().isBadRequest());

                mockMvc.perform(post("/api/v1/auth/register")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("""
                                                {"displayName":"Invalid Type","phoneNumber":[],"password":"123456"}
                                                """))
                                .andExpect(status().isBadRequest());

                assertEquals(0, jdbcTemplate.queryForObject("select count(*) from users where display_name in (?, ?, ?)",
                                Integer.class, "Malformed Phone", "Invalid PIN", "Invalid Type"));
                assertEquals(0, jdbcTemplate.queryForObject(
                                "select count(*) from wallets w join users u on u.id = w.owner_id where u.normalized_phone = ?",
                                Integer.class, "251911000003"));
        }

        @Test
        void walletInitializationFailureRollsBackPlayerRegistration() throws Exception {
                String phone = "251930300003";
                jdbcTemplate.execute("alter table wallets add constraint chk_module03a_wallet_failure check (owner_id < 0)");
                try {
                        mockMvc.perform(post("/api/v1/auth/register")
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .content("""
                                                        {"displayName":"Rollback Player","phoneNumber":"%s","password":"123456"}
                                                        """.formatted(phone)))
                                        .andExpect(status().isInternalServerError());

                        assertEquals(0, jdbcTemplate.queryForObject(
                                        "select count(*) from users where normalized_phone = ?", Integer.class, phone));
                        assertEquals(0, jdbcTemplate.queryForObject(
                                        "select count(*) from wallets w join users u on u.id = w.owner_id where u.normalized_phone = ?",
                                        Integer.class, phone));
                        assertEquals(0, jdbcTemplate.queryForObject(
                                        "select count(*) from signup_reward_grants g join users u on u.id = g.player_id where u.normalized_phone = ?",
                                        Integer.class, phone));
                } finally {
                        jdbcTemplate.execute("alter table wallets drop check chk_module03a_wallet_failure");
                }
        }

        @Test
        void concurrentDuplicatePlayerRegistrationCreatesOnlyOneAccount() throws Exception {
                String phone = "251930300002";
                String requestBody = """
                                {"displayName":"Concurrent Player","phoneNumber":"%s","password":"123456"}
                                """.formatted(phone);
                CountDownLatch ready = new CountDownLatch(2);
                CountDownLatch start = new CountDownLatch(1);

                try (var executor = Executors.newFixedThreadPool(2)) {
                        var request = (java.util.concurrent.Callable<Integer>) () -> {
                                ready.countDown();
                                if (!start.await(5, TimeUnit.SECONDS)) {
                                        throw new IllegalStateException("Concurrent registration start timed out");
                                }
                                return mockMvc.perform(post("/api/v1/auth/register")
                                                .contentType(MediaType.APPLICATION_JSON)
                                                .content(requestBody))
                                                .andReturn().getResponse().getStatus();
                        };
                        var first = executor.submit(request);
                        var second = executor.submit(request);
                        assertEquals(true, ready.await(5, TimeUnit.SECONDS));
                        start.countDown();
                        var responses = java.util.List.of(
                                        first.get(15, TimeUnit.SECONDS),
                                        second.get(15, TimeUnit.SECONDS));
                        assertEquals(1L, responses.stream().filter(code -> code == 201).count(),
                                        "responses were " + responses);
                        assertEquals(1L, responses.stream().filter(code -> code == 409).count(),
                                        "responses were " + responses);
                }

                assertEquals(1, jdbcTemplate.queryForObject(
                                "select count(*) from users where normalized_phone = ?", Integer.class, phone));
                assertEquals(1, jdbcTemplate.queryForObject(
                                "select count(*) from wallets w join users u on u.id = w.owner_id where u.normalized_phone = ?",
                                Integer.class, phone));
        }

        @Test
        void floatRequestSubmissionAndAdminQueueAreRoleProtected() throws Exception {
                String playerToken = issueTokenFor("0911000004");
                String agentToken = issueTokenFor("0911000002");
                String adminToken = issueTokenFor("0911000001");
                User agentUser = userRepository.findByNormalizedPhone(phoneNormalizer.normalize("0911000002"))
                                .orElseThrow();
                Agent agent = agentRepository.save(Agent.create(agentUser, AgentStatus.APPROVED, "QA City",
                                "QA Territory", "TEST", "M02B-FLOAT-READ-001", null, null));
                agentFloatRepository.save(AgentFloat.create(agent, "ETB", new java.math.BigDecimal("17.00"),
                                java.math.BigDecimal.ZERO));
                String submission = """
                                {"amount":12.34,"currency":"ETB","note":"QA-M02B-SECURITY"}
                                """;

                mockMvc.perform(post("/api/v1/agent/float-top-up-requests")
                                .header("Authorization", "Bearer " + playerToken)
                                .header("Idempotency-Key", "m02b-player-top-up-denied")
                                .contentType(MediaType.APPLICATION_JSON).content(submission))
                                .andExpect(status().isForbidden());
                String[] invalidAmounts = { "0", "-1", "100000000000000000.00" };
                for (int index = 0; index < invalidAmounts.length; index++) {
                        mockMvc.perform(post("/api/v1/agent/float-top-up-requests")
                                        .header("Authorization", "Bearer " + agentToken)
                                        .header("Idempotency-Key", "m02b-invalid-amount-" + index)
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .content("{\"amount\":" + invalidAmounts[index]
                                                        + ",\"currency\":\"ETB\",\"note\":\"QA\"}"))
                                        .andExpect(status().isBadRequest());
                }
                mockMvc.perform(get("/api/v1/admin/agents/float-top-up-requests")
                                .header("Authorization", "Bearer " + playerToken))
                                .andExpect(status().isForbidden());
                mockMvc.perform(get("/api/v1/admin/agents/float-top-up-requests")
                                .header("Authorization", "Bearer " + agentToken))
                                .andExpect(status().isForbidden());
                mockMvc.perform(get("/api/v1/admin/agents/float-top-up-requests")
                                .header("Authorization", "Bearer " + adminToken))
                                .andExpect(status().isOk());
                mockMvc.perform(get("/api/v1/admin/agents/{agentId}/float", agent.getId())
                                .header("Authorization", "Bearer " + playerToken))
                                .andExpect(status().isForbidden());
                mockMvc.perform(get("/api/v1/admin/agents/{agentId}/float/history", agent.getId())
                                .header("Authorization", "Bearer " + agentToken))
                                .andExpect(status().isForbidden());
                mockMvc.perform(get("/api/v1/admin/agents/{agentId}/float", agent.getId())
                                .header("Authorization", "Bearer " + adminToken))
                                .andExpect(status().isOk())
                                .andExpect(jsonPath("$.availableBalance").value(17.00));
                assertEquals(0, jdbcTemplate.queryForObject("select count(*) from agent_float_top_up_requests",
                                Integer.class));
        }

        @Test
        void adminDashboardCountsOnlyActivePlayersAndAgentReadRoutesLoadLazyProfiles() throws Exception {
                Instant now = Instant.now();
                User pendingPlayer = User.create(phoneNormalizer.normalize("0911000005"), "Pending Player",
                                passwordEncoder.encode("123456"), AccountStatus.PENDING,
                                Set.of(UserRole.PLAYER), now);
                userRepository.save(pendingPlayer);

                User agentUser = userRepository.findByNormalizedPhone(phoneNormalizer.normalize("0911000002"))
                                .orElseThrow();
                Agent agent = agentRepository.save(Agent.create(agentUser, AgentStatus.APPROVED, "QA City",
                                "QA Territory", "TEST", "QA-DOC-02", null, null));

                String adminToken = issueTokenFor("0911000001");
                mockMvc.perform(get("/api/v1/admin/dashboard/metrics")
                                .header("Authorization", "Bearer " + adminToken))
                                .andExpect(status().isOk())
                                .andExpect(jsonPath("$.activePlayers").value(1));

                mockMvc.perform(get("/api/v1/admin/agents")
                                .header("Authorization", "Bearer " + adminToken))
                                .andExpect(status().isOk())
                                .andExpect(jsonPath("$.content", hasSize(1)))
                                .andExpect(jsonPath("$.content[0].agentId").value(agent.getId()))
                                .andExpect(jsonPath("$.content[0].displayName").value("Agent User"));

                mockMvc.perform(get("/api/v1/admin/agents/{agentId}", agent.getId())
                                .header("Authorization", "Bearer " + adminToken))
                                .andExpect(status().isOk())
                                .andExpect(jsonPath("$.agentId").value(agent.getId()))
                                .andExpect(jsonPath("$.displayName").value("Agent User"));
        }

        @Test
        void commissionRulesAreVersionedAndCurrentRuleCanBeReadAfterSaving() throws Exception {
                String adminToken = issueTokenFor("0911000001");
                String inactiveRule = objectMapper.writeValueAsString(new CommissionRuleRequest(0,
                                Instant.parse("2000-01-01T00:00:00Z"), false));

                mockMvc.perform(get("/api/v1/admin/agents/commission-rules/current")
                                .header("Authorization", "Bearer " + adminToken))
                                .andExpect(status().isOk())
                                .andExpect(jsonPath("$.versionNumber").value(0));

                mockMvc.perform(post("/api/v1/admin/agents/commission-rules")
                                .header("Authorization", "Bearer " + adminToken)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(inactiveRule))
                                .andExpect(status().isOk());
                mockMvc.perform(get("/api/v1/admin/agents/commission-rules/current")
                                .header("Authorization", "Bearer " + adminToken))
                                .andExpect(status().isOk())
                                .andExpect(jsonPath("$.versionNumber").value(1))
                                .andExpect(jsonPath("$.commissionRateBps").value(0))
                                .andExpect(jsonPath("$.active").value(false));

                mockMvc.perform(post("/api/v1/admin/agents/commission-rules")
                                .header("Authorization", "Bearer " + adminToken)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(inactiveRule))
                                .andExpect(status().isOk());
                mockMvc.perform(get("/api/v1/admin/agents/commission-rules/current")
                                .header("Authorization", "Bearer " + adminToken))
                                .andExpect(status().isOk())
                                .andExpect(jsonPath("$.versionNumber").value(2));
                assertEquals(2, commissionRuleRepository.count());
                mockMvc.perform(get("/api/v1/admin/agents/commission-rules/current")
                                .header("Authorization", "Bearer " + issueTokenFor("0911000004")))
                                .andExpect(status().isForbidden());
        }

        @Test
        void supportCanAccessAllowedAdminAreasButNotExcludedAreasOrRemovedFinanceRoleRoute() throws Exception {
                String suffix = Long.toString(System.nanoTime() % 100_000_000L);
                User supportUser = userRepository.save(User.create(
                                phoneNormalizer.normalize("09" + String.format("%08d", Long.parseLong(suffix))),
                                "Support Verification Target",
                                passwordEncoder.encode("NotUsedByAgentApp123!"),
                                AccountStatus.ACTIVE,
                                Set.of(UserRole.SUPPORT),
                                Instant.now()));
                String supportToken = jwtService.generateToken(supportUser);
                String adminToken = issueTokenFor("0911000001");

                mockMvc.perform(get("/api/v1/admin/dashboard/metrics")
                                .header("Authorization", "Bearer " + supportToken))
                                .andExpect(status().isOk());
                mockMvc.perform(get("/api/v1/admin/deposits").header("Authorization", "Bearer " + supportToken))
                                .andExpect(status().isOk());
                mockMvc.perform(get("/api/v1/admin/rooms").header("Authorization", "Bearer " + supportToken))
                                .andExpect(status().isForbidden());
                mockMvc.perform(get("/api/v1/admin/win-claims").header("Authorization", "Bearer " + supportToken))
                                .andExpect(status().isForbidden());
                mockMvc.perform(get("/api/v1/admin/prize-entitlements")
                                .header("Authorization", "Bearer " + supportToken))
                                .andExpect(status().isForbidden());
                mockMvc.perform(get("/api/v1/admin/wallet/signup-rewards/settings")
                                .header("Authorization", "Bearer " + supportToken))
                                .andExpect(status().isForbidden());
                mockMvc.perform(get("/api/v1/admin/wallet/signup-rewards/campaigns")
                                .header("Authorization", "Bearer " + supportToken))
                                .andExpect(status().isOk());
                mockMvc.perform(get("/api/v1/admin/wallet/signup-rewards/promotional-grants")
                                .header("Authorization", "Bearer " + supportToken))
                                .andExpect(status().isOk());
                mockMvc.perform(get("/api/v1/admin/wallet/signup-rewards/grants")
                                .header("Authorization", "Bearer " + supportToken))
                                .andExpect(status().isForbidden());
                mockMvc.perform(post("/api/v1/admin/wallet/signup-rewards/grants")
                                .header("Authorization", "Bearer " + supportToken)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"campaignId\":999999,\"playerId\":999999}"))
                                .andExpect(status().isNotFound())
                                .andExpect(jsonPath("$.code").value("PROMOTIONAL_REWARD_CAMPAIGN_NOT_FOUND"));
                mockMvc.perform(get("/api/v1/admin/wallet/transfers/settings")
                                .header("Authorization", "Bearer " + supportToken))
                                .andExpect(status().isForbidden());
                mockMvc.perform(get("/api/v1/admin/users").header("Authorization", "Bearer " + supportToken))
                                .andExpect(status().isForbidden());
                mockMvc.perform(get("/api/v1/admin/audit-logs")
                                .header("Authorization", "Bearer " + supportToken))
                                .andExpect(status().isForbidden());
                mockMvc.perform(get("/api/v1/admin/reports/audit-activity")
                                .header("Authorization", "Bearer " + supportToken))
                                .andExpect(status().isForbidden());
                mockMvc.perform(post("/api/v1/admin/deposits/999999/verify")
                                .header("Authorization", "Bearer " + supportToken)
                                .header("Idempotency-Key", "support-missing-deposit-verification")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"paymentReference\":\"TBR-NOT-FOUND\"}"))
                                .andExpect(status().isNotFound());
                mockMvc.perform(get("/api/v1/admin/deposits").header("Authorization", "Bearer " + adminToken))
                                .andExpect(status().isOk());
                mockMvc.perform(post("/api/v1/admin/deposits/999999/verify")
                                .header("Authorization", "Bearer " + adminToken)
                                .header("Idempotency-Key", "admin-missing-deposit-verification")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"paymentReference\":\"TBR-NOT-FOUND\"}"))
                                .andExpect(status().isNotFound());
                mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                                .post("/api/v1/admin/deposits/999999/approve")
                                .header("Authorization", "Bearer " + supportToken)
                                .header("Idempotency-Key", "support-approval-forbidden")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"reviewNote\":\"Synthetic access check\"}"))
                                .andExpect(status().isNotFound())
                                .andExpect(jsonPath("$.code").value("DEPOSIT_NOT_FOUND"));
                mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                                .delete("/api/v1/admin/users/{userId}/finance-roles", supportUser.getId())
                                .param("role", "SUPPORT")
                                .header("Authorization", "Bearer " + adminToken))
                                .andExpect(status().isNotFound());
                mockMvc.perform(get("/api/v1/me").header("Authorization", "Bearer " + supportToken))
                                .andExpect(status().isOk())
                                .andExpect(jsonPath("$.user.roles", hasSize(1)))
                                .andExpect(jsonPath("$.user.roles[0]").value("SUPPORT"));
        }

        @Test
        void adminCannotChangeSupportRoleAndSuspensionRevokesExistingTokens() throws Exception {
                String phone = String.format("09%08d", Math.floorMod(System.nanoTime(), 100_000_000L));
                String email = "qa-role-transition-" + UUID.randomUUID() + "@example.invalid";
                User target = User.create(phoneNormalizer.normalize(phone), "Role Transition Target",
                                passwordEncoder.encode("NotUsedByAgentApp123!"), AccountStatus.ACTIVE,
                                Set.of(UserRole.SUPPORT), Instant.now());
                target.setEmail(email);
                target = userRepository.save(target);
                String tokenIssuedAsSupport = jwtService.generateToken(target);
                String adminToken = issueTokenFor("0911000001");
                String updateUrl = "/api/v1/admin/users/" + target.getId();

                mockMvc.perform(get("/api/v1/admin/users").header("Authorization", "Bearer " + tokenIssuedAsSupport))
                                .andExpect(status().isForbidden());
                mockMvc.perform(put(updateUrl).header("Authorization", "Bearer " + issueTokenFor("0911000004"))
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"displayName\":\"Role Transition Target\",\"email\":\"" + email + "\","
                                                + "\"phoneNumber\":\"" + phone + "\",\"status\":\"ACTIVE\","
                                                + "\"roles\":[\"ADMIN\"]}"))
                                .andExpect(status().isForbidden());
                mockMvc.perform(put(updateUrl).header("Authorization", "Bearer " + adminToken)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"displayName\":\"Role Transition Target\",\"email\":\"" + email + "\","
                                                + "\"phoneNumber\":\"" + phone + "\",\"status\":\"ACTIVE\","
                                                + "\"roles\":[\"ADMIN\"]}"))
                                .andExpect(status().isConflict());
                mockMvc.perform(get("/api/v1/admin/users").header("Authorization", "Bearer " + tokenIssuedAsSupport))
                                .andExpect(status().isForbidden());
                mockMvc.perform(put(updateUrl).header("Authorization", "Bearer " + adminToken)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"displayName\":\"Role Transition Target\",\"email\":\"" + email + "\","
                                                + "\"phoneNumber\":\"" + phone + "\",\"status\":\"SUSPENDED\","
                                                + "\"roles\":[\"SUPPORT\"]}"))
                                .andExpect(status().isOk());
                mockMvc.perform(get("/api/v1/admin/support/tickets").header("Authorization", "Bearer " + tokenIssuedAsSupport))
                                .andExpect(status().isForbidden());
                assertEquals(2, jdbcTemplate.queryForObject(
                                "select count(*) from audit_log_entries where action='UPDATE_USER' and target_id=?",
                                Integer.class, target.getId()));
        }

        @Test
        void concurrentAdminRoleEscalationsAreRejectedWithoutChangingSupportRoles() throws Exception {
                String phone = String.format("09%08d", Math.floorMod(System.nanoTime(), 100_000_000L));
                String email = "qa-concurrent-role-" + UUID.randomUUID() + "@example.invalid";
                User target = userRepository.save(User.create(
                                phoneNormalizer.normalize(phone), "Concurrent Role Target",
                                passwordEncoder.encode("NotUsedByAgentApp123!"), AccountStatus.ACTIVE,
                                Set.of(UserRole.SUPPORT),
                                Instant.now()));
                target.setEmail(email);
                target = userRepository.save(target);
                String adminToken = issueTokenFor("0911000001");
                String url = "/api/v1/admin/users/" + target.getId();
                String promoteToAdmin = "{\"displayName\":\"Concurrent Role Target\",\"email\":\"" + email
                                + "\",\"phoneNumber\":\"" + phone
                                + "\",\"status\":\"ACTIVE\",\"roles\":[\"ADMIN\"]}";
                String addAdminRole = "{\"displayName\":\"Concurrent Role Target\",\"email\":\"" + email
                                + "\",\"phoneNumber\":\"" + phone
                                + "\",\"status\":\"ACTIVE\",\"roles\":[\"ADMIN\",\"SUPPORT\"]}";
                var executor = Executors.newFixedThreadPool(2);
                var ready = new CountDownLatch(2);
                var start = new CountDownLatch(1);
                try {
                        var promote = executor.submit(() -> {
                                ready.countDown();
                                start.await();
                                return mockMvc.perform(put(url).contentType(MediaType.APPLICATION_JSON)
                                                .content(promoteToAdmin)
                                                .header("Authorization", "Bearer " + adminToken))
                                                .andReturn().getResponse().getStatus();
                        });
                        var addRole = executor.submit(() -> {
                                ready.countDown();
                                start.await();
                                return mockMvc.perform(put(url).contentType(MediaType.APPLICATION_JSON)
                                                .content(addAdminRole)
                                                .header("Authorization", "Bearer " + adminToken))
                                                .andReturn().getResponse().getStatus();
                        });
                        org.junit.jupiter.api.Assertions.assertTrue(ready.await(5, TimeUnit.SECONDS));
                        start.countDown();
                        assertEquals(409, promote.get(20, TimeUnit.SECONDS));
                        assertEquals(409, addRole.get(20, TimeUnit.SECONDS));
                } finally {
                        executor.shutdownNow();
                }

                User saved = userRepository.findById(target.getId()).orElseThrow();
                assertEquals(Set.of(UserRole.SUPPORT), saved.getRoles());
                assertEquals(2, jdbcTemplate.queryForObject(
                                "select count(*) from audit_log_entries where action='UPDATE_USER' and target_id=?",
                                Integer.class, target.getId()));
        }

        @Test
        void agentApplicationApprovalAndSuspensionEnforceLifecycleAndAudit() throws Exception {
                String phone = "0911000601";
                AgentApplicationRequest application = new AgentApplicationRequest("M02A Agent One", phone,
                                "860001", "Addis Ababa", "Bole", "NID",
                                "M02A-NID-001", null, null);
                String requestJson = objectMapper.writeValueAsString(application);
                String responseJson = mockMvc.perform(post("/api/v1/agent/register")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(requestJson))
                                .andExpect(status().isCreated())
                                .andExpect(jsonPath("$.status").value("PENDING"))
                                .andExpect(jsonPath("$.idDocumentType").value("NID"))
                                .andReturn().getResponse().getContentAsString();
                var applicationResult = objectMapper.readTree(responseJson);
                long agentId = applicationResult.get("agentId").asLong();
                long userId = applicationResult.get("userId").asLong();
                User pendingUser = userRepository.findById(userId).orElseThrow();
                assertEquals(AccountStatus.PENDING, pendingUser.getStatus());
                org.junit.jupiter.api.Assertions.assertTrue(pendingUser.hasRole(UserRole.AGENT));
                assertEquals(0, jdbcTemplate.queryForObject("select count(*) from agent_floats where agent_id = ?",
                                Integer.class, agentId));
                assertEquals(0, jdbcTemplate.queryForObject("select count(*) from wallets where owner_id = ?",
                                Integer.class, userId));

                mockMvc.perform(post("/api/v1/agent/register").contentType(MediaType.APPLICATION_JSON)
                                .content(requestJson))
                                .andExpect(status().isConflict());
                AgentApplicationRequest duplicateDocument = new AgentApplicationRequest("Duplicate ID", "0911000602",
                                "860002", "Addis Ababa", "Bole", "nid",
                                "m02a-nid-001", null, null);
                mockMvc.perform(post("/api/v1/agent/register").contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(duplicateDocument)))
                                .andExpect(status().isConflict());
                AgentApplicationRequest invalidPhone = new AgentApplicationRequest("Bad Phone", "12345",
                                "860003", "Addis Ababa", "Bole", "NID",
                                "M02A-NID-003", null, null);
                mockMvc.perform(post("/api/v1/agent/register").contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(invalidPhone)))
                                .andExpect(status().isBadRequest());
                AgentApplicationRequest invalidPin = new AgentApplicationRequest("Bad PIN", "0911000604",
                                "12", "Addis Ababa", "Bole", "NID",
                                "M02A-NID-004", null, null);
                mockMvc.perform(post("/api/v1/agent/register").contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(invalidPin)))
                                .andExpect(status().isBadRequest());
                assertEquals(1, jdbcTemplate.queryForObject("select count(*) from users where id = ?", Integer.class,
                                userId));

                String pendingToken = jwtService.generateToken(pendingUser);
                mockMvc.perform(get("/api/v1/agent/dashboard").header("Authorization", "Bearer " + pendingToken))
                                .andExpect(status().isUnauthorized());
                mockMvc.perform(post("/api/v1/agent/login").contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(new AgentLoginRequest(phone, application.pin()))))
                                .andExpect(status().isUnauthorized());

                String playerToken = issueTokenFor("0911000004");
                String agentRoleToken = issueTokenFor("0911000002");
                mockMvc.perform(post("/api/v1/admin/agents/{agentId}/approve", agentId)
                                .header("Authorization", "Bearer " + playerToken))
                                .andExpect(status().isForbidden());
                mockMvc.perform(post("/api/v1/admin/agents/{agentId}/approve", agentId)
                                .header("Authorization", "Bearer " + agentRoleToken))
                                .andExpect(status().isForbidden());

                String adminToken = issueTokenFor("0911000001");
                String attemptedClientStatus = "{\"status\":\"SUSPENDED\",\"city\":\"Client City\"}";
                mockMvc.perform(post("/api/v1/admin/agents/{agentId}/approve", agentId)
                                .header("Authorization", "Bearer " + adminToken)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(attemptedClientStatus))
                                .andExpect(status().isOk())
                                .andExpect(jsonPath("$.status").value("APPROVED"));
                assertEquals(AgentStatus.APPROVED, agentRepository.findById(agentId).orElseThrow().getStatus());
                assertEquals("Addis Ababa", agentRepository.findById(agentId).orElseThrow().getCity());
                assertEquals(AccountStatus.ACTIVE, userRepository.findById(userId).orElseThrow().getStatus());
                assertEquals(1, jdbcTemplate.queryForObject(
                                "select count(*) from audit_log_entries where action = 'APPROVE_AGENT_APPLICATION' and target_id = ?",
                                Integer.class, agentId));
                assertEquals(1, jdbcTemplate.queryForObject("select count(*) from agent_floats where agent_id = ?",
                                Integer.class, agentId));

                User approvedUser = userRepository.findById(userId).orElseThrow();
                String originalPinHash = approvedUser.getAgentPinHash();
                mockMvc.perform(post("/api/v1/admin/users/{userId}/agent-pin", userId)
                                .header("Authorization", "Bearer " + playerToken)
                                .contentType(MediaType.APPLICATION_JSON).content("{\"pin\":\"731946\"}"))
                                .andExpect(status().isForbidden());
                mockMvc.perform(post("/api/v1/admin/users/{userId}/agent-pin", userId)
                                .header("Authorization", "Bearer " + agentRoleToken)
                                .contentType(MediaType.APPLICATION_JSON).content("{\"pin\":\"731946\"}"))
                                .andExpect(status().isForbidden());
                mockMvc.perform(post("/api/v1/admin/users/{userId}/agent-pin", userId)
                                .header("Authorization", "Bearer " + adminToken)
                                .contentType(MediaType.APPLICATION_JSON).content("{\"pin\":\"12\"}"))
                                .andExpect(status().isBadRequest());
                String pinResetResponse = mockMvc.perform(post("/api/v1/admin/users/{userId}/agent-pin", userId)
                                .header("Authorization", "Bearer " + adminToken)
                                .contentType(MediaType.APPLICATION_JSON).content("{\"pin\":\"731946\"}"))
                                .andExpect(status().isOk())
                                .andReturn().getResponse().getContentAsString();
                assertEquals("", pinResetResponse);
                String updatedPinHash = userRepository.findById(userId).orElseThrow().getAgentPinHash();
                org.junit.jupiter.api.Assertions.assertNotEquals(originalPinHash, updatedPinHash);
                org.junit.jupiter.api.Assertions.assertFalse(updatedPinHash.contains("731946"));
                org.junit.jupiter.api.Assertions.assertTrue(agentPinEncoder.matches("731946", updatedPinHash));
                org.junit.jupiter.api.Assertions.assertFalse(agentPinEncoder.matches("860001", updatedPinHash));
                assertEquals(1, jdbcTemplate.queryForObject(
                                "select count(*) from audit_log_entries where action='SET_AGENT_PIN' and target_id=?",
                                Integer.class, userId));
                String pinAuditMetadata = jdbcTemplate.queryForObject(
                                "select metadata_json from audit_log_entries where action='SET_AGENT_PIN' and target_id=? order by id desc limit 1",
                                String.class, userId);
                org.junit.jupiter.api.Assertions.assertFalse(pinAuditMetadata.contains("731946"));

                mockMvc.perform(post("/api/v1/admin/agents/{agentId}/approve", agentId)
                                .header("Authorization", "Bearer " + adminToken))
                                .andExpect(status().isConflict());
                mockMvc.perform(put("/api/v1/admin/users/{userId}", userId)
                                .header("Authorization", "Bearer " + adminToken)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"displayName\":\"M02A Agent One\",\"email\":\"agent@example.test\",\"phoneNumber\":\"0911000601\",\"status\":\"SUSPENDED\",\"roles\":[\"SUPPORT\"]}"))
                                .andExpect(status().isConflict());

                String loginJson = objectMapper.writeValueAsString(new AgentLoginRequest(phone, "860001"));
                org.junit.jupiter.api.Assertions.assertFalse(loginJson.contains("password"));
                mockMvc.perform(post("/api/v1/agent/login").contentType(MediaType.APPLICATION_JSON)
                                .content(loginJson))
                                .andExpect(status().isUnauthorized());
                mockMvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(new LoginRequest(phone, "123456"))))
                                .andExpect(status().isUnauthorized());
                String loginBody = mockMvc.perform(post("/api/v1/agent/login")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(new AgentLoginRequest(phone, "731946"))))
                                .andExpect(status().isOk())
                                .andReturn().getResponse().getContentAsString();
                String approvedToken = objectMapper.readTree(loginBody).get("accessToken").asText();
                mockMvc.perform(get("/api/v1/agent/dashboard").header("Authorization", "Bearer " + approvedToken))
                                .andExpect(status().isOk());
                mockMvc.perform(get("/api/v1/agent/float").header("Authorization", "Bearer " + approvedToken))
                                .andExpect(status().isOk());
                assertEquals(0, agentFloatRepository.findByAgentId(agentId).orElseThrow()
                                .getAvailableBalance().compareTo(java.math.BigDecimal.ZERO));

                mockMvc.perform(post("/api/v1/admin/agents/{agentId}/suspend", agentId)
                                .header("Authorization", "Bearer " + adminToken))
                                .andExpect(status().isOk())
                                .andExpect(jsonPath("$.status").value("SUSPENDED"));
                assertEquals(AccountStatus.SUSPENDED, userRepository.findById(userId).orElseThrow().getStatus());
                mockMvc.perform(get("/api/v1/agent/dashboard").header("Authorization", "Bearer " + approvedToken))
                                .andExpect(status().isForbidden());
                mockMvc.perform(get("/api/v1/agent/float").header("Authorization", "Bearer " + approvedToken))
                                .andExpect(status().isForbidden());
                mockMvc.perform(post("/api/v1/agent/float/transfers")
                                .header("Authorization", "Bearer " + approvedToken)
                                .header("Idempotency-Key", "m02a-suspended-float-transfer")
                                .contentType(MediaType.APPLICATION_JSON).content("{}"))
                                .andExpect(status().isForbidden());
                mockMvc.perform(post("/api/v1/agent/login").contentType(MediaType.APPLICATION_JSON)
                                .content(loginJson))
                                .andExpect(status().isUnauthorized());
                assertEquals(1, jdbcTemplate.queryForObject(
                                "select count(*) from audit_log_entries where action = 'ADMIN_SUSPEND_AGENT' and target_id = ?",
                                Integer.class, agentId));
                assertEquals(0, agentFloatRepository.findByAgentId(agentId).orElseThrow()
                                .getAvailableBalance().compareTo(java.math.BigDecimal.ZERO));
        }

        @Test
        void adminCanChangePlayerStatusAndRestrictedAccountsCannotLoginOrReuseJwt() throws Exception {
                User player = userRepository.findByNormalizedPhone(phoneNormalizer.normalize("0911000004"))
                                .orElseThrow();
                String adminToken = issueTokenFor("0911000001");
                String playerToken = issueTokenFor("0911000004");
                int walletCountBefore = jdbcTemplate.queryForObject(
                                "select count(*) from wallets where owner_id = ?", Integer.class, player.getId());

                mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put(
                                "/api/v1/admin/players/" + player.getId() + "/status")
                                .header("Authorization", "Bearer " + playerToken)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"status\":\"PENDING\",\"reason\":\"QA status enforcement\"}"))
                                .andExpect(status().isForbidden());

                for (String restrictedStatus : new String[] { "PENDING", "DISABLED" }) {
                        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put(
                                        "/api/v1/admin/players/" + player.getId() + "/status")
                                        .header("Authorization", "Bearer " + adminToken)
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .content("{\"status\":\"" + restrictedStatus
                                                        + "\",\"reason\":\"QA status enforcement\"}"))
                                        .andExpect(status().isOk())
                                        .andExpect(jsonPath("$.status").value(restrictedStatus));

                        mockMvc.perform(post("/api/v1/auth/login")
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .content(objectMapper.writeValueAsString(new LoginRequest("0911000004", "123456"))))
                                        .andExpect(status().isUnauthorized());
                        mockMvc.perform(get("/api/v1/wallet/balance")
                                        .header("Authorization", "Bearer " + playerToken))
                                        .andExpect(status().isUnauthorized());

                        assertEquals(walletCountBefore, jdbcTemplate.queryForObject(
                                        "select count(*) from wallets where owner_id = ?", Integer.class, player.getId()));
                }

                mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put(
                                "/api/v1/admin/players/" + player.getId() + "/status")
                                .header("Authorization", "Bearer " + adminToken)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"status\":\"ACTIVE\",\"reason\":\"Restore integration fixture\"}"))
                                .andExpect(status().isOk());
        }

        @Test
        void adminEndpointIsProtectedByRole() throws Exception {
                String adminToken = issueTokenFor("0911000001");

                mockMvc.perform(get("/api/v1/admin/users")
                                .header("Authorization", "Bearer " + adminToken))
                                .andExpect(status().isOk())
                                .andExpect(jsonPath("$.content", hasSize(1)))
                                .andExpect(jsonPath("$.page").value(0))
                                .andExpect(jsonPath("$.size").value(20));
        }

        @Test
        void corsPreflightAllowsIdempotencyKeyForAdminFinancialOperations() throws Exception {
                mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options(
                                "/api/v1/admin/players/20/wallet-adjustments")
                                .header("Origin", "http://localhost:5174")
                                .header("Access-Control-Request-Method", "POST")
                                .header("Access-Control-Request-Headers", "authorization,content-type,idempotency-key"))
                                .andExpect(status().isOk())
                                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.header()
                                                .string("Access-Control-Allow-Origin", "http://localhost:5174"))
                                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.header()
                                                .string("Access-Control-Allow-Headers",
                                                org.hamcrest.Matchers.containsStringIgnoringCase("idempotency-key")));
        }

        @Test
        void playerProfileIsPrincipalBoundReadOnlyAndExcludesCredentials() throws Exception {
                User player = userRepository.findByNormalizedPhone(phoneNormalizer.normalize("0911000004"))
                                .orElseThrow();
                String playerToken = issueTokenFor("0911000004");

                mockMvc.perform(get("/api/v1/me")
                                .header("Authorization", "Bearer " + playerToken))
                                .andExpect(status().isOk())
                                .andExpect(jsonPath("$.user.id").value(player.getId()))
                                .andExpect(jsonPath("$.user.phoneNumber").value(player.getNormalizedPhone()))
                                .andExpect(jsonPath("$.user.displayName").value(player.getDisplayName()))
                                .andExpect(jsonPath("$.user.roles").exists())
                                .andExpect(jsonPath("$.user.status").exists())
                                .andExpect(jsonPath("$.user.password").doesNotExist())
                                .andExpect(jsonPath("$.user.passwordHash").doesNotExist())
                                .andExpect(jsonPath("$.user.pin").doesNotExist())
                                .andExpect(jsonPath("$.user.accessToken").doesNotExist());

                mockMvc.perform(get("/api/v1/me").param("userId", "1")
                                .header("Authorization", "Bearer " + playerToken))
                                .andExpect(status().isOk())
                                .andExpect(jsonPath("$.user.id").value(player.getId()));

                mockMvc.perform(put("/api/v1/me")
                                .header("Authorization", "Bearer " + playerToken)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"displayName\":\"Injected Name\",\"phoneNumber\":\"251900000000\",\"roles\":[\"ADMIN\"],\"status\":\"SUSPENDED\",\"walletBalance\":999999}"))
                                .andExpect(status().isMethodNotAllowed());

                User after = userRepository.findById(player.getId()).orElseThrow();
                assertEquals(player.getDisplayName(), after.getDisplayName());
                assertEquals(player.getNormalizedPhone(), after.getNormalizedPhone());
                assertEquals(player.getStatus(), after.getStatus());
                assertEquals(player.getRoles(), after.getRoles());
                assertEquals(0, jdbcTemplate.queryForObject(
                                "select count(*) from audit_log_entries where target_id = ? and action in ('UPDATE_PROFILE', 'UPDATE_USER') and created_at > ?",
                                Integer.class, player.getId(), Instant.now().minusSeconds(2)));
        }

        @Test
        void missingMalformedWrongSignatureExpiredAndTamperedTokensAreRejected() throws Exception {
                mockMvc.perform(get("/api/v1/me"))
                                .andExpect(status().isUnauthorized());
                mockMvc.perform(get("/api/v1/auth/me"))
                                .andExpect(status().isUnauthorized());
                mockMvc.perform(get("/api/v1/me").header("Authorization", "Bearer"))
                                .andExpect(status().isUnauthorized());
                mockMvc.perform(get("/api/v1/me").header("Authorization", "Bearer not-a-jwt"))
                                .andExpect(status().isUnauthorized());
                mockMvc.perform(get("/api/v1/auth/me").header("Authorization", "Bearer not-a-jwt"))
                                .andExpect(status().isUnauthorized());

                User player = userRepository.findByNormalizedPhone(phoneNormalizer.normalize("0911000004"))
                                .orElseThrow();
                Instant now = Instant.now();
                SecretKey validKey = Keys.hmacShaKeyFor(jwtSecret.getBytes(java.nio.charset.StandardCharsets.UTF_8));
                SecretKey otherKey = Keys.hmacShaKeyFor(
                                "different-secret-key-different-secret-key".getBytes(java.nio.charset.StandardCharsets.UTF_8));
                String wrongSignature = Jwts.builder()
                                .subject(player.getNormalizedPhone())
                                .issuedAt(Date.from(now))
                                .expiration(Date.from(now.plusSeconds(60)))
                                .signWith(otherKey, Jwts.SIG.HS256)
                                .compact();
                String expired = Jwts.builder()
                                .subject(player.getNormalizedPhone())
                                .issuedAt(Date.from(now.minusSeconds(120)))
                                .expiration(Date.from(now.minusSeconds(60)))
                                .claim("uid", player.getId())
                                .claim("roles", java.util.List.of("PLAYER"))
                                .signWith(validKey, Jwts.SIG.HS256)
                                .compact();
                String[] validParts = jwtService.generateToken(player).split("\\.");
                String tamperedPayload = Base64.getUrlEncoder().withoutPadding().encodeToString(
                                ("{\"sub\":\"" + player.getNormalizedPhone()
                                                + "\",\"uid\":" + player.getId()
                                                + ",\"roles\":[\"ADMIN\"],\"iat\":" + now.getEpochSecond()
                                                + ",\"exp\":" + now.plusSeconds(60).getEpochSecond() + "}")
                                                .getBytes(java.nio.charset.StandardCharsets.UTF_8));
                String tamperedClaims = validParts[0] + "." + tamperedPayload + "." + validParts[2];

                for (String token : java.util.List.of(wrongSignature, expired, tamperedClaims)) {
                        mockMvc.perform(get("/api/v1/me").header("Authorization", "Bearer " + token))
                                        .andExpect(status().isUnauthorized());
                }
        }

        @Test
        void playerAndAgentTokensCannotCrossRoleBoundaries() throws Exception {
                String playerToken = issueTokenFor("0911000004");
                String agentToken = issueTokenFor("0911000002");
                String adminToken = issueTokenFor("0911000001");

                mockMvc.perform(get("/api/v1/admin/users").header("Authorization", "Bearer " + playerToken))
                                .andExpect(status().isForbidden());
                mockMvc.perform(get("/api/v1/admin/users").header("Authorization", "Bearer " + agentToken))
                                .andExpect(status().isForbidden());
                mockMvc.perform(get("/api/v1/me").header("Authorization", "Bearer " + agentToken))
                                .andExpect(status().isForbidden());
                mockMvc.perform(get("/api/v1/auth/me").header("Authorization", "Bearer " + agentToken))
                                .andExpect(status().isForbidden());
                mockMvc.perform(get("/api/v1/agent/players").header("Authorization", "Bearer " + playerToken))
                                .andExpect(status().isForbidden());
                mockMvc.perform(get("/api/v1/agent/players").header("Authorization", "Bearer " + adminToken))
                                .andExpect(status().isForbidden());
        }

        @Test
        void playerLoginRejectsNonPlayerAccountsWithGenericCredentialsError() throws Exception {
                for (String phone : java.util.List.of("0911000001", "0911000002")) {
                        mockMvc.perform(post("/api/v1/auth/login")
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .content(objectMapper.writeValueAsString(new LoginRequest(phone, "123456"))))
                                        .andExpect(status().isUnauthorized())
                                        .andExpect(jsonPath("$.code").value("AUTH_INVALID_CREDENTIALS"))
                                        .andExpect(jsonPath("$.message").value("Invalid credentials"));
                }
        }

        @Test
        void unknownPhoneAndIncorrectPinUseTheSameFailureResponse() throws Exception {
                String incorrectPin = mockMvc.perform(post("/api/v1/auth/login")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(new LoginRequest("0911000004", "999999"))))
                                .andExpect(status().isUnauthorized())
                                .andReturn().getResponse().getContentAsString();
                String unknownPhone = mockMvc.perform(post("/api/v1/auth/login")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(new LoginRequest("0911999999", "999999"))))
                                .andExpect(status().isUnauthorized())
                                .andReturn().getResponse().getContentAsString();
                var incorrect = objectMapper.readTree(incorrectPin);
                var unknown = objectMapper.readTree(unknownPhone);
                assertEquals(incorrect.path("code").asText(), unknown.path("code").asText());
                assertEquals(incorrect.path("message").asText(), unknown.path("message").asText());
        }

        @Test
        void suspendedPlayerCannotLogIn() throws Exception {
                User player = userRepository.findByNormalizedPhone(phoneNormalizer.normalize("0911000004"))
                                .orElseThrow();
                String token = jwtService.generateToken(player);
                player.setStatus(AccountStatus.SUSPENDED);
                userRepository.saveAndFlush(player);
                mockMvc.perform(post("/api/v1/auth/login")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(new LoginRequest("0911000004", "123456"))))
                                .andExpect(status().isForbidden())
                                .andExpect(jsonPath("$.code").value("ACCOUNT_SUSPENDED"))
                                .andExpect(jsonPath("$.message").value(
                                                "Your account has been suspended, please reach out to Sunset Bingo support team at 0956047345"));
                mockMvc.perform(post("/api/v1/auth/login")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(new LoginRequest("0911000004", "999999"))))
                                .andExpect(status().isUnauthorized())
                                .andExpect(jsonPath("$.code").value("AUTH_INVALID_CREDENTIALS"));
                mockMvc.perform(get("/api/v1/auth/me").header("Authorization", "Bearer " + token))
                                .andExpect(status().isForbidden())
                                .andExpect(jsonPath("$.code").value("ACCOUNT_SUSPENDED"));
                mockMvc.perform(get("/api/v1/auth/me").header("Authorization", "Bearer invalid"))
                                .andExpect(status().isUnauthorized());
        }

        @Test
        void failedAuthenticationDoesNotChangeAccountOrWalletState() throws Exception {
                long usersBefore = userRepository.count();
                long walletsBefore = walletRepository.count();
                long transactionsBefore = walletTransactionRepository.count();
                String invalidLogin = objectMapper.writeValueAsString(new LoginRequest("0911000004", "999999"));

                mockMvc.perform(post("/api/v1/auth/login")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(invalidLogin))
                                .andExpect(status().isUnauthorized());

                assertEquals(usersBefore, userRepository.count());
                assertEquals(walletsBefore, walletRepository.count());
                assertEquals(transactionsBefore, walletTransactionRepository.count());
        }

        @Test
        void authenticationAttemptsAreRateLimitedAndRecoverAfterLockout() throws Exception {
                String invalidPlayerLogin = objectMapper.writeValueAsString(new LoginRequest("0911000004", "999999"));
                for (int attempt = 0; attempt < 3; attempt++) {
                        mockMvc.perform(post("/api/v1/auth/login")
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .content(invalidPlayerLogin))
                                        .andExpect(status().isUnauthorized());
                }
                mockMvc.perform(post("/api/v1/auth/login")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(invalidPlayerLogin))
                                .andExpect(status().isTooManyRequests())
                                .andExpect(jsonPath("$.message").value(
                                                "Too many authentication attempts. Try again later."));
                String loginAudit = jdbcTemplate.queryForObject("""
                                select metadata_json
                                from audit_log_entries
                                where action = 'LOGIN'
                                order by id desc
                                limit 1
                                """, String.class);
                org.junit.jupiter.api.Assertions.assertFalse(loginAudit.contains("999999"));

                Thread.sleep(1_100);
                mockMvc.perform(post("/api/v1/auth/login")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(new LoginRequest("0911000004", "123456"))))
                                .andExpect(status().isOk());
        }

        @Test
        void successfulLoginClearsAccountFailuresButPreservesNetworkFailures() throws Exception {
                String normalizedPhone = phoneNormalizer.normalize("0911000004");
                throttleService.recordAccountFailure("player", normalizedPhone);
                throttleService.recordNetworkFailure("127.0.0.1");
                String validLogin = objectMapper.writeValueAsString(new LoginRequest("0911000004", "123456"));
                mockMvc.perform(post("/api/v1/auth/login")
                                .with(request -> {
                                        request.setRemoteAddr("127.0.0.1");
                                        return request;
                                })
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(validLogin))
                                .andExpect(status().isOk());

                assertEquals(1, jdbcTemplate.queryForObject(
                                "select count(*) from authentication_attempt_buckets",
                                Integer.class));
                assertEquals(1, jdbcTemplate.queryForObject(
                                "select sum(attempt_count) from authentication_attempt_buckets",
                                Integer.class));
        }

        @Test
        void concurrentAccountFailuresAreCountedWithoutLostUpdates() throws Exception {
                String identifier = "251999000099";
                try (var executor = Executors.newFixedThreadPool(8)) {
                        var results = java.util.stream.IntStream.range(0, 12)
                                        .mapToObj(index -> executor.submit(() -> {
                                                try {
                                                        throttleService.recordAccountFailure("player", identifier);
                                                        return true;
                                                } catch (com.bakaroo.bingo.backend.common.exception.TooManyRequestsException limited) {
                                                        return false;
                                                }
                                        }))
                                        .toList();
                        int accepted = 0;
                        for (var result : results) {
                                if (result.get(15, TimeUnit.SECONDS)) {
                                        accepted++;
                                }
                        }
                        assertEquals(3, accepted);
                }
                assertEquals(3, jdbcTemplate.queryForObject(
                                "select attempt_count from authentication_attempt_buckets where bucket_key = ?",
                                Integer.class,
                                java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256")
                                                .digest(("account:player:" + identifier)
                                                                .getBytes(java.nio.charset.StandardCharsets.UTF_8)))));
                org.junit.jupiter.api.Assertions.assertThrows(
                                com.bakaroo.bingo.backend.common.exception.TooManyRequestsException.class,
                                () -> throttleService.requireAccountAllowed("player", identifier));
        }

        @Test
        void concurrentInvalidLoginRequestsDoNotBypassTheAttemptLimit() throws Exception {
                String body = objectMapper.writeValueAsString(new LoginRequest("0911000004", "999999"));
                try (var executor = Executors.newFixedThreadPool(8)) {
                        var responses = java.util.stream.IntStream.range(0, 12)
                                        .mapToObj(index -> executor.submit(() -> mockMvc.perform(post("/api/v1/auth/login")
                                                        .contentType(MediaType.APPLICATION_JSON)
                                                        .content(body))
                                                        .andReturn().getResponse().getStatus()))
                                        .toList();
                        int rateLimited = 0;
                        for (var response : responses) {
                                int statusCode = response.get(20, TimeUnit.SECONDS);
                                org.junit.jupiter.api.Assertions.assertTrue(statusCode == 401 || statusCode == 429,
                                                "Unexpected concurrent login response: " + statusCode);
                                if (statusCode == 429) {
                                        rateLimited++;
                                }
                        }
                        org.junit.jupiter.api.Assertions.assertTrue(rateLimited > 0);
                }
                mockMvc.perform(post("/api/v1/auth/login")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(body))
                                .andExpect(status().isTooManyRequests());
        }

        @Test
        void adminLoginAttemptsAreRateLimitedWithoutEnumeratingAccounts() throws Exception {
                String invalidPassword = objectMapper.writeValueAsString(
                                new com.bakaroo.bingo.backend.feature.auth.dto.AdminLoginRequest(
                                                "qa-admin@example.test", "WrongPass123!"));
                for (int attempt = 0; attempt < 3; attempt++) {
                        mockMvc.perform(post("/api/v1/admin/login")
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .content(invalidPassword))
                                        .andExpect(status().isUnauthorized());
                }
                mockMvc.perform(post("/api/v1/admin/login")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(invalidPassword))
                                .andExpect(status().isTooManyRequests());
                String loginAudit = jdbcTemplate.queryForObject("""
                                select metadata_json
                                from audit_log_entries
                                where action = 'LOGIN'
                                order by id desc
                                limit 1
                                """, String.class);
                org.junit.jupiter.api.Assertions.assertFalse(loginAudit.contains("WrongPass123!"));

                String missingAccount = objectMapper.writeValueAsString(
                                new com.bakaroo.bingo.backend.feature.auth.dto.AdminLoginRequest(
                                                "missing@example.test", "WrongPass123!"));
                mockMvc.perform(post("/api/v1/admin/login")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(missingAccount))
                                .andExpect(status().isUnauthorized())
                                .andExpect(jsonPath("$.message").value("Invalid credentials"));
        }

        @Test
        void actuatorHealthShowsComponentStatusesWithoutSensitiveDetails() throws Exception {
                String health = mockMvc.perform(get("/actuator/health"))
                                .andExpect(status().isOk())
                                .andExpect(jsonPath("$.status").value("UP"))
                                .andExpect(jsonPath("$.components.application.status").value("UP"))
                                .andExpect(jsonPath("$.components.db.status").value("UP"))
                                .andExpect(jsonPath("$.components.db.details").doesNotExist())
                                .andReturn()
                                .getResponse()
                                .getContentAsString();
                org.junit.jupiter.api.Assertions.assertFalse(health.contains("jdbc"));
                org.junit.jupiter.api.Assertions.assertFalse(health.contains("bingo_test"));

                mockMvc.perform(get("/actuator/env"))
                                .andExpect(status().isUnauthorized());
                mockMvc.perform(get("/actuator/beans"))
                                .andExpect(status().isUnauthorized());
                mockMvc.perform(get("/actuator/env").with(
                                org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors
                                                .user("player").roles("PLAYER")))
                                .andExpect(status().isForbidden());
                mockMvc.perform(get("/actuator/beans").with(
                                org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors
                                                .user("player").roles("PLAYER")))
                                .andExpect(status().isForbidden());
                mockMvc.perform(get("/actuator/env").with(
                                org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors
                                                .user("agent").roles("AGENT")))
                                .andExpect(status().isForbidden());
                mockMvc.perform(get("/actuator/beans").with(
                                org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors
                                                .user("agent").roles("AGENT")))
                                .andExpect(status().isForbidden());

                String environment = mockMvc.perform(get("/actuator/env").with(
                                org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors
                                                .user("admin").roles("ADMIN")))
                                .andExpect(status().isOk())
                                .andReturn()
                                .getResponse()
                                .getContentAsString();
                org.junit.jupiter.api.Assertions.assertFalse(environment.contains("test-secret-key-test-secret"));

                mockMvc.perform(get("/actuator/beans").with(
                                org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors
                                                .user("admin").roles("ADMIN")))
                                .andExpect(status().isOk());
        }

        @Test
        void actuatorAuthorizationUsesIssuedRoleBearerTokens() throws Exception {
                String playerToken = issueTokenFor("0911000004");
                String agentToken = issueTokenFor("0911000002");
                String adminToken = issueTokenFor("0911000001");

                mockMvc.perform(get("/actuator/env")
                                .header("Authorization", "Bearer " + playerToken))
                                .andExpect(status().isForbidden());
                mockMvc.perform(get("/actuator/env")
                                .header("Authorization", "Bearer " + agentToken))
                                .andExpect(status().isForbidden());
                mockMvc.perform(get("/actuator/env")
                                .header("Authorization", "Bearer " + adminToken))
                                .andExpect(status().isOk());
        }

        private String issueTokenFor(String phone) {
                User user = userRepository.findByNormalizedPhone(phoneNormalizer.normalize(phone))
                                .orElseThrow();
                if (user.hasRole(UserRole.PLAYER)) {
                        String sessionId = user.getActivePlayerSessionId();
                        if (sessionId == null) {
                                sessionId = jwtService.newPlayerSessionId();
                                user.startPlayerSession(sessionId, jwtService.tokenExpiresAt());
                                user = userRepository.saveAndFlush(user);
                        }
                        return jwtService.generateToken(user, sessionId);
                }
                return jwtService.generateToken(user);
        }
}
