package com.bakaroo.bingo.backend.feature.auth;

import com.bakaroo.bingo.backend.feature.user.entity.UserIdentityType;

import com.bakaroo.bingo.backend.feature.auth.permission.StaffRoleTemplate;

import com.bakaroo.bingo.backend.MySqlIntegrationTest;
import com.bakaroo.bingo.backend.feature.auth.dto.LoginRequest;
import com.bakaroo.bingo.backend.feature.auth.dto.AdminLoginRequest;
import com.bakaroo.bingo.backend.feature.auth.dto.RegisterRequest;
import com.bakaroo.bingo.backend.feature.auth.permission.StaffRoleRepository;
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
import com.bakaroo.bingo.backend.feature.support.repository.InternalNoteRepository;
import com.bakaroo.bingo.backend.feature.support.repository.SupportMessageRepository;
import com.bakaroo.bingo.backend.feature.support.repository.SupportTicketRepository;
import com.bakaroo.bingo.backend.feature.wallet.repository.DepositClaimRepository;
import com.bakaroo.bingo.backend.feature.wallet.repository.IdempotencyRecordRepository;
import com.bakaroo.bingo.backend.feature.wallet.repository.WalletRepository;
import com.bakaroo.bingo.backend.feature.wallet.repository.WalletTransactionRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.JsonNode;
import java.time.Instant;
import java.util.Base64;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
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
import static org.hamcrest.Matchers.hasItem;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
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
        StaffRoleRepository staffRoleRepository;

        @Autowired
        PasswordEncoder passwordEncoder;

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
        SupportTicketRepository supportTicketRepository;

        @Autowired
        SupportMessageRepository supportMessageRepository;

        @Autowired
        InternalNoteRepository internalNoteRepository;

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
                jdbcTemplate.update("delete from staff_role_access_requests");
                jdbcTemplate.update("delete from deposit_verification_attempts");
                jdbcTemplate.update("delete from deposit_bank_statement_entries");
                jdbcTemplate.update("delete from deposit_receiving_bank_accounts");
                internalNoteRepository.deleteAllInBatch();
                supportMessageRepository.deleteAllInBatch();
                supportTicketRepository.deleteAllInBatch();
                walletTransactionRepository.deleteAllInBatch();
                jdbcTemplate.update("delete from signup_reward_eligibilities");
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
                prizeEntitlementRepository.deleteAllInBatch();
                winClaimRepository.deleteAllInBatch();
                drawEventRepository.deleteAllInBatch();
                ticketRepository.deleteAllInBatch();
                jdbcTemplate.update("delete from bingo_historical_claim_recovery_assessments");
                jdbcTemplate.update("delete from bingo_historical_claim_recovery_sessions");
                jdbcTemplate.update("delete from bingo_automatic_claim_sweep_failures");
                gameSessionRepository.deleteAllInBatch();
                bingoRoomRepository.deleteAllInBatch();
                userRepository.deleteAllInBatch();

                Instant now = Instant.now();
                User admin = User.create(
                                phoneNormalizer.normalize("0911000001"),
                                "Admin User",
                                passwordEncoder.encode("123456"),
                                AccountStatus.ACTIVE,                                UserIdentityType.STAFF,
                                Set.of(),
                                now);
                admin.setEmail("qa-admin@example.test");
                admin.replaceStaffRoles(Set.copyOf(staffRoleRepository.findAllById(Set.of("SYSTEM_ADMIN"))));
                userRepository.save(admin);

                userRepository.save(User.create(
                                phoneNormalizer.normalize("0911000004"),
                                "Player User",
                                passwordEncoder.encode("123456"),
                                AccountStatus.ACTIVE, UserIdentityType.PLAYER,
                                Set.of(UserRole.PLAYER),
                                now));
        }

        @Test
        void retiredLedgerRolesAreAbsentFromTheApiCatalogAndRejectedByDirectAssignment() throws Exception {
                Set<String> retiredRoleKeys = Set.of(
                                "LEDGER_BACKFILL_PREPARER",
                                "LEDGER_BACKFILL_APPROVER",
                                "LEDGER_BACKFILL_EXECUTOR");
                Set<String> expectedSystemRoleKeys = Set.of(
                                "SYSTEM_ADMIN", "GAME_OPERATOR", "CUSTOMER_SUPPORT", "FINANCE_OFFICER",
                                "FINANCE_MANAGER", "PAYMENT_GATEWAY_OPERATOR", "COMMUNICATIONS_MANAGER", "AUDITOR");
                String adminToken = issueTokenFor("0911000001");

                String catalogJson = mockMvc.perform(get("/api/v1/admin/roles")
                                .header("Authorization", "Bearer " + adminToken))
                                .andExpect(status().isOk())
                                .andReturn().getResponse().getContentAsString();
                JsonNode catalog = objectMapper.readTree(catalogJson);
                Set<String> catalogRoleKeys = new HashSet<>();
                Set<String> protectedRoleKeys = new HashSet<>();
                catalog.forEach(role -> {
                        String roleKey = role.path("roleKey").asText();
                        catalogRoleKeys.add(roleKey);
                        if (role.path("systemProtected").asBoolean()) {
                                protectedRoleKeys.add(roleKey);
                        }
                });
                assertEquals(expectedSystemRoleKeys, protectedRoleKeys);
                assertTrue(java.util.Collections.disjoint(catalogRoleKeys, retiredRoleKeys));
                assertEquals(0, jdbcTemplate.queryForObject("""
                                select count(*) from staff_roles
                                where role_key in (
                                    'LEDGER_BACKFILL_PREPARER', 'LEDGER_BACKFILL_APPROVER',
                                    'LEDGER_BACKFILL_EXECUTOR'
                                ) and (active = true or system_protected = true)
                                """, Integer.class));
                assertEquals(0, jdbcTemplate.queryForObject("""
                                select count(*) from user_staff_roles
                                where role_key in (
                                    'LEDGER_BACKFILL_PREPARER', 'LEDGER_BACKFILL_APPROVER',
                                    'LEDGER_BACKFILL_EXECUTOR'
                                )
                                """, Integer.class));

                String phone = String.format("09%08d", Math.floorMod(System.nanoTime(), 100_000_000L));
                User target = User.create(
                                phoneNormalizer.normalize(phone), "Retired Role Target",
                                passwordEncoder.encode("NotUsedByApp123!"), AccountStatus.ACTIVE,
                                UserIdentityType.STAFF, Set.of(), Instant.now());
                target.setEmail("qa-retired-role-" + UUID.randomUUID() + "@example.invalid");
                target = userRepository.saveAndFlush(target);
                String assignmentUrl = "/api/v1/admin/roles/users/" + target.getId();

                for (String retiredRoleKey : retiredRoleKeys) {
                        String requestBody = objectMapper.writeValueAsString(java.util.Map.of(
                                        "roleKeys", Set.of(retiredRoleKey),
                                        "expectedSecurityTokenVersion", target.getSecurityTokenVersion(),
                                        "reasonCode", "ACCESS_CORRECTION",
                                        "reasonDetails", "Reject retired role assignment"));
                        mockMvc.perform(put(assignmentUrl)
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .content(requestBody)
                                        .header("Authorization", "Bearer " + adminToken))
                                        .andExpect(status().isConflict());
                        mockMvc.perform(put("/api/v1/admin/roles/" + retiredRoleKey)
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .content("""
                                                {
                                                  "displayName": "Retired role",
                                                  "description": "Must remain retired",
                                                  "permissions": ["FINANCE_LEDGER_VIEW"],
                                                  "expectedVersion": 0,
                                                  "reason": "Reject retired role update"
                                                }
                                                """)
                                        .header("Authorization", "Bearer " + adminToken))
                                        .andExpect(status().isConflict());
                }
                assertTrue(userRepository.findById(target.getId()).orElseThrow().getStaffRoleKeys().isEmpty());
        }

        @Test
        void registerLoginAndProtectionWork() throws Exception {
                mockMvc.perform(post("/api/v1/auth/logout"))
                                .andExpect(status().isUnauthorized());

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
        void adminDashboardCountsOnlyActivePlayers() throws Exception {
                Instant now = Instant.now();
                User pendingPlayer = User.create(phoneNormalizer.normalize("0911000005"), "Pending Player",
                                passwordEncoder.encode("123456"), AccountStatus.PENDING, UserIdentityType.PLAYER,
                                Set.of(UserRole.PLAYER), now);
                userRepository.save(pendingPlayer);

                String adminToken = issueTokenFor("0911000001");
                mockMvc.perform(get("/api/v1/admin/dashboard/metrics")
                                .header("Authorization", "Bearer " + adminToken))
                                .andExpect(status().isOk())
                                .andExpect(jsonPath("$.activePlayers").value(1));

        }

        @Test
        void supportCanAccessAllowedAdminAreasButNotAdminOnlyAreasOrRemovedFinanceRoleRoute() throws Exception {
                String suffix = Long.toString(System.nanoTime() % 100_000_000L);
                String reportFrom = Instant.now().minusSeconds(3600).toString();
                String reportTo = Instant.now().toString();
                User supportUser = User.create(
                                phoneNormalizer.normalize("09" + String.format("%08d", Long.parseLong(suffix))),
                                "Support Verification Target",
                                passwordEncoder.encode("NotUsedByApp123!"),
                                AccountStatus.ACTIVE,                                UserIdentityType.STAFF,
                                Set.of(),
                                Instant.now());
                supportUser = saveWithStaffRole(supportUser, "CUSTOMER_SUPPORT");
                String supportToken = jwtService.generateToken(supportUser);
                String adminToken = issueTokenFor("0911000001");
                User financeOfficer = saveWithStaffRole(User.create(
                                phoneNormalizer.normalize("0911000020"),
                                "Finance Deposit Reviewer",
                                passwordEncoder.encode("123456"),
                                AccountStatus.ACTIVE,                                UserIdentityType.STAFF,
                                Set.of(),
                                Instant.now()), "FINANCE_OFFICER");
                String financeOfficerToken = jwtService.generateToken(financeOfficer);
                User financeApprover = saveWithStaffRole(User.create(
                                phoneNormalizer.normalize("0911000021"),
                                "Finance Claim Reviewer",
                                passwordEncoder.encode("123456"),
                                AccountStatus.ACTIVE,                                UserIdentityType.STAFF,
                                Set.of(),
                                Instant.now()), "FINANCE_MANAGER");
                String financeApproverToken = jwtService.generateToken(financeApprover);

                mockMvc.perform(get("/api/v1/admin/dashboard/metrics")
                                .header("Authorization", "Bearer " + supportToken))
                                .andExpect(status().isOk());
                mockMvc.perform(get("/api/v1/admin/deposits").header("Authorization", "Bearer " + supportToken))
                                .andExpect(status().isOk());
                mockMvc.perform(get("/api/v1/admin/rooms").header("Authorization", "Bearer " + supportToken))
                                .andExpect(status().isForbidden());
                mockMvc.perform(get("/api/v1/admin/win-claims").header("Authorization", "Bearer " + supportToken))
                                .andExpect(status().isOk());
                mockMvc.perform(post("/api/v1/admin/win-claims/9223372036854775807/reject")
                                .header("Authorization", "Bearer " + supportToken)
                                .header("Idempotency-Key", "support-claim-rejection-forbidden")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"reviewNote\":\"Support rejection requires Admin authorization\"}"))
                                .andExpect(status().isForbidden());
                mockMvc.perform(get("/api/v1/admin/game-policy/prize-credit-control")
                                .header("Authorization", "Bearer " + supportToken))
                                .andExpect(status().isForbidden());
                mockMvc.perform(post("/api/v1/admin/prize-entitlements/9223372036854775807/recover-credit")
                                .header("Authorization", "Bearer " + supportToken)
                                .header("Idempotency-Key", "support-historical-recovery-forbidden")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"reason\":\"Historical recovery requires Admin authorization\"}"))
                                .andExpect(status().isForbidden());
                mockMvc.perform(get("/api/v1/admin/prize-entitlements/report")
                                .param("from", reportFrom)
                                .param("to", reportTo)
                                .header("Authorization", "Bearer " + supportToken))
                                .andExpect(status().isOk());
                mockMvc.perform(get("/api/v1/admin/prize-entitlements/9223372036854775807")
                                .header("Authorization", "Bearer " + supportToken))
                                .andExpect(status().isNotFound());
                mockMvc.perform(get("/api/v1/admin/wallet/signup-rewards/settings")
                                .header("Authorization", "Bearer " + supportToken))
                                .andExpect(status().isForbidden());
                mockMvc.perform(get("/api/v1/admin/wallet/signup-rewards/campaigns")
                                .header("Authorization", "Bearer " + supportToken))
                                .andExpect(status().isForbidden());
                mockMvc.perform(get("/api/v1/admin/wallet/signup-rewards/promotional-grants")
                                .header("Authorization", "Bearer " + supportToken))
                                .andExpect(status().isOk());
                mockMvc.perform(get("/api/v1/admin/wallet/signup-rewards/grants")
                                .header("Authorization", "Bearer " + supportToken))
                                .andExpect(status().isOk());
                mockMvc.perform(post("/api/v1/admin/wallet/signup-rewards/grants")
                                .header("Authorization", "Bearer " + supportToken)
                                .header("Idempotency-Key", "support-missing-promotional-campaign")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"campaignId\":999999,\"playerId\":999999}"))
                                .andExpect(status().isForbidden());
                mockMvc.perform(get("/api/v1/admin/wallet/transfers/settings")
                                .header("Authorization", "Bearer " + supportToken))
                                .andExpect(status().isForbidden());
                mockMvc.perform(get("/api/v1/admin/users").header("Authorization", "Bearer " + supportToken))
                                .andExpect(status().isForbidden());
                mockMvc.perform(get("/api/v1/admin/audit-logs")
                                .header("Authorization", "Bearer " + supportToken))
                                .andExpect(status().isForbidden());
                mockMvc.perform(get("/api/v1/admin/reports/audit-activity")
                                .param("from", reportFrom)
                                .param("to", reportTo)
                                .header("Authorization", "Bearer " + supportToken))
                                .andExpect(status().isForbidden());
                mockMvc.perform(post("/api/v1/admin/deposits/999999/verify")
                                .header("Authorization", "Bearer " + supportToken)
                                .header("Idempotency-Key", "support-missing-deposit-verification")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"statementEntryId\":999999}"))
                                .andExpect(status().isForbidden());
                mockMvc.perform(get("/api/v1/admin/deposits").header("Authorization", "Bearer " + adminToken))
                                .andExpect(status().isForbidden());
                mockMvc.perform(get("/api/v1/admin/deposits").header("Authorization", "Bearer " + financeOfficerToken))
                                .andExpect(status().isOk());
                mockMvc.perform(get("/api/v1/admin/win-claims").header("Authorization", "Bearer " + adminToken))
                                .andExpect(status().isForbidden());
                mockMvc.perform(get("/api/v1/admin/win-claims").header("Authorization", "Bearer " + financeApproverToken))
                                .andExpect(status().isOk());
                mockMvc.perform(post("/api/v1/admin/deposits/999999/verify")
                                .header("Authorization", "Bearer " + financeOfficerToken)
                                .header("Idempotency-Key", "finance-missing-deposit-verification")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"paymentReference\":\"TBR-NOT-FOUND\"}"))
                                .andExpect(status().isNotFound());
                mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                                .post("/api/v1/admin/deposits/999999/approve")
                                .header("Authorization", "Bearer " + supportToken)
                                .header("Idempotency-Key", "support-approval-forbidden")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"paymentReference\":\"TBR-NOT-FOUND\",\"approvalReason\":\"PAYMENT_REFERENCE_CONFIRMED\"}"))
                                .andExpect(status().isForbidden());
                mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                                .delete("/api/v1/admin/users/{userId}/finance-roles", supportUser.getId())
                                .param("role", "SUPPORT")
                                .header("Authorization", "Bearer " + adminToken))
                                .andExpect(status().isNotFound());
                mockMvc.perform(get("/api/v1/me").header("Authorization", "Bearer " + supportToken))
                                .andExpect(status().isOk())
                                .andExpect(jsonPath("$.user.staffRoles", hasSize(1)))
                                .andExpect(jsonPath("$.user.staffRoles[0]").value("CUSTOMER_SUPPORT"));
        }

        @Test
        void staffRoleChangesUseTheDedicatedEndpointAndSuspensionRevokesExistingTokens() throws Exception {
                String phone = String.format("09%08d", Math.floorMod(System.nanoTime(), 100_000_000L));
                String email = "qa-role-transition-" + UUID.randomUUID() + "@example.invalid";
                User target = User.create(phoneNormalizer.normalize(phone), "Role Transition Target",
                                passwordEncoder.encode("NotUsedByApp123!"), AccountStatus.ACTIVE,                                UserIdentityType.STAFF,
                                Set.of(), Instant.now());
                target.setEmail(email);
                target = saveWithStaffRole(target, "CUSTOMER_SUPPORT");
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
                                                + "\"phoneNumber\":\"" + phone + "\",\"status\":\"ACTIVE\"}"))
                                .andExpect(status().isOk());
                assertEquals(Set.of("CUSTOMER_SUPPORT"),
                                userRepository.findById(target.getId()).orElseThrow().getStaffRoleKeys());
                mockMvc.perform(get("/api/v1/admin/users").header("Authorization", "Bearer " + tokenIssuedAsSupport))
                                .andExpect(status().isForbidden());
                mockMvc.perform(put(updateUrl).header("Authorization", "Bearer " + adminToken)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"displayName\":\"Role Transition Target\",\"email\":\"" + email + "\","
                                                + "\"phoneNumber\":\"" + phone + "\",\"status\":\"SUSPENDED\"}"))
                                .andExpect(status().isOk());
                mockMvc.perform(get("/api/v1/admin/support/tickets").header("Authorization", "Bearer " + tokenIssuedAsSupport))
                                .andExpect(status().isUnauthorized());
                mockMvc.perform(get("/api/v1/admin/win-claims")
                                .header("Authorization", "Bearer " + tokenIssuedAsSupport))
                                .andExpect(status().isUnauthorized());
                assertEquals(2, jdbcTemplate.queryForObject(
                                "select count(*) from audit_log_entries where action='UPDATE_USER' and target_id=?",
                                Integer.class, target.getId()));
        }

        @Test
        void delegationScopeMigrationSeedsOwnedPermissionsAndProtectsControlPermissions() {
                assertEquals(0, jdbcTemplate.queryForObject("""
                                select count(*)
                                from staff_role_permissions rolePermission
                                join staff_roles role on role.role_key = rolePermission.role_key
                                join staff_permissions permission
                                  on permission.permission_key = rolePermission.permission_key
                                left join staff_role_delegation_permissions delegation
                                  on delegation.role_key = rolePermission.role_key
                                 and delegation.permission_key = rolePermission.permission_key
                                where role.role_key <> 'SYSTEM_ADMIN'
                                  and role.active = true
                                  and permission.is_sensitive = false
                                  and rolePermission.permission_key not in (
                                      'ADMIN_ROLE_MANAGE', 'ADMIN_ROLE_ASSIGN', 'ADMIN_ROLE_ASSIGN_SENSITIVE'
                                  )
                                  and delegation.role_key is null
                                """, Integer.class));
                assertEquals(0, jdbcTemplate.queryForObject("""
                                select count(*)
                                from staff_role_delegation_permissions
                                where role_key <> 'SYSTEM_ADMIN'
                                  and permission_key in (
                                      'ADMIN_ROLE_MANAGE', 'ADMIN_ROLE_ASSIGN', 'ADMIN_ROLE_ASSIGN_SENSITIVE'
                                  )
                                """, Integer.class));
                assertEquals(jdbcTemplate.queryForObject("select count(*) from staff_permissions", Integer.class),
                                jdbcTemplate.queryForObject("""
                                                select count(*)
                                                from staff_role_delegation_permissions
                                                where role_key = 'SYSTEM_ADMIN'
                                                """, Integer.class));
        }

        @Test
        void concurrentSensitiveAssignmentsSupersedeThePendingRequestWithoutGrantingEarly() throws Exception {
                String phone = String.format("09%08d", Math.floorMod(System.nanoTime(), 100_000_000L));
                String email = "qa-concurrent-role-" + UUID.randomUUID() + "@example.invalid";
                User target = User.create(
                                phoneNormalizer.normalize(phone), "Concurrent Role Target",
                                passwordEncoder.encode("NotUsedByApp123!"), AccountStatus.ACTIVE,                                UserIdentityType.STAFF,
                                Set.of(),
                                Instant.now());
                target.setEmail(email);
                target = saveWithStaffRole(target, "CUSTOMER_SUPPORT");
                String adminToken = issueTokenFor("0911000001");
                String url = "/api/v1/admin/roles/users/" + target.getId();
                String roleAssignment = "{\"roleKeys\":[\"SYSTEM_ADMIN\",\"CUSTOMER_SUPPORT\"],\"expectedSecurityTokenVersion\":"
                                + target.getSecurityTokenVersion()
                                + ",\"reasonCode\":\"NEW_STAFF_ONBOARDING\",\"reasonDetails\":null}";
                var executor = Executors.newFixedThreadPool(2);
                var ready = new CountDownLatch(2);
                var start = new CountDownLatch(1);
                try {
                        var firstAssignment = executor.submit(() -> {
                                ready.countDown();
                                start.await();
                                return mockMvc.perform(put(url).contentType(MediaType.APPLICATION_JSON)
                                                .content(roleAssignment)
                                                .header("Authorization", "Bearer " + adminToken))
                                                .andReturn().getResponse().getStatus();
                        });
                        var secondAssignment = executor.submit(() -> {
                                ready.countDown();
                                start.await();
                                return mockMvc.perform(put(url).contentType(MediaType.APPLICATION_JSON)
                                                .content(roleAssignment)
                                                .header("Authorization", "Bearer " + adminToken))
                                                .andReturn().getResponse().getStatus();
                        });
                        org.junit.jupiter.api.Assertions.assertTrue(ready.await(5, TimeUnit.SECONDS));
                        start.countDown();
                        int firstStatus = firstAssignment.get(20, TimeUnit.SECONDS);
                        int secondStatus = secondAssignment.get(20, TimeUnit.SECONDS);
                        assertEquals(200, firstStatus);
                        assertEquals(200, secondStatus);
                } finally {
                        executor.shutdownNow();
                }

                User saved = userRepository.findById(target.getId()).orElseThrow();
                assertTrue(saved.getRoles().isEmpty());
                assertEquals(Set.of("CUSTOMER_SUPPORT"), saved.getStaffRoleKeys());
                assertEquals(1, jdbcTemplate.queryForObject(
                                "select count(*) from staff_role_access_requests where target_user_id=? and status='PENDING'",
                                Integer.class, target.getId()));
                assertEquals(1, jdbcTemplate.queryForObject(
                                "select count(*) from staff_role_access_requests where target_user_id=? and status='STALE'",
                                Integer.class, target.getId()));
                Long pendingRequestId = jdbcTemplate.queryForObject(
                                "select id from staff_role_access_requests where target_user_id=? and status='PENDING'",
                                Long.class, target.getId());
                Long staleRequestId = jdbcTemplate.queryForObject(
                                "select id from staff_role_access_requests where target_user_id=? and status='STALE'",
                                Long.class, target.getId());
                Long supersedingRequestId = jdbcTemplate.queryForObject(
                                "select superseded_by_request_id from staff_role_access_requests "
                                                + "where target_user_id=? and status='STALE'",
                                Long.class, target.getId());
                assertEquals(pendingRequestId, supersedingRequestId);
                JsonNode accessRequests = objectMapper.readTree(mockMvc.perform(
                                get("/api/v1/admin/roles/access-requests")
                                                .header("Authorization", "Bearer " + adminToken))
                                .andExpect(status().isOk())
                                .andReturn().getResponse().getContentAsString());
                JsonNode staleRequest = java.util.stream.StreamSupport.stream(
                                accessRequests.spliterator(), false)
                                .filter(request -> request.path("id").asLong() == staleRequestId)
                                .findFirst()
                                .orElseThrow();
                assertEquals(pendingRequestId, staleRequest.path("supersededByRequestId").longValue());
        }

        @Test
        void sensitiveAssignmentRequiresIndependentApprovalAndResolvesAfterFreshLogin() throws Exception {
                String phone = String.format("09%08d", Math.floorMod(System.nanoTime(), 100_000_000L));
                String email = "qa-approved-role-" + UUID.randomUUID() + "@example.invalid";
                User target = User.create(
                                phoneNormalizer.normalize(phone), "Approval Target",
                                passwordEncoder.encode("Approval-Target-123!"), AccountStatus.ACTIVE,                                UserIdentityType.STAFF,
                                Set.of(), Instant.now());
                target.setEmail(email);
                target = saveWithStaffRole(target, "CUSTOMER_SUPPORT");
                String staleToken = issueTokenFor(phone);
                String requesterToken = issueTokenFor("0911000001");
                String assignUrl = "/api/v1/admin/roles/users/" + target.getId();
                mockMvc.perform(get("/api/v1/admin/roles/assignment-reasons")
                                .header("Authorization", "Bearer " + requesterToken))
                                .andExpect(status().isOk())
                                .andExpect(jsonPath("$", hasSize(10)))
                                .andExpect(jsonPath("$[9].code").value("OTHER"));
                mockMvc.perform(put(assignUrl)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"roleKeys\":[\"SYSTEM_ADMIN\"],\"expectedSecurityTokenVersion\":"
                                        + target.getSecurityTokenVersion()
                                        + ",\"reasonCode\":\"TEMPORARY_ASSIGNMENT\",\"reasonDetails\":null}")
                                .header("Authorization", "Bearer " + requesterToken))
                                .andExpect(status().isBadRequest());
                mockMvc.perform(put(assignUrl)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"roleKeys\":[\"SYSTEM_ADMIN\"],\"expectedSecurityTokenVersion\":"
                                        + target.getSecurityTokenVersion()
                                        + ",\"reasonCode\":\"OTHER\",\"reasonDetails\":\"  \"}")
                                .header("Authorization", "Bearer " + requesterToken))
                                .andExpect(status().isBadRequest());
                String requestJson = "{\"roleKeys\":[\"SYSTEM_ADMIN\",\"CUSTOMER_SUPPORT\"],\"expectedSecurityTokenVersion\":"
                                + target.getSecurityTokenVersion()
                                + ",\"reasonCode\":\"NEW_STAFF_ONBOARDING\","
                                + "\"reasonDetails\":\"Sensitive operations access review\"}";
                String requestResponse = mockMvc.perform(put(assignUrl)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(requestJson)
                                .header("Authorization", "Bearer " + requesterToken))
                                .andExpect(status().isOk())
                                .andExpect(jsonPath("$.accessRequestStatus").value("PENDING"))
                                .andReturn().getResponse().getContentAsString();
                long requestId = objectMapper.readTree(requestResponse).path("accessRequestId").asLong();
                assertEquals("NEW_STAFF_ONBOARDING", jdbcTemplate.queryForObject(
                                "select reason_code from staff_role_access_requests where id=?",
                                String.class, requestId));
                assertEquals("Sensitive operations access review", jdbcTemplate.queryForObject(
                                "select reason_details from staff_role_access_requests where id=?",
                                String.class, requestId));

                assertEquals(Set.of("CUSTOMER_SUPPORT"),
                                userRepository.findById(target.getId()).orElseThrow().getStaffRoleKeys());
                mockMvc.perform(post("/api/v1/admin/roles/access-requests/" + requestId + "/approve")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"expectedRequestVersion\":0,\"reason\":\"Cannot approve own request\"}")
                                .header("Authorization", "Bearer " + requesterToken))
                                .andExpect(status().isConflict());
                assertEquals(Set.of("CUSTOMER_SUPPORT"),
                                userRepository.findById(target.getId()).orElseThrow().getStaffRoleKeys());

                User reviewer = User.create(
                                phoneNormalizer.normalize("0911000013"), "Independent Reviewer",
                                passwordEncoder.encode("123456"), AccountStatus.ACTIVE,                                UserIdentityType.STAFF,
                                Set.of(), Instant.now());
                reviewer.setEmail("qa-reviewer-" + UUID.randomUUID() + "@example.invalid");
                reviewer.replaceStaffRoles(Set.copyOf(staffRoleRepository.findAllById(Set.of("SYSTEM_ADMIN"))));
                userRepository.saveAndFlush(reviewer);
                String reviewerToken = issueTokenFor("0911000013");
                mockMvc.perform(post("/api/v1/admin/roles/access-requests/" + requestId + "/approve")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"expectedRequestVersion\":0,\"reason\":\"Independent identity verification completed\"}")
                                .header("Authorization", "Bearer " + reviewerToken))
                                .andExpect(status().isOk())
                                .andExpect(jsonPath("$.status").value("APPROVED"));

                User approved = userRepository.findById(target.getId()).orElseThrow();
                assertEquals(Set.of("SYSTEM_ADMIN", "CUSTOMER_SUPPORT"), approved.getStaffRoleKeys());
                mockMvc.perform(get("/api/v1/admin/support/tickets")
                                .header("Authorization", "Bearer " + staleToken))
                                .andExpect(status().isUnauthorized());
                String loginResponse = mockMvc.perform(post("/api/v1/admin/login")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(
                                                new AdminLoginRequest(email, "Approval-Target-123!"))))
                                .andExpect(status().isOk())
                                .andExpect(jsonPath("$.user.staffRoles", hasItem("SYSTEM_ADMIN")))
                                .andExpect(jsonPath("$.user.effectivePermissions", hasItem("ADMIN_ROLE_MANAGE")))
                                .andReturn().getResponse().getContentAsString();
                String refreshedToken = objectMapper.readTree(loginResponse).path("accessToken").asText();
                mockMvc.perform(get("/api/v1/admin/users")
                                .header("Authorization", "Bearer " + refreshedToken))
                                .andExpect(status().isOk());

                mockMvc.perform(put(assignUrl)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"roleKeys\":[\"CUSTOMER_SUPPORT\"],\"expectedSecurityTokenVersion\":"
                                                + approved.getSecurityTokenVersion()
                                                + ",\"reasonCode\":\"ACCESS_CORRECTION\",\"reasonDetails\":null}")
                                .header("Authorization", "Bearer " + reviewerToken))
                                .andExpect(status().isOk());
                assertEquals(Set.of("CUSTOMER_SUPPORT"),
                                userRepository.findById(target.getId()).orElseThrow().getStaffRoleKeys());
        }

                private User saveWithStaffRole(User user, String roleKey) {
                        user.replaceStaffRoles(Set.copyOf(staffRoleRepository.findAllById(Set.of(roleKey))));
                        return userRepository.save(user);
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
                User admin = userRepository.findByNormalizedPhone(phoneNormalizer.normalize("0911000001"))
                                .orElseThrow();

                mockMvc.perform(get("/api/v1/admin/users")
                                .header("Authorization", "Bearer " + adminToken))
                                .andExpect(status().isOk())
                                .andExpect(jsonPath("$.content", hasSize(1)))
                                .andExpect(jsonPath("$.page").value(0))
                                .andExpect(jsonPath("$.size").value(20));

                mockMvc.perform(get("/api/v1/admin/users/{userId}", admin.getId())
                                .header("Authorization", "Bearer " + adminToken))
                                .andExpect(status().isOk())
                                .andExpect(jsonPath("$.id").value(admin.getId()))
                                .andExpect(jsonPath("$.displayName").value("Admin User"));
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
        void unauthenticatedApiRequestsReturnJsonWithoutRedirectingToLogin() throws Exception {
                mockMvc.perform(get("/api/v1/auth/me")
                                .header("Origin", "http://localhost:5174")
                                .accept(MediaType.APPLICATION_JSON))
                                .andExpect(status().isUnauthorized())
                                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.header()
                                                .doesNotExist("Location"))
                                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.header()
                                                .doesNotExist("WWW-Authenticate"))
                                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.header()
                                                .string("Access-Control-Allow-Origin", "http://localhost:5174"))
                                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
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
                String wrongSignature = JwtTestTokens.signed("different-secret-key-different-secret-key", java.util.Map.of(
                                "sub", player.getNormalizedPhone(), "iat", now.getEpochSecond(),
                                "exp", now.plusSeconds(60).getEpochSecond()));
                String expired = JwtTestTokens.signed(jwtSecret, java.util.Map.of(
                                "sub", player.getNormalizedPhone(), "iat", now.minusSeconds(120).getEpochSecond(),
                                "exp", now.minusSeconds(60).getEpochSecond(), "uid", player.getId(),
                                "roles", java.util.List.of("PLAYER")));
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
                        mockMvc.perform(get("/api/v1/admin/win-claims")
                                        .header("Authorization", "Bearer " + token))
                                        .andExpect(status().isUnauthorized());
                }
        }

        @Test
        void playerCannotAccessAdminResources() throws Exception {
                String playerToken = issueTokenFor("0911000004");
                mockMvc.perform(get("/api/v1/admin/users").header("Authorization", "Bearer " + playerToken))
                                .andExpect(status().isForbidden());
                mockMvc.perform(get("/api/v1/admin/win-claims").header("Authorization", "Bearer " + playerToken))
                                .andExpect(status().isForbidden());
                mockMvc.perform(post("/api/v1/admin/win-claims/9223372036854775807/approve")
                                .header("Authorization", "Bearer " + playerToken)
                                .header("Idempotency-Key", "player-claim-approval-forbidden")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"reviewNote\":\"Players cannot review claims\"}"))
                                .andExpect(status().isForbidden());
                mockMvc.perform(get("/api/v1/me/win-claims").header("Authorization", "Bearer " + playerToken))
                                .andExpect(status().isOk());
        }

        @Test
        void playerLoginRejectsNonPlayerAccountsWithGenericCredentialsError() throws Exception {
                for (String phone : java.util.List.of("0911000001")) {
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
                mockMvc.perform(get("/api/v1/admin/win-claims").header("Authorization", "Bearer " + token))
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
                String adminToken = issueTokenFor("0911000001");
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
                mockMvc.perform(get("/actuator/env")
                                .header("Authorization", "Bearer " + adminToken))
                                .andExpect(status().isForbidden());
                mockMvc.perform(get("/actuator/beans")
                                .header("Authorization", "Bearer " + adminToken))
                                .andExpect(status().isForbidden());
                mockMvc.perform(get("/actuator/env")
                                .header("Authorization", "Bearer " + adminToken))
                                .andExpect(status().isForbidden());

                mockMvc.perform(get("/actuator/beans")
                                .header("Authorization", "Bearer " + adminToken))
                                .andExpect(status().isForbidden());
        }

        @Test
        void actuatorAuthorizationUsesIssuedRoleBearerTokens() throws Exception {
                String playerToken = issueTokenFor("0911000004");
                String adminToken = issueTokenFor("0911000001");

                mockMvc.perform(get("/actuator/env")
                                .header("Authorization", "Bearer " + playerToken))
                                .andExpect(status().isForbidden());
                mockMvc.perform(get("/actuator/env")
                                .header("Authorization", "Bearer " + adminToken))
                                .andExpect(status().isForbidden());
        }

        private String issueTokenFor(String phone) {
                User user = userRepository.findByNormalizedPhone(phoneNormalizer.normalize(phone))
                                .orElseThrow();
                if (user.isPlayerIdentity()) {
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
