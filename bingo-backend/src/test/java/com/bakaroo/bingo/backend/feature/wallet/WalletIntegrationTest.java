package com.bakaroo.bingo.backend.feature.wallet;

import com.bakaroo.bingo.backend.feature.user.entity.UserIdentityType;

import com.bakaroo.bingo.backend.feature.auth.permission.StaffRoleTemplate;

import com.bakaroo.bingo.backend.MySqlIntegrationTest;
import com.bakaroo.bingo.backend.common.idempotency.IdempotentResult;
import com.bakaroo.bingo.backend.common.exception.ConflictException;
import com.bakaroo.bingo.backend.feature.auth.dto.LoginRequest;
import com.bakaroo.bingo.backend.feature.auth.dto.AdminLoginRequest;
import com.bakaroo.bingo.backend.feature.auth.service.BingoUserPrincipal;
import com.bakaroo.bingo.backend.feature.auth.service.EthiopianPhoneNormalizer;
import com.bakaroo.bingo.backend.feature.auth.service.JwtService;
import com.bakaroo.bingo.backend.feature.auth.permission.StaffRoleRepository;
import com.bakaroo.bingo.backend.feature.user.entity.AccountStatus;
import com.bakaroo.bingo.backend.feature.user.entity.User;
import com.bakaroo.bingo.backend.feature.user.entity.UserRole;
import com.bakaroo.bingo.backend.feature.user.repository.UserRepository;
import com.bakaroo.bingo.backend.feature.game.repository.BingoRoomRepository;
import com.bakaroo.bingo.backend.feature.game.repository.GameSessionRepository;
import com.bakaroo.bingo.backend.feature.game.repository.TicketRepository;
import com.bakaroo.bingo.backend.feature.game.repository.DrawEventRepository;
import com.bakaroo.bingo.backend.feature.game.repository.WinClaimRepository;
import com.bakaroo.bingo.backend.feature.game.repository.PrizeEntitlementRepository;
import com.bakaroo.bingo.backend.feature.auth.dto.RegisterRequest;
import com.bakaroo.bingo.backend.feature.wallet.dto.DepositClaimRequest;
import com.bakaroo.bingo.backend.feature.wallet.dto.DepositStatementReconciliationRequest;
import com.bakaroo.bingo.backend.feature.wallet.dto.DepositReceivingAccountRemediationRequest;
import com.bakaroo.bingo.backend.feature.wallet.dto.DepositVerificationRequest;
import com.bakaroo.bingo.backend.feature.wallet.dto.TelebirrDepositAccountRequest;
import com.bakaroo.bingo.backend.common.exception.BadRequestException;
import com.bakaroo.bingo.backend.common.exception.ConflictException;
import com.bakaroo.bingo.backend.feature.wallet.dto.DepositClaimResponse;
import com.bakaroo.bingo.backend.feature.wallet.dto.DepositApprovalRequest;
import com.bakaroo.bingo.backend.feature.wallet.dto.DepositAutomationControlRequest;
import com.bakaroo.bingo.backend.feature.wallet.dto.DepositRejectionRequest;
import com.bakaroo.bingo.backend.feature.wallet.dto.DepositReviewRequest;
import com.bakaroo.bingo.backend.feature.wallet.dto.DepositVerificationRequest;
import com.bakaroo.bingo.backend.feature.wallet.dto.WalletAdjustmentRequest;
import com.bakaroo.bingo.backend.feature.wallet.dto.WalletAdjustmentReviewRequest;
import com.bakaroo.bingo.backend.feature.wallet.dto.WalletAdjustmentSubmissionRequest;
import com.bakaroo.bingo.backend.feature.wallet.dto.WithdrawalRequestDto;
import com.bakaroo.bingo.backend.feature.wallet.dto.WithdrawalReviewDto;
import com.bakaroo.bingo.backend.feature.wallet.dto.WalletWithdrawalPolicyRequest;
import com.bakaroo.bingo.backend.feature.wallet.dto.PromotionalRewardGrantRequest;
import com.bakaroo.bingo.backend.feature.wallet.entity.DepositClaim;
import com.bakaroo.bingo.backend.feature.wallet.entity.DepositClaimStatus;
import com.bakaroo.bingo.backend.feature.wallet.entity.DepositApprovalReason;
import com.bakaroo.bingo.backend.feature.wallet.entity.DepositRejectionReason;
import com.bakaroo.bingo.backend.feature.wallet.entity.DepositVerificationMode;
import com.bakaroo.bingo.backend.feature.wallet.entity.Wallet;
import com.bakaroo.bingo.backend.feature.wallet.entity.WalletTransaction;
import com.bakaroo.bingo.backend.feature.wallet.entity.WalletTransactionType;
import com.bakaroo.bingo.backend.feature.wallet.entity.SignupRewardPolicy;
import com.bakaroo.bingo.backend.feature.wallet.entity.WalletTransferPolicy;
import com.bakaroo.bingo.backend.feature.wallet.repository.DepositClaimRepository;
import com.bakaroo.bingo.backend.feature.wallet.repository.IdempotencyRecordRepository;
import com.bakaroo.bingo.backend.feature.wallet.repository.SignupRewardGrantRepository;
import com.bakaroo.bingo.backend.feature.wallet.repository.SignupRewardPolicyRepository;
import com.bakaroo.bingo.backend.feature.wallet.repository.WalletRepository;
import com.bakaroo.bingo.backend.feature.wallet.repository.WalletTransactionRepository;
import com.bakaroo.bingo.backend.feature.wallet.repository.WalletTransferPolicyRepository;
import com.bakaroo.bingo.backend.feature.wallet.repository.WalletWithdrawalPolicyRepository;
import com.bakaroo.bingo.backend.feature.wallet.repository.WalletDepositPolicyRepository;
import com.bakaroo.bingo.backend.feature.wallet.repository.WalletTransferRepository;
import com.bakaroo.bingo.backend.feature.wallet.service.WalletService;
import com.bakaroo.bingo.backend.feature.wallet.service.DepositFinancialService;
import com.bakaroo.bingo.backend.feature.wallet.service.DepositAutomationControlService;
import com.bakaroo.bingo.backend.feature.wallet.service.DepositBankAccountService;
import com.bakaroo.bingo.backend.feature.wallet.service.WalletAdjustmentService;
import com.bakaroo.bingo.backend.feature.wallet.service.SignupRewardService;
import com.bakaroo.bingo.backend.feature.wallet.service.WithdrawalService;
import com.bakaroo.bingo.backend.feature.playerapp.dto.PlayerAnnouncementRequest;
import com.bakaroo.bingo.backend.feature.playerapp.service.PlayerAppContentService;
import com.bakaroo.bingo.backend.feature.support.repository.InternalNoteRepository;
import com.bakaroo.bingo.backend.feature.support.repository.SupportMessageRepository;
import com.bakaroo.bingo.backend.feature.support.repository.SupportTicketRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.test.web.servlet.MockMvc;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = "app.wallet.deposit-simulation-enabled=false")
@AutoConfigureMockMvc
@ActiveProfiles("test")
class WalletIntegrationTest extends MySqlIntegrationTest {

        @Autowired
        MockMvc mockMvc;

        @Autowired
        ObjectMapper objectMapper;

        @Autowired
        PlatformTransactionManager transactionManager;

        @Autowired
        JdbcTemplate jdbcTemplate;

        @Autowired
        UserRepository userRepository;
        @Autowired
        StaffRoleRepository staffRoleRepository;

        @Autowired
        WalletRepository walletRepository;

        @Autowired
        WalletTransactionRepository walletTransactionRepository;

        @Autowired
        SignupRewardPolicyRepository signupRewardPolicyRepository;

        @Autowired
        SignupRewardGrantRepository signupRewardGrantRepository;

        @Autowired
        WalletTransferPolicyRepository walletTransferPolicyRepository;

        @Autowired
        WalletWithdrawalPolicyRepository walletWithdrawalPolicyRepository;

        @Autowired
        WalletDepositPolicyRepository walletDepositPolicyRepository;

        @Autowired
        WalletTransferRepository walletTransferRepository;

        @Autowired
        DepositClaimRepository depositClaimRepository;

        @Autowired
        IdempotencyRecordRepository idempotencyRecordRepository;

        @Autowired
        PasswordEncoder passwordEncoder;

        @Autowired
        EthiopianPhoneNormalizer phoneNormalizer;

        @Autowired
        JwtService jwtService;

        @Autowired
        WalletService walletService;

        @Autowired
        DepositFinancialService depositFinancialService;

        @Autowired
        DepositAutomationControlService depositAutomationControlService;

        @Autowired
        DepositBankAccountService depositBankAccountService;

        @Autowired
        WalletAdjustmentService walletAdjustmentService;

        @Autowired
        SignupRewardService signupRewardService;

        @Autowired
        WithdrawalService withdrawalService;

        @Autowired
        PlayerAppContentService playerAppContentService;

        @Autowired
        SupportTicketRepository supportTicketRepository;

        @Autowired
        SupportMessageRepository supportMessageRepository;

        @Autowired
        InternalNoteRepository internalNoteRepository;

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
        private User adminUser;
        private User playerUser;
        private Long receivingAccountId;

        @BeforeEach
        void setUp() {
                jdbcTemplate.update("delete from notification_events where event_type like 'DEPOSIT_%' or event_type like 'WITHDRAWAL_%'");
                jdbcTemplate.update("delete from player_announcement_reads");
                jdbcTemplate.update("delete from player_announcements");
                jdbcTemplate.update("delete from withdrawal_transfer_reference_reservation_sources_v57");
                jdbcTemplate.update("delete from withdrawal_transfer_reference_reservations_v57");
                jdbcTemplate.update("delete from withdrawal_transfer_reference_reservation_sources");
                jdbcTemplate.update("delete from withdrawal_transfer_reference_reservations");
                jdbcTemplate.update("delete from withdrawal_transfer_reference_migration_issues");
                jdbcTemplate.update("delete from payment_gateway_exceptions");
                jdbcTemplate.update("delete from deposit_payment_match_selections");
                jdbcTemplate.update("delete from deposit_payment_matches");
                jdbcTemplate.update("delete from payment_gateway_matching_outbox");
                jdbcTemplate.update("delete from payment_gateway_event_delivery_conflicts");
                jdbcTemplate.update("delete from payment_gateway_events");
                jdbcTemplate.update("delete from payment_gateway_provider_report_rows");
                jdbcTemplate.update("delete from payment_gateway_provider_report_imports");
                jdbcTemplate.update("delete from payment_gateway_processing_runs");
                jdbcTemplate.update("delete from payment_gateway_enrollment_invitations");
                jdbcTemplate.update("delete from payment_gateway_request_nonces");
                jdbcTemplate.update("delete from payment_gateway_rate_windows");
                jdbcTemplate.update("delete from payment_gateway_device_assignments");
                jdbcTemplate.update("delete from payment_gateway_operational_alerts");
                jdbcTemplate.update("delete from payment_gateway_devices");
                jdbcTemplate.update("delete from wallet_withdrawal_requests");
                jdbcTemplate.update("delete from deposit_claim_receiving_account_remediations");
                jdbcTemplate.update("delete from deposit_accounting_journal_lines");
                jdbcTemplate.update("delete from deposit_accounting_journals");
                jdbcTemplate.update("delete from deposit_verification_attempts");
                jdbcTemplate.update("delete from wallet_adjustment_accounting_journal_lines");
                jdbcTemplate.update("delete from wallet_adjustment_accounting_journals");
                jdbcTemplate.update("delete from financial_ledger_journal_lines");
                jdbcTemplate.update("update financial_ledger_journals set reversal_of_journal_id=null");
                jdbcTemplate.update("delete from financial_ledger_journals");
                jdbcTemplate.update("delete from wallet_adjustment_requests");
                jdbcTemplate.update("delete from deposit_bank_statement_entries");
                internalNoteRepository.deleteAllInBatch();
                supportMessageRepository.deleteAllInBatch();
                supportTicketRepository.deleteAllInBatch();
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
                signupRewardGrantRepository.deleteAll();
                signupRewardPolicyRepository.deleteAll();
                walletTransferRepository.deleteAll();
                walletTransferPolicyRepository.deleteAll();
                walletWithdrawalPolicyRepository.deleteAll();
                walletDepositPolicyRepository.deleteAll();
                jdbcTemplate.update("delete from deposit_payment_claim_conflicts");
                depositClaimRepository.deleteAll();
                jdbcTemplate.update("delete from deposit_receiving_bank_accounts");
                walletRepository.deleteAll();
                idempotencyRecordRepository.deleteAll();
                jdbcTemplate.update("update deposit_automation_control set updated_by_user_id = null where id = 1");
                jdbcTemplate.update("update prize_settlement_control set updated_by_user_id = null where id = 1");
                jdbcTemplate.update("delete from audit_log_entries");
                userRepository.deleteAll();

                Instant now = Instant.now();
                adminUser = userRepository.save(User.create(
                                phoneNormalizer.normalize("0911000101"),
                                "Admin User",
                                passwordEncoder.encode("AdminPass123!"),
                                AccountStatus.ACTIVE,                                UserIdentityType.STAFF,
                                Set.of(),
                                now));
                adminUser.setEmail("admin@example.com");
                adminUser = assignStaffRoles(adminUser,
                                Set.of("SYSTEM_ADMIN", "PAYMENT_GATEWAY_OPERATOR"));

                playerUser = userRepository.save(User.create(
                                phoneNormalizer.normalize("0911000102"),
                                "Player User",
                                passwordEncoder.encode("123456"),
                                AccountStatus.ACTIVE, UserIdentityType.PLAYER,
                                Set.of(UserRole.PLAYER),
                                now));

                receivingAccountId = createReceivingAccount(adminUser, "••••1234");

                walletService.createWalletIfMissing(playerUser);
                signupRewardPolicyRepository.save(SignupRewardPolicy.create(true, new BigDecimal("25.00"), "ETB",
                                now.minusSeconds(60), now.plusSeconds(86400), adminUser, "Welcome reward", now));
                walletTransferPolicyRepository.save(WalletTransferPolicy.create(true, new BigDecimal("1000.00"),
                                new BigDecimal("5000.00"), "ETB", now.minusSeconds(60), now.plusSeconds(86400),
                                adminUser, "Enable transfers", now));
        }

        private DepositClaimRequest depositRequest(BigDecimal amount, String currency, String reference) {
                return new DepositClaimRequest(receivingAccountId, amount, currency, reference);
        }

        @Test
        void broadcastOnlyAnnouncementMutationUsesLockedResourceStateAndApiAuthorization() throws Exception {
                User broadcaster = financeUser("0911000120", Set.of(StaffRoleTemplate.COMMUNICATIONS_MANAGER));
                var announcement = playerAppContentService.createAnnouncement(
                                new PlayerAnnouncementRequest(
                                                "Maintenance", null, "Service update", null, null,
                                                false, false, 0),
                                new BingoUserPrincipal(adminUser));
                var carouselRequest = new PlayerAnnouncementRequest(
                                "Carousel", null, "Carousel content", null, null, false, true, 0);
                assertThrows(org.springframework.security.access.AccessDeniedException.class,
                                () -> playerAppContentService.createAnnouncement(
                                                carouselRequest, new BingoUserPrincipal(broadcaster)));
                String broadcasterToken = jwtService.generateToken(broadcaster);
                mockMvc.perform(post("/api/v1/admin/player-app/messages")
                                .header("Authorization", "Bearer " + broadcasterToken)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(carouselRequest)))
                                .andExpect(status().isForbidden());
                byte[] pngSignature = new byte[] {
                                (byte) 0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a, 0, 0, 0, 0
                };
                assertThrows(org.springframework.security.access.AccessDeniedException.class,
                                () -> playerAppContentService.uploadBannerImage(
                                                announcement.id(), pngSignature, "image/png",
                                                new BingoUserPrincipal(broadcaster)));

