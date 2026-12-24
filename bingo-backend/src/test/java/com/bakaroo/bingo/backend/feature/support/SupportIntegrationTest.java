package com.bakaroo.bingo.backend.feature.support;

import com.bakaroo.bingo.backend.MySqlIntegrationTest;
import com.bakaroo.bingo.backend.feature.auth.dto.LoginRequest;
import com.bakaroo.bingo.backend.feature.auth.service.EthiopianPhoneNormalizer;
import com.bakaroo.bingo.backend.feature.auth.service.JwtService;
import com.bakaroo.bingo.backend.feature.support.dto.SupportTicketCreateRequest;
import com.bakaroo.bingo.backend.feature.support.dto.SupportTicketMessageRequest;
import com.bakaroo.bingo.backend.feature.support.dto.SupportTicketStatusUpdateRequest;
import com.bakaroo.bingo.backend.feature.support.entity.SupportTicketCategory;
import com.bakaroo.bingo.backend.feature.support.entity.SupportTicketPriority;
import com.bakaroo.bingo.backend.feature.support.entity.SupportTicketStatus;
import com.bakaroo.bingo.backend.feature.support.repository.InternalNoteRepository;
import com.bakaroo.bingo.backend.feature.support.repository.SupportMessageRepository;
import com.bakaroo.bingo.backend.feature.support.repository.SupportTicketRepository;
import com.bakaroo.bingo.backend.feature.support.service.SupportService;
import com.bakaroo.bingo.backend.feature.auth.service.BingoUserPrincipal;
import com.bakaroo.bingo.backend.feature.auth.permission.StaffRoleRepository;
import com.bakaroo.bingo.backend.feature.user.entity.AccountStatus;
import com.bakaroo.bingo.backend.feature.user.entity.User;
import com.bakaroo.bingo.backend.feature.user.entity.UserRole;
import com.bakaroo.bingo.backend.feature.user.repository.UserRepository;
import com.bakaroo.bingo.backend.feature.wallet.repository.DepositClaimRepository;
import com.bakaroo.bingo.backend.feature.wallet.repository.IdempotencyRecordRepository;
import com.bakaroo.bingo.backend.feature.wallet.repository.WalletRepository;
import com.bakaroo.bingo.backend.feature.wallet.repository.WalletTransactionRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Instant;
import java.util.Set;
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
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.junit.jupiter.api.Assertions.assertEquals;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class SupportIntegrationTest extends MySqlIntegrationTest {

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
        JwtService jwtService;

        @Autowired
        EthiopianPhoneNormalizer phoneNormalizer;

        @Autowired
        SupportTicketRepository supportTicketRepository;

        @Autowired
        SupportMessageRepository supportMessageRepository;

        @Autowired
        InternalNoteRepository internalNoteRepository;

        @Autowired
        WalletTransactionRepository walletTransactionRepository;

        @Autowired
        DepositClaimRepository depositClaimRepository;

        @Autowired
        WalletRepository walletRepository;

        @Autowired
        IdempotencyRecordRepository idempotencyRecordRepository;

        @Autowired
        SupportService supportService;

        @Autowired
        org.springframework.jdbc.core.JdbcTemplate jdbcTemplate;

        private User player;
        private User otherPlayer;
        private User admin;
        private User support;
        private String playerPhoneNumber;
        private String otherPlayerPhoneNumber;
        private String adminPhoneNumber;

        @BeforeEach
        void setUp() {
                internalNoteRepository.deleteAllInBatch();
                supportMessageRepository.deleteAllInBatch();
                supportTicketRepository.deleteAllInBatch();
                walletTransactionRepository.deleteAllInBatch();
                depositClaimRepository.deleteAllInBatch();
                walletRepository.deleteAllInBatch();
                idempotencyRecordRepository.deleteAllInBatch();

                long uniqueSeed = System.currentTimeMillis() % 100_000_000L;
                playerPhoneNumber = String.format("09%08d", uniqueSeed);
                otherPlayerPhoneNumber = String.format("09%08d", (uniqueSeed + 3) % 100_000_000L);
                adminPhoneNumber = String.format("09%08d", (uniqueSeed + 1) % 100_000_000L);

                Instant now = Instant.now();
                player = userRepository.save(User.create(
                                phoneNormalizer.normalize(playerPhoneNumber),
                                "Support Player",
                                passwordEncoder.encode("123456"),
                                AccountStatus.ACTIVE,
                                Set.of(UserRole.PLAYER),
                                now));
                otherPlayer = userRepository.save(User.create(
                                phoneNormalizer.normalize(otherPlayerPhoneNumber),
                                "Other Support Player",
                                passwordEncoder.encode("123456"),
                                AccountStatus.ACTIVE,
                                Set.of(UserRole.PLAYER),
                                now));
                admin = User.create(
                                phoneNormalizer.normalize(adminPhoneNumber),
                                "Support Admin",
                                passwordEncoder.encode("123456"),
                                AccountStatus.ACTIVE,
                                Set.of(UserRole.ADMIN),
                                now);
                admin.replaceStaffRoles(Set.copyOf(staffRoleRepository.findAllById(Set.of("SYSTEM_ADMIN"))));
                admin = userRepository.save(admin);
                support = User.create(
                                phoneNormalizer.normalize(String.format("09%08d", (uniqueSeed + 2) % 100_000_000L)),
                                "Support Specialist",
                                passwordEncoder.encode("SupportPass123!"),
                                AccountStatus.ACTIVE,
                                Set.of(UserRole.SUPPORT),
                                now);
                support.replaceStaffRoles(Set.copyOf(staffRoleRepository.findAllById(Set.of("CUSTOMER_SUPPORT"))));
                support = userRepository.save(support);
        }

        @Test
        void supportTicketFlowHidesInternalNotesFromRequesterAndRequiresResolutionSummary() throws Exception {
                String playerToken = loginToken(playerPhoneNumber, "123456");
                String adminToken = loginToken(adminPhoneNumber, "123456");

                String createResponse = mockMvc.perform(post("/api/v1/support/tickets")
                                .header("Authorization", "Bearer " + playerToken)
                                .header("Idempotency-Key", "support-create-01")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(new SupportTicketCreateRequest(
                                                "Wallet issue",
                                                "Top-up did not arrive",
                                                SupportTicketCategory.WALLET,
                                                SupportTicketPriority.HIGH,
                                                null,
                                                null,
                                                null))))
                                .andExpect(status().isCreated())
                                .andExpect(jsonPath("$.messages[0].body").value("Top-up did not arrive"))
                                .andExpect(jsonPath("$.internalNotes").isEmpty())
                                .andReturn()
                                .getResponse()
                                .getContentAsString();

                JsonNode created = objectMapper.readTree(createResponse);
                long ticketId = created.get("id").asLong();
                mockMvc.perform(post("/api/v1/support/tickets")
                                .header("Authorization", "Bearer " + playerToken)
                                .header("Idempotency-Key", "support-create-01")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(new SupportTicketCreateRequest(
                                                "Wallet issue", "Top-up did not arrive", SupportTicketCategory.WALLET,
                                                SupportTicketPriority.HIGH, null, null, null))))
                                .andExpect(status().isCreated())
                                .andExpect(jsonPath("$.id").value(ticketId));

                mockMvc.perform(post("/api/v1/admin/support/tickets/" + ticketId + "/notes")
                                .header("Authorization", "Bearer " + adminToken)
                                .header("Idempotency-Key", "support-internal-note-01")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(
                                                new SupportTicketMessageRequest("Internal follow-up"))))
                                .andExpect(status().isOk())
                                .andExpect(jsonPath("$.internalNotes[0].body").value("Internal follow-up"));

                mockMvc.perform(get("/api/v1/support/tickets/" + ticketId)
                                .header("Authorization", "Bearer " + playerToken))
                                .andExpect(status().isOk())
                                .andExpect(jsonPath("$.internalNotes").isEmpty())
                                .andExpect(jsonPath("$.messages[0].body").value("Top-up did not arrive"));

                mockMvc.perform(put("/api/v1/admin/support/tickets/" + ticketId + "/status")
                                .header("Authorization", "Bearer " + adminToken)
                                .header("Idempotency-Key", "support-close-missing-summary")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(new SupportTicketStatusUpdateRequest(
                                                SupportTicketStatus.CLOSED,
                                                null))))
                                .andExpect(status().isBadRequest())
                                .andExpect(jsonPath("$.code").value("RESOLUTION_SUMMARY_REQUIRED"));

                mockMvc.perform(put("/api/v1/admin/support/tickets/" + ticketId + "/status")
                                .header("Authorization", "Bearer " + adminToken)
                                .header("Idempotency-Key", "support-resolve-01")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(new SupportTicketStatusUpdateRequest(
                                                SupportTicketStatus.RESOLVED,
                                                "Refunded manually"))))
                                .andExpect(status().isOk())
                                .andExpect(jsonPath("$.status").value("RESOLVED"))
                                .andExpect(jsonPath("$.resolutionSummary").value("Refunded manually"));
        }

        @Test
        void concurrentSameKeyTicketCreationReturnsOneTicketAndOneInitialMessage() throws Exception {
                var request = new SupportTicketCreateRequest("Concurrent help", "One request", SupportTicketCategory.OTHER,
                                SupportTicketPriority.NORMAL, null, null, null);
                var executor = Executors.newFixedThreadPool(2);
                var ready = new CountDownLatch(2);
                var start = new CountDownLatch(1);
                try {
                        var principal = new BingoUserPrincipal(player);
                        var first = executor.submit(() -> {
                                ready.countDown();
                                start.await(5, TimeUnit.SECONDS);
                                return supportService.createTicket(principal, request, "concurrent-create-key").body();
                        });
                        var second = executor.submit(() -> {
                                ready.countDown();
                                start.await(5, TimeUnit.SECONDS);
                                return supportService.createTicket(principal, request, "concurrent-create-key").body();
                        });
                        org.junit.jupiter.api.Assertions.assertTrue(ready.await(5, TimeUnit.SECONDS));
                        start.countDown();
                        var firstResult = first.get(15, TimeUnit.SECONDS);
                        var secondResult = second.get(15, TimeUnit.SECONDS);
                        assertEquals(firstResult.id(), secondResult.id());
                        assertEquals(1, supportTicketRepository.countByRequesterId(player.getId()));
                        assertEquals(1, supportMessageRepository.count());
                } finally {
                        start.countDown();
                        executor.shutdownNow();
                }
        }

        @Test
        void reopeningResolvedTicketClearsCurrentResolutionAndPreservesAuditHistory() throws Exception {
                String playerToken = loginToken(playerPhoneNumber, "123456");
                String adminToken = loginToken(adminPhoneNumber, "123456");
                String response = mockMvc.perform(post("/api/v1/support/tickets")
                                .header("Authorization", "Bearer " + playerToken)
                                .header("Idempotency-Key", "reopen-create-key")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(new SupportTicketCreateRequest("Reopen test",
                                                "Need review", SupportTicketCategory.OTHER,
                                                SupportTicketPriority.NORMAL, null, null, null))))
                                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
                long ticketId = objectMapper.readTree(response).get("id").asLong();
                mockMvc.perform(put("/api/v1/admin/support/tickets/{id}/status", ticketId)
                                .header("Authorization", "Bearer " + adminToken)
                                .header("Idempotency-Key", "reopen-resolve-key")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(new SupportTicketStatusUpdateRequest(
                                                SupportTicketStatus.RESOLVED, "Original resolution"))))
                                .andExpect(status().isOk());
                var resolved = supportTicketRepository.findById(ticketId).orElseThrow();
                Instant resolvedAt = resolved.getResolvedAt();
                Instant resolvedUpdatedAt = resolved.getUpdatedAt();

                mockMvc.perform(put("/api/v1/admin/support/tickets/{id}/status", ticketId)
                                .header("Authorization", "Bearer " + adminToken)
                                .header("Idempotency-Key", "reopen-open-key")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(new SupportTicketStatusUpdateRequest(
                                                SupportTicketStatus.OPEN, null))))
                                .andExpect(status().isOk());
                var reopened = supportTicketRepository.findById(ticketId).orElseThrow();
                assertEquals(SupportTicketStatus.OPEN, reopened.getStatus());
                assertEquals(null, reopened.getResolutionSummary());
                assertEquals(null, reopened.getResolvedAt());
                assertEquals(null, reopened.getClosedAt());
                assertEquals(1, jdbcTemplate.queryForObject("""
                                select count(*) from audit_log_entries
                                where target_type = 'SupportTicket' and target_id = ? and action = 'UPDATE_STATUS'
                                and metadata_json like '%Original resolution%'
                                """, Integer.class, ticketId));
                org.junit.jupiter.api.Assertions.assertTrue(reopened.getUpdatedAt().isAfter(resolvedUpdatedAt));
        }

        @Test
        void supportStaffCanMutateDedicatedTicketAndCannotAssignIneligibleAccounts() throws Exception {
                String playerToken = loginToken(playerPhoneNumber, "123456");
                String supportToken = jwtService.generateToken(support);
                String createResponse = mockMvc.perform(post("/api/v1/support/tickets")
                                .header("Authorization", "Bearer " + playerToken)
                                .header("Idempotency-Key", "support-create-02")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(new SupportTicketCreateRequest(
                                                "QA support assignment", "Dedicated Module 02G test ticket",
                                                SupportTicketCategory.ACCOUNT, SupportTicketPriority.NORMAL,
                                                null, null, null))))
                                .andExpect(status().isCreated())
                                .andReturn().getResponse().getContentAsString();
                long ticketId = objectMapper.readTree(createResponse).get("id").asLong();

                mockMvc.perform(post("/api/v1/admin/support/tickets/{id}/assign", ticketId)
                                .header("Authorization", "Bearer " + playerToken)
                                .header("Idempotency-Key", "support-assign-player-denied")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(
                                                new com.bakaroo.bingo.backend.feature.support.dto.SupportTicketAssignmentRequest(support.getId()))))
                                .andExpect(status().isForbidden());
                mockMvc.perform(post("/api/v1/admin/support/tickets/{id}/assign", ticketId)
                                .header("Authorization", "Bearer " + supportToken)
                                .header("Idempotency-Key", "support-assign-player-target")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(
                                                new com.bakaroo.bingo.backend.feature.support.dto.SupportTicketAssignmentRequest(player.getId()))))
                                .andExpect(status().isBadRequest());
                mockMvc.perform(post("/api/v1/admin/support/tickets/{id}/assign", ticketId)
                                .header("Authorization", "Bearer " + supportToken)
                                .header("Idempotency-Key", "support-assign-self")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(
                                                new com.bakaroo.bingo.backend.feature.support.dto.SupportTicketAssignmentRequest(support.getId()))))
                                .andExpect(status().isOk())
                                .andExpect(jsonPath("$.assignedToUserId").value(support.getId()))
                                .andExpect(jsonPath("$.status").value("IN_PROGRESS"));
                mockMvc.perform(post("/api/v1/admin/support/tickets/{id}/messages", ticketId)
                                .header("Authorization", "Bearer " + supportToken)
                                .header("Idempotency-Key", "support-staff-reply-01")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(
                                                new SupportTicketMessageRequest("Support staff public reply"))))
                                .andExpect(status().isOk())
                                .andExpect(jsonPath("$.messages[1].body").value("Support staff public reply"))
                                .andExpect(jsonPath("$.status").value("WAITING_FOR_CUSTOMER"));
                mockMvc.perform(post("/api/v1/support/tickets/{id}/messages", ticketId)
                                .header("Authorization", "Bearer " + playerToken)
                                .header("Idempotency-Key", "player-reply-01")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(new SupportTicketMessageRequest("More details"))))
                                .andExpect(status().isOk())
                                .andExpect(jsonPath("$.messages[2].body").value("More details"))
                                .andExpect(jsonPath("$.status").value("IN_PROGRESS"));
                mockMvc.perform(post("/api/v1/support/tickets/{id}/messages", ticketId)
                                .header("Authorization", "Bearer " + playerToken)
                                .header("Idempotency-Key", "player-reply-01")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(new SupportTicketMessageRequest("More details"))))
                                .andExpect(status().isOk())
                                .andExpect(jsonPath("$.messages.length()").value(3));
                mockMvc.perform(get("/api/v1/support/tickets/{id}", ticketId)
                                .header("Authorization", "Bearer " + playerToken))
                                .andExpect(status().isOk())
                                .andExpect(jsonPath("$.messages[1].body").value("Support staff public reply"))
                                .andExpect(jsonPath("$.internalNotes").isEmpty());
                mockMvc.perform(put("/api/v1/admin/support/tickets/{id}/status", ticketId)
                                .header("Authorization", "Bearer " + supportToken)
                                .header("Idempotency-Key", "support-close-01")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(new SupportTicketStatusUpdateRequest(
                                                SupportTicketStatus.CLOSED, "Module 02G support verification"))))
                                .andExpect(status().isOk())
                                .andExpect(jsonPath("$.status").value("CLOSED"));
                mockMvc.perform(put("/api/v1/admin/support/tickets/{id}/status", ticketId)
                                .header("Authorization", "Bearer " + supportToken)
                                .header("Idempotency-Key", "support-reopen-01")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(new SupportTicketStatusUpdateRequest(
                                                SupportTicketStatus.OPEN, null))))
                                .andExpect(status().isConflict())
                                .andExpect(jsonPath("$.code").value("CLOSED_TICKET_TERMINAL"));
                mockMvc.perform(post("/api/v1/admin/support/tickets/{id}/assign", ticketId)
                                .header("Authorization", "Bearer " + supportToken)
                                .header("Idempotency-Key", "support-assign-after-close")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(new com.bakaroo.bingo.backend.feature.support.dto.SupportTicketAssignmentRequest(support.getId()))))
                                .andExpect(status().isConflict());
                mockMvc.perform(post("/api/v1/admin/support/tickets/{id}/messages", ticketId)
                                .header("Authorization", "Bearer " + supportToken)
                                .header("Idempotency-Key", "support-reply-after-close")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(new SupportTicketMessageRequest("closed reply"))))
                                .andExpect(status().isConflict());
                mockMvc.perform(post("/api/v1/admin/support/tickets/{id}/notes", ticketId)
                                .header("Authorization", "Bearer " + supportToken)
                                .header("Idempotency-Key", "support-note-after-close")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(new SupportTicketMessageRequest("closed note"))))
                                .andExpect(status().isConflict());
                mockMvc.perform(post("/api/v1/support/tickets/{id}/messages", ticketId)
                                .header("Authorization", "Bearer " + playerToken)
                                .header("Idempotency-Key", "closed-player-reply")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(new SupportTicketMessageRequest("closed customer reply"))))
                                .andExpect(status().isConflict());
                mockMvc.perform(get("/api/v1/admin/support/tickets/{id}", ticketId)
                                .header("Authorization", "Bearer " + supportToken))
                                .andExpect(status().isOk())
                                .andExpect(jsonPath("$.status").value("CLOSED"))
                                .andExpect(jsonPath("$.assignedToUserId").value(support.getId()));
                String otherPlayerToken = loginToken(otherPlayerPhoneNumber, "123456");
                mockMvc.perform(get("/api/v1/support/tickets/{id}", ticketId)
                                .header("Authorization", "Bearer " + otherPlayerToken))
                                .andExpect(status().isForbidden());
                assertEquals(1, jdbcTemplate.queryForObject(
                                "select count(*) from audit_log_entries where action='ASSIGN_TICKET' and actor_user_id=? and target_id=? and json_unquote(json_extract(metadata_json,'$.outcome'))='SUCCESS'",
                                Integer.class, support.getId(), ticketId));
                assertEquals(1, jdbcTemplate.queryForObject(
                                "select count(*) from audit_log_entries where action='UPDATE_STATUS' and actor_user_id=? and target_id=? and json_unquote(json_extract(metadata_json,'$.outcome'))='SUCCESS'",
                                Integer.class, support.getId(), ticketId));
                assertEquals(1, jdbcTemplate.queryForObject(
                                "select count(*) from audit_log_entries where action='ADD_ADMIN_REPLY' and actor_user_id=? and target_id=? and json_unquote(json_extract(metadata_json,'$.outcome'))='SUCCESS'",
                                Integer.class, support.getId(), ticketId));
        }

        private String loginToken(String phoneNumber, String password) throws Exception {
                User user = userRepository.findByNormalizedPhone(phoneNormalizer.normalize(phoneNumber)).orElseThrow();
                if (!user.hasRole(UserRole.PLAYER)) {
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
}