                String playerSessionId = jwtService.newPlayerSessionId();
                playerUser.startPlayerSession(playerSessionId, jwtService.tokenExpiresAt());
                userRepository.save(playerUser);
                String playerToken = jwtService.generateToken(playerUser, playerSessionId);
                mockMvc.perform(post("/api/v1/admin/player-app/messages")
                                .header("Authorization", "Bearer " + playerToken)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(carouselRequest)))
                                .andExpect(status().isForbidden());

                CountDownLatch carouselUpdateHeld = new CountDownLatch(1);
                CountDownLatch broadcastMutationStarted = new CountDownLatch(1);
                try (var executor = Executors.newFixedThreadPool(2)) {
                        Future<?> promoteToCarousel = executor.submit(() ->
                                        new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
                                                jdbcTemplate.queryForObject(
                                                                "select id from player_announcements where id=? for update",
                                                                Long.class, announcement.id());
                                                jdbcTemplate.update("""
                                                        update player_announcements
                                                        set show_in_carousel=true, updated_at=current_timestamp(6)
                                                        where id=?
                                                        """, announcement.id());
                                                carouselUpdateHeld.countDown();
                                                try {
                                                        if (!broadcastMutationStarted.await(10, TimeUnit.SECONDS)) {
                                                                throw new IllegalStateException(
                                                                                "Timed out waiting for broadcast mutation");
                                                        }
                                                } catch (InterruptedException exception) {
                                                        Thread.currentThread().interrupt();
                                                        throw new IllegalStateException(
                                                                        "Interrupted while holding carousel update",
                                                                        exception);
                                                }
                                        }));
                        Future<?> broadcastUpdate = executor.submit(() -> {
                                try {
                                        if (!carouselUpdateHeld.await(10, TimeUnit.SECONDS)) {
                                                throw new IllegalStateException(
                                                                "Timed out waiting for carousel state change");
                                        }
                                } catch (InterruptedException exception) {
                                        Thread.currentThread().interrupt();
                                        throw new IllegalStateException(
                                                        "Interrupted before broadcast update", exception);
                                }
                                broadcastMutationStarted.countDown();
                                return playerAppContentService.updateAnnouncement(
                                                announcement.id(),
                                                new PlayerAnnouncementRequest(
                                                                "Changed", null, "Unauthorized carousel edit",
                                                                null, null, false, false, 0),
                                                new BingoUserPrincipal(broadcaster));
                        });

                        var failure = assertThrows(java.util.concurrent.ExecutionException.class,
                                        () -> broadcastUpdate.get(15, TimeUnit.SECONDS));
                        assertTrue(failure.getCause()
                                        instanceof org.springframework.security.access.AccessDeniedException);
                        promoteToCarousel.get(15, TimeUnit.SECONDS);
                }

                mockMvc.perform(delete("/api/v1/admin/player-app/messages/{id}", announcement.id())
                                .header("Authorization", "Bearer " + broadcasterToken))
                                .andExpect(status().isForbidden());
                assertTrue(jdbcTemplate.queryForObject(
                                "select show_in_carousel from player_announcements where id=?",
                                Boolean.class, announcement.id()));
        }

        @Test
        void statementMutationWaitsForPermissionRevocationAndRejectsStalePrincipal() throws Exception {
                User recorder = financeUser("0911000121", Set.of(StaffRoleTemplate.FINANCE_OFFICER));
                User staleRecorder = userRepository.findById(recorder.getId()).orElseThrow();
                CountDownLatch revocationLocked = new CountDownLatch(1);
                CountDownLatch mutationStarted = new CountDownLatch(1);
                String reference = "REVOKED-RECORDER-CONCURRENT";

                try (var executor = Executors.newFixedThreadPool(2)) {
                        Future<?> revokePermission = executor.submit(() ->
                                        new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
                                                jdbcTemplate.queryForObject(
                                                                "select id from users where id=? for update",
                                                                Long.class, recorder.getId());
                                                jdbcTemplate.update(
                                                                "delete from user_staff_roles where user_id=? and role_key='FINANCE_OFFICER'",
                                                                recorder.getId());
                                                jdbcTemplate.update(
                                                                "update users set security_token_version=security_token_version+1 where id=?",
                                                                recorder.getId());
                                                revocationLocked.countDown();
                                                try {
                                                        if (!mutationStarted.await(10, TimeUnit.SECONDS)) {
                                                                throw new IllegalStateException(
                                                                                "Timed out waiting for stale operation");
                                                        }
                                                } catch (InterruptedException exception) {
                                                        Thread.currentThread().interrupt();
                                                        throw new IllegalStateException(
                                                                        "Interrupted while revoking finance permission",
                                                                        exception);
                                                }
                                        }));
                        Future<?> staleMutation = executor.submit(() -> {
                                try {
                                        if (!revocationLocked.await(10, TimeUnit.SECONDS)) {
                                                throw new IllegalStateException(
                                                                "Timed out waiting for permission revocation");
                                        }
                                } catch (InterruptedException exception) {
                                        Thread.currentThread().interrupt();
                                        throw new IllegalStateException(
                                                        "Interrupted before stale financial operation", exception);
                                }
                                mutationStarted.countDown();
                                return depositFinancialService.reconcileStatementEntry(
                                                new BingoUserPrincipal(staleRecorder),
                                                new DepositStatementReconciliationRequest(
                                                                receivingAccountId, reference,
                                                                new BigDecimal("10.00"), "ETB",
                                                                java.time.LocalDate.now(), "SETTLED"),
                                                "revoked-recorder-concurrent");
                        });

                        var failure = assertThrows(java.util.concurrent.ExecutionException.class,
                                        () -> staleMutation.get(15, TimeUnit.SECONDS));
                        assertTrue(failure.getCause()
                                        instanceof org.springframework.security.access.AccessDeniedException);
                        revokePermission.get(15, TimeUnit.SECONDS);
                }
                assertEquals(0, jdbcTemplate.queryForObject(
                                "select count(*) from deposit_bank_statement_entries where transaction_reference=?",
                                Integer.class, reference));
        }

        private Long reconcileStatementEntry(User recorder, String reference, BigDecimal amount,
                        String idempotencyKey) {
                return depositFinancialService.reconcileStatementEntry(new BingoUserPrincipal(recorder),
                                new DepositStatementReconciliationRequest(receivingAccountId, reference, amount,
                                                "ETB", java.time.LocalDate.now(), "SETTLED"),
                                idempotencyKey).body().id();
        }

        @Test
        void playerCanSubmitManualTelebirrClaimWithoutAReceivingAccountRecord() {
                jdbcTemplate.update("delete from deposit_receiving_bank_accounts where id=?", receivingAccountId);
                var request = new DepositClaimRequest(null, new BigDecimal("17.25"), "ETB", "TBR-MANUAL-ONLY");

                DepositClaimResponse created = walletService.submitDeposit(new BingoUserPrincipal(playerUser), request,
                                "manual-telebirr-no-account").body();

                assertNull(created.receivingBankAccountId());
                assertEquals("PENDING", created.status());
                assertThrows(ConflictException.class, () -> walletService.submitDeposit(
                                new BingoUserPrincipal(playerUser),
                                new DepositClaimRequest(null, new BigDecimal("17.25"), "ETB", "TBR MANUAL ONLY"),
                                "manual-telebirr-duplicate-reference"));
        }

        @Test
        void reconciledBankTransactionMatchesOnlyExactDepositAndPostsOneBalancedCredit() {
                User recorder = financeUser("0911000110", Set.of(StaffRoleTemplate.FINANCE_OFFICER));
                User verifier = financeUser("0911000111", Set.of(StaffRoleTemplate.FINANCE_OFFICER));
                User approver = financeUser("0911000112", Set.of(StaffRoleTemplate.FINANCE_OFFICER));
                Long depositId = walletService.submitDeposit(new BingoUserPrincipal(playerUser),
                                depositRequest(new BigDecimal("42.50"), "ETB", "BANK-REF-42"),
                                "bank-deposit-submit").body().id();
                User administrator = financeUser("0911000114", Set.of(StaffRoleTemplate.FINANCE_MANAGER));
                assertEquals("BANKREF42", walletService.getAdminDeposit(depositId,
                                new BingoUserPrincipal(verifier)).normalizedTelebirrReference());
                assertEquals("*****EF42", walletService.getAdminDeposit(depositId,
                                new BingoUserPrincipal(administrator)).normalizedTelebirrReference());
                String administratorToken = jwtService.generateToken(administrator);
                try {
                        mockMvc.perform(get("/api/v1/admin/deposits")
                                        .header("Authorization", "Bearer " + administratorToken))
                                .andExpect(status().isOk())
                                .andExpect(jsonPath("$.content[0].normalizedTelebirrReference").value("*****EF42"));
                        mockMvc.perform(get("/api/v1/admin/deposits/{id}", depositId)
                                        .header("Authorization", "Bearer " + administratorToken))
                                .andExpect(status().isOk())
                                .andExpect(jsonPath("$.normalizedTelebirrReference").value("*****EF42"));
                } catch (Exception exception) {
                        throw new AssertionError("Deposit list/detail reference masking failed", exception);
                }

                var statementRequest = new DepositStatementReconciliationRequest(receivingAccountId, "BANK-REF-42",
                                new BigDecimal("42.50"), "ETB", java.time.LocalDate.now(), "SETTLED");
                var entry = depositFinancialService.reconcileStatementEntry(new BingoUserPrincipal(recorder),
                                statementRequest,
                                "bank-statement-entry").body();
                assertEquals(recorder.getId(), entry.recordedByUserId());
                assertEquals("*****EF42", entry.transactionReference());
                var entryReplay = depositFinancialService.reconcileStatementEntry(new BingoUserPrincipal(recorder),
                                statementRequest,
                                "bank-statement-entry").body();
                assertEquals(entry.id(), entryReplay.id());
                assertEquals(1, jdbcTemplate.queryForObject(
                                "select count(*) from deposit_bank_statement_entries where id=?",
                                Integer.class, entry.id()));
                var recoveredEntries = depositFinancialService.searchStatementEntries(depositId,
                                new BingoUserPrincipal(verifier), "BANK-REF-42",
                                org.springframework.data.domain.PageRequest.of(0, 10));
                assertEquals(1, recoveredEntries.getTotalElements());
                assertEquals("*****EF42", recoveredEntries.getContent().get(0).transactionReference());
                assertThrows(ConflictException.class, () -> depositFinancialService.verify(depositId,
                                new BingoUserPrincipal(recorder), new DepositVerificationRequest(entry.id()),
                                "same-actor-verify"));
                var verification = depositFinancialService.verify(depositId, new BingoUserPrincipal(verifier),
                                new DepositVerificationRequest(entry.id()), "bank-verify").body();
                var repeated = depositFinancialService.verify(depositId, new BingoUserPrincipal(verifier),
                                new DepositVerificationRequest(entry.id()), "bank-verify-retry").body();

                assertEquals("MATCHED", verification.outcome());
                assertEquals(entry.id(), verification.statementEntryId());
                assertEquals("*****EF42", verification.transactionReference());
                assertEquals(verification.verificationId(), repeated.verificationId());
                assertEquals("*****EF42", walletService.getAdminDeposit(depositId,
                                new BingoUserPrincipal(verifier)).normalizedTelebirrReference());
                assertEquals("*****EF42", depositFinancialService.verificationHistory(depositId,
                                new BingoUserPrincipal(verifier)).get(0).transactionReference());
                assertTrue(walletService.getAdminDeposit(depositId, new BingoUserPrincipal(administrator))
                                .sufficientVerificationEvidence());
                assertEquals(1, jdbcTemplate.queryForObject(
                                "select count(*) from deposit_verification_attempts where statement_entry_id=?",
                                Integer.class, entry.id()));

                submitDepositApproval(depositId, approver, DepositApprovalReason.BANK_TRANSFER_CONFIRMED,
                                "bank-deposit-approve");
                var posted = depositFinancialService.confirmApproval(depositId,
                                new BingoUserPrincipal(administrator),
                                "bank-deposit-confirm").body();
                assertEquals("APPROVED", posted.status());
                assertEquals("*****EF42", posted.normalizedTelebirrReference());
                assertEquals(new BigDecimal("42.50"), walletRepository.findByOwnerId(playerUser.getId())
                                .orElseThrow().getAvailableBalance());
                assertEquals(1, jdbcTemplate.queryForObject(
                                "select count(*) from deposit_accounting_journals where deposit_claim_id=?",
                                Integer.class, depositId));
                assertEquals(2, jdbcTemplate.queryForObject("""
                                select count(*) from deposit_accounting_journal_lines l
                                join deposit_accounting_journals j on j.id=l.journal_id
                                where j.deposit_claim_id=? and l.currency='ETB'
                                """, Integer.class, depositId));
                assertEquals(1, jdbcTemplate.queryForObject("""
                                select count(*) from wallet_transactions
                                where reference_type='DEPOSIT_CLAIM' and reference_id=?
                                  and transaction_type='DEPOSIT_CREDIT'
                                """, Integer.class, depositId));
                assertEquals(1, jdbcTemplate.queryForObject("""
                                select count(*) from deposit_accounting_journals
                                where deposit_claim_id=? and statement_recorded_by_user_id=?
                                  and verification_attempt_id is not null and player_reference_match=false
                                  and verifier_user_id=? and approval_maker_user_id=?
                                  and approver_user_id=? and verifier_user_id <> approver_user_id
                                """, Integer.class, depositId, recorder.getId(), verifier.getId(),
                                approver.getId(), administrator.getId()));
                assertThrows(org.springframework.jdbc.UncategorizedSQLException.class, () ->
                                jdbcTemplate.update("update deposit_accounting_journals "
                                                + "set statement_recorded_by_user_id=verifier_user_id where deposit_claim_id=?",
                                                depositId));

                assertThrows(org.springframework.security.access.AccessDeniedException.class, () -> depositFinancialService.verify(depositId,
                                new BingoUserPrincipal(playerUser), new DepositVerificationRequest(entry.id()),
                                "bank-verify-unauthorized"));
                assertThrows(ConflictException.class, () -> depositFinancialService.reconcileStatementEntry(
                                new BingoUserPrincipal(verifier),
                                new DepositStatementReconciliationRequest(receivingAccountId, "BANK-REF-42",
                                        new BigDecimal("42.50"), "ETB", java.time.LocalDate.now(), "SETTLED"),
                                "bank-statement-duplicate"));
                assertThrows(BadRequestException.class, () -> depositFinancialService.reconcileStatementEntry(
                                new BingoUserPrincipal(verifier),
                                new DepositStatementReconciliationRequest(receivingAccountId, "BANK-REF-USD",
                                        new BigDecimal("42.50"), "USD", java.time.LocalDate.now(), "SETTLED"),
                                "bank-statement-wrong-currency"));
        }

        @Test
        void bankReconciliationRejectsWrongAmountAndReceivingAccount() {
                User recorder = financeUser("0911000115", Set.of(StaffRoleTemplate.FINANCE_OFFICER));
                User verifier = financeUser("0911000113", Set.of(StaffRoleTemplate.FINANCE_OFFICER));
                Long amountDeposit = walletService.submitDeposit(new BingoUserPrincipal(playerUser),
                                depositRequest(new BigDecimal("30.00"), "ETB", "BANK-AMOUNT-REF"),
                                "bank-amount-submit").body().id();
                var wrongAmountEntry = depositFinancialService.reconcileStatementEntry(
                                new BingoUserPrincipal(recorder), new DepositStatementReconciliationRequest(
                                        receivingAccountId, "BANK-AMOUNT-REF", new BigDecimal("29.99"), "ETB",
                                        java.time.LocalDate.now(), "SETTLED"), "bank-amount-entry").body();
                assertEquals("AMOUNT_MISMATCH", depositFinancialService.verify(amountDeposit,
                                new BingoUserPrincipal(verifier), new DepositVerificationRequest(wrongAmountEntry.id()),
                                "bank-amount-verify").body().outcome());
                assertNull(depositClaimRepository.findById(amountDeposit).orElseThrow().getVerifiedBy());

                Long otherAccountId = createReceivingAccount(adminUser, "••••5678");
                Long accountDeposit = walletService.submitDeposit(new BingoUserPrincipal(playerUser),
                                depositRequest(new BigDecimal("15.00"), "ETB", "BANK-ACCOUNT-REF"),
                                "bank-account-submit").body().id();
                var wrongAccountEntry = depositFinancialService.reconcileStatementEntry(
                                new BingoUserPrincipal(recorder), new DepositStatementReconciliationRequest(
                                        otherAccountId, "BANK-ACCOUNT-REF", new BigDecimal("15.00"), "ETB",
                                        java.time.LocalDate.now(), "SETTLED"), "bank-account-entry").body();
                assertEquals("RECEIVING_ACCOUNT_MISMATCH", depositFinancialService.verify(accountDeposit,
                                new BingoUserPrincipal(verifier), new DepositVerificationRequest(wrongAccountEntry.id()),
                                "bank-account-verify").body().outcome());
        }

        @Test
        void legacyClaimCanBeBoundOnlyWithAuditedSupportingEvidence() {
                DepositClaim legacy = depositClaimRepository.save(DepositClaim.create(playerUser,
                                new BigDecimal("23.45"), "ETB", new BigDecimal("1.000000"),
                                new BigDecimal("23.45"), "LEGACYREFERENCE23", java.util.UUID.randomUUID().toString(),
                                Instant.now()));
                Long claimId = legacy.getId();
                assertNull(legacy.getReceivingBankAccountId());
                User support = financeUser("0911000188", Set.of(StaffRoleTemplate.FINANCE_OFFICER));
                assertEquals("*************CE23", walletService.getAdminDeposit(claimId,
                                new BingoUserPrincipal(support)).normalizedTelebirrReference());

                assertThrows(BadRequestException.class, () -> depositFinancialService.remediateReceivingAccount(
                                claimId, new BingoUserPrincipal(adminUser),
                                new DepositReceivingAccountRemediationRequest(receivingAccountId, " "),
                                "legacy-bind-empty-evidence"));
                assertNull(depositClaimRepository.findById(claimId).orElseThrow().getReceivingBankAccountId());

                var bound = depositFinancialService.remediateReceivingAccount(claimId,
                                new BingoUserPrincipal(adminUser),
                                new DepositReceivingAccountRemediationRequest(receivingAccountId, "CASE-EVIDENCE-184"),
                                "legacy-bind-key");
                var replay = depositFinancialService.remediateReceivingAccount(claimId,
                                new BingoUserPrincipal(adminUser),
                                new DepositReceivingAccountRemediationRequest(receivingAccountId, "CASE-EVIDENCE-184"),
                                "legacy-bind-key");
                assertEquals(receivingAccountId, bound.body().receivingBankAccountId());
                assertEquals("*************CE23", bound.body().normalizedTelebirrReference());
                assertEquals(bound.body().id(), replay.body().id());
                assertEquals(1, jdbcTemplate.queryForObject(
                                "select count(*) from deposit_claim_receiving_account_remediations where deposit_claim_id=?",
                                Integer.class, claimId));
                assertEquals(1, jdbcTemplate.queryForObject("""
                                select count(*) from audit_log_entries
                                where target_type='DEPOSIT_CLAIM' and target_id=?
                                  and action='DEPOSIT_RECEIVING_ACCOUNT_REMEDIATED'
                                """, Integer.class, claimId));
        }

        @Test
        void rejectedClaimReferenceRemainsReservedForDuplicateSubmission() {
                Long claimId = walletService.submitDeposit(new BingoUserPrincipal(playerUser),
                                depositRequest(new BigDecimal("5.00"), "ETB", "REJECTED-DUP-REF"),
                                "rejected-ref-original").body().id();
                User reviewer = financeUser("0911000161", Set.of(StaffRoleTemplate.FINANCE_MANAGER));
                depositFinancialService.reject(claimId, new BingoUserPrincipal(reviewer),
                                new DepositRejectionRequest(DepositRejectionReason.PAYMENT_REFERENCE_NOT_FOUND),
                                "reject-duplicate-ref");

                assertThrows(ConflictException.class, () -> walletService.submitDeposit(
                                new BingoUserPrincipal(playerUser),
                                depositRequest(new BigDecimal("5.00"), "ETB", "REJECTED DUP REF"),
                                "rejected-ref-retry-new-key"));
                assertEquals(1L, depositClaimRepository.count());
                assertEquals(1, countPlayerNotifications("DEPOSIT_REJECTED", playerUser.getId()));
        }

        @Test
        void rolledBackDepositSubmissionDoesNotLeaveNotificationOutboxEvent() {
                TransactionTemplate transaction = new TransactionTemplate(transactionManager);
                assertThrows(IllegalStateException.class, () -> transaction.executeWithoutResult(status -> {
                        walletService.submitDeposit(new BingoUserPrincipal(playerUser),
                                        depositRequest(new BigDecimal("12.00"), "ETB", "ROLLBACK-NOTIFICATION"),
                                        "deposit-notification-rollback");
                        throw new IllegalStateException("rollback business transaction");
                }));
                assertEquals(0, jdbcTemplate.queryForObject("select count(*) from deposit_claims", Integer.class));
                assertEquals(0, jdbcTemplate.queryForObject(
                                "select count(*) from notification_events where event_type='DEPOSIT_SUBMITTED'",
                                Integer.class));
        }

        @Test
        void configuredMaximumIsEnforcedAtSubmission() {
                assertThrows(BadRequestException.class, () -> walletService.submitDeposit(
                                new BingoUserPrincipal(playerUser),
                                depositRequest(new BigDecimal("250000.01"), "ETB", "ABOVE-LAUNCH-MAX"),
                                "deposit-above-launch-max"));
                assertEquals(0, depositClaimRepository.count());
        }

        private Long createReceivingAccount(User actor, String maskedNumber) {
                String phoneNumber = maskedNumber.endsWith("1234") ? "0911000103" : "0911000104";
                var account = depositBankAccountService.createTelebirrRecipient(new BingoUserPrincipal(actor),
                                new TelebirrDepositAccountRequest("Bingo Platform", phoneNumber));
                return account.id();
        }

        @Test
        void concurrentDepositSubmissionsWithSameKeyReplayOneClaim() throws Exception {
                CountDownLatch ready = new CountDownLatch(2);
                CountDownLatch start = new CountDownLatch(1);
                ExecutorService executor = Executors.newFixedThreadPool(2);
                try {
                        Callable<IdempotentResult<DepositClaimResponse>> submit = () -> {
                                ready.countDown();
                                if (!start.await(10, TimeUnit.SECONDS)) {
                                        throw new IllegalStateException("Timed out waiting to start concurrent deposit submissions");
                                }
                                return walletService.submitDeposit(new BingoUserPrincipal(playerUser),
                                                depositRequest(new BigDecimal("18.25"), "ETB", "SAME-KEY-DEP-REF"),
                                                "same-key-deposit-submit");
                        };
                        Future<IdempotentResult<DepositClaimResponse>> first = executor.submit(submit);
                        Future<IdempotentResult<DepositClaimResponse>> second = executor.submit(submit);
                        assertTrue(ready.await(10, TimeUnit.SECONDS));
                        start.countDown();
                        var firstResult = first.get(20, TimeUnit.SECONDS);
                        var secondResult = second.get(20, TimeUnit.SECONDS);

                        assertEquals(firstResult.body().id(), secondResult.body().id());
                        assertEquals(1L, depositClaimRepository.count());
                        assertEquals(1L, idempotencyRecordRepository.count());
                        assertEquals(1, countPlayerNotifications("DEPOSIT_SUBMITTED", playerUser.getId()));
                } finally {
                        start.countDown();
                        executor.shutdownNow();
                }
        }

        @Test
        void concurrentBalanceReadsProvisionExactlyOneWallet() throws Exception {
                User newPlayer = userRepository.save(User.create(
                                phoneNormalizer.normalize("0911000106"), "Concurrent Wallet Player",
                                passwordEncoder.encode("123456"), AccountStatus.ACTIVE, UserIdentityType.PLAYER,
                                Set.of(UserRole.PLAYER), Instant.now()));
                CountDownLatch ready = new CountDownLatch(2);
                CountDownLatch start = new CountDownLatch(1);
                ExecutorService executor = Executors.newFixedThreadPool(2);
                try {
                        Callable<Long> readBalance = () -> {
                                ready.countDown();
                                start.await(10, TimeUnit.SECONDS);
                                return walletService.getBalance(new BingoUserPrincipal(newPlayer)).walletId();
                        };
                        Future<Long> first = executor.submit(readBalance);
                        Future<Long> second = executor.submit(readBalance);
                        assertTrue(ready.await(10, TimeUnit.SECONDS));
                        start.countDown();
                        assertEquals(first.get(20, TimeUnit.SECONDS), second.get(20, TimeUnit.SECONDS));
                } finally {
                        start.countDown();
                        executor.shutdownNow();
                }
                assertEquals(1L, walletRepository.countByOwnerId(newPlayer.getId()));
                Wallet created = walletRepository.findByOwnerId(newPlayer.getId()).orElseThrow();
                assertEquals(new BigDecimal("0.00"), created.getAvailableBalance());
                assertEquals(new BigDecimal("0.00"), created.getPromotionalBalance());
                assertEquals(0L, walletTransactionRepository.count());
        }

        @Test
        void withdrawalRequestIsDebitedOnceAndManualCompletionIsIdempotentForAdminAndSupport() throws Exception {
                User dualFinanceStaff = financeUser("0911000190",
                                Set.of(StaffRoleTemplate.FINANCE_MANAGER, StaffRoleTemplate.FINANCE_OFFICER));
                User financeOfficer = financeUser("0911000191", Set.of(StaffRoleTemplate.FINANCE_OFFICER));
                User financeApprover = financeUser("0911000192", Set.of(StaffRoleTemplate.FINANCE_MANAGER));
                Wallet wallet = walletRepository.findByOwnerId(playerUser.getId()).orElseThrow();
                wallet.setAvailableBalance(new BigDecimal("100.00"));
                walletRepository.save(wallet);
                var created = withdrawalService.submit(new BingoUserPrincipal(playerUser), withdrawalDto("40.00"), "withdraw-submit-1");
                assertEquals(1, countPlayerNotifications("WITHDRAWAL_SUBMITTED", playerUser.getId()));
                mockMvc.perform(get("/api/v1/admin/wallet/withdrawals/{id}", created.body().id())
                                .header("Authorization", "Bearer " + jwtService.generateToken(financeOfficer)))
                        .andExpect(status().isOk())
                        .andExpect(jsonPath("$.id").value(created.body().id()))
                        .andExpect(jsonPath("$.operationId").value(created.body().operationId()));
                assertEquals(new BigDecimal("60.00"), walletRepository.findByOwnerId(playerUser.getId()).orElseThrow().getAvailableBalance());
                var missingApprovalReason = org.junit.jupiter.api.Assertions.assertThrows(
                        com.bakaroo.bingo.backend.common.exception.BadRequestException.class,
                        () -> withdrawalService.submitCompletion(created.body().id(), new BingoUserPrincipal(dualFinanceStaff),
                                new WithdrawalReviewDto("ref-123", "Reviewed payout",
                                        "Checked bank transfer confirmation outside platform", null, null),
                                "withdraw-propose-without-reason"));
                assertEquals("WITHDRAWAL_APPROVAL_REASON_REQUIRED", missingApprovalReason.getCode());
                var staffDto = new WithdrawalReviewDto(" ref-123 ", null, null,
                        null, com.bakaroo.bingo.backend.feature.wallet.entity.WithdrawalApprovalReason.TELEBIRR_TRANSFER_COMPLETED);
                var proposed = withdrawalService.submitCompletion(created.body().id(), new BingoUserPrincipal(dualFinanceStaff), staffDto, "withdraw-propose-admin");
                assertEquals("COMPLETION_PENDING", proposed.body().status());
                assertEquals(1, countPlayerNotifications("WITHDRAWAL_COMPLETION_PENDING", playerUser.getId()));
                assertEquals(dualFinanceStaff.getId(), proposed.body().completionMakerUserId());
                assertTrue(proposed.body().completionSubmittedAt() != null);
                assertEquals("TELEBIRR_TRANSFER_COMPLETED", proposed.body().approvalReason());
                assertEquals("ref-123", proposed.body().transferReference());
                org.junit.jupiter.api.Assertions.assertNull(proposed.body().paymentEvidence());
                org.junit.jupiter.api.Assertions.assertNull(proposed.body().reviewNote());
                assertThrows(ConflictException.class, () -> withdrawalService.complete(created.body().id(),
                        new BingoUserPrincipal(dualFinanceStaff), "withdraw-self-check"));
                var completed = withdrawalService.complete(created.body().id(), new BingoUserPrincipal(financeApprover), "withdraw-complete-support");
                var replay = withdrawalService.complete(created.body().id(), new BingoUserPrincipal(financeApprover), "withdraw-complete-support");
                assertEquals(completed.body().id(), replay.body().id());
                assertEquals("ref-123", replay.body().transferReference());
                assertEquals("APPROVED", replay.body().completionDecision());
                assertEquals(1, countPlayerNotifications("WITHDRAWAL_COMPLETED", playerUser.getId()));
                assertEquals(financeApprover.getId(), replay.body().reviewedBy());
                assertTrue(replay.body().reviewedAt() != null);
                assertNull(replay.body().paymentEvidence());
                assertEquals(1, jdbcTemplate.queryForObject("SELECT COUNT(*) FROM wallet_transactions WHERE reference_type='WALLET_WITHDRAWAL' AND transaction_type='WALLET_WITHDRAWAL_DEBIT'", Integer.class));
                assertEquals(new BigDecimal("60.00"), walletRepository.findByOwnerId(playerUser.getId()).orElseThrow().getAvailableBalance());

                wallet = walletRepository.findByOwnerId(playerUser.getId()).orElseThrow();
                wallet.setAvailableBalance(new BigDecimal("100.00"));
                walletRepository.save(wallet);
                var second = withdrawalService.submit(new BingoUserPrincipal(playerUser), withdrawalDto("20.00"), "withdraw-submit-2");
                withdrawalService.submitCompletion(second.body().id(), new BingoUserPrincipal(financeOfficer), new WithdrawalReviewDto("support-ref", "Support review", "Verified transfer receipt in bank portal",
                        null, com.bakaroo.bingo.backend.feature.wallet.entity.WithdrawalApprovalReason.TELEBIRR_TRANSFER_COMPLETED), "withdraw-support-proposal");
                withdrawalService.complete(second.body().id(), new BingoUserPrincipal(financeApprover), "withdraw-support-checker");
                assertEquals("COMPLETED", withdrawalService.own(new BingoUserPrincipal(playerUser), org.springframework.data.domain.PageRequest.of(0, 10)).getContent().get(0).status());
        }

        @Test
        void withdrawalRejectRefundsOnceAndReferenceCannotBeReusedAfterNormalization() {
                User financeApprover = financeUser("0911000190", Set.of(StaffRoleTemplate.FINANCE_MANAGER));
                User financeOfficer = financeUser("0911000191", Set.of(StaffRoleTemplate.FINANCE_OFFICER));
                Wallet wallet = walletRepository.findByOwnerId(playerUser.getId()).orElseThrow();
                wallet.setAvailableBalance(new BigDecimal("100.00"));
                walletRepository.save(wallet);
                var rejected = withdrawalService.submit(new BingoUserPrincipal(playerUser), withdrawalDto("30.00"), "withdraw-reject-submit");
                var missingReason = org.junit.jupiter.api.Assertions.assertThrows(
                        com.bakaroo.bingo.backend.common.exception.BadRequestException.class,
                        () -> withdrawalService.reject(rejected.body().id(), new BingoUserPrincipal(financeApprover),
                                new WithdrawalReviewDto(null, null, null, null), "withdraw-reject-no-reason"));
                assertEquals("WITHDRAWAL_REJECTION_REASON_REQUIRED", missingReason.getCode());
                var missingOtherDetails = org.junit.jupiter.api.Assertions.assertThrows(
                        com.bakaroo.bingo.backend.common.exception.BadRequestException.class,
                        () -> withdrawalService.reject(rejected.body().id(), new BingoUserPrincipal(financeApprover),
                                new WithdrawalReviewDto(null, null, null,
                                        com.bakaroo.bingo.backend.feature.wallet.entity.WithdrawalRejectionReason.OTHER),
                                "withdraw-reject-other-no-details"));
                assertEquals("WITHDRAWAL_REJECTION_DETAILS_REQUIRED", missingOtherDetails.getCode());
                var rejectionDto = new WithdrawalReviewDto(null, null, null,
                        com.bakaroo.bingo.backend.feature.wallet.entity.WithdrawalRejectionReason.INVALID_RECIPIENT_DETAILS);
                var rejection = withdrawalService.reject(rejected.body().id(), new BingoUserPrincipal(financeApprover), rejectionDto, "withdraw-reject-1");
                withdrawalService.reject(rejected.body().id(), new BingoUserPrincipal(financeApprover), rejectionDto, "withdraw-reject-1");
                assertEquals(1, countPlayerNotifications("WITHDRAWAL_REJECTED", playerUser.getId()));
                assertEquals(1, jdbcTemplate.queryForObject("select count(*) from notification_events where event_type='WITHDRAWAL_REJECTED'", Integer.class));
                assertEquals("INVALID_RECIPIENT_DETAILS", rejection.body().rejectionReason());
                assertEquals(new BigDecimal("100.00"), walletRepository.findByOwnerId(playerUser.getId()).orElseThrow().getAvailableBalance());
                assertEquals(1, jdbcTemplate.queryForObject("SELECT COUNT(*) FROM wallet_transactions WHERE reference_type='WALLET_WITHDRAWAL' AND transaction_type='WALLET_WITHDRAWAL_REFUND'", Integer.class));
                Long combinedNotification = jdbcTemplate.queryForObject("""
                        select n.id from notifications n join notification_events e on e.id=n.event_id
                        where e.event_type='WITHDRAWAL_REJECTED' order by n.id desc limit 1
                        """, Long.class);
                assertTrue(jdbcTemplate.queryForObject("select body_en from notifications where id=?", String.class,
                        combinedNotification).contains("was returned to your wallet"));
                wallet = walletRepository.findByOwnerId(playerUser.getId()).orElseThrow();
                wallet.setAvailableBalance(new BigDecimal("100.00"));
                walletRepository.save(wallet);
                var completed = withdrawalService.submit(new BingoUserPrincipal(playerUser), withdrawalDto("10.00"), "withdraw-ref-submit");
                withdrawalService.submitCompletion(completed.body().id(), new BingoUserPrincipal(financeOfficer), new WithdrawalReviewDto("Ref-Case", "Paid", "Verified external receipt",
                        null, com.bakaroo.bingo.backend.feature.wallet.entity.WithdrawalApprovalReason.PAYMENT_CONFIRMED), "withdraw-ref-propose");
                withdrawalService.complete(completed.body().id(), new BingoUserPrincipal(financeApprover), "withdraw-ref-complete");
                wallet = walletRepository.findByOwnerId(playerUser.getId()).orElseThrow();
                wallet.setAvailableBalance(new BigDecimal("100.00"));
                walletRepository.save(wallet);
                var duplicate = withdrawalService.submit(new BingoUserPrincipal(playerUser), withdrawalDto("10.00"), "withdraw-ref-submit-2");
                ConflictException reuse = org.junit.jupiter.api.Assertions.assertThrows(
                        ConflictException.class, () -> withdrawalService.submitCompletion(duplicate.body().id(),
                                new BingoUserPrincipal(financeOfficer),
                                new WithdrawalReviewDto(" ref.case ", "Paid", "Verified receipt", null,
                                        com.bakaroo.bingo.backend.feature.wallet.entity.WithdrawalApprovalReason.PAYMENT_CONFIRMED),
                                "withdraw-ref-complete-2"));
                assertEquals("TRANSFER_REFERENCE_ALREADY_USED", reuse.getCode());
                assertEquals(new BigDecimal("90.00"), walletRepository.findByOwnerId(playerUser.getId()).orElseThrow().getAvailableBalance());
        }

        @Test
        void withdrawalServiceRejectsNonPositiveAmountsWhenDtoValidationIsBypassed() {
                Wallet wallet = walletRepository.findByOwnerId(playerUser.getId()).orElseThrow();
                wallet.setAvailableBalance(new BigDecimal("100.00"));
                walletRepository.save(wallet);
                for (String amount : List.of("0.00", "-1.00")) {
                        var invalid = new WithdrawalRequestDto(new BigDecimal(amount), "ETB", "TELEBIRR",
                                "Player User", "251911000102", null, null);
                        var exception = org.junit.jupiter.api.Assertions.assertThrows(
                                com.bakaroo.bingo.backend.common.exception.BadRequestException.class,
                                () -> withdrawalService.submit(new BingoUserPrincipal(playerUser), invalid,
                                        "invalid-withdrawal-" + amount));
                        assertEquals("WITHDRAWAL_AMOUNT_INVALID", exception.getCode());
                }
                assertEquals(new BigDecimal("100.00"),
                        walletRepository.findByOwnerId(playerUser.getId()).orElseThrow().getAvailableBalance());
                assertEquals(0, jdbcTemplate.queryForObject("""
                        select count(*) from wallet_transactions
                        where reference_type='WALLET_WITHDRAWAL' and transaction_type='WALLET_WITHDRAWAL_DEBIT'
                        """, Integer.class));
        }

        @Test
        void withdrawalAmountLimitsAreInclusiveAndEnforcedByTheService() {
                Wallet wallet = walletRepository.findByOwnerId(playerUser.getId()).orElseThrow();
                wallet.setAvailableBalance(new BigDecimal("10000.00"));
                walletRepository.save(wallet);
                for (String amount : List.of("9.99", "5000.01")) {
                        var exception = org.junit.jupiter.api.Assertions.assertThrows(BadRequestException.class,
                                () -> withdrawalService.submit(new BingoUserPrincipal(playerUser), withdrawalDto(amount),
                                        "withdraw-limit-" + amount));
                        assertEquals("WITHDRAWAL_AMOUNT_OUT_OF_RANGE", exception.getCode());
                }
                var minimum = withdrawalService.submit(new BingoUserPrincipal(playerUser), withdrawalDto("10.00"),
                        "withdraw-limit-min");
                var maximum = withdrawalService.submit(new BingoUserPrincipal(playerUser), withdrawalDto("5000.00"),
                        "withdraw-limit-max");
                assertEquals(new BigDecimal("4990.00"), walletRepository.findByOwnerId(playerUser.getId()).orElseThrow().getAvailableBalance());
                assertEquals(2, jdbcTemplate.queryForObject("""
                        select count(*) from wallet_transactions
                        where reference_type='WALLET_WITHDRAWAL' and transaction_type='WALLET_WITHDRAWAL_DEBIT'
                        """, Integer.class));
                assertEquals("PENDING", minimum.body().status());
                assertEquals("PENDING", maximum.body().status());
        }

        @Test
        void activeWithdrawalPolicyOverridesFallbackAndIsAudited() {
                Wallet wallet = walletRepository.findByOwnerId(playerUser.getId()).orElseThrow();
                wallet.setAvailableBalance(new BigDecimal("1000.00"));
                walletRepository.save(wallet);
                Instant from = Instant.now().minusSeconds(10);
                var policyRequest = new WalletWithdrawalPolicyRequest(true, new BigDecimal("25.00"),
                        new BigDecimal("100.00"), "ETB", from, null, "Approved test fixture");
                User policyManager = financeUser("0911000190", Set.of(StaffRoleTemplate.FINANCE_MANAGER));
                var policyResult = withdrawalService.savePolicy(new BingoUserPrincipal(policyManager), policyRequest, "withdraw-policy-save-idem");
                var policyReplay = withdrawalService.savePolicy(new BingoUserPrincipal(policyManager), policyRequest, "withdraw-policy-save-idem");
                var policy = policyResult.body();
                assertEquals(policy.id(), policyReplay.body().id());
                assertTrue(policy.activeNow());
                assertEquals(policyManager.getId(), policy.changedByUserId());
                assertEquals(new BigDecimal("25.00"), policy.minimumAmount());
                assertEquals(new BigDecimal("100.00"), policy.maximumAmount());

                var tooSmall = org.junit.jupiter.api.Assertions.assertThrows(BadRequestException.class,
                                () -> withdrawalService.submit(new BingoUserPrincipal(playerUser), withdrawalDto("24.99"),
                                        "withdraw-policy-too-small"));
                var tooLarge = org.junit.jupiter.api.Assertions.assertThrows(BadRequestException.class,
                                () -> withdrawalService.submit(new BingoUserPrincipal(playerUser), withdrawalDto("100.01"),
                                        "withdraw-policy-too-large"));
                assertEquals("WITHDRAWAL_AMOUNT_OUT_OF_RANGE", tooSmall.getCode());
                assertEquals("WITHDRAWAL_AMOUNT_OUT_OF_RANGE", tooLarge.getCode());
                var accepted = withdrawalService.submit(new BingoUserPrincipal(playerUser), withdrawalDto("100.00"),
                                "withdraw-policy-upper-bound");
                assertEquals("PENDING", accepted.body().status());
        }

        @Test
        void withdrawalReplayReturnsOriginalResponseAfterEveryPolicyLimitChanges() {
                Wallet wallet = walletRepository.findByOwnerId(playerUser.getId()).orElseThrow();
                wallet.setAvailableBalance(new BigDecimal("1000.00"));
                walletRepository.save(wallet);
                Instant from = Instant.now().minusSeconds(10);
                User policyManager = financeUser("0911000190", Set.of(StaffRoleTemplate.FINANCE_MANAGER));
                var originalPolicy = withdrawalService.savePolicy(new BingoUserPrincipal(policyManager),
                        new WalletWithdrawalPolicyRequest(true, new BigDecimal("10.00"), new BigDecimal("100.00"),
                                new BigDecimal("1000.00"), 10, "ETB", from, null,
                                "Initial withdrawal policy"));

                var belowNewMinimum = withdrawalService.submit(new BingoUserPrincipal(playerUser),
                        withdrawalDto("20.00"), "withdraw-policy-replay-minimum");
                var aboveNewDailyLimit = withdrawalService.submit(new BingoUserPrincipal(playerUser),
                        withdrawalDto("35.00"), "withdraw-policy-replay-daily");
                var aboveNewMaximum = withdrawalService.submit(new BingoUserPrincipal(playerUser),
                        withdrawalDto("50.00"), "withdraw-policy-replay-maximum");

                withdrawalService.setPolicyStatus(new BingoUserPrincipal(policyManager), originalPolicy.id(), false,
                        "withdraw-policy-replay-disable");
                withdrawalService.savePolicy(new BingoUserPrincipal(policyManager),
                        new WalletWithdrawalPolicyRequest(true, new BigDecimal("30.00"), new BigDecimal("40.00"),
                                new BigDecimal("1.00"), 1, "ETB", Instant.now().minusSeconds(5), null,
                                "Tighter withdrawal policy"));

                assertEquals(belowNewMinimum.body(), withdrawalService.submit(new BingoUserPrincipal(playerUser),
                        withdrawalDto("20.00"), "withdraw-policy-replay-minimum").body());
                assertEquals(aboveNewDailyLimit.body(), withdrawalService.submit(new BingoUserPrincipal(playerUser),
                        withdrawalDto("35.00"), "withdraw-policy-replay-daily").body());
                assertEquals(aboveNewMaximum.body(), withdrawalService.submit(new BingoUserPrincipal(playerUser),
                        withdrawalDto("50.00"), "withdraw-policy-replay-maximum").body());

                assertEquals(3L, jdbcTemplate.queryForObject(
                        "select count(*) from wallet_withdrawal_requests where player_id=?",
                        Long.class, playerUser.getId()));
                assertEquals(3L, jdbcTemplate.queryForObject("""
                        select count(*) from wallet_transactions
                        where reference_type='WALLET_WITHDRAWAL'
                          and transaction_type='WALLET_WITHDRAWAL_DEBIT'
                        """, Long.class));
                assertEquals(3L, jdbcTemplate.queryForObject("""
                        select count(*) from financial_ledger_journals
                        where source_type='WALLET_WITHDRAWAL' and event_type='WITHDRAWAL_REQUEST'
                        """, Long.class));
                assertEquals(3, countPlayerNotifications("WITHDRAWAL_SUBMITTED", playerUser.getId()));
                assertEquals(new BigDecimal("895.00"),
                        walletRepository.findByOwnerId(playerUser.getId()).orElseThrow().getAvailableBalance());
        }

        @Test
        void lostWithdrawalHttpResponseCanBeRetriedWithoutDuplicateFinancialEffects() throws Exception {
                Wallet wallet = walletRepository.findByOwnerId(playerUser.getId()).orElseThrow();
                wallet.setAvailableBalance(new BigDecimal("100.00"));
                walletRepository.save(wallet);
                String playerToken = loginToken("0911000102", "123456");
                String requestBody = objectMapper.writeValueAsString(withdrawalDto("40.00"));

                mockMvc.perform(post("/api/v1/wallet/withdrawals")
                                .header("Authorization", "Bearer " + playerToken)
                                .header("Idempotency-Key", "withdraw-lost-http-response")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(requestBody))
                        .andExpect(status().isCreated());

                var retry = mockMvc.perform(post("/api/v1/wallet/withdrawals")
                                .header("Authorization", "Bearer " + playerToken)
                                .header("Idempotency-Key", "withdraw-lost-http-response")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(requestBody))
                        .andExpect(status().isCreated())
                        .andExpect(jsonPath("$.status").value("PENDING"))
                        .andReturn();
                JsonNode response = objectMapper.readTree(retry.getResponse().getContentAsString());
                Long withdrawalId = response.path("id").asLong();

                assertEquals(1L, jdbcTemplate.queryForObject(
                        "select count(*) from wallet_withdrawal_requests where player_id=?",
                        Long.class, playerUser.getId()));
                assertEquals(1L, jdbcTemplate.queryForObject("""
                        select count(*) from wallet_transactions
                        where reference_type='WALLET_WITHDRAWAL'
                          and transaction_type='WALLET_WITHDRAWAL_DEBIT'
                        """, Long.class));
                assertEquals(1L, jdbcTemplate.queryForObject("""
                        select count(*) from financial_ledger_journals
                        where source_type='WALLET_WITHDRAWAL' and source_id=?
                          and event_type='WITHDRAWAL_REQUEST'
                        """, Long.class, withdrawalId.toString()));
                assertEquals(1, countPlayerNotifications("WITHDRAWAL_SUBMITTED", playerUser.getId()));
                assertEquals(new BigDecimal("60.00"),
                        walletRepository.findByOwnerId(playerUser.getId()).orElseThrow().getAvailableBalance());
        }

        @Test
        void concurrentSameKeyWithdrawalSubmissionsCreateOneWithdrawalAndJournal() throws Exception {
                Wallet wallet = walletRepository.findByOwnerId(playerUser.getId()).orElseThrow();
                wallet.setAvailableBalance(new BigDecimal("100.00"));
                walletRepository.save(wallet);
                CountDownLatch ready = new CountDownLatch(2);
                CountDownLatch start = new CountDownLatch(1);
                ExecutorService executor = Executors.newFixedThreadPool(2);
                Callable<?> submit = () -> {
                        ready.countDown();
                        if (!start.await(10, TimeUnit.SECONDS)) {
                                throw new IllegalStateException("Timed out waiting to start concurrent withdrawals");
                        }
                        return withdrawalService.submit(new BingoUserPrincipal(playerUser),
                                withdrawalDto("40.00"), "withdraw-concurrent-same-key").body();
                };
                try {
                        Future<?> first = executor.submit(submit);
                        Future<?> second = executor.submit(submit);
                        assertTrue(ready.await(10, TimeUnit.SECONDS));
                        start.countDown();
                        assertEquals(first.get(20, TimeUnit.SECONDS), second.get(20, TimeUnit.SECONDS));
                } finally {
                        start.countDown();
                        executor.shutdownNow();
                }

                assertEquals(1L, jdbcTemplate.queryForObject(
                        "select count(*) from wallet_withdrawal_requests where player_id=?",
                        Long.class, playerUser.getId()));
                assertEquals(1L, jdbcTemplate.queryForObject("""
                        select count(*) from wallet_transactions
                        where reference_type='WALLET_WITHDRAWAL'
                          and transaction_type='WALLET_WITHDRAWAL_DEBIT'
                        """, Long.class));
                assertEquals(1L, jdbcTemplate.queryForObject("""
                        select count(*) from financial_ledger_journals
                        where source_type='WALLET_WITHDRAWAL' and event_type='WITHDRAWAL_REQUEST'
                        """, Long.class));
                assertEquals(1, countPlayerNotifications("WITHDRAWAL_SUBMITTED", playerUser.getId()));
                assertEquals(1L, idempotencyRecordRepository.count());
                assertEquals(new BigDecimal("60.00"),
                        walletRepository.findByOwnerId(playerUser.getId()).orElseThrow().getAvailableBalance());
        }

        @Test
        void withdrawalIdempotencyKeyRejectsDifferentRequestPayload() {
                Wallet wallet = walletRepository.findByOwnerId(playerUser.getId()).orElseThrow();
                wallet.setAvailableBalance(new BigDecimal("100.00"));
                walletRepository.save(wallet);

                withdrawalService.submit(new BingoUserPrincipal(playerUser), withdrawalDto("20.00"),
                        "withdraw-different-payload");
                ConflictException exception = assertThrows(ConflictException.class,
                        () -> withdrawalService.submit(new BingoUserPrincipal(playerUser), withdrawalDto("25.00"),
                                "withdraw-different-payload"));

                assertEquals("IDEMPOTENCY_KEY_REUSED", exception.getCode());
                assertEquals(1L, jdbcTemplate.queryForObject(
                        "select count(*) from wallet_withdrawal_requests where player_id=?",
                        Long.class, playerUser.getId()));
                assertEquals(1L, jdbcTemplate.queryForObject("""
                        select count(*) from wallet_transactions
                        where reference_type='WALLET_WITHDRAWAL'
                          and transaction_type='WALLET_WITHDRAWAL_DEBIT'
                        """, Long.class));
                assertEquals(1L, jdbcTemplate.queryForObject("""
                        select count(*) from financial_ledger_journals
                        where source_type='WALLET_WITHDRAWAL' and event_type='WITHDRAWAL_REQUEST'
                        """, Long.class));
                assertEquals(new BigDecimal("80.00"),
                        walletRepository.findByOwnerId(playerUser.getId()).orElseThrow().getAvailableBalance());
        }

        @Test
        void ledgerFailureRollsBackWithdrawalAndAllowsSameKeyRetry() {
                Wallet wallet = walletRepository.findByOwnerId(playerUser.getId()).orElseThrow();
                wallet.setAvailableBalance(new BigDecimal("100.00"));
                walletRepository.save(wallet);
                assertEquals(1, jdbcTemplate.update(
                        "update financial_ledger_accounts set active=false where account_code='WITHDRAWAL_PAYABLE'"));

                try {
                        ConflictException exception = assertThrows(ConflictException.class,
                                () -> withdrawalService.submit(new BingoUserPrincipal(playerUser),
                                        withdrawalDto("40.00"), "withdraw-rollback-retry"));
                        assertEquals("LEDGER_ACCOUNT_INACTIVE", exception.getCode());
                } finally {
                        jdbcTemplate.update(
                                "update financial_ledger_accounts set active=true where account_code='WITHDRAWAL_PAYABLE'");
                }

                assertEquals(new BigDecimal("100.00"),
                        walletRepository.findByOwnerId(playerUser.getId()).orElseThrow().getAvailableBalance());
                assertEquals(0L, jdbcTemplate.queryForObject(
                        "select count(*) from wallet_withdrawal_requests where player_id=?",
                        Long.class, playerUser.getId()));
                assertEquals(0L, jdbcTemplate.queryForObject("""
                        select count(*) from wallet_transactions
                        where reference_type='WALLET_WITHDRAWAL'
                          and transaction_type='WALLET_WITHDRAWAL_DEBIT'
                        """, Long.class));
                assertEquals(0L, jdbcTemplate.queryForObject("""
                        select count(*) from financial_ledger_journals
                        where source_type='WALLET_WITHDRAWAL' and event_type='WITHDRAWAL_REQUEST'
                        """, Long.class));
                assertEquals(0, countPlayerNotifications("WITHDRAWAL_SUBMITTED", playerUser.getId()));
                assertEquals(0L, idempotencyRecordRepository.count());

                var retry = withdrawalService.submit(new BingoUserPrincipal(playerUser),
                        withdrawalDto("40.00"), "withdraw-rollback-retry");
                assertEquals("PENDING", retry.body().status());
                assertEquals(1L, jdbcTemplate.queryForObject(
                        "select count(*) from wallet_withdrawal_requests where player_id=?",
                        Long.class, playerUser.getId()));
                assertEquals(1L, jdbcTemplate.queryForObject("""
                        select count(*) from wallet_transactions
                        where reference_type='WALLET_WITHDRAWAL'
                          and transaction_type='WALLET_WITHDRAWAL_DEBIT'
                        """, Long.class));
                assertEquals(1L, jdbcTemplate.queryForObject("""
                        select count(*) from financial_ledger_journals
                        where source_type='WALLET_WITHDRAWAL'
                          and source_id=? and event_type='WITHDRAWAL_REQUEST'
                        """, Long.class, retry.body().id().toString()));
                assertEquals(1, countPlayerNotifications("WITHDRAWAL_SUBMITTED", playerUser.getId()));
                assertEquals(1L, idempotencyRecordRepository.count());
                assertEquals(new BigDecimal("60.00"),
                        walletRepository.findByOwnerId(playerUser.getId()).orElseThrow().getAvailableBalance());
        }

        @Test
        void dailyWithdrawalAmountAndRequestBoundariesUseOnlyUnrefundedStatuses() {
                Wallet wallet = walletRepository.findByOwnerId(playerUser.getId()).orElseThrow();
                wallet.setAvailableBalance(new BigDecimal("250.00"));
                walletRepository.save(wallet);
                User policyManager = financeUser("0911000190", Set.of(StaffRoleTemplate.FINANCE_MANAGER));
                var limited = withdrawalService.savePolicy(new BingoUserPrincipal(policyManager),
                        new WalletWithdrawalPolicyRequest(true, new BigDecimal("10.00"), new BigDecimal("100.00"),
                                new BigDecimal("100.00"), 4, "ETB", Instant.now().minusSeconds(10), null,
                                "Synthetic daily withdrawal policy"));

                var first = withdrawalService.submit(new BingoUserPrincipal(playerUser), withdrawalDto("50.00"), "withdraw-daily-1");
                withdrawalService.reject(first.body().id(), new BingoUserPrincipal(policyManager),
                        new WithdrawalReviewDto(null, null, null,
                                com.bakaroo.bingo.backend.feature.wallet.entity.WithdrawalRejectionReason.DUPLICATE_REQUEST),
                        "withdraw-daily-reject");
                withdrawalService.submit(new BingoUserPrincipal(playerUser), withdrawalDto("50.00"), "withdraw-daily-2");
                withdrawalService.submit(new BingoUserPrincipal(playerUser), withdrawalDto("50.00"), "withdraw-daily-3");
                ConflictException amountLimit = org.junit.jupiter.api.Assertions.assertThrows(ConflictException.class,
                        () -> withdrawalService.submit(new BingoUserPrincipal(playerUser), withdrawalDto("10.00"), "withdraw-daily-amount-limit"));
                assertEquals("WITHDRAWAL_DAILY_AMOUNT_LIMIT_REACHED", amountLimit.getCode());
                assertEquals(3, jdbcTemplate.queryForObject("select count(*) from wallet_transactions where reference_type='WALLET_WITHDRAWAL' and transaction_type='WALLET_WITHDRAWAL_DEBIT'", Integer.class));
                assertEquals(1, jdbcTemplate.queryForObject("select count(*) from wallet_transactions where reference_type='WALLET_WITHDRAWAL' and transaction_type='WALLET_WITHDRAWAL_REFUND'", Integer.class));

                var own = withdrawalService.own(new BingoUserPrincipal(playerUser), org.springframework.data.domain.PageRequest.of(0, 10));
                assertNull(own.getContent().stream().filter(row -> row.id().equals(first.body().id())).findFirst().orElseThrow().accountNumber());
                var limits = withdrawalService.playerLimits(new BingoUserPrincipal(playerUser));
                assertEquals(new BigDecimal("100.00"), limits.dailyAmountUsed());
                assertEquals(2, limits.dailyRequestsUsed());
                assertEquals("Africa/Addis_Ababa", limits.timeZone());

                var disabled = withdrawalService.setPolicyStatus(new BingoUserPrincipal(policyManager), limited.id(), false, "withdraw-policy-disable-idem");
                var disabledReplay = withdrawalService.setPolicyStatus(new BingoUserPrincipal(policyManager), limited.id(), false, "withdraw-policy-disable-idem");
                assertEquals(disabled.body().id(), disabledReplay.body().id());
                withdrawalService.savePolicy(new BingoUserPrincipal(policyManager), new WalletWithdrawalPolicyRequest(true,
                        new BigDecimal("10.00"), new BigDecimal("100.00"), new BigDecimal("1000.00"), 3,
                        "ETB", Instant.now().minusSeconds(10), null, "Synthetic frequency policy"));
                withdrawalService.submit(new BingoUserPrincipal(playerUser), withdrawalDto("10.00"), "withdraw-daily-4");
                ConflictException frequencyLimit = org.junit.jupiter.api.Assertions.assertThrows(ConflictException.class,
                        () -> withdrawalService.submit(new BingoUserPrincipal(playerUser), withdrawalDto("10.00"), "withdraw-daily-frequency-limit"));
                assertEquals("WITHDRAWAL_DAILY_REQUEST_LIMIT_REACHED", frequencyLimit.getCode());
        }

        @Test
        void concurrentWithdrawalSubmissionsCannotExceedDailyAmountOrDebitTwice() throws Exception {
                Wallet wallet = walletRepository.findByOwnerId(playerUser.getId()).orElseThrow();
                wallet.setAvailableBalance(new BigDecimal("150.00"));
                walletRepository.save(wallet);
                User policyManager = financeUser("0911000190", Set.of(StaffRoleTemplate.FINANCE_MANAGER));
                withdrawalService.savePolicy(new BingoUserPrincipal(policyManager), new WalletWithdrawalPolicyRequest(true,
                        new BigDecimal("10.00"), new BigDecimal("100.00"), new BigDecimal("100.00"), 5,
                        "ETB", Instant.now().minusSeconds(10), null, "Synthetic concurrent limit"));
                CountDownLatch ready = new CountDownLatch(2), start = new CountDownLatch(1);
                ExecutorService executor = Executors.newFixedThreadPool(2);
                try {
                        Future<String> a = executor.submit(() -> concurrentWithdrawalSubmit("60.00", ready, start, "withdraw-race-daily-a"));
                        Future<String> b = executor.submit(() -> concurrentWithdrawalSubmit("60.00", ready, start, "withdraw-race-daily-b"));
                        assertTrue(ready.await(10, TimeUnit.SECONDS));
                        start.countDown();
                        List<String> outcomes = List.of(a.get(20, TimeUnit.SECONDS), b.get(20, TimeUnit.SECONDS));
                        assertEquals(1, outcomes.stream().filter("ACCEPTED"::equals).count());
                        assertEquals(1, outcomes.stream().filter("LIMIT"::equals).count());
                } finally { start.countDown(); executor.shutdownNow(); }
                assertEquals(1, jdbcTemplate.queryForObject("select count(*) from wallet_transactions where reference_type='WALLET_WITHDRAWAL' and transaction_type='WALLET_WITHDRAWAL_DEBIT'", Integer.class));
                assertEquals(new BigDecimal("90.00"), walletRepository.findByOwnerId(playerUser.getId()).orElseThrow().getAvailableBalance());
        }

        @Test
        void ambiguousHistoricalReferenceWithV54NullNormalizedRowCannotBeReused() {
                User financeOfficer = financeUser("0911000190", Set.of(StaffRoleTemplate.FINANCE_OFFICER));
                long keeperId = insertLegacyCompletedWithdrawal("Legacy-Ref", "LEGACY-REF");
                long formerlyUnindexedId = insertLegacyCompletedWithdrawal(" legacy-ref ", null);
                jdbcTemplate.update("""
                        insert into withdrawal_transfer_reference_reservations_v57
                            (provider_key, normalized_reference, reservation_status, source_type,
                             legacy_source_count, created_at)
                        values ('TELEBIRR', 'LEGACYREF', 'AMBIGUOUS_LEGACY', 'LEGACY', 2, now(6))
                        """);
                Long reservationId = jdbcTemplate.queryForObject("select last_insert_id()", Long.class);
                jdbcTemplate.update("""
                        insert into withdrawal_transfer_reference_reservation_sources_v57
                            (reservation_id, withdrawal_request_id, source_type, created_at)
                        values (?, ?, 'LEGACY', now(6)), (?, ?, 'LEGACY', now(6))
                        """, reservationId, keeperId, reservationId, formerlyUnindexedId);

                Wallet wallet = walletRepository.findByOwnerId(playerUser.getId()).orElseThrow();
                wallet.setAvailableBalance(new BigDecimal("100.00"));
                walletRepository.save(wallet);
                var pending = withdrawalService.submit(new BingoUserPrincipal(playerUser),
                        withdrawalDto("10.00"), "legacy-ref-reuse-submit");

                ConflictException conflict = org.junit.jupiter.api.Assertions.assertThrows(ConflictException.class,
                        () -> withdrawalService.submitCompletion(pending.body().id(), new BingoUserPrincipal(financeOfficer),
                                new WithdrawalReviewDto("legacy-ref", "Verified", "Legacy conflict review", null,
                                        com.bakaroo.bingo.backend.feature.wallet.entity.WithdrawalApprovalReason.RECIPIENT_DETAILS_VERIFIED),
                                "legacy-ref-reuse-complete"));
                assertEquals("TRANSFER_REFERENCE_RECONCILIATION_REQUIRED", conflict.getCode());
                assertEquals("PENDING", withdrawalService.own(new BingoUserPrincipal(playerUser),
                        org.springframework.data.domain.PageRequest.of(0, 10)).getContent().get(0).status());
                assertEquals(new BigDecimal("90.00"), walletRepository.findByOwnerId(playerUser.getId()).orElseThrow().getAvailableBalance());
                assertEquals(1, jdbcTemplate.queryForObject("""
                        select count(*) from wallet_transactions
                        where reference_type='WALLET_WITHDRAWAL' and transaction_type='WALLET_WITHDRAWAL_DEBIT'
                        """, Integer.class));
                assertEquals(2, jdbcTemplate.queryForObject("""
                        select count(*) from withdrawal_transfer_reference_reservation_sources_v57
                        where reservation_id=?
                        """, Integer.class, reservationId));
        }

        @Test
        void withdrawalRejectsUnauthorizedAndConcurrentCompletionHasOneWinner() throws Exception {
                User maker = financeUser("0911000190", Set.of(StaffRoleTemplate.FINANCE_OFFICER));
                User checkerA = financeUser("0911000191", Set.of(StaffRoleTemplate.FINANCE_MANAGER));
                User checkerB = financeUser("0911000192", Set.of(StaffRoleTemplate.FINANCE_MANAGER));
                User referenceMakerA = financeUser("0911000193", Set.of(StaffRoleTemplate.FINANCE_OFFICER));
                User referenceMakerB = financeUser("0911000194", Set.of(StaffRoleTemplate.FINANCE_OFFICER));
                Wallet wallet = walletRepository.findByOwnerId(playerUser.getId()).orElseThrow();
                wallet.setAvailableBalance(new BigDecimal("100.00"));
                walletRepository.save(wallet);
                var created = withdrawalService.submit(new BingoUserPrincipal(playerUser), withdrawalDto("25.00"), "withdraw-concurrent-submit");
                org.junit.jupiter.api.Assertions.assertThrows(org.springframework.security.access.AccessDeniedException.class, () -> withdrawalService.complete(created.body().id(), new BingoUserPrincipal(playerUser), "withdraw-unauthorized"));
                withdrawalService.submitCompletion(created.body().id(), new BingoUserPrincipal(maker),
                        new WithdrawalReviewDto("concurrent-ref", "Maker proposal", "External payment made", null,
                                com.bakaroo.bingo.backend.feature.wallet.entity.WithdrawalApprovalReason.TELEBIRR_TRANSFER_COMPLETED), "withdraw-concurrent-proposal");
                CountDownLatch ready = new CountDownLatch(2), start = new CountDownLatch(1);
                ExecutorService executor = Executors.newFixedThreadPool(2);
                try {
                        Callable<String> taskA = () -> concurrentWithdrawalComplete(created.body().id(), checkerA, ready, start, "withdraw-concurrent-a");
                        Callable<String> taskB = () -> concurrentWithdrawalComplete(created.body().id(), checkerB, ready, start, "withdraw-concurrent-b");
                        Future<String> a = executor.submit(taskA), b = executor.submit(taskB);
                        assertTrue(ready.await(10, TimeUnit.SECONDS)); start.countDown();
                        List<String> results = List.of(a.get(20, TimeUnit.SECONDS), b.get(20, TimeUnit.SECONDS));
                        assertEquals(1, results.stream().filter("COMPLETED"::equals).count());
                        assertEquals(1, results.stream().filter("CONFLICT"::equals).count());
                } finally { start.countDown(); executor.shutdownNow(); }
                assertEquals(1, jdbcTemplate.queryForObject("SELECT COUNT(*) FROM wallet_transactions WHERE reference_type='WALLET_WITHDRAWAL' AND transaction_type='WALLET_WITHDRAWAL_DEBIT'", Integer.class));
                assertEquals(new BigDecimal("75.00"), walletRepository.findByOwnerId(playerUser.getId()).orElseThrow().getAvailableBalance());

                Wallet reset = walletRepository.findByOwnerId(playerUser.getId()).orElseThrow();
                reset.setAvailableBalance(new BigDecimal("100.00")); walletRepository.save(reset);
                var requestA = withdrawalService.submit(new BingoUserPrincipal(playerUser), withdrawalDto("20.00"), "withdraw-race-ref-submit-a");
                var requestB = withdrawalService.submit(new BingoUserPrincipal(playerUser), withdrawalDto("20.00"), "withdraw-race-ref-submit-b");
                CountDownLatch sameRefReady = new CountDownLatch(2), sameRefStart = new CountDownLatch(1);
                ExecutorService sameRefExecutor = Executors.newFixedThreadPool(2);
                try {
                        Future<String> sameA = sameRefExecutor.submit(() -> concurrentWithdrawalSameReference(requestA.body().id(), referenceMakerA, sameRefReady, sameRefStart, "withdraw-race-ref-a"));
                        Future<String> sameB = sameRefExecutor.submit(() -> concurrentWithdrawalSameReference(requestB.body().id(), referenceMakerB, sameRefReady, sameRefStart, "withdraw-race-ref-b"));
                        assertTrue(sameRefReady.await(10, TimeUnit.SECONDS)); sameRefStart.countDown();
                        List<String> sameResults = List.of(sameA.get(20, TimeUnit.SECONDS), sameB.get(20, TimeUnit.SECONDS));
                assertEquals(1, sameResults.stream().filter("PROPOSED"::equals).count());
                assertEquals(List.of("CONFLICT:TRANSFER_REFERENCE_ALREADY_USED", "PROPOSED"),
                                sameResults.stream().sorted().toList());
                } finally { sameRefStart.countDown(); sameRefExecutor.shutdownNow(); }
                assertEquals(1, jdbcTemplate.queryForObject("SELECT COUNT(*) FROM wallet_withdrawal_requests WHERE normalized_transfer_reference='RACEREFERENCE'", Integer.class));
                assertEquals(1, jdbcTemplate.queryForObject("""
                        select count(*) from withdrawal_transfer_reference_reservations_v57
                        where provider_key='TELEBIRR' and normalized_reference='RACEREFERENCE'
                        """, Integer.class));
                assertEquals(1, jdbcTemplate.queryForObject("""
                        select count(*) from withdrawal_transfer_reference_reservation_sources_v57 source
                        join withdrawal_transfer_reference_reservations_v57 reservation
                          on reservation.id=source.reservation_id
                        where reservation.provider_key='TELEBIRR'
                          and reservation.normalized_reference='RACEREFERENCE'
                          and source.source_type='COMPLETION'
                        """, Integer.class));
        }

        @Test
        void withdrawalRequesterCannotApproveOwnRequestEvenWithStaffRole() {
                User financeOfficer = financeUser("0911000190", Set.of(StaffRoleTemplate.FINANCE_OFFICER));
                Wallet wallet = walletRepository.findByOwnerId(playerUser.getId()).orElseThrow();
                wallet.setAvailableBalance(new BigDecimal("50.00"));
                walletRepository.save(wallet);
                var created = withdrawalService.submit(new BingoUserPrincipal(playerUser), withdrawalDto("10.00"), "withdraw-self-submit");
                assertThrows(IllegalArgumentException.class,
                        () -> playerUser.setIdentityType(UserIdentityType.STAFF));
                org.junit.jupiter.api.Assertions.assertThrows(org.springframework.security.access.AccessDeniedException.class, () -> withdrawalService.submitCompletion(created.body().id(), new BingoUserPrincipal(playerUser), new WithdrawalReviewDto("self-ref", "Paid", "Evidence checked", null,
                        com.bakaroo.bingo.backend.feature.wallet.entity.WithdrawalApprovalReason.TELEBIRR_TRANSFER_COMPLETED), "withdraw-self-propose"));
                assertEquals("PENDING", withdrawalService.own(new BingoUserPrincipal(playerUser), org.springframework.data.domain.PageRequest.of(0, 10)).getContent().get(0).status());
                withdrawalService.submitCompletion(created.body().id(), new BingoUserPrincipal(financeOfficer),
                        new WithdrawalReviewDto("dual-role-ref", "Maker payment", "External evidence recorded", null,
                                com.bakaroo.bingo.backend.feature.wallet.entity.WithdrawalApprovalReason.TELEBIRR_TRANSFER_COMPLETED), "withdraw-dual-role-maker");
                org.springframework.security.access.AccessDeniedException playerChecker = org.junit.jupiter.api.Assertions.assertThrows(org.springframework.security.access.AccessDeniedException.class,
                        () -> withdrawalService.complete(created.body().id(), new BingoUserPrincipal(playerUser),
                                "withdraw-dual-role-check"));
                assertEquals(new BigDecimal("40.00"), walletRepository.findByOwnerId(playerUser.getId()).orElseThrow().getAvailableBalance());
        }

        private WithdrawalRequestDto withdrawalDto(String amount) {
                return new WithdrawalRequestDto(new BigDecimal(amount), "ETB", "TELEBIRR", "Player User", "251911000102", null, null);
        }

        private long insertLegacyCompletedWithdrawal(String reference, String normalizedReference) {
                jdbcTemplate.update("""
                        insert into wallet_withdrawal_requests
                            (player_id, operation_id, amount, currency, destination_type, account_name,
                             phone_number, status, created_at, reviewed_by, reviewed_at, transfer_reference,
                             review_note, normalized_transfer_reference, transfer_provider_key, payment_evidence)
                        values (?, ?, 10.00, 'ETB', 'TELEBIRR', 'Legacy recipient', '251911000102',
                                'COMPLETED', now(6), ?, now(6), ?, 'Historical completion', ?, 'TELEBIRR', null)
                        """, playerUser.getId(), java.util.UUID.randomUUID().toString(), adminUser.getId(),
                        reference, normalizedReference);
                return jdbcTemplate.queryForObject("select last_insert_id()", Long.class);
        }

        private String concurrentWithdrawalComplete(Long id, User staff, CountDownLatch ready, CountDownLatch start, String key) throws Exception {
                ready.countDown(); start.await(10, TimeUnit.SECONDS);
                try { withdrawalService.complete(id, new BingoUserPrincipal(staff), key); return "COMPLETED"; }
                catch (com.bakaroo.bingo.backend.common.exception.ConflictException conflict) { return "CONFLICT"; }
        }

        private String concurrentWithdrawalSubmit(String amount, CountDownLatch ready, CountDownLatch start, String key) throws Exception {
                ready.countDown(); start.await(10, TimeUnit.SECONDS);
                try { withdrawalService.submit(new BingoUserPrincipal(playerUser), withdrawalDto(amount), key); return "ACCEPTED"; }
                catch (com.bakaroo.bingo.backend.common.exception.ConflictException conflict) { return "LIMIT"; }
        }

        private String concurrentWithdrawalSameReference(Long id, User staff, CountDownLatch ready, CountDownLatch start, String key) throws Exception {
                ready.countDown(); start.await(10, TimeUnit.SECONDS);
                String reference = staff.getId().equals(adminUser.getId()) ? "Race.Reference" : " race-reference ";
                try { withdrawalService.submitCompletion(id, new BingoUserPrincipal(staff), new WithdrawalReviewDto(reference, "Maker proposal", "External payment evidence", null,
                        com.bakaroo.bingo.backend.feature.wallet.entity.WithdrawalApprovalReason.TELEBIRR_TRANSFER_COMPLETED), key); return "PROPOSED"; }
                catch (com.bakaroo.bingo.backend.common.exception.ConflictException conflict) { return "CONFLICT:" + conflict.getCode(); }
        }

        @Test
        void playerDepositSubmissionNeverCreditsWalletWithoutIndependentVerification() throws Exception {
                String playerToken = loginToken("0911000102", "123456");
                User financeOfficer = financeUser("0911000190", Set.of(StaffRoleTemplate.FINANCE_OFFICER));
                String adminToken = jwtService.generateToken(financeOfficer);

                DepositClaimRequest request = depositRequest(new BigDecimal("100.00"), "ETB", "TBR-123 456");
                String requestJson = objectMapper.writeValueAsString(request);

                String createResponse = mockMvc.perform(post("/api/v1/wallet/deposits")
                                .header("Authorization", "Bearer " + playerToken)
                                .header("Idempotency-Key", "deposit-1")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(requestJson))
                                .andExpect(status().isCreated())
                                .andExpect(jsonPath("$.status").value("PENDING"))
                                .andExpect(jsonPath("$.paymentProgress").value("WAITING_FOR_PAYMENT"))
                                .andExpect(jsonPath("$.receivingBankAccountId").value(receivingAccountId))
                                .andExpect(jsonPath("$.normalizedTelebirrReference").value("*****3456"))
                                .andExpect(jsonPath("$.paymentInstructions.providerName").value("Telebirr"))
                                .andReturn()
                                .getResponse()
                                .getContentAsString();

                mockMvc.perform(get("/api/v1/wallet/deposits/receiving-accounts")
                                .header("Authorization", "Bearer " + playerToken))
                                .andExpect(status().isOk())
                                .andExpect(jsonPath("$[0].id").value(receivingAccountId))
                                .andExpect(jsonPath("$[0].accountNumber").value("0911000103"));

                JsonNode created = objectMapper.readTree(createResponse);
                Long depositId = created.get("id").asLong();

                mockMvc.perform(get("/api/v1/wallet/deposits")
                                .header("Authorization", "Bearer " + playerToken))
                                .andExpect(status().isOk())
                                .andExpect(jsonPath("$.content[0].normalizedTelebirrReference")
                                                .value("*****3456"));

                String repeatResponse = mockMvc.perform(post("/api/v1/wallet/deposits")
                                .header("Authorization", "Bearer " + playerToken)
                                .header("Idempotency-Key", "deposit-1")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(requestJson))
                                .andExpect(status().isCreated())
                                .andReturn()
                                .getResponse()
                                .getContentAsString();

                JsonNode repeated = objectMapper.readTree(repeatResponse);
                assertEquals(depositId, repeated.get("id").asLong());
                assertEquals(1L, depositClaimRepository.count());
                assertEquals(1L, idempotencyRecordRepository.count());

                mockMvc.perform(get("/api/v1/wallet/balance")
                                .header("Authorization", "Bearer " + playerToken))
                                .andExpect(status().isOk())
                                .andExpect(jsonPath("$.currency").value("ETB"))
                                .andExpect(jsonPath("$.availableBalance").value(0))
                                .andExpect(jsonPath("$.minimumDepositAmount").value(0.01))
                                .andExpect(jsonPath("$.maximumDepositAmount").value(1000.0));

                Wallet walletBeforeDeposit = walletRepository.findByOwnerId(playerUser.getId()).orElseThrow();
                walletBeforeDeposit.setPromotionalBalance(new BigDecimal("12.00"));
                walletRepository.save(walletBeforeDeposit);

                mockMvc.perform(post("/api/v1/admin/deposits/" + depositId + "/approve")
                                .header("Authorization", "Bearer " + adminToken)
                                .header("Idempotency-Key", "approve-1")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(depositApprovalRequestFor(depositId,
                                                DepositApprovalReason.PAYMENT_REFERENCE_CONFIRMED))))
                                .andExpect(status().isOk())
                                .andExpect(jsonPath("$.status").value("COMPLETION_PENDING"));

                mockMvc.perform(get("/api/v1/wallet/balance")
                                .header("Authorization", "Bearer " + playerToken))
                                .andExpect(status().isOk())
                                .andExpect(jsonPath("$.availableBalance").value(0));

                mockMvc.perform(get("/api/v1/wallet/transactions")
                                .header("Authorization", "Bearer " + playerToken))
                                .andExpect(status().isOk())
                                .andExpect(jsonPath("$.totalElements").value(0));

                Wallet wallet = walletRepository.findByOwnerId(playerUser.getId()).orElseThrow();
                assertEquals(new BigDecimal("0.00"), wallet.getAvailableBalance());
                assertEquals(DepositClaimStatus.COMPLETION_PENDING,
                                depositClaimRepository.findById(depositId).orElseThrow().getStatus());
                assertEquals(0L, walletTransactionRepository.count());
        }

        @Test
        void adminCanChangeDepositMaximumAndTheEffectiveLimitIsEnforced() throws Exception {
                String playerToken = loginToken("0911000102", "123456");
                User financeApprover = financeUser("0911000190", Set.of(StaffRoleTemplate.FINANCE_MANAGER));
                String adminToken = jwtService.generateToken(financeApprover);

                mockMvc.perform(get("/api/v1/admin/wallet/deposit-policy")
                                .header("Authorization", "Bearer " + adminToken))
                                .andExpect(status().isOk())
                                .andExpect(jsonPath("$.maximumAmount").value("1000.00"))
                                .andExpect(jsonPath("$.deploymentFallback").value(true));

                mockMvc.perform(get("/api/v1/admin/wallet/deposit-policy")
                                .header("Authorization", "Bearer " + playerToken))
                                .andExpect(status().isForbidden());

                mockMvc.perform(post("/api/v1/admin/wallet/deposit-policy")
                                .header("Authorization", "Bearer " + adminToken)
                                .header("Idempotency-Key", "deposit-policy-change")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"maximumAmount\":\"9007199254740993.99\",\"reason\":\"Approved deposit limit change\"}"))
                                .andExpect(status().isOk())
                                .andExpect(jsonPath("$.maximumAmount").value("9007199254740993.99"))
                                .andExpect(jsonPath("$.deploymentFallback").value(false));

                mockMvc.perform(get("/api/v1/admin/wallet/deposit-policy/history")
                                .header("Authorization", "Bearer " + adminToken))
                                .andExpect(status().isOk())
                                .andExpect(jsonPath("$.totalElements").value(1));

                mockMvc.perform(get("/api/v1/wallet/balance")
                                .header("Authorization", "Bearer " + playerToken))
                                .andExpect(status().isOk())
                                .andExpect(jsonPath("$.maximumDepositAmount").value("9007199254740993.99"));

                mockMvc.perform(post("/api/v1/wallet/deposits")
                                .header("Authorization", "Bearer " + playerToken)
                                .header("Idempotency-Key", "deposit-over-admin-maximum")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(
                                                depositRequest(new BigDecimal("9007199254740994.00"), "ETB", "TBR-ADMIN-MAX"))))
                                .andExpect(status().isBadRequest())
                                .andExpect(jsonPath("$.code").value("DEPOSIT_AMOUNT_ABOVE_MAXIMUM"));
        }

        @Test
        void malformedDepositRequestsReturnStructuredBadRequests() throws Exception {
                String playerToken = loginToken("0911000102", "123456");
                String validRequest = objectMapper.writeValueAsString(
                                depositRequest(new BigDecimal("20.00"), "ETB", "TBR-400-TEST"));

                mockMvc.perform(post("/api/v1/wallet/deposits")
                                .header("Authorization", "Bearer " + playerToken)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(validRequest))
                                .andExpect(status().isBadRequest())
                                .andExpect(jsonPath("$.code").value("MISSING_REQUIRED_HEADER"))
                                .andExpect(jsonPath("$.status").value(400))
                                .andExpect(jsonPath("$.path").value("/api/v1/wallet/deposits"))
                                .andExpect(jsonPath("$.details[0].field").value("Idempotency-Key"));

                mockMvc.perform(post("/api/v1/wallet/deposits")
                                .header("Authorization", "Bearer " + playerToken)
                                .header("Idempotency-Key", "malformed-body")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{"))
                                .andExpect(status().isBadRequest())
                                .andExpect(jsonPath("$.code").value("INVALID_REQUEST_BODY"))
                                .andExpect(jsonPath("$.message").value("Request body is missing or malformed"));

                mockMvc.perform(post("/api/v1/wallet/deposits")
                                .header("Authorization", "Bearer " + playerToken)
                                .header("Idempotency-Key", "missing-body")
                                .contentType(MediaType.APPLICATION_JSON))
                                .andExpect(status().isBadRequest())
                                .andExpect(jsonPath("$.code").value("INVALID_REQUEST_BODY"));

                mockMvc.perform(post("/api/v1/wallet/deposits")
                                .header("Authorization", "Bearer " + playerToken)
                                .header("Idempotency-Key", "invalid-body")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"submittedCashAmount\":0,\"currency\":\"ETB\",\"telebirrReference\":\"TBR-400-INVALID\"}"))
                                .andExpect(status().isBadRequest())
                                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));

                mockMvc.perform(post("/api/v1/wallet/deposits")
                                .header("Authorization", "Bearer " + playerToken)
                                .header("Idempotency-Key", "amount-scale-invalid")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"submittedCashAmount\":1.001,\"currency\":\"ETB\",\"telebirrReference\":\"TBR-SCALE\"}"))
                                .andExpect(status().isBadRequest())
                                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));

                mockMvc.perform(post("/api/v1/wallet/deposits")
                                .header("Authorization", "Bearer " + playerToken)
                                .header("Idempotency-Key", "reference-invalid")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"submittedCashAmount\":1.00,\"currency\":\"ETB\",\"telebirrReference\":\"--- ...\"}"))
                                .andExpect(status().isBadRequest())
                                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));

                mockMvc.perform(post("/api/v1/wallet/deposits")
                                .header("Authorization", "Bearer " + playerToken)
                                .header("Idempotency-Key", "reference-too-long")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(depositRequest(new BigDecimal("1.00"),
                                                "ETB", "A".repeat(121)))))
                                .andExpect(status().isBadRequest())
                                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));

                mockMvc.perform(post("/api/v1/wallet/deposits")
                                .header("Authorization", "Bearer " + playerToken)
                                .header("Idempotency-Key", "configured-maximum-amount")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(depositRequest(new BigDecimal("1000.01"),
                                                "ETB", "TBR-OVER-CONFIGURED-MAX"))))
                                .andExpect(status().isBadRequest())
                                .andExpect(jsonPath("$.code").value("DEPOSIT_AMOUNT_ABOVE_MAXIMUM"));

                mockMvc.perform(post("/api/v1/wallet/deposits")
                                .header("Authorization", "Bearer " + playerToken)
                                .header("Idempotency-Key", "maximum-amount")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"submittedCashAmount\":100000000000000000.00,\"currency\":\"ETB\",\"telebirrReference\":\"TBR-OVER-MAX\"}"))
                                .andExpect(status().isBadRequest())
                                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
        }

        @Test
        void withdrawalRejectsUnsupportedPrecisionAndDatabaseOverflowBeforeDebit() throws Exception {
                String playerToken = loginToken("0911000102", "123456");
                Wallet wallet = walletRepository.findByOwnerId(playerUser.getId()).orElseThrow();
                wallet.setAvailableBalance(new BigDecimal("25.00"));
                walletRepository.save(wallet);

                mockMvc.perform(post("/api/v1/wallet/withdrawals")
                                .header("Authorization", "Bearer " + playerToken)
                                .header("Idempotency-Key", "withdrawal-scale-invalid")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("""
                                        {"amount":1.001,"currency":"ETB","destinationType":"TELEBIRR",
                                         "accountName":"Player","phoneNumber":"0911000102"}
                                        """))
                                .andExpect(status().isBadRequest())
                                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));

                mockMvc.perform(post("/api/v1/wallet/withdrawals")
                                .header("Authorization", "Bearer " + playerToken)
                                .header("Idempotency-Key", "withdrawal-overflow")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("""
                                        {"amount":100000000000000000.00,"currency":"ETB","destinationType":"TELEBIRR",
                                         "accountName":"Player","phoneNumber":"0911000102"}
                                        """))
                                .andExpect(status().isBadRequest())
                                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));

                assertEquals(new BigDecimal("25.00"),
                                walletRepository.findByOwnerId(playerUser.getId()).orElseThrow().getAvailableBalance());
                assertEquals(0L, walletTransactionRepository.count());
                assertEquals(0L, jdbcTemplate.queryForObject("select count(*) from wallet_withdrawal_requests", Long.class));
        }

        @Test
        void duplicateTelebirrReferenceIsRejected() throws Exception {
                String playerToken = loginToken("0911000102", "123456");
                DepositClaimRequest first = depositRequest(new BigDecimal("50.00"), "ETB", "TBR-DUP-001");
                DepositClaimRequest second = depositRequest(new BigDecimal("50.00"), "ETB", "TBR-DUP-001");

                mockMvc.perform(post("/api/v1/wallet/deposits")
                                .header("Authorization", "Bearer " + playerToken)
                                .header("Idempotency-Key", "deposit-a")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(first)))
                                .andExpect(status().isCreated());

                mockMvc.perform(post("/api/v1/wallet/deposits")
                                .header("Authorization", "Bearer " + playerToken)
                                .header("Idempotency-Key", "deposit-b")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(second)))
                                .andExpect(status().isConflict())
                                .andExpect(jsonPath("$.code").value("DUPLICATE_TELEBIRR_REFERENCE"));
        }

        @Test
        void concurrentPlayersSubmittingSameNormalizedReferenceGetStableConflict() throws Exception {
                User secondPlayer = userRepository.save(User.create(
                                phoneNormalizer.normalize("0911000105"), "Second Player",
                                passwordEncoder.encode("123456"), AccountStatus.ACTIVE, UserIdentityType.PLAYER,
                                Set.of(UserRole.PLAYER), Instant.now()));
                walletService.createWalletIfMissing(secondPlayer);
                String firstToken = loginToken("0911000102", "123456");
                String secondToken = loginToken("0911000105", "123456");
                CountDownLatch ready = new CountDownLatch(2);
                CountDownLatch start = new CountDownLatch(1);
                ExecutorService executor = Executors.newFixedThreadPool(2);
                try {
                        Callable<org.springframework.test.web.servlet.MvcResult> first = () -> submitDepositInParallel(
                                        firstToken, "deposit-race-a", "TBR-Race-Reference", ready, start);
                        Callable<org.springframework.test.web.servlet.MvcResult> second = () -> submitDepositInParallel(
                                        secondToken, "deposit-race-b", "TBR RACE Reference", ready, start);
                        Future<org.springframework.test.web.servlet.MvcResult> firstResult = executor.submit(first);
                        Future<org.springframework.test.web.servlet.MvcResult> secondResult = executor.submit(second);
                        assertTrue(ready.await(10, TimeUnit.SECONDS));
                        start.countDown();

                        List<Integer> statuses = List.of(firstResult.get(20, TimeUnit.SECONDS).getResponse().getStatus(),
                                        secondResult.get(20, TimeUnit.SECONDS).getResponse().getStatus());
                        assertEquals(1L, statuses.stream().filter(statusCode -> statusCode == 201).count());
                        assertEquals(1L, statuses.stream().filter(statusCode -> statusCode == 409).count());
                        String conflictBody = firstResult.get().getResponse().getStatus() == 409
                                        ? firstResult.get().getResponse().getContentAsString()
                                        : secondResult.get().getResponse().getContentAsString();
                        assertEquals("DUPLICATE_TELEBIRR_REFERENCE",
                                        objectMapper.readTree(conflictBody).get("code").asText());
                        assertEquals(1L, depositClaimRepository.count());
                        assertEquals(1L, idempotencyRecordRepository.count());
                        assertEquals(0L, walletTransactionRepository.count());
                } finally {
                        start.countDown();
                        executor.shutdownNow();
                }
        }

        private org.springframework.test.web.servlet.MvcResult submitDepositInParallel(String token, String key,
                        String reference, CountDownLatch ready, CountDownLatch start) throws Exception {
                ready.countDown();
                start.await(10, TimeUnit.SECONDS);
                return mockMvc.perform(post("/api/v1/wallet/deposits")
                                .header("Authorization", "Bearer " + token)
                                .header("Idempotency-Key", key)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(
                                                depositRequest(new BigDecimal("12.34"), "ETB", reference))))
                                .andReturn();
        }

        @Test
        void insufficientAdjustmentRollsBackWithoutChangingBalance() throws Exception {
                User financeOfficer = financeUser("0911000190", Set.of(StaffRoleTemplate.FINANCE_OFFICER));
                String adminToken = jwtService.generateToken(financeOfficer);

                mockMvc.perform(post("/api/v1/admin/players/" + playerUser.getId() + "/wallet-adjustments")
                                .header("Authorization", "Bearer " + adminToken)
                                .header("Idempotency-Key", "adjust-1")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(new WalletAdjustmentRequest(
                                                new BigDecimal("-25.00"),
                                                "ETB",
                                                "test rollback"))))
                                .andExpect(status().isConflict())
                                .andExpect(jsonPath("$.code").value("WALLET_ADJUSTMENT_MAKER_CHECKER_REQUIRED"));

                Wallet wallet = walletRepository.findByOwnerId(playerUser.getId()).orElseThrow();
                assertEquals(new BigDecimal("0.00"), wallet.getAvailableBalance());
                assertEquals(0L, walletTransactionRepository.count());
        }

        @Test
        void playerReferenceAloneCannotVerifyOrCreditProductionDeposit() {
                User verifier = financeUser("0911000103", Set.of(StaffRoleTemplate.FINANCE_OFFICER));
                BingoUserPrincipal playerPrincipal = new BingoUserPrincipal(playerUser);
                IdempotentResult<DepositClaimResponse> submitted = walletService.submitDeposit(playerPrincipal,
                                new DepositClaimRequest(null, new BigDecimal("60.00"), "ETB", "TBR-VERIFIED-001"),
                                "verified-deposit");
                Long depositId = submitted.body().id();
                assertEquals(1, countPlayerNotifications("DEPOSIT_SUBMITTED", playerUser.getId()));
                assertNull(submitted.body().receivingBankAccountId());

                ConflictException untrusted = assertThrows(ConflictException.class,
                                () -> depositFinancialService.verify(depositId, new BingoUserPrincipal(verifier),
                                                new DepositVerificationRequest("tbr-verified-001")));
                assertEquals("DEPOSIT_INDEPENDENT_EVIDENCE_REQUIRED", untrusted.getCode());
                assertEquals(DepositClaimStatus.PENDING,
                                depositClaimRepository.findById(depositId).orElseThrow().getStatus());
                assertEquals(new BigDecimal("0.00"),
                                walletRepository.findByOwnerId(playerUser.getId()).orElseThrow().getAvailableBalance());
                assertEquals(0L, walletTransactionRepository.count());
                assertEquals(0, jdbcTemplate.queryForObject(
                                "select count(*) from deposit_verification_attempts where deposit_claim_id=?",
                                Integer.class, depositId));
        }

        @Test
        void confirmationRequiresCurrentExactSettledStatementEvidenceAndPersistsRealActors() throws Exception {
                User maker = financeUser("0911000201", Set.of(StaffRoleTemplate.FINANCE_OFFICER));
                User verifier = financeUser("0911000202", Set.of(StaffRoleTemplate.FINANCE_OFFICER));
                User recorder = financeUser("0911000203", Set.of(StaffRoleTemplate.FINANCE_OFFICER));
                User checker = financeUser("0911000204", Set.of(StaffRoleTemplate.FINANCE_MANAGER));
                Long depositId = walletService.submitDeposit(new BingoUserPrincipal(playerUser),
                                depositRequest(new BigDecimal("17.25"), "ETB", "TBR-PG02-EXACT"),
                                "pg02-exact-deposit").body().id();
                submitDepositApproval(depositId, maker, DepositApprovalReason.PAYMENT_REFERENCE_CONFIRMED,
                                "pg02-exact-approval");

                ConflictException missingEvidence = assertThrows(ConflictException.class,
                                () -> depositFinancialService.confirmApproval(depositId,
                                                new BingoUserPrincipal(checker), "pg02-no-evidence"));
                assertEquals("DEPOSIT_INDEPENDENT_EVIDENCE_REQUIRED", missingEvidence.getCode());
                mockMvc.perform(post("/api/v1/admin/deposits/{id}/confirm", depositId)
                                .header("Authorization", "Bearer " + jwtService.generateToken(checker))
                                .header("Idempotency-Key", "pg02-api-no-evidence")
                                .contentType(MediaType.APPLICATION_JSON).content("{}"))
                                .andExpect(status().isConflict())
                                .andExpect(jsonPath("$.code").value("DEPOSIT_INDEPENDENT_EVIDENCE_REQUIRED"));
                assertEquals(new BigDecimal("0.00"), walletRepository.findByOwnerId(playerUser.getId())
                                .orElseThrow().getAvailableBalance());

                Long statementId = reconcileStatementEntry(recorder, "TBR-PG02-EXACT", new BigDecimal("17.24"),
                                "pg02-statement");
                assertEquals("AMOUNT_MISMATCH", depositFinancialService.verify(depositId,
                                new BingoUserPrincipal(verifier), new DepositVerificationRequest(statementId)).outcome());
                jdbcTemplate.update("update deposit_bank_statement_entries set amount=17.25 where id=?", statementId);
                assertEquals("MATCHED", depositFinancialService.verify(depositId,
                                new BingoUserPrincipal(verifier), new DepositVerificationRequest(statementId)).outcome());
                jdbcTemplate.update("update deposit_bank_statement_entries set settlement_state='REVERSED' where id=?",
                                statementId);
                ConflictException reversed = assertThrows(ConflictException.class,
                                () -> depositFinancialService.confirmApproval(depositId,
                                                new BingoUserPrincipal(checker), "pg02-reversed-payment"));
                assertEquals("DEPOSIT_INDEPENDENT_EVIDENCE_REQUIRED", reversed.getCode());
                assertEquals(0L, walletTransactionRepository.count());
                assertEquals(0L, jdbcTemplate.queryForObject(
                                "select count(*) from deposit_accounting_journals where deposit_claim_id=?",
                                Long.class, depositId));

                jdbcTemplate.update("update deposit_bank_statement_entries set settlement_state='SETTLED' where id=?",
                                statementId);
                assertEquals("APPROVED", depositFinancialService.confirmApproval(depositId,
                                new BingoUserPrincipal(checker), "pg02-valid-payment").body().status());
                assertEquals(1L, jdbcTemplate.queryForObject("""
                                select count(*) from deposit_accounting_journals
                                where deposit_claim_id=? and statement_recorded_by_user_id=?
                                  and verifier_user_id=? and approval_maker_user_id=? and approver_user_id=?
                                  and player_reference_match=false and verification_attempt_id is not null
                                """, Long.class, depositId, recorder.getId(), verifier.getId(), maker.getId(),
                                checker.getId()));
                assertEquals("APPROVED", depositFinancialService.confirmApproval(depositId,
                                new BingoUserPrincipal(checker), "pg02-idempotent-replay").body().status());
                assertEquals(1L, walletTransactionRepository.count());
        }

        @Test
        void ledgerFailureRollsBackDepositPostingsAndAllowsSameKeyRetry() {
                User maker = financeUser("0911000211", Set.of(StaffRoleTemplate.FINANCE_OFFICER));
                User verifier = financeUser("0911000212", Set.of(StaffRoleTemplate.FINANCE_OFFICER));
                User recorder = financeUser("0911000213", Set.of(StaffRoleTemplate.FINANCE_OFFICER));
                User checker = financeUser("0911000214", Set.of(StaffRoleTemplate.FINANCE_MANAGER));
                String reference = "TBR-LEDGER-FAIL-" + UUID.randomUUID().toString().replace("-", "");
                BigDecimal amount = new BigDecimal("17.25");
                Long depositId = walletService.submitDeposit(new BingoUserPrincipal(playerUser),
                                depositRequest(amount, "ETB", reference),
                                "deposit-ledger-failure-submit").body().id();
                submitDepositApproval(depositId, maker, DepositApprovalReason.PAYMENT_REFERENCE_CONFIRMED,
                                "deposit-ledger-failure-approval");
                Long statementId = reconcileStatementEntry(recorder, reference, amount,
                                "deposit-ledger-failure-statement");
                assertEquals("MATCHED", depositFinancialService.verify(depositId,
                                new BingoUserPrincipal(verifier), new DepositVerificationRequest(statementId))
                                .outcome());
                assertEquals(1, jdbcTemplate.update(
                                "update financial_ledger_accounts set active=false "
                                                + "where account_code='PLAYER_WALLET_LIABILITY'"));

                String confirmationKey = "deposit-ledger-failure-retry";
                try {
                        ConflictException failure = assertThrows(ConflictException.class,
                                        () -> depositFinancialService.confirmApproval(depositId,
                                                        new BingoUserPrincipal(checker), confirmationKey));
                        assertEquals("LEDGER_ACCOUNT_INACTIVE", failure.getCode());
                } finally {
                        jdbcTemplate.update("update financial_ledger_accounts set active=true "
                                        + "where account_code='PLAYER_WALLET_LIABILITY'");
                }

                assertEquals(DepositClaimStatus.COMPLETION_PENDING,
                                depositClaimRepository.findById(depositId).orElseThrow().getStatus());
                assertEquals(new BigDecimal("0.00"),
                                walletRepository.findByOwnerId(playerUser.getId()).orElseThrow()
                                                .getAvailableBalance());
                assertEquals(0L, jdbcTemplate.queryForObject(
                                "select count(*) from deposit_accounting_journals where deposit_claim_id=?",
                                Long.class, depositId));
                assertEquals(0L, jdbcTemplate.queryForObject("""
                                select count(*) from financial_ledger_journals
                                where source_type='DEPOSIT_CLAIM' and source_id=? and event_type='DEPOSIT_CREDIT'
                                """, Long.class, depositId.toString()));
                assertEquals(0L, jdbcTemplate.queryForObject("""
                                select count(*) from wallet_transactions
                                where reference_type='DEPOSIT_CLAIM' and reference_id=?
                                  and transaction_type='DEPOSIT_CREDIT'
                                """, Long.class, depositId));
                assertEquals(0, countPlayerNotifications("DEPOSIT_APPROVED", playerUser.getId()));

                assertEquals("APPROVED", depositFinancialService.confirmApproval(depositId,
                                new BingoUserPrincipal(checker), confirmationKey).body().status());
                assertEquals(new BigDecimal("17.25"),
                                walletRepository.findByOwnerId(playerUser.getId()).orElseThrow()
                                                .getAvailableBalance());
                assertEquals(1L, jdbcTemplate.queryForObject(
                                "select count(*) from deposit_accounting_journals where deposit_claim_id=?",
                                Long.class, depositId));
                assertEquals(1L, jdbcTemplate.queryForObject("""
                                select count(*) from financial_ledger_journals
                                where source_type='DEPOSIT_CLAIM' and source_id=? and event_type='DEPOSIT_CREDIT'
                                """, Long.class, depositId.toString()));
                assertEquals(1L, jdbcTemplate.queryForObject("""
                                select count(*) from wallet_transactions
                                where reference_type='DEPOSIT_CLAIM' and reference_id=?
                                  and transaction_type='DEPOSIT_CREDIT'
                                """, Long.class, depositId));
                assertEquals(1, countPlayerNotifications("DEPOSIT_APPROVED", playerUser.getId()));
        }

        @Test
        void automaticVerifiedDepositCannotBeConfirmedWithoutTrustedVerificationSupport() {
                User maker = financeUser("0911000193", Set.of(StaffRoleTemplate.FINANCE_OFFICER));
                User financeApprover = financeUser("0911000190", Set.of(StaffRoleTemplate.FINANCE_MANAGER));
                Long depositId = walletService.submitDeposit(new BingoUserPrincipal(playerUser),
                                depositRequest(new BigDecimal("25.00"), "ETB", "TBR-AUTO-UNAVAILABLE"),
                                "auto-unavailable-deposit").body().id();
                DepositClaim claim = depositClaimRepository.findById(depositId).orElseThrow();
                claim.setVerificationMode(DepositVerificationMode.AUTOMATIC_VERIFIED);
                depositClaimRepository.save(claim);
                assertEquals("COMPLETION_PENDING", submitDepositApproval(depositId, maker,
                                DepositApprovalReason.PAYMENT_REFERENCE_CONFIRMED,
                                "auto-unavailable-approval").body().status());

                ConflictException unavailable = assertThrows(ConflictException.class,
                                () -> depositFinancialService.confirmApproval(depositId,
                                                new BingoUserPrincipal(financeApprover), "auto-unavailable-confirm"));
                assertEquals("AUTOMATIC_DEPOSIT_APPROVAL_UNAVAILABLE", unavailable.getCode());
                assertEquals(0, jdbcTemplate.queryForObject(
                                "select count(*) from deposit_accounting_journals where deposit_claim_id=?",
                                Integer.class, depositId));
                assertEquals(0, jdbcTemplate.queryForObject(
                                "select count(*) from wallet_transactions where reference_type='DEPOSIT_CLAIM' "
                                                + "and reference_id=?", Integer.class, depositId));
                assertEquals(new BigDecimal("0.00"),
                                walletRepository.findByOwnerId(playerUser.getId()).orElseThrow().getAvailableBalance());
        }

        @Test
        void automationPauseIsAdminControlledAndNeverAdvertisesUnavailableAutomation() {
                User support = financeUser("0911000194", Set.of(StaffRoleTemplate.FINANCE_OFFICER));
                User financeApprover = financeUser("0911000190", Set.of(StaffRoleTemplate.FINANCE_MANAGER));
                depositAutomationControlService.update(financeApprover,
                                new DepositAutomationControlRequest(true, "Reset test control"));
                assertTrue(depositAutomationControlService.current().paused());

                ConflictException unauthorized = assertThrows(ConflictException.class,
                                () -> depositAutomationControlService.update(support,
                                                new DepositAutomationControlRequest(false, "Test attempt")));
                assertEquals("DEPOSIT_AUTOMATION_ADMIN_REQUIRED", unauthorized.getCode());

                try {
                        var resumed = depositAutomationControlService.update(financeApprover,
                                        new DepositAutomationControlRequest(false, "Resume review testing"));
                        assertFalse(resumed.paused());
                        assertFalse(resumed.automaticApprovalAvailable());
                        assertEquals(financeApprover.getId(), resumed.updatedByUserId());
                } finally {
                        var paused = depositAutomationControlService.update(financeApprover,
                                        new DepositAutomationControlRequest(true, "Pause review testing"));
                        assertTrue(paused.paused());
                        assertFalse(paused.automaticApprovalAvailable());
                }
        }

        @Test
        void adminDepositVerificationReplaysForSameKeyAndRejectsChangedPayload() {
                User verifier = financeUser("0911000181", Set.of(StaffRoleTemplate.FINANCE_OFFICER));
                User recorder = financeUser("0911000186", Set.of(StaffRoleTemplate.FINANCE_OFFICER));
                Long depositId = walletService.submitDeposit(new BingoUserPrincipal(playerUser),
                                depositRequest(new BigDecimal("9.00"), "ETB", "TBR-IDEMPOTENT-VERIFY"),
                                "idempotent-verify-deposit").body().id();
                Long statementEntryId = reconcileStatementEntry(recorder, "TBR-IDEMPOTENT-VERIFY",
                                new BigDecimal("9.00"), "idempotent-verify-statement");
                Long differentStatementEntryId = reconcileStatementEntry(recorder, "TBR-IDEMPOTENT-VERIFY-CHANGED",
                                new BigDecimal("9.00"), "idempotent-verify-different-statement");
                var first = depositFinancialService.verify(depositId, new BingoUserPrincipal(verifier),
                                new DepositVerificationRequest(statementEntryId), "verify-key-1");
                var replay = depositFinancialService.verify(depositId, new BingoUserPrincipal(verifier),
                                new DepositVerificationRequest(statementEntryId), "verify-key-1");
                assertEquals(first.body().verificationId(), replay.body().verificationId());
                assertEquals(1, depositFinancialService.verificationHistory(depositId, new BingoUserPrincipal(verifier)).size());
                org.junit.jupiter.api.Assertions.assertThrows(ConflictException.class,
                                () -> depositFinancialService.verify(depositId, new BingoUserPrincipal(verifier),
                                                new DepositVerificationRequest(differentStatementEntryId), "verify-key-1"));
                assertEquals(1, depositFinancialService.verificationHistory(depositId, new BingoUserPrincipal(verifier)).size());
        }

        @Test
        void concurrentDepositVerificationWithSameKeyCreatesOneHistoryRecord() throws Exception {
                User recorder = financeUser("0911000182", Set.of(StaffRoleTemplate.FINANCE_OFFICER));
                User verifier = financeUser("0911000183", Set.of(StaffRoleTemplate.FINANCE_OFFICER));
                Long depositId = walletService.submitDeposit(new BingoUserPrincipal(playerUser),
                                depositRequest(new BigDecimal("9.00"), "ETB", "TBR-CONCURRENT-VERIFY"),
                                "concurrent-verify-deposit").body().id();
                var statementEntry = depositFinancialService.reconcileStatementEntry(
                                new BingoUserPrincipal(recorder), new DepositStatementReconciliationRequest(
                                                receivingAccountId, "TBR-CONCURRENT-VERIFY", new BigDecimal("9.00"),
                                                "ETB", java.time.LocalDate.now(), "SETTLED"),
                                "concurrent-statement-entry").body();
                CountDownLatch ready = new CountDownLatch(2);
                CountDownLatch start = new CountDownLatch(1);
                ExecutorService executor = Executors.newFixedThreadPool(2);
                try {
                        Callable<Long> verify = () -> {
                                ready.countDown();
                                start.await(10, TimeUnit.SECONDS);
                                return depositFinancialService.verify(depositId, new BingoUserPrincipal(verifier),
                                                new DepositVerificationRequest(statementEntry.id()),
                                                "concurrent-verify-key").body().verificationId();
                        };
                        Future<Long> first = executor.submit(verify);
                        Future<Long> second = executor.submit(verify);
                        assertTrue(ready.await(10, TimeUnit.SECONDS));
                        start.countDown();
                        assertEquals(first.get(20, TimeUnit.SECONDS), second.get(20, TimeUnit.SECONDS));
                } finally {
                        start.countDown();
                        executor.shutdownNow();
                }
                assertEquals(1, depositFinancialService.verificationHistory(depositId, new BingoUserPrincipal(verifier)).size());
        }

        @Test
        void walletAdjustmentSubmissionReplaysAndSerializesConcurrentDuplicates() throws Exception {
                User maker = financeUser("0911000182", Set.of(StaffRoleTemplate.FINANCE_OFFICER));
                var input = new WalletAdjustmentSubmissionRequest(new BigDecimal("4.00"), "ETB", "correction", "CASE-4");
                CountDownLatch ready = new CountDownLatch(2);
                CountDownLatch start = new CountDownLatch(1);
                ExecutorService executor = Executors.newFixedThreadPool(2);
                try {
                        Callable<Long> submit = () -> {
                                ready.countDown();
                                start.await(10, TimeUnit.SECONDS);
                                return walletAdjustmentService.submit(playerUser.getId(), new BingoUserPrincipal(maker),
                                                input, "adjustment-submit-concurrent").body().id();
                        };
                        Future<Long> first = executor.submit(submit);
                        Future<Long> second = executor.submit(submit);
                        assertTrue(ready.await(10, TimeUnit.SECONDS));
                        start.countDown();
                        assertEquals(first.get(20, TimeUnit.SECONDS), second.get(20, TimeUnit.SECONDS));
                } finally {
                        start.countDown();
                        executor.shutdownNow();
                }
                assertEquals(1, jdbcTemplate.queryForObject("select count(*) from wallet_adjustment_requests", Integer.class));
                org.junit.jupiter.api.Assertions.assertThrows(ConflictException.class,
                                () -> walletAdjustmentService.submit(playerUser.getId(), new BingoUserPrincipal(maker),
                                                new WalletAdjustmentSubmissionRequest(new BigDecimal("5.00"), "ETB", "changed", "CASE-5"),
                                                "adjustment-submit-concurrent"));
                assertEquals(1, jdbcTemplate.queryForObject("select count(*) from wallet_adjustment_requests", Integer.class));
        }

        @Test
        void walletAdjustmentRejectsPermissionRevokedBeforeItsTransactionalAuthorizationBoundary() throws Exception {
                User maker = financeUser("0911000183", Set.of(StaffRoleTemplate.FINANCE_OFFICER));
                User staleMaker = userRepository.findById(maker.getId()).orElseThrow();
                CountDownLatch revocationLocked = new CountDownLatch(1);
                CountDownLatch mutationStarted = new CountDownLatch(1);
                var input = new WalletAdjustmentSubmissionRequest(
                                new BigDecimal("4.00"), "ETB", "revoked request", "CASE-REVOKED");

                try (var executor = Executors.newFixedThreadPool(2)) {
                        Future<?> revokePermission = executor.submit(() ->
                                        new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
                                                jdbcTemplate.queryForObject(
                                                                "select id from users where id=? for update",
                                                                Long.class, maker.getId());
                                                jdbcTemplate.update(
                                                                "delete from user_staff_roles where user_id=? and role_key='FINANCE_OFFICER'",
                                                                maker.getId());
                                                jdbcTemplate.update(
                                                                "update users set security_token_version=security_token_version+1 where id=?",
                                                                maker.getId());
                                                revocationLocked.countDown();
                                                try {
                                                        if (!mutationStarted.await(10, TimeUnit.SECONDS)) {
                                                                throw new IllegalStateException(
                                                                                "Timed out waiting for stale adjustment");
                                                        }
                                                } catch (InterruptedException exception) {
                                                        Thread.currentThread().interrupt();
                                                        throw new IllegalStateException(
                                                                        "Interrupted while revoking adjustment permission",
                                                                        exception);
                                                }
                                        }));
                        Future<?> staleMutation = executor.submit(() -> {
                                try {
                                        if (!revocationLocked.await(10, TimeUnit.SECONDS)) {
                                                throw new IllegalStateException(
                                                                "Timed out waiting for adjustment permission revocation");
                                        }
                                } catch (InterruptedException exception) {
                                        Thread.currentThread().interrupt();
                                        throw new IllegalStateException(
                                                        "Interrupted before stale adjustment", exception);
                                }
                                mutationStarted.countDown();
                                return walletAdjustmentService.submit(playerUser.getId(),
                                                new BingoUserPrincipal(staleMaker), input,
                                                "adjustment-revoked-concurrently");
                        });

                        var failure = assertThrows(java.util.concurrent.ExecutionException.class,
                                        () -> staleMutation.get(15, TimeUnit.SECONDS));
                        assertTrue(failure.getCause()
                                        instanceof org.springframework.security.access.AccessDeniedException);
                        revokePermission.get(15, TimeUnit.SECONDS);
                }
                assertEquals(0, jdbcTemplate.queryForObject(
                                "select count(*) from wallet_adjustment_requests", Integer.class));
        }

        @Test
        void supportAndAdminCannotApproveTheirOwnVerificationButOtherAuthorizedUsersCan() throws Exception {
                User supportVerifier = financeUser("0911000103", Set.of(StaffRoleTemplate.FINANCE_OFFICER));
                User dualFinanceStaff = financeUser("0911000104", Set.of(StaffRoleTemplate.FINANCE_MANAGER, StaffRoleTemplate.FINANCE_OFFICER));
                User statementRecorder = financeUser("0911000107", Set.of(StaffRoleTemplate.FINANCE_OFFICER));
                Long supportDepositId = walletService.submitDeposit(new BingoUserPrincipal(playerUser),
                                depositRequest(new BigDecimal("25.00"), "ETB", "TBR-FOUR-EYES-SUPPORT"),
                                "four-eyes-support").body().id();
                var supportStatementEntry = depositFinancialService.reconcileStatementEntry(
                                new BingoUserPrincipal(statementRecorder),
                                new DepositStatementReconciliationRequest(receivingAccountId, "TBR-FOUR-EYES-SUPPORT",
                                                new BigDecimal("25.00"), "ETB", java.time.LocalDate.now(), "SETTLED"),
                                "four-eyes-support-statement").body();
                String supportToken = jwtService.generateToken(supportVerifier);
                mockMvc.perform(post("/api/v1/admin/deposits/{id}/verify", supportDepositId)
                                .header("Authorization", "Bearer " + supportToken)
                                .header("Idempotency-Key", "four-eyes-support-verification")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(
                                                new DepositVerificationRequest(supportStatementEntry.id()))))
                                .andExpect(status().isOk())
                                .andExpect(jsonPath("$.outcome").value("MATCHED"));
                mockMvc.perform(post("/api/v1/admin/deposits/{id}/approve", supportDepositId)
                                .header("Authorization", "Bearer " + supportToken)
                                .header("Idempotency-Key", "four-eyes-support-self")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(depositApprovalRequestFor(supportDepositId,
                                                DepositApprovalReason.PAYMENT_REFERENCE_CONFIRMED))))
                                .andExpect(status().isOk())
                                .andExpect(jsonPath("$.status").value("COMPLETION_PENDING"));
                assertEquals("APPROVED", depositFinancialService.confirmApproval(supportDepositId,
                                new BingoUserPrincipal(dualFinanceStaff), "four-eyes-support-confirm").body().status());

                User rejectionSupport = financeUser("0911000105", Set.of(StaffRoleTemplate.FINANCE_MANAGER));
                User secondAdmin = financeUser("0911000106", Set.of(StaffRoleTemplate.FINANCE_MANAGER));
                User secondVerifier = financeUser("0911000108", Set.of(StaffRoleTemplate.FINANCE_OFFICER));
                Long adminReviewDepositId = walletService.submitDeposit(new BingoUserPrincipal(playerUser),
                                depositRequest(new BigDecimal("35.00"), "ETB", "TBR-FOUR-EYES-ADMIN"),
                                "four-eyes-admin").body().id();
                Long adminReviewStatementEntryId = reconcileStatementEntry(statementRecorder,
                                "TBR-FOUR-EYES-ADMIN", new BigDecimal("35.00"),
                                "four-eyes-admin-statement");
                depositFinancialService.verify(adminReviewDepositId, new BingoUserPrincipal(supportVerifier),
                                new DepositVerificationRequest(adminReviewStatementEntryId));
                depositFinancialService.reject(adminReviewDepositId, new BingoUserPrincipal(rejectionSupport),
                                new DepositRejectionRequest(DepositRejectionReason.PAYMENT_REFERENCE_MISMATCH),
                                "four-eyes-reject");
                assertEquals(1, depositFinancialService.verificationHistory(adminReviewDepositId, new BingoUserPrincipal(secondAdmin)).size());
                var adminReviewEntries = depositFinancialService.searchStatementEntries(adminReviewDepositId,
                                new BingoUserPrincipal(secondVerifier), "TBR-FOUR-EYES-ADMIN",
                                org.springframework.data.domain.PageRequest.of(0, 10));
                assertEquals(adminReviewStatementEntryId, adminReviewEntries.getContent().get(0).id());
                var adminVerification = depositFinancialService.verify(adminReviewDepositId,
                                new BingoUserPrincipal(secondVerifier),
                                new DepositVerificationRequest(adminReviewStatementEntryId));
                assertEquals(secondVerifier.getId(), adminVerification.verifierUserId());
                assertEquals(2, depositFinancialService.verificationHistory(adminReviewDepositId, new BingoUserPrincipal(secondAdmin)).size());
                assertEquals(2, jdbcTemplate.queryForObject(
                                "select count(*) from deposit_verification_attempts where statement_entry_id=?",
                                Integer.class, adminReviewStatementEntryId));
                var reopened = submitDepositApproval(adminReviewDepositId, dualFinanceStaff,
                                DepositApprovalReason.PAYMENT_REFERENCE_CONFIRMED, "four-eyes-reopen");
                assertEquals("COMPLETION_PENDING", reopened.body().status());
                assertEquals(1, countPlayerNotifications("DEPOSIT_REOPENED", playerUser.getId()));
                assertEquals(0, jdbcTemplate.queryForObject("select count(*) from notification_events where event_type='DEPOSIT_COMPLETION_PENDING' and event_key like ?",
                                Integer.class, "deposit:" + adminReviewDepositId + ":completion-pending"));
                Long adminApprovalDepositId = walletService.submitDeposit(new BingoUserPrincipal(playerUser),
                                depositRequest(new BigDecimal("35.00"), "ETB", "TBR-FOUR-EYES-ADMIN-APPROVAL"),
                                "four-eyes-admin-approval").body().id();
                Long adminApprovalStatementId = reconcileStatementEntry(statementRecorder,
                                "TBR-FOUR-EYES-ADMIN-APPROVAL", new BigDecimal("35.00"),
                                "four-eyes-admin-approval-statement");
                depositFinancialService.verify(adminApprovalDepositId, new BingoUserPrincipal(supportVerifier),
                                new DepositVerificationRequest(adminApprovalStatementId));
                String adminToken = jwtService.generateToken(dualFinanceStaff);
                mockMvc.perform(post("/api/v1/admin/deposits/{id}/approve", adminApprovalDepositId)
                                .header("Authorization", "Bearer " + adminToken)
                                .header("Idempotency-Key", "four-eyes-admin-self")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(depositApprovalRequestFor(adminApprovalDepositId,
                                                DepositApprovalReason.PAYMENT_REFERENCE_CONFIRMED))))
                                .andExpect(status().isOk())
                                .andExpect(jsonPath("$.status").value("COMPLETION_PENDING"));
                var selfConfirmation = assertThrows(ConflictException.class,
                                () -> depositFinancialService.confirmApproval(adminApprovalDepositId,
                                                new BingoUserPrincipal(dualFinanceStaff), "four-eyes-admin-self-confirm"));
                assertEquals("DEPOSIT_SEPARATION_OF_DUTIES_REQUIRED", selfConfirmation.getCode());
                assertEquals("APPROVED", depositFinancialService.confirmApproval(adminApprovalDepositId,
                                new BingoUserPrincipal(secondAdmin), "four-eyes-admin-other").body().status());
                assertEquals(2L, jdbcTemplate.queryForObject("select count(*) from deposit_accounting_journals",
                                Long.class));
                assertEquals(new BigDecimal("60.00"),
                                walletRepository.findByOwnerId(playerUser.getId()).orElseThrow()
                                                .getAvailableBalance());
                assertEquals(2L, walletTransactionRepository.count());
        }

        @Test
        void depositVerificationAndApprovalRejectUnauthorizedUsersAtTheApiBoundary() throws Exception {
                User supportVerifier = financeUser("0911000103", Set.of(StaffRoleTemplate.FINANCE_OFFICER));
                User statementRecorder = financeUser("0911000108", Set.of(StaffRoleTemplate.FINANCE_OFFICER));
                Long depositId = walletService.submitDeposit(new BingoUserPrincipal(playerUser),
                                depositRequest(new BigDecimal("10.00"), "ETB", "TBR-UNAUTHORIZED-REVIEW"),
                                "unauthorized-review").body().id();
                Long statementEntryId = reconcileStatementEntry(statementRecorder,
                                "TBR-UNAUTHORIZED-REVIEW", new BigDecimal("10.00"),
                                "unauthorized-review-statement");
                String playerToken = loginToken("0911000102", "123456");
                mockMvc.perform(post("/api/v1/admin/deposits/{id}/verify", depositId)
                                .header("Authorization", "Bearer " + playerToken)
                                .header("Idempotency-Key", "unauthorized-verification")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(
                                                new DepositVerificationRequest("TBR-UNAUTHORIZED-REVIEW"))))
                                .andExpect(status().isForbidden());

                depositFinancialService.verify(depositId, new BingoUserPrincipal(supportVerifier),
                                new DepositVerificationRequest(statementEntryId));
                mockMvc.perform(post("/api/v1/admin/deposits/{id}/approve", depositId)
                                .header("Authorization", "Bearer " + playerToken)
                                .header("Idempotency-Key", "unauthorized-approve")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(new DepositApprovalRequest(
                                                "TBR-UNAUTHORIZED-REVIEW",
                                                DepositApprovalReason.PAYMENT_REFERENCE_CONFIRMED))))
                                .andExpect(status().isForbidden());
                assertEquals(0L, jdbcTemplate.queryForObject("select count(*) from deposit_accounting_journals",
                                Long.class));
                assertEquals(new BigDecimal("0.00"),
                                walletRepository.findByOwnerId(playerUser.getId()).orElseThrow()
                                                .getAvailableBalance());
        }

        @Test
        void pendingReferenceVisibilityMatchesSupportVerificationPermissionForMultiRoleStaff() {
                User adminOnly = financeUser("0911000191", Set.of(StaffRoleTemplate.FINANCE_MANAGER));
                Long adminOnlyDepositId = walletService.submitDeposit(new BingoUserPrincipal(playerUser),
                                depositRequest(new BigDecimal("10.00"), "ETB", "TBR-ADMIN-ONLY-REF"),
                                "admin-only-reference-visibility").body().id();
                var adminOnlyView = walletService.getAdminDeposit(adminOnlyDepositId,
                                new BingoUserPrincipal(adminOnly));
                org.junit.jupiter.api.Assertions.assertNotEquals("TBRADMINONLYREF",
                                adminOnlyView.normalizedTelebirrReference());
                var adminDenied = org.junit.jupiter.api.Assertions.assertThrows(
                                org.springframework.security.access.AccessDeniedException.class,
                                () -> depositFinancialService.verify(adminOnlyDepositId,
                                                new BingoUserPrincipal(adminOnly),
                                                new DepositVerificationRequest("TBR-ADMIN-ONLY-REF")));

                User supportAdmin = financeUser("0911000192", Set.of(StaffRoleTemplate.FINANCE_MANAGER, StaffRoleTemplate.FINANCE_OFFICER));
                User statementRecorder = financeUser("0911000193", Set.of(StaffRoleTemplate.FINANCE_OFFICER));
                String reference = "TBR-SUPPORT-ADMIN-REF";
                Long multiRoleDepositId = walletService.submitDeposit(new BingoUserPrincipal(playerUser),
                                depositRequest(new BigDecimal("11.00"), "ETB", reference),
                                "support-admin-reference-visibility").body().id();
                var multiRoleView = walletService.getAdminDeposit(multiRoleDepositId,
                                new BingoUserPrincipal(supportAdmin));
                assertEquals("TBRSUPPORTADMINREF", multiRoleView.normalizedTelebirrReference());
                Long statementEntryId = reconcileStatementEntry(statementRecorder, reference,
                                new BigDecimal("11.00"), "support-admin-statement");
                assertEquals("MATCHED", depositFinancialService.verify(multiRoleDepositId,
                                new BingoUserPrincipal(supportAdmin),
                                new DepositVerificationRequest(statementEntryId)).outcome());
                assertEquals("**************NREF", depositFinancialService.verificationHistory(multiRoleDepositId,
                                new BingoUserPrincipal(supportAdmin)).get(0).transactionReference());
        }

        @Test
        void concurrentAuthorizedApprovalSubmissionsRequireOneIndependentConfirmation() throws Exception {
                User verifier = financeUser("0911000103", Set.of(StaffRoleTemplate.FINANCE_OFFICER));
                User statementRecorder = financeUser("0911000107", Set.of(StaffRoleTemplate.FINANCE_OFFICER));
                User supportApprover = financeUser("0911000104", Set.of(StaffRoleTemplate.FINANCE_OFFICER));
                User otherFinanceOfficer = financeUser("0911000105", Set.of(StaffRoleTemplate.FINANCE_OFFICER));
                User financeApprover = financeUser("0911000106", Set.of(StaffRoleTemplate.FINANCE_MANAGER));
                Long depositId = walletService.submitDeposit(new BingoUserPrincipal(playerUser),
                                depositRequest(new BigDecimal("80.00"), "ETB", "TBR-CONCURRENT-APPROVAL"),
                                "concurrent-approval").body().id();
                Long statementEntryId = reconcileStatementEntry(statementRecorder, "TBR-CONCURRENT-APPROVAL",
                                new BigDecimal("80.00"), "concurrent-approval-statement");
                depositFinancialService.verify(depositId, new BingoUserPrincipal(verifier),
                                new DepositVerificationRequest(statementEntryId));

                ExecutorService executor = Executors.newFixedThreadPool(2);
                CountDownLatch ready = new CountDownLatch(2);
                CountDownLatch start = new CountDownLatch(1);
                try {
                        Future<String> supportResult = executor.submit(() -> approveDepositInParallel(depositId,
                                        supportApprover, ready, start, "concurrent-support-approval"));
                        Future<String> otherResult = executor.submit(() -> approveDepositInParallel(depositId,
                                        otherFinanceOfficer, ready, start, "concurrent-other-approval"));
                        assertTrue(ready.await(10, TimeUnit.SECONDS));
                        start.countDown();
                        List<String> results = List.of(supportResult.get(20, TimeUnit.SECONDS),
                                        otherResult.get(20, TimeUnit.SECONDS));
                        assertEquals(1, results.stream().filter("COMPLETION_PENDING"::equals).count());
                        assertEquals(1, results.stream().filter("CONFLICT"::equals).count());
                } finally {
                        executor.shutdownNow();
                }
                assertEquals(DepositClaimStatus.COMPLETION_PENDING,
                                depositClaimRepository.findById(depositId).orElseThrow().getStatus());
                assertEquals(new BigDecimal("0.00"),
                                walletRepository.findByOwnerId(playerUser.getId()).orElseThrow().getAvailableBalance());
                assertEquals("APPROVED", depositFinancialService.confirmApproval(depositId,
                                new BingoUserPrincipal(financeApprover), "concurrent-approval-confirm").body().status());
                assertEquals(1, countPlayerNotifications("DEPOSIT_COMPLETION_PENDING", playerUser.getId()));
                assertEquals(1, countPlayerNotifications("DEPOSIT_APPROVED", playerUser.getId()));
                Wallet wallet = walletRepository.findByOwnerId(playerUser.getId()).orElseThrow();
                assertEquals(new BigDecimal("80.00"), wallet.getAvailableBalance());
                assertEquals(1L, walletTransactionRepository.count());
                assertEquals(1L, jdbcTemplate.queryForObject(
                                "select count(*) from deposit_accounting_journals where deposit_claim_id=?",
                                Long.class, depositId));
                List<BigDecimal> totals = jdbcTemplate.query("""
                                select sum(l.debit_amount), sum(l.credit_amount)
                                from deposit_accounting_journal_lines l
                                join deposit_accounting_journals j on j.id=l.journal_id
                                where j.deposit_claim_id=?
                                """, (rs, row) -> List.of(rs.getBigDecimal(1), rs.getBigDecimal(2)), depositId)
                                .getFirst();
                assertEquals(0, totals.get(0).compareTo(new BigDecimal("80.00")));
                assertEquals(0, totals.get(1).compareTo(new BigDecimal("80.00")));
        }

        @Test
        void concurrentVerifyAndApproveBySameUserNeverCreditsDeposit() throws Exception {
                User staff = financeUser("0911000103", Set.of(StaffRoleTemplate.FINANCE_MANAGER, StaffRoleTemplate.FINANCE_OFFICER));
                User statementRecorder = financeUser("0911000107", Set.of(StaffRoleTemplate.FINANCE_OFFICER));
                Long depositId = walletService.submitDeposit(new BingoUserPrincipal(playerUser),
                                depositRequest(new BigDecimal("45.00"), "ETB", "TBR-CONCURRENT-SELF"),
                                "concurrent-self-review").body().id();
                Long statementEntryId = reconcileStatementEntry(statementRecorder, "TBR-CONCURRENT-SELF",
                                new BigDecimal("45.00"), "concurrent-self-statement");
                ExecutorService executor = Executors.newFixedThreadPool(2);
                CountDownLatch ready = new CountDownLatch(2);
                CountDownLatch start = new CountDownLatch(1);
                try {
                        Future<String> verification = executor.submit(() -> {
                                ready.countDown();
                                start.await(10, TimeUnit.SECONDS);
                                try {
                                        return depositFinancialService.verify(depositId, new BingoUserPrincipal(staff),
                                                        new DepositVerificationRequest(statementEntryId)).outcome();
                                } catch (ConflictException exception) {
                                        return "CONFLICT:" + exception.getCode();
                                }
                        });
                        Future<String> approval = executor.submit(() -> {
                                ready.countDown();
                                start.await(10, TimeUnit.SECONDS);
                                try {
                                        return submitDepositApproval(depositId, staff,
                                                        DepositApprovalReason.PAYMENT_REFERENCE_CONFIRMED,
                                                        "concurrent-self-approve").body().status();
                                } catch (com.bakaroo.bingo.backend.common.exception.ConflictException exception) {
                                        return exception.getCode();
                                }
                        });
                        assertTrue(ready.await(10, TimeUnit.SECONDS));
                        start.countDown();
                        assertTrue(Set.of("MATCHED", "CONFLICT:DEPOSIT_NOT_VERIFIABLE")
                                        .contains(verification.get(20, TimeUnit.SECONDS)));
                        assertEquals("COMPLETION_PENDING", approval.get(20, TimeUnit.SECONDS));
                } finally {
                        executor.shutdownNow();
                }

                var selfApproval = org.junit.jupiter.api.Assertions.assertThrows(
                                com.bakaroo.bingo.backend.common.exception.ConflictException.class,
                                () -> depositFinancialService.confirmApproval(depositId,
                                                new BingoUserPrincipal(staff), "sequential-self-confirm"));
                assertEquals("DEPOSIT_SEPARATION_OF_DUTIES_REQUIRED", selfApproval.getCode());
                assertEquals(0L, jdbcTemplate.queryForObject("select count(*) from deposit_accounting_journals",
                                Long.class));
                assertEquals(new BigDecimal("0.00"),
                                walletRepository.findByOwnerId(playerUser.getId()).orElseThrow()
                                                .getAvailableBalance());
        }

        @Test
        void mismatchedStatementEvidenceNeverCreatesDepositPostings() {
                User verifier = financeUser("0911000103", Set.of(StaffRoleTemplate.FINANCE_OFFICER));
                User approver = financeUser("0911000104", Set.of(StaffRoleTemplate.FINANCE_OFFICER));
                User statementRecorder = financeUser("0911000107", Set.of(StaffRoleTemplate.FINANCE_OFFICER));

                Long firstId = walletService.submitDeposit(new BingoUserPrincipal(playerUser),
                                depositRequest(new BigDecimal("2.50"), "ETB", "TBR-DUPLICATE-EVIDENCE"),
                                "duplicate-evidence-first").body().id();
                Long secondId = walletService.submitDeposit(new BingoUserPrincipal(playerUser),
                                depositRequest(new BigDecimal("2.50"), "ETB", "TBR-DUPLICATE-EVIDENCE-2"),
                                "duplicate-evidence-second").body().id();
                Long duplicateStatementEntryId = reconcileStatementEntry(statementRecorder,
                                "TBR-DUPLICATE-EVIDENCE", new BigDecimal("2.50"),
                                "duplicate-evidence-statement");
                assertEquals("MATCHED", depositFinancialService.verify(firstId, new BingoUserPrincipal(verifier),
                                new DepositVerificationRequest(duplicateStatementEntryId)).outcome());
                var duplicateEvidence = depositFinancialService.verify(secondId, new BingoUserPrincipal(verifier),
                                new DepositVerificationRequest(duplicateStatementEntryId));
                assertEquals("REFERENCE_MISMATCH", duplicateEvidence.outcome());
                assertEquals(DepositClaimStatus.PENDING,
                                depositClaimRepository.findById(secondId).orElseThrow().getStatus());

                Long mismatchId = walletService.submitDeposit(new BingoUserPrincipal(playerUser),
                                depositRequest(new BigDecimal("3.00"), "ETB", "TBR-AMOUNT-MISMATCH"),
                                "amount-mismatch-deposit").body().id();
                Long mismatchStatementEntryId = reconcileStatementEntry(statementRecorder,
                                "TBR-AMOUNT-OTHER", new BigDecimal("3.00"), "amount-mismatch-statement");
                assertEquals("REFERENCE_MISMATCH", depositFinancialService.verify(mismatchId,
                                new BingoUserPrincipal(verifier), new DepositVerificationRequest(mismatchStatementEntryId))
                                .outcome());
                assertEquals(DepositClaimStatus.PENDING,
                                depositClaimRepository.findById(mismatchId).orElseThrow().getStatus());
                var mismatchApproval = submitDepositApproval(mismatchId, approver,
                                DepositApprovalReason.PAYMENT_REFERENCE_CONFIRMED, "approve-mismatch");
                assertEquals("COMPLETION_PENDING", mismatchApproval.body().status());
                assertEquals(new BigDecimal("0.00"),
                                walletRepository.findByOwnerId(playerUser.getId()).orElseThrow()
                                                .getAvailableBalance());
                assertEquals(0L, walletTransactionRepository.count());
                assertEquals(0L, jdbcTemplate.queryForObject("select count(*) from deposit_accounting_journals",
                                Long.class));
        }

        @Test
        void walletAdjustmentRequiresDistinctCheckerAndPostsAtMostOnce() {
                User maker = financeUser("0911000103", Set.of(StaffRoleTemplate.FINANCE_MANAGER, StaffRoleTemplate.FINANCE_OFFICER));
                User checker = financeUser("0911000104", Set.of(StaffRoleTemplate.FINANCE_MANAGER));
                var request = walletAdjustmentService.submit(playerUser.getId(), new BingoUserPrincipal(maker),
                                new WalletAdjustmentSubmissionRequest(new BigDecimal("15.00"), "ETB",
                                                "Approved QA adjustment", "CASE-02D-15"), "adjust-request-15").body();

                var separationFailure = org.junit.jupiter.api.Assertions.assertThrows(
                                com.bakaroo.bingo.backend.common.exception.ConflictException.class,
                                () -> walletAdjustmentService.approve(request.id(), new BingoUserPrincipal(maker),
                                                new WalletAdjustmentReviewRequest("Self approval")));
                assertEquals("WALLET_ADJUSTMENT_SEPARATION_OF_DUTIES_REQUIRED", separationFailure.getCode());
                var posted = walletAdjustmentService.approve(request.id(), new BingoUserPrincipal(checker),
                                new WalletAdjustmentReviewRequest("Independent check"));
                assertEquals("APPROVED", posted.status());
                assertTrue(posted.simulated());
                assertEquals(new BigDecimal("15.00"), posted.balanceAfter());
                var retry = walletAdjustmentService.approve(request.id(), new BingoUserPrincipal(checker),
                                new WalletAdjustmentReviewRequest("Independent check"));
                assertEquals(posted.journalId(), retry.journalId());
                assertEquals(new BigDecimal("15.00"),
                                walletRepository.findByOwnerId(playerUser.getId()).orElseThrow().getAvailableBalance());
                assertEquals(1L, walletTransactionRepository.count());
                assertEquals(1L, jdbcTemplate.queryForObject("""
                                select count(*) from wallet_adjustment_accounting_journals
                                where adjustment_request_id=?
                                """, Long.class, request.id()));
                assertEquals(1L, jdbcTemplate.queryForObject("select count(*) from notification_events where event_key=?",
                                Long.class, "wallet-adjustment:" + request.id() + ":posted"));
                assertNull(jdbcTemplate.queryForObject("""
                                select reversal_of_journal_id from financial_ledger_journals
                                where source_type='WALLET_ADJUSTMENT_REQUEST' and source_id=?
                                  and event_type='ADJUSTMENT_APPROVED'
                                """, Long.class, request.id().toString()));

                var excessiveDebit = walletAdjustmentService.submit(playerUser.getId(),
                                new BingoUserPrincipal(maker),
                                new WalletAdjustmentSubmissionRequest(new BigDecimal("-20.00"), "ETB",
                                                "Insufficient funds test", "CASE-02D-NEGATIVE"), "adjust-request-negative").body();
                var insufficientFunds = org.junit.jupiter.api.Assertions.assertThrows(
                                com.bakaroo.bingo.backend.common.exception.ConflictException.class,
                                () -> walletAdjustmentService.approve(excessiveDebit.id(),
                                                new BingoUserPrincipal(checker),
                                                new WalletAdjustmentReviewRequest("Insufficient balance")));
                assertEquals("INSUFFICIENT_BALANCE", insufficientFunds.getCode());
                assertEquals("PENDING", walletAdjustmentService.history(playerUser.getId()).stream()
                                .filter(item -> item.id().equals(excessiveDebit.id())).findFirst().orElseThrow()
                                .status());
                assertEquals(new BigDecimal("15.00"),
                                walletRepository.findByOwnerId(playerUser.getId()).orElseThrow().getAvailableBalance());
                assertEquals(1L, walletTransactionRepository.count());
        }

        @Test
        void concurrentApprovalAttemptsNeverCreditUnverifiedDeposits() throws Exception {
                User admin = userRepository.findById(adminUser.getId()).orElseThrow();
                User player = userRepository.findById(playerUser.getId()).orElseThrow();
                BingoUserPrincipal adminPrincipal = new BingoUserPrincipal(admin);
                BingoUserPrincipal playerPrincipal = new BingoUserPrincipal(player);

                IdempotentResult<DepositClaimResponse> created = walletService.submitDeposit(
                                playerPrincipal,
                                depositRequest(new BigDecimal("80.00"), "ETB", "TBR-CONCURRENT-001"),
                                "deposit-concurrent");
                Long depositId = created.body().id();

                ExecutorService executorService = Executors.newFixedThreadPool(2);
                CountDownLatch ready = new CountDownLatch(2);
                CountDownLatch start = new CountDownLatch(1);

                Callable<String> firstAttempt = () -> approveInParallel(adminPrincipal, depositId, ready, start,
                                "approve-a");
                Callable<String> secondAttempt = () -> approveInParallel(adminPrincipal, depositId, ready, start,
                                "approve-b");

                Future<String> first = executorService.submit(firstAttempt);
                Future<String> second = executorService.submit(secondAttempt);

                ready.await(10, TimeUnit.SECONDS);
                start.countDown();

                String firstResult = first.get(10, TimeUnit.SECONDS);
                String secondResult = second.get(10, TimeUnit.SECONDS);
                executorService.shutdownNow();

                assertEquals(2L, List.of(firstResult, secondResult).stream()
                                .filter("CONFLICT"::equals).count());

                Wallet wallet = walletRepository.findByOwnerId(playerUser.getId()).orElseThrow();
                assertEquals(new BigDecimal("0.00"), wallet.getAvailableBalance());
                assertEquals(0L, walletTransactionRepository.count());
                assertEquals(DepositClaimStatus.PENDING,
                                depositClaimRepository.findById(depositId).orElseThrow().getStatus());
        }

        @Test
        void signupRewardRemainsPendingUntilQualifiedFunding() throws Exception {
                String phone = "0911000103";

                mockMvc.perform(post("/api/v1/auth/register")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(
                                                new RegisterRequest(
                                                        "New Player",
                                                        phone,
                                                        "123456",
                                                        null,
                                                        "3de7b36a-4a2d-4c5d-8840-942972f34cde"))))
                                .andExpect(status().isCreated())
                                .andExpect(jsonPath("$.tokenType").value("Bearer"));

                User newPlayer = userRepository.findByNormalizedPhone(phoneNormalizer.normalize(phone)).orElseThrow();
                Wallet wallet = walletRepository.findByOwnerId(newPlayer.getId()).orElseThrow();
                assertEquals(new BigDecimal("0.00"), wallet.getPromotionalBalance());
                assertEquals(new BigDecimal("0.00"), wallet.getTotalBalance());
                assertEquals(0L, signupRewardGrantRepository.count());
                assertEquals(0L, walletTransactionRepository.count());
                assertEquals(0L, jdbcTemplate.queryForObject("""
                                select count(*) from notification_events e
                                join notifications n on n.event_id=e.id
                                join notification_recipients r on r.notification_id=n.id
                                where e.event_type='SIGNUP_REWARD_CREDITED' and r.user_id=?
                                """, Long.class, newPlayer.getId()));
                assertEquals(1L, jdbcTemplate.queryForObject(
                                "select count(*) from signup_reward_eligibilities where player_id = ?", Long.class,
                                newPlayer.getId()));
        }

        @Test
        void disabledAndZeroSignupPoliciesLeaveNewWalletsAtZero() throws Exception {
                disableSignupRewardCampaigns();
                Instant now = Instant.now();
                signupRewardPolicyRepository.save(SignupRewardPolicy.create(false, new BigDecimal("25.00"), "ETB",
                                now.minusSeconds(60), now.plusSeconds(3600), adminUser, "disabled policy", now));

                registerPlayer("0911000103");
                assertWalletHasNoSignupReward("0911000103");

                signupRewardPolicyRepository.save(SignupRewardPolicy.create(true, BigDecimal.ZERO.setScale(2), "ETB",
                                now.minusSeconds(60), now.plusSeconds(3600), adminUser, "zero policy", now));
                registerPlayer("0911000104");
                assertWalletHasNoSignupReward("0911000104");
        }

        @Test
        void expiredAndFutureSignupPoliciesDoNotGrant() throws Exception {
                disableSignupRewardCampaigns();
                Instant now = Instant.now();
                signupRewardPolicyRepository.save(SignupRewardPolicy.create(true, new BigDecimal("25.00"), "ETB",
                                now.minusSeconds(7200), now.minusSeconds(3600), adminUser, "expired policy", now));
                registerPlayer("0911000103");
                assertWalletHasNoSignupReward("0911000103");

                signupRewardPolicyRepository.save(SignupRewardPolicy.create(true, new BigDecimal("25.00"), "ETB",
                                now.plusSeconds(3600), now.plusSeconds(7200), adminUser, "future policy", now));
                registerPlayer("0911000104");
                assertWalletHasNoSignupReward("0911000104");
        }

        @Test
        void duplicateAndConcurrentRegistrationRetriesCannotDuplicateWalletOrGrant() throws Exception {
                String phone = "0911000103";
                String body = objectMapper.writeValueAsString(new RegisterRequest(
                                "Retry Player", phone, "123456", null, "4c3a95c2-1240-4b9d-9f7e-611289210894"));
                mockMvc.perform(post("/api/v1/auth/register").contentType(MediaType.APPLICATION_JSON).content(body))
                                .andExpect(status().isCreated());
                mockMvc.perform(post("/api/v1/auth/register").contentType(MediaType.APPLICATION_JSON).content(body))
                                .andExpect(status().isConflict());

                String concurrentPhone = "0911000104";
                String concurrentBody = objectMapper.writeValueAsString(
                                new RegisterRequest(
                                                "Concurrent Player",
                                                concurrentPhone,
                                                "123456",
                                                null,
                                                "202f497a-c0fc-4756-a5ad-0db357c8cf8f"));
                int attempts = 4;
                ExecutorService executor = Executors.newFixedThreadPool(attempts);
                CountDownLatch ready = new CountDownLatch(attempts);
                CountDownLatch start = new CountDownLatch(1);
                List<Future<Integer>> responses = new java.util.ArrayList<>();
                for (int i = 0; i < attempts; i++) {
                        responses.add(executor.submit(() -> {
                                ready.countDown();
                                start.await();
                                return mockMvc.perform(post("/api/v1/auth/register")
                                                .contentType(MediaType.APPLICATION_JSON).content(concurrentBody))
                                                .andReturn().getResponse().getStatus();
                        }));
                }
                ready.await(10, TimeUnit.SECONDS);
                start.countDown();
                List<Integer> statuses = new java.util.ArrayList<>();
                for (Future<Integer> response : responses) {
                        statuses.add(response.get(30, TimeUnit.SECONDS));
                }
                executor.shutdownNow();

                assertEquals(1L, statuses.stream().filter(status -> status == 201).count());
                assertEquals(attempts - 1L, statuses.stream().filter(status -> status == 409).count());
                assertTrue(userRepository.findByNormalizedPhone(phoneNormalizer.normalize(concurrentPhone)).isPresent());
                User concurrentPlayer = userRepository
                                .findByNormalizedPhone(phoneNormalizer.normalize(concurrentPhone)).orElseThrow();
                assertEquals(1L, walletRepository.countByOwnerId(concurrentPlayer.getId()));
                assertEquals(1L, jdbcTemplate.queryForObject(
                                "select count(*) from signup_reward_eligibilities where player_id = ?", Long.class,
                                concurrentPlayer.getId()));
                assertEquals(new BigDecimal("0.00"), walletRepository.findByOwnerId(concurrentPlayer.getId())
                                .orElseThrow().getPromotionalBalance());
        }

        @Test
        void signupConfigurationRejectsNegativeUnsupportedCurrencyAndInvalidDates() throws Exception {
                String adminToken = adminLoginToken("admin@example.com", "AdminPass123!");
                Instant now = Instant.now();
                String negativeAmount = objectMapper.writeValueAsString(Map.of(
                                "enabled", false, "rewardAmount", -1, "currency", "ETB",
                                "effectiveFrom", now.toString()));
                String unsupportedCurrency = objectMapper.writeValueAsString(Map.of(
                                "enabled", false, "rewardAmount", 0, "currency", "USD",
                                "effectiveFrom", now.toString()));
                String invalidDates = objectMapper.writeValueAsString(Map.of(
                                "enabled", false, "rewardAmount", 0, "currency", "ETB",
                                "effectiveFrom", now.toString(), "effectiveUntil", now.minusSeconds(1).toString()));

                for (String body : List.of(negativeAmount, unsupportedCurrency, invalidDates)) {
                        mockMvc.perform(post("/api/v1/admin/wallet/signup-rewards/settings")
                                        .header("Authorization", "Bearer " + adminToken)
                                        .contentType(MediaType.APPLICATION_JSON).content(body))
                                        .andExpect(status().isBadRequest());
                }
                assertEquals(1L, signupRewardPolicyRepository.count());
        }

        @Test
        void restrictedPlayerCannotReceiveSignupReward() {
                playerUser.setStatus(AccountStatus.PENDING);
                userRepository.save(playerUser);

                signupRewardService.grantForNewPlayer(playerUser);

                assertEquals(new BigDecimal("0.00"), walletRepository.findByOwnerId(playerUser.getId())
                                .orElseThrow().getPromotionalBalance());
                assertEquals(0L, signupRewardGrantRepository.count());
                assertEquals(0L, walletTransactionRepository.count());
        }

        private void registerPlayer(String phone) throws Exception {
                mockMvc.perform(post("/api/v1/auth/register")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(new RegisterRequest("Policy Player", phone,
                                                "123456"))))
                                .andExpect(status().isCreated());
        }

        private void assertWalletHasNoSignupReward(String phone) {
                User player = userRepository.findByNormalizedPhone(phoneNormalizer.normalize(phone)).orElseThrow();
                Wallet wallet = walletRepository.findByOwnerId(player.getId()).orElseThrow();
                assertEquals("ETB", wallet.getCurrency());
                assertEquals(new BigDecimal("0.00"), wallet.getAvailableBalance());
                assertEquals(new BigDecimal("0.00"), wallet.getPromotionalBalance());
                assertTrue(!signupRewardGrantRepository.existsByPlayerId(player.getId()));
                assertEquals(0L, walletTransactionRepository.countByOwnerId(player.getId()));
        }

        private void disableSignupRewardCampaigns() {
                var campaigns = signupRewardPolicyRepository.findAllByTriggerTypeOrderByCreatedAtDescIdDesc(
                                SignupRewardPolicy.TriggerType.SIGNUP);
                campaigns.forEach(campaign -> campaign.setEnabled(false));
                signupRewardPolicyRepository.saveAll(campaigns);
        }

        @Test
        void walletTransactionOperationTypeIsUniqueWhileTransferSidesMayShareOperationId() {
                Wallet wallet = walletRepository.findByOwnerId(playerUser.getId()).orElseThrow();
                String operationId = "wallet-tx-unique-operation";
                walletTransactionRepository.saveAndFlush(WalletTransaction.create(wallet, operationId,
                                WalletTransactionType.WALLET_TRANSFER_DEBIT, BigDecimal.ONE,
                                new BigDecimal("10.00"), new BigDecimal("9.00"), BigDecimal.ZERO, BigDecimal.ZERO,
                                "ETB", "WALLET_TRANSFER", 1L, null, null, Instant.now()));
                walletTransactionRepository.saveAndFlush(WalletTransaction.create(wallet, operationId,
                                WalletTransactionType.WALLET_TRANSFER_CREDIT, BigDecimal.ONE,
                                BigDecimal.ZERO, BigDecimal.ONE, BigDecimal.ZERO, BigDecimal.ZERO,
                                "ETB", "WALLET_TRANSFER", 1L, null, null, Instant.now()));

                assertThrows(DataIntegrityViolationException.class,
                                () -> walletTransactionRepository.saveAndFlush(WalletTransaction.create(wallet,
                                                operationId, WalletTransactionType.WALLET_TRANSFER_DEBIT,
                                                BigDecimal.ONE, new BigDecimal("9.00"), new BigDecimal("8.00"),
                                                BigDecimal.ZERO, BigDecimal.ZERO, "ETB", "WALLET_TRANSFER",
                                                1L, null, null, Instant.now())));
        }

        @Test
        void successfulTransferReplayIgnoresLaterPolicyChanges() throws Exception {
                String senderToken = loginToken("0911000102", "123456");
                User recipient = userRepository.save(User.create(
                                phoneNormalizer.normalize("0911000104"), "Replay Recipient",
                                passwordEncoder.encode("123456"), AccountStatus.ACTIVE, UserIdentityType.PLAYER,
                                Set.of(UserRole.PLAYER), Instant.now()));
                walletService.createWalletIfMissing(recipient);
                Wallet senderWallet = walletRepository.findByOwnerId(playerUser.getId()).orElseThrow();
                senderWallet.setAvailableBalance(new BigDecimal("100.00"));
                walletRepository.save(senderWallet);

                var existingPolicies = walletTransferPolicyRepository.findAll();
                existingPolicies.forEach(policy -> policy.setEnabled(false));
                walletTransferPolicyRepository.saveAll(existingPolicies);
                Instant now = Instant.now();
                walletTransferPolicyRepository.save(WalletTransferPolicy.create(true,
                                new BigDecimal("100.00"), new BigDecimal("500.00"), "ETB",
                                now.minusSeconds(60), now.plusSeconds(3600), adminUser,
                                "Idempotency replay policy", now));

                String request = objectMapper.writeValueAsString(
                                new com.bakaroo.bingo.backend.feature.wallet.dto.WalletTransferRequest(
                                                "0911000104", new BigDecimal("10.00"), "ETB", "Replay transfer"));
                String firstResponse = mockMvc.perform(post("/api/v1/wallet/transfers")
                                .header("Authorization", "Bearer " + senderToken)
                                .header("Idempotency-Key", "transfer-policy-replay")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(request))
                                .andExpect(status().isOk())
                                .andReturn().getResponse().getContentAsString();
                JsonNode first = objectMapper.readTree(firstResponse);

                existingPolicies = walletTransferPolicyRepository.findAll();
                existingPolicies.forEach(policy -> policy.setEnabled(false));
                walletTransferPolicyRepository.saveAll(existingPolicies);
                String replayResponse = mockMvc.perform(post("/api/v1/wallet/transfers")
                                .header("Authorization", "Bearer " + senderToken)
                                .header("Idempotency-Key", "transfer-policy-replay")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(request))
                                .andExpect(status().isOk())
                                .andReturn().getResponse().getContentAsString();
                JsonNode replay = objectMapper.readTree(replayResponse);

                assertEquals(first.path("id").asLong(), replay.path("id").asLong());
                assertEquals(first.path("operationId").asText(), replay.path("operationId").asText());
                assertEquals(1L, walletTransferRepository.count());
                assertEquals(2L, walletTransactionRepository.count());
                assertEquals(1, jdbcTemplate.queryForObject(
                                "select count(*) from financial_ledger_journals where source_type='WALLET_TRANSFER' "
                                                + "and source_id=? and event_type='TRANSFER_COMPLETED'",
                                Integer.class, first.path("id").asText()));
        }

        @Test
        void manualPromotionalRewardReplaysAfterCampaignIsDisabled() {
                Instant now = Instant.now();
                SignupRewardPolicy campaign = signupRewardPolicyRepository.save(SignupRewardPolicy.create(
                                "Manual campaign", SignupRewardPolicy.TriggerType.MANUAL, true,
                                new BigDecimal("7.50"), "ETB", now.minusSeconds(60), now.plusSeconds(3600),
                                adminUser, "Manual reward replay test", now));
                User rewardViewer = financeUser("0911000190", Set.of(StaffRoleTemplate.CUSTOMER_SUPPORT));
                var principal = new BingoUserPrincipal(rewardViewer);
                var request = new PromotionalRewardGrantRequest(campaign.getId(), playerUser.getId());

                var first = signupRewardService.awardManualCampaign(principal, request, "manual-reward-replay");
                campaign.setEnabled(false);
                signupRewardPolicyRepository.save(campaign);
                var replay = signupRewardService.awardManualCampaign(principal, request, "manual-reward-replay");

                assertEquals(HttpStatus.CREATED.value(), replay.statusCode());
                assertEquals(first.body().id(), replay.body().id());
                assertEquals(1L, signupRewardGrantRepository.count());
                assertEquals(1L, walletTransactionRepository.count());
                assertEquals(new BigDecimal("7.50"), walletRepository.findByOwnerId(playerUser.getId())
                                .orElseThrow().getPromotionalBalance());
                assertEquals(1, jdbcTemplate.queryForObject(
                                "select count(*) from financial_ledger_journals "
                                                + "where source_type='SIGNUP_REWARD_GRANT' and source_id=? "
                                                + "and event_type='PROMOTIONAL_REWARD_GRANTED'",
                                Integer.class, first.body().id().toString()));
                assertEquals("IDEMPOTENCY_KEY_REUSED", assertThrows(ConflictException.class,
                                () -> signupRewardService.awardManualCampaign(principal,
                                                new PromotionalRewardGrantRequest(campaign.getId(),
                                                                playerUser.getId() + 1),
                                                "manual-reward-replay")).getCode());
        }

        @Test
        void transferRejectsDisabledExpiredAndZeroLimitPolicies() throws Exception {
                String senderToken = loginToken("0911000102", "123456");
                User recipient = userRepository.save(User.create(
                                phoneNormalizer.normalize("0911000104"), "Policy Recipient",
                                passwordEncoder.encode("123456"), AccountStatus.ACTIVE, UserIdentityType.PLAYER,
                                Set.of(UserRole.PLAYER), Instant.now()));
                walletService.createWalletIfMissing(recipient);
                var existingPolicies = walletTransferPolicyRepository.findAll();
                existingPolicies.forEach(policy -> policy.setEnabled(false));
                walletTransferPolicyRepository.saveAll(existingPolicies);
                var request = objectMapper.writeValueAsString(
                                new com.bakaroo.bingo.backend.feature.wallet.dto.WalletTransferRequest(
                                                "0911000104", new BigDecimal("1.00"), "ETB", "Policy regression"));
                Instant now = Instant.now();

                mockMvc.perform(post("/api/v1/wallet/transfers")
                                .header("Authorization", "Bearer " + senderToken)
                                .header("Idempotency-Key", "transfer-invalid-recipient")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(
                                                new com.bakaroo.bingo.backend.feature.wallet.dto.WalletTransferRequest(
                                                                "0911000999", new BigDecimal("1.00"), "ETB",
                                                                "Invalid recipient regression"))))
                                .andExpect(status().isNotFound())
                                .andExpect(jsonPath("$.code").value("PLAYER_NOT_FOUND"));
                assertEquals(0L, walletTransferRepository.count());
                assertEquals(0L, walletTransactionRepository.count());

                walletTransferPolicyRepository.save(WalletTransferPolicy.create(false,
                                new BigDecimal("100.00"), new BigDecimal("500.00"), "ETB",
                                now.minusSeconds(60), now.plusSeconds(3600), adminUser,
                                "isolated disabled-policy regression", now));
                mockMvc.perform(post("/api/v1/wallet/transfers")
                                .header("Authorization", "Bearer " + senderToken)
                                .header("Idempotency-Key", "policy-disabled")
                                .contentType(MediaType.APPLICATION_JSON).content(request))
                                .andExpect(status().isBadRequest())
                                .andExpect(jsonPath("$.code").value("TRANSFERS_DISABLED"));

                walletTransferPolicyRepository.save(WalletTransferPolicy.create(true,
                                new BigDecimal("100.00"), new BigDecimal("500.00"), "ETB",
                                now.minusSeconds(7200), now.minusSeconds(3600), adminUser,
                                "isolated expired-policy regression", now));
                mockMvc.perform(post("/api/v1/wallet/transfers")
                                .header("Authorization", "Bearer " + senderToken)
                                .header("Idempotency-Key", "policy-expired")
                                .contentType(MediaType.APPLICATION_JSON).content(request))
                                .andExpect(status().isConflict())
                                .andExpect(jsonPath("$.code").value("INSUFFICIENT_BALANCE"));

                walletTransferPolicyRepository.save(WalletTransferPolicy.create(true,
                                BigDecimal.ZERO, new BigDecimal("500.00"), "ETB",
                                now.minusSeconds(60), now.plusSeconds(3600), adminUser,
                                "isolated zero-limit regression", now));
                mockMvc.perform(post("/api/v1/wallet/transfers")
                                .header("Authorization", "Bearer " + senderToken)
                                .header("Idempotency-Key", "policy-zero-limit")
                                .contentType(MediaType.APPLICATION_JSON).content(request))
                                .andExpect(status().isBadRequest())
                                .andExpect(jsonPath("$.code").value("TRANSFER_LIMIT_EXCEEDED"));

                assertEquals(0L, walletTransferRepository.count());
                assertEquals(0L, walletTransactionRepository.count());
                assertEquals(new BigDecimal("0.00"), walletRepository.findByOwnerId(playerUser.getId())
                                .orElseThrow().getAvailableBalance());
                assertEquals(new BigDecimal("0.00"), walletRepository.findByOwnerId(recipient.getId())
                                .orElseThrow().getAvailableBalance());
        }

        @Test
        void onlyOneTransferPolicyPerResetPeriodCanBeActive() throws Exception {
                User financeApprover = financeUser("0911000190", Set.of(StaffRoleTemplate.FINANCE_MANAGER));
                String adminToken = jwtService.generateToken(financeApprover);
                Instant now = Instant.now();
                String dailyPolicy = objectMapper.writeValueAsString(Map.of(
                                "enabled", true,
                                "maxSingleTransferAmount", new BigDecimal("100.00"),
                                "periodOutgoingLimitAmount", new BigDecimal("500.00"),
                                "limitPeriod", "DAILY",
                                "currency", "ETB",
                                "effectiveFrom", now.toString()));

                mockMvc.perform(post("/api/v1/admin/wallet/transfers/settings")
                                .header("Authorization", "Bearer " + adminToken)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(dailyPolicy))
                                .andExpect(status().isConflict())
                                .andExpect(jsonPath("$.code").value("WALLET_TRANSFER_POLICY_ALREADY_ACTIVE"))
                                .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.containsString(
                                                "Make it inactive before creating or activating another policy")));
                assertEquals(1L, walletTransferPolicyRepository.count());

                String weeklyPolicy = objectMapper.writeValueAsString(Map.of(
                                "enabled", true,
                                "maxSingleTransferAmount", new BigDecimal("100.00"),
                                "periodOutgoingLimitAmount", new BigDecimal("500.00"),
                                "limitPeriod", "WEEKLY",
                                "currency", "ETB",
                                "effectiveFrom", now.toString()));
                mockMvc.perform(post("/api/v1/admin/wallet/transfers/settings")
                                .header("Authorization", "Bearer " + adminToken)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(weeklyPolicy))
                                .andExpect(status().isOk())
                                .andExpect(jsonPath("$.limitPeriod").value("WEEKLY"));

                WalletTransferPolicy inactiveDailyPolicy = walletTransferPolicyRepository.save(
                                WalletTransferPolicy.create(false, new BigDecimal("100.00"),
                                                new BigDecimal("500.00"),
                                                com.bakaroo.bingo.backend.feature.wallet.entity.WalletTransferLimitPeriod.DAILY,
                                                "ETB", now, null, adminUser, null, now));
                mockMvc.perform(put("/api/v1/admin/wallet/transfers/settings/{policyId}/status",
                                inactiveDailyPolicy.getId())
                                .header("Authorization", "Bearer " + adminToken)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"enabled\":true}"))
                                .andExpect(status().isConflict())
                                .andExpect(jsonPath("$.code").value("WALLET_TRANSFER_POLICY_ALREADY_ACTIVE"));
                assertTrue(!walletTransferPolicyRepository.findById(inactiveDailyPolicy.getId())
                                .orElseThrow().isEnabled());
        }

        @Test
        void playerTransferUsesEveryActiveResetPeriodAndIgnoresEffectiveDates() throws Exception {
                String senderToken = loginToken("0911000102", "123456");
                User recipient = userRepository.save(User.create(
                                phoneNormalizer.normalize("0911000106"), "Period Policy Recipient",
                                passwordEncoder.encode("123456"), AccountStatus.ACTIVE, UserIdentityType.PLAYER,
                                Set.of(UserRole.PLAYER), Instant.now()));
                walletService.createWalletIfMissing(recipient);

                Wallet senderWallet = walletRepository.findByOwnerId(playerUser.getId()).orElseThrow();
                senderWallet.setAvailableBalance(new BigDecimal("100.00"));
                walletRepository.save(senderWallet);

                Instant now = Instant.now();
                walletTransferPolicyRepository.save(WalletTransferPolicy.create(true,
                                new BigDecimal("100.00"), new BigDecimal("40.00"),
                                com.bakaroo.bingo.backend.feature.wallet.entity.WalletTransferLimitPeriod.WEEKLY,
                                "ETB", now.minusSeconds(7200), now.minusSeconds(3600), adminUser,
                                "Weekly reset cap", now));

                var firstTransfer = new com.bakaroo.bingo.backend.feature.wallet.dto.WalletTransferRequest(
                                "0911000106", new BigDecimal("30.00"), "ETB", "Weekly policy transfer");
                mockMvc.perform(post("/api/v1/wallet/transfers")
                                .header("Authorization", "Bearer " + senderToken)
                                .header("Idempotency-Key", "weekly-period-transfer-1")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(firstTransfer)))
                                .andExpect(status().isOk())
                                .andExpect(jsonPath("$.amount").value(30.00));

                var overLimitTransfer = new com.bakaroo.bingo.backend.feature.wallet.dto.WalletTransferRequest(
                                "0911000106", new BigDecimal("20.00"), "ETB", "Exceeds weekly cap");
                mockMvc.perform(post("/api/v1/wallet/transfers")
                                .header("Authorization", "Bearer " + senderToken)
                                .header("Idempotency-Key", "weekly-period-transfer-2")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(overLimitTransfer)))
                                .andExpect(status().isBadRequest())
                                .andExpect(jsonPath("$.code").value("PERIOD_TRANSFER_LIMIT_EXCEEDED"));

                assertEquals(new BigDecimal("70.00"),
                                walletRepository.findByOwnerId(playerUser.getId()).orElseThrow().getAvailableBalance());
                assertEquals(new BigDecimal("30.00"),
                                walletRepository.findByOwnerId(recipient.getId()).orElseThrow().getAvailableBalance());
                assertEquals(1L, walletTransferRepository.count());
        }

        @Test
        void playerTransferUsesIdempotencyAndMovesTransferableBalance() throws Exception {
                String senderToken = loginToken("0911000102", "123456");
                User financeOfficer = financeUser("0911000190", Set.of(StaffRoleTemplate.FINANCE_OFFICER));
                String adminToken = jwtService.generateToken(financeOfficer);
                User recipient = userRepository.save(User.create(
                                phoneNormalizer.normalize("0911000104"),
                                "Recipient User",
                                passwordEncoder.encode("123456"),
                                AccountStatus.ACTIVE, UserIdentityType.PLAYER,
                                Set.of(UserRole.PLAYER),
                                Instant.now()));
                walletService.createWalletIfMissing(recipient);

                Wallet senderWallet = walletRepository.findByOwnerId(playerUser.getId()).orElseThrow();
                senderWallet.setAvailableBalance(new BigDecimal("100.00"));
                senderWallet.setPromotionalBalance(new BigDecimal("10.00"));
                walletRepository.save(senderWallet);
                Wallet recipientWallet = walletRepository.findByOwnerId(recipient.getId()).orElseThrow();
                recipientWallet.setPromotionalBalance(new BigDecimal("4.00"));
                walletRepository.save(recipientWallet);

                String requestJson = objectMapper.writeValueAsString(
                                new com.bakaroo.bingo.backend.feature.wallet.dto.WalletTransferRequest(
                                                "0911000104", new BigDecimal("30.00"), "ETB", "Dinner split"));

                String firstResponse = mockMvc.perform(post("/api/v1/wallet/transfers")
                                .header("Authorization", "Bearer " + senderToken)
                                .header("Idempotency-Key", "transfer-1")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(requestJson))
                                .andExpect(status().isOk())
                                .andExpect(jsonPath("$.status").value("COMPLETED"))
                                .andReturn()
                                .getResponse()
                                .getContentAsString();

                String secondResponse = mockMvc.perform(post("/api/v1/wallet/transfers")
                                .header("Authorization", "Bearer " + senderToken)
                                .header("Idempotency-Key", "transfer-1")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(requestJson))
                                .andExpect(status().isOk())
                                .andReturn()
                                .getResponse()
                                .getContentAsString();

                JsonNode first = objectMapper.readTree(firstResponse);
                JsonNode second = objectMapper.readTree(secondResponse);
                assertEquals(first.get("operationId").asText(), second.get("operationId").asText());
                assertEquals(1L, walletTransferRepository.count());
                assertEquals(2L, walletTransactionRepository.count());

                long transferId = first.get("id").asLong();
                String operationId = first.get("operationId").asText();
                String recipientToken = loginToken("0911000104", "123456");
                mockMvc.perform(get("/api/v1/wallet/transactions")
                                .header("Authorization", "Bearer " + senderToken))
                                .andExpect(status().isOk())
                                .andExpect(jsonPath("$.totalElements").value(1))
                                .andExpect(jsonPath("$.content[0].transactionType").value("WALLET_TRANSFER_DEBIT"))
                                .andExpect(jsonPath("$.content[0].referenceId").value(transferId));
                mockMvc.perform(get("/api/v1/wallet/transactions")
                                .header("Authorization", "Bearer " + recipientToken))
                                .andExpect(status().isOk())
                                .andExpect(jsonPath("$.totalElements").value(1))
                                .andExpect(jsonPath("$.content[0].transactionType").value("WALLET_TRANSFER_CREDIT"))
                                .andExpect(jsonPath("$.content[0].referenceId").value(transferId));
                mockMvc.perform(get("/api/v1/wallet/transfers")
                                .header("Authorization", "Bearer " + senderToken))
                                .andExpect(status().isOk())
                                .andExpect(jsonPath("$.totalElements").value(1))
                                .andExpect(jsonPath("$.content[0].id").value(transferId))
                                .andExpect(jsonPath("$.content[0].operationId").value(operationId))
                                .andExpect(jsonPath("$.content[0].recipientPhoneNumber").value("251911000104"))
                                .andExpect(jsonPath("$.content[0].amount").value(30.00))
                                .andExpect(jsonPath("$.content[0].status").value("COMPLETED"))
                                .andExpect(jsonPath("$.content[0].recipientBalanceAfter").doesNotExist());
                mockMvc.perform(get("/api/v1/wallet/transfers")
                                .header("Authorization", "Bearer " + recipientToken))
                                .andExpect(status().isOk())
                                .andExpect(jsonPath("$.totalElements").value(0));
                mockMvc.perform(get("/api/v1/admin/wallet/transfers")
                                .header("Authorization", "Bearer " + adminToken)
                                .param("query", operationId)
                                .param("status", "COMPLETED")
                                .param("senderPhone", "251911000102")
                                .param("recipientPhone", "251911000104")
                                .param("page", "0")
                                .param("size", "1"))
                                .andExpect(status().isOk())
                                .andExpect(jsonPath("$.totalElements").value(1))
                                .andExpect(jsonPath("$.totalPages").value(1))
                                .andExpect(jsonPath("$.content[0].id").value(transferId))
                                .andExpect(jsonPath("$.content[0].operationId").value(operationId))
                                .andExpect(jsonPath("$.content[0].senderPhoneNumber").value("251911000102"))
                                .andExpect(jsonPath("$.content[0].recipientPhoneNumber").value("251911000104"))
                                .andExpect(jsonPath("$.content[0].amount").value(30.00))
                                .andExpect(jsonPath("$.content[0].currency").value("ETB"))
                                .andExpect(jsonPath("$.content[0].status").value("COMPLETED"));

                mockMvc.perform(get("/api/v1/admin/wallet/transfers")
                                .header("Authorization", "Bearer " + adminToken)
                                .param("query", operationId)
                                .param("status", "COMPLETED")
                                .param("page", "1")
                                .param("size", "1"))
                                .andExpect(status().isOk())
                                .andExpect(jsonPath("$.content").isEmpty())
                                .andExpect(jsonPath("$.totalElements").value(1));

                String detailBody = mockMvc.perform(get("/api/v1/admin/wallet/transfers/{id}", transferId)
                                .header("Authorization", "Bearer " + adminToken))
                                .andExpect(status().isOk())
                                .andExpect(jsonPath("$.transfer.id").value(transferId))
                                .andExpect(jsonPath("$.transfer.operationId").value(operationId))
                                .andExpect(jsonPath("$.transfer.status").value("COMPLETED"))
                                .andExpect(jsonPath("$.transfer.amount").value(30.00))
                                .andExpect(jsonPath("$.transfer.currency").value("ETB"))
                                .andExpect(jsonPath("$.transfer.senderId").value(playerUser.getId()))
                                .andExpect(jsonPath("$.transfer.recipientId").value(recipient.getId()))
                                .andExpect(jsonPath("$.senderDisplayName").value("Player User"))
                                .andExpect(jsonPath("$.recipientDisplayName").value("Recipient User"))
                                .andExpect(jsonPath("$.ledgerEntries.length()").value(2))
                                .andExpect(jsonPath("$.ledgerEntries[0].walletOwnerDisplayName").value("Player User"))
                                .andExpect(jsonPath("$.ledgerEntries[1].walletOwnerDisplayName").value("Recipient User"))
                                .andExpect(jsonPath("$.ledgerEntries[0].referenceType").value("WALLET_TRANSFER"))
                                .andExpect(jsonPath("$.ledgerEntries[0].referenceId").value(transferId))
                                .andReturn().getResponse().getContentAsString();
                JsonNode detail = objectMapper.readTree(detailBody);
                assertEquals(operationId, detail.path("ledgerEntries").get(0).path("operationId").asText());
                assertEquals(operationId, detail.path("ledgerEntries").get(1).path("operationId").asText());
                assertEquals(2, walletTransactionRepository
                                .findByReferenceTypeAndReferenceIdOrderByCreatedAtAscIdAsc("WALLET_TRANSFER", transferId)
                                .size());
                var persistedTransfer = walletTransferRepository.findById(transferId).orElseThrow();
                assertEquals(persistedTransfer.getCreatedAt().toEpochMilli(),
                                java.time.Instant.parse(first.path("createdAt").asText()).toEpochMilli());
                assertEquals(persistedTransfer.getCompletedAt().toEpochMilli(),
                                java.time.Instant.parse(first.path("completedAt").asText()).toEpochMilli());

                mockMvc.perform(post("/api/v1/wallet/transfers")
                                .header("Authorization", "Bearer " + senderToken)
                                .header("Idempotency-Key", "transfer-insufficient")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(
                                                new com.bakaroo.bingo.backend.feature.wallet.dto.WalletTransferRequest(
                                                                "0911000104", new BigDecimal("71.00"), "ETB",
                                                                "Insufficient balance regression"))))
                                .andExpect(status().isConflict());
                assertEquals(new BigDecimal("70.00"),
                                walletRepository.findByOwnerId(playerUser.getId()).orElseThrow().getAvailableBalance());
                assertEquals(new BigDecimal("30.00"),
                                walletRepository.findByOwnerId(recipient.getId()).orElseThrow().getAvailableBalance());
                assertEquals(1L, walletTransferRepository.count());
                assertEquals(2L, walletTransactionRepository.count());
                assertEquals(1, jdbcTemplate.queryForObject(
                                "SELECT COUNT(*) FROM audit_log_entries WHERE actor_user_id = ? "
                                                + "AND action = 'TRANSFER' "
                                                + "AND JSON_UNQUOTE(JSON_EXTRACT(metadata_json, '$.outcome')) = 'FAILURE' "
                                                + "AND JSON_UNQUOTE(JSON_EXTRACT(metadata_json, '$.method')) = 'transfer'",
                                Integer.class, playerUser.getId()));

                mockMvc.perform(get("/api/v1/admin/wallet/transfers/{id}", Long.MAX_VALUE)
                                .header("Authorization", "Bearer " + adminToken))
                                .andExpect(status().isNotFound())
                                .andExpect(jsonPath("$.code").value("TRANSFER_NOT_FOUND"));
                mockMvc.perform(get("/api/v1/admin/wallet/transfers")
                                .header("Authorization", "Bearer " + senderToken))
                                .andExpect(status().isForbidden());

                CountDownLatch ready = new CountDownLatch(2);
                CountDownLatch start = new CountDownLatch(1);
                ExecutorService executor = Executors.newFixedThreadPool(2);
                try {
                        String concurrentRequest = objectMapper.writeValueAsString(
                                        new com.bakaroo.bingo.backend.feature.wallet.dto.WalletTransferRequest(
                                                        "0911000104", new BigDecimal("40.00"), "ETB",
                                                        "Concurrent overspend regression"));
                        Future<Integer> resultA = executor.submit(() -> concurrentTransferStatus(
                                        ready, start, senderToken, "transfer-concurrent-a", concurrentRequest));
                        Future<Integer> resultB = executor.submit(() -> concurrentTransferStatus(
                                        ready, start, senderToken, "transfer-concurrent-b", concurrentRequest));
                        assertTrue(ready.await(10, TimeUnit.SECONDS));
                        start.countDown();
                        var statuses = List.of(resultA.get(20, TimeUnit.SECONDS), resultB.get(20, TimeUnit.SECONDS));
                        assertEquals(1, statuses.stream().filter(code -> code == 200).count());
                        assertEquals(1, statuses.stream().filter(code -> code == 409).count());
                } finally {
                        start.countDown();
                        executor.shutdownNow();
                }

                Wallet senderAfter = walletRepository.findByOwnerId(playerUser.getId()).orElseThrow();
                Wallet recipientAfter = walletRepository.findByOwnerId(recipient.getId()).orElseThrow();
                assertEquals(new BigDecimal("30.00"), senderAfter.getAvailableBalance());
                assertEquals(new BigDecimal("70.00"), recipientAfter.getAvailableBalance());
                assertEquals(2L, walletTransferRepository.count());
                assertEquals(4L, walletTransactionRepository.count());
                assertWalletSnapshot(walletTransactionRepository.findAll().stream()
                                .filter(transaction -> transaction.getTransactionType()
                                                == WalletTransactionType.WALLET_TRANSFER_DEBIT)
                                .findFirst().orElseThrow(),
                                "100.00", "70.00", "10.00", "10.00");
                assertWalletSnapshot(walletTransactionRepository.findAll().stream()
                                .filter(transaction -> transaction.getTransactionType()
                                                == WalletTransactionType.WALLET_TRANSFER_CREDIT)
                                .findFirst().orElseThrow(),
                                "0.00", "30.00", "4.00", "4.00");
        }

        private int concurrentTransferStatus(CountDownLatch ready, CountDownLatch start, String token,
                        String key, String body) throws Exception {
                ready.countDown();
                if (!start.await(10, TimeUnit.SECONDS)) {
                        throw new IllegalStateException("Timed out waiting to start concurrent transfer request");
                }
                return mockMvc.perform(post("/api/v1/wallet/transfers")
                                .header("Authorization", "Bearer " + token)
                                .header("Idempotency-Key", key)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(body))
                                .andReturn().getResponse().getStatus();
        }

        private void assertWalletSnapshot(WalletTransaction transaction,
                        String transferableBefore,
                        String transferableAfter,
                        String promotionalBefore,
                        String promotionalAfter) {
                BigDecimal transferableBeforeAmount = new BigDecimal(transferableBefore);
                BigDecimal transferableAfterAmount = new BigDecimal(transferableAfter);
                BigDecimal promotionalBeforeAmount = new BigDecimal(promotionalBefore);
                BigDecimal promotionalAfterAmount = new BigDecimal(promotionalAfter);
                assertEquals(transferableBeforeAmount, transaction.getTransferableBalanceBefore());
                assertEquals(transferableAfterAmount, transaction.getTransferableBalanceAfter());
                assertEquals(promotionalBeforeAmount, transaction.getPromotionalBalanceBefore());
                assertEquals(promotionalAfterAmount, transaction.getPromotionalBalanceAfter());
                assertEquals(transferableBeforeAmount.add(promotionalBeforeAmount), transaction.getBalanceBefore());
                assertEquals(transferableAfterAmount.add(promotionalAfterAmount), transaction.getBalanceAfter());
        }

        private User financeUser(String phone, Set<StaffRoleTemplate> roles) {
                User user = userRepository.save(User.create(phoneNormalizer.normalize(phone), "Finance QA User",
                                passwordEncoder.encode("123456"), AccountStatus.ACTIVE, UserIdentityType.STAFF,
                                Set.of(), Instant.now()));
                Set<String> staffRoleKeys = roles.stream()
                                .map(StaffRoleTemplate::name)
                                .collect(java.util.stream.Collectors.toSet());
                return assignStaffRoles(user, staffRoleKeys);
        }

        private User assignStaffRoles(User user, Set<String> roleKeys) {
                user.replaceStaffRoles(Set.copyOf(staffRoleRepository.findAllById(roleKeys)));
                return userRepository.save(user);
        }

        private String approveInParallel(BingoUserPrincipal adminPrincipal,
                        Long depositId,
                        CountDownLatch ready,
                        CountDownLatch start,
                        String idempotencyKey) throws Exception {
                ready.countDown();
                start.await(10, TimeUnit.SECONDS);
                try {
                        walletService.approveDeposit(depositId, adminPrincipal,
                                        new DepositReviewRequest("Concurrent review"),
                                        idempotencyKey);
                        return "OK";
                } catch (Exception exception) {
                        return "CONFLICT";
                }
        }

        private String approveDepositInParallel(Long depositId,
                        User approver,
                        CountDownLatch ready,
                        CountDownLatch start,
                        String idempotencyKey) throws Exception {
                ready.countDown();
                start.await(10, TimeUnit.SECONDS);
                try {
                        return submitDepositApproval(depositId, approver,
                                        DepositApprovalReason.PAYMENT_REFERENCE_CONFIRMED, idempotencyKey)
                                        .body().status();
                } catch (ConflictException exception) {
                        return "CONFLICT";
                }
        }

        private DepositApprovalRequest depositApprovalRequestFor(Long depositId, DepositApprovalReason reason) {
                DepositClaim claim = depositClaimRepository.findById(depositId).orElseThrow();
                return new DepositApprovalRequest(claim.getNormalizedTelebirrReference(), reason);
        }

        private int countPlayerNotifications(String eventType, Long playerId) {
                return jdbcTemplate.queryForObject("""
                        select count(*) from notification_events e
                        join notifications n on n.event_id=e.id
                        join notification_recipients r on r.notification_id=n.id
                        where e.event_type=? and r.user_id=?
                        """, Integer.class, eventType, playerId);
        }

        private IdempotentResult<DepositClaimResponse> submitDepositApproval(Long depositId, User maker,
                        DepositApprovalReason reason, String idempotencyKey) {
                return depositFinancialService.approve(depositId, new BingoUserPrincipal(maker),
                                depositApprovalRequestFor(depositId, reason), idempotencyKey);
        }

        private String loginToken(String phoneNumber, String password) throws Exception {
                String response = mockMvc.perform(post("/api/v1/auth/login")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(new LoginRequest(phoneNumber, password))))
                                .andExpect(status().isOk())
                                .andReturn()
                                .getResponse()
                                .getContentAsString();
                return objectMapper.readTree(response).get("accessToken").asText();
        }

        private String adminLoginToken(String email, String password) throws Exception {
                String response = mockMvc.perform(post("/api/v1/admin/login")
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(new AdminLoginRequest(email, password))))
                                .andExpect(status().isOk())
                                .andReturn()
                                .getResponse()
                                .getContentAsString();
                return objectMapper.readTree(response).get("accessToken").asText();
        }

}
