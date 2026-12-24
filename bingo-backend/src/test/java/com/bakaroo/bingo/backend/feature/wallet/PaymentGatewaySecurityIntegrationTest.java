package com.bakaroo.bingo.backend.feature.wallet;

import com.bakaroo.bingo.backend.MySqlIntegrationTest;
import com.bakaroo.bingo.backend.feature.auth.service.EthiopianPhoneNormalizer;
import com.bakaroo.bingo.backend.feature.auth.service.JwtService;
import com.bakaroo.bingo.backend.feature.auth.permission.StaffRoleRepository;
import com.bakaroo.bingo.backend.feature.auth.service.BingoUserPrincipal;
import com.bakaroo.bingo.backend.common.exception.ConflictException;
import com.bakaroo.bingo.backend.feature.wallet.dto.DepositClaimRequest;
import com.bakaroo.bingo.backend.feature.wallet.dto.DepositApprovalRequest;
import com.bakaroo.bingo.backend.feature.wallet.entity.DepositApprovalReason;
import com.bakaroo.bingo.backend.feature.user.entity.AccountStatus;
import com.bakaroo.bingo.backend.feature.user.entity.User;
import com.bakaroo.bingo.backend.feature.user.entity.UserRole;
import com.bakaroo.bingo.backend.feature.user.repository.UserRepository;
import com.bakaroo.bingo.backend.feature.wallet.service.PaymentGatewayRequestAuthenticationService;
import com.bakaroo.bingo.backend.feature.wallet.security.PaymentGatewayAuthenticationFilter;
import com.bakaroo.bingo.backend.feature.wallet.service.PaymentGatewayMatchingRecoveryJob;
import com.bakaroo.bingo.backend.feature.wallet.service.PaymentGatewayMatchingProcessor;
import com.bakaroo.bingo.backend.feature.wallet.service.PaymentGatewayFinancialReconciliationService;
import com.bakaroo.bingo.backend.feature.wallet.service.PaymentGatewayAdminQueryService;
import com.bakaroo.bingo.backend.feature.wallet.service.PaymentGatewayHealthSettingsService;
import com.bakaroo.bingo.backend.feature.wallet.service.PaymentGatewayProcessingBacklogService;
import com.bakaroo.bingo.backend.feature.wallet.service.PaymentGatewayProviderSettingsService;
import com.bakaroo.bingo.backend.feature.wallet.service.DepositFinancialService;
import com.bakaroo.bingo.backend.feature.wallet.service.WalletService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.nio.charset.StandardCharsets;
import java.math.BigDecimal;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.Signature;
import java.security.spec.ECGenParameterSpec;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Base64;
import java.util.List;
import java.util.ArrayList;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.MvcResult;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class PaymentGatewaySecurityIntegrationTest extends MySqlIntegrationTest {
    @Autowired MockMvc mockMvc;
    @Autowired ObjectMapper objectMapper;
    @Autowired JdbcTemplate jdbc;
    @Autowired UserRepository users;
    @Autowired StaffRoleRepository staffRoleRepository;
    @Autowired PasswordEncoder passwordEncoder;
    @Autowired EthiopianPhoneNormalizer phoneNormalizer;
    @Autowired JwtService jwtService;
    @Autowired PaymentGatewayMatchingRecoveryJob matchingRecoveryJob;
    @Autowired PaymentGatewayMatchingProcessor matchingProcessor;
    @Autowired PaymentGatewayFinancialReconciliationService financialReconciliation;
    @Autowired PaymentGatewayAdminQueryService gatewayAdminQueries;
    @Autowired PaymentGatewayHealthSettingsService gatewayHealthSettings;
    @Autowired PaymentGatewayProcessingBacklogService processingBacklogs;
    @Autowired DepositFinancialService depositFinancialService;
    @Autowired WalletService walletService;

    private User admin;
    private User player;
    private User financeOfficer;
    private User financeApprover;
    private final List<User> additionalUsers = new ArrayList<>();
    private final List<Long> depositClaimIds = new ArrayList<>();
    private final List<Long> reconciliationReportIds = new ArrayList<>();
    private String adminToken;
    private String playerToken;
    private Long accountId;
    private Long otherAccountId;
    private int providerConfigurationVersion;
    private final String runId = UUID.randomUUID().toString().replace("-", "");
    private final String sourceAddress = "198.51.100." + (Integer.parseInt(runId.substring(0, 2), 16) % 254 + 1);

    @BeforeEach
    void setUp() {
        admin = saveUser(UserRole.ADMIN, "gateway-admin");
        player = saveUser(UserRole.PLAYER, "gateway-player");
        financeOfficer = saveStaffUser(UserRole.SUPPORT, "FINANCE_OFFICER", "deposit-maker");
        financeApprover = saveStaffUser(UserRole.ADMIN, "FINANCE_APPROVER", "deposit-checker");
        additionalUsers.add(financeOfficer);
        additionalUsers.add(financeApprover);
        adminToken = "Bearer " + jwtService.generateToken(admin);
        String playerSessionId = jwtService.newPlayerSessionId();
        player.startPlayerSession(playerSessionId, jwtService.tokenExpiresAt());
        player = users.save(player);
        playerToken = "Bearer " + jwtService.generateToken(player, playerSessionId);
        accountId = createAccount(admin.getId(), "Telebirr");
        otherAccountId = createAccount(admin.getId(), "Telebirr");
        providerConfigurationVersion = jdbc.queryForObject(
                "select configuration_version from payment_gateway_provider_settings where provider_name='TELEBIRR'",
                Integer.class);
    }

    @Test
    void adminCanListPaymentGatewayExceptions() throws Exception {
        mockMvc.perform(get("/api/v1/admin/payment-gateway/exceptions")
                .header("Authorization", adminToken))
                .andExpect(status().isOk());
    }

    @Test
    void duplicateAndConflictingProviderRowsAreRejectedBeforeImport() throws Exception {
        Instant coverageStart = Instant.parse("2037-12-30T21:00:00Z");
        Instant coverageEnd = Instant.parse("2037-12-31T21:00:00Z");
        Instant transactionAt = Instant.parse("2037-12-31T12:00:00Z");
        var exactTransaction = java.util.Map.of(
                "transactionReference", "DUP-" + runId,
                "eventKind", "PAYMENT",
                "direction", "INCOMING",
                "amount", "10.00",
                "currency", "ETB",
                "transactionAt", transactionAt.toString());

        assertProviderReportRejected("QA-" + runId + "-duplicate", "duplicate-" + runId,
                coverageStart, coverageEnd, List.of(exactTransaction, exactTransaction));
        var conflictingTransaction = new java.util.HashMap<>(exactTransaction);
        conflictingTransaction.put("amount", "11.00");
        assertProviderReportRejected("QA-" + runId + "-conflict", "conflict-" + runId,
                coverageStart, coverageEnd, List.of(exactTransaction, conflictingTransaction));

        assertEquals(0, jdbc.queryForObject("""
                select count(*) from payment_gateway_provider_report_imports
                where report_reference like ?
                """, Integer.class, "QA-" + runId + "-%"));
    }

    @Test
    void dailyReconciliationRequiresCompleteCoverageForEveryAccount() {
        LocalDate businessDate = testBusinessDate(0);
        Instant start = businessDate.atStartOfDay(java.time.ZoneId.of("Africa/Addis_Ababa")).toInstant();
        Instant end = businessDate.plusDays(1).atStartOfDay(java.time.ZoneId.of("Africa/Addis_Ababa")).toInstant();
        List<Long> activeAccounts = activeTelebirrAccounts();
        assertFalse(activeAccounts.isEmpty());
        insertProviderReport(activeAccounts.get(0), "QA-" + runId + "-partial", start, start.plusSeconds(3600));

        var report = financialReconciliation.reconcile(businessDate, admin);
        reconciliationReportIds.add(report.reportId());

        assertEquals("INSUFFICIENT_PROVIDER_COVERAGE", report.status());
        assertEquals("Africa/Addis_Ababa", report.businessTimezone());
        assertEquals(start, report.periodStartUtc());
        assertEquals(end, report.periodEndUtc());
        assertTrue(report.findings().stream()
                .anyMatch(finding -> "PROVIDER_STATEMENT_COVERAGE_GAP".equals(finding.code())));
    }

    @Test
    void adjacentAndOverlappingStatementsCoverAddisDayWithoutOverwritingLegacyUtcReport() {
        LocalDate businessDate = testBusinessDate(1);
        java.time.ZoneId addis = java.time.ZoneId.of("Africa/Addis_Ababa");
        Instant start = businessDate.atStartOfDay(addis).toInstant();
        Instant end = businessDate.plusDays(1).atStartOfDay(addis).toInstant();
        Instant midpoint = start.plusSeconds(12 * 60 * 60L);
        List<Long> activeAccounts = activeTelebirrAccounts();
        assertFalse(activeAccounts.isEmpty());
        for (Long receivingAccountId : activeAccounts) {
            insertProviderReport(receivingAccountId, "QA-" + runId + "-full-a-" + receivingAccountId,
                    start, midpoint.plusSeconds(3600));
            insertProviderReport(receivingAccountId, "QA-" + runId + "-full-b-" + receivingAccountId,
                    midpoint, end);
        }

        java.time.LocalDateTime utcStart = businessDate.atStartOfDay();
        java.time.LocalDateTime utcEnd = businessDate.plusDays(1).atStartOfDay();
        jdbc.update("""
                insert into payment_gateway_daily_reconciliation_reports
                    (business_date, business_timezone, period_start_utc, period_end_utc,
                     status, generated_at, generated_by_user_id)
                values (?, 'UTC', ?, ?, 'NO_PROVIDER_COVERAGE', ?, ?)
                """, java.sql.Date.valueOf(businessDate), utcStart, utcEnd,
                Timestamp.from(Instant.now()), admin.getId());
        Long legacyReportId = jdbc.queryForObject("select last_insert_id()", Long.class);
        reconciliationReportIds.add(legacyReportId);

        var report = financialReconciliation.reconcile(businessDate, admin);
        reconciliationReportIds.add(report.reportId());
        var legacyReport = financialReconciliation.get(businessDate, "UTC");

        assertEquals("Africa/Addis_Ababa", report.businessTimezone());
        assertEquals(start, report.periodStartUtc());
        assertEquals(end, report.periodEndUtc());
        assertNotEquals("INSUFFICIENT_PROVIDER_COVERAGE", report.status());
        assertEquals(legacyReportId, legacyReport.reportId());
        assertEquals(Instant.parse(businessDate + "T00:00:00Z"), legacyReport.periodStartUtc());
        assertEquals(Instant.parse(businessDate.plusDays(1) + "T00:00:00Z"), legacyReport.periodEndUtc());
        assertEquals(2, jdbc.queryForObject("""
                select count(*) from payment_gateway_daily_reconciliation_reports where business_date=?
                """, Integer.class, java.sql.Date.valueOf(businessDate)));
    }

    @Test
    void overviewSeparatesScheduledDueAndOverdueRetriesAndKeepsDeviceMetricsScoped() throws Exception {
        long overdueAfterSeconds = gatewayHealthSettings.get().processingBacklogAgeSeconds();
        var before = processingBacklogs.snapshot(overdueAfterSeconds);
        TestGateway gateway = registerGateway();
        String eventIdentifier = submitGatewayEvent(gateway, "BACKLOG-" + runId,
                new BigDecimal("10.00"), null, "PAYMENT", "INCOMING", Instant.now().minusSeconds(10));
        Long eventId = jdbc.queryForObject(
                "select id from payment_gateway_events where event_identifier=?", Long.class, eventIdentifier);
        Long outboxId = jdbc.queryForObject(
                "select id from payment_gateway_matching_outbox where payment_event_id=?", Long.class, eventId);
        jdbc.update("""
                update payment_gateway_matching_outbox
                set status='RETRY', available_at=timestampadd(HOUR, 1, utc_timestamp(6))
                where id=?
                """, outboxId);

        var scheduled = processingBacklogs.snapshot(overdueAfterSeconds);
        var deviceSummary = gatewayAdminQueries.deviceActivitySummary(
                gateway.device().get("deviceIdentifier").asText());
        var overview = gatewayAdminQueries.overview();
        assertEquals(before.pendingCount() + 1, scheduled.pendingCount());
        assertEquals(before.scheduledCount() + 1, scheduled.scheduledCount());
        assertEquals(before.dueCount(), scheduled.dueCount());
        assertEquals(scheduled.pendingCount(), overview.processingBacklog());
        assertEquals(scheduled.scheduledCount(), overview.scheduledProcessingRetries());
        assertEquals(scheduled.dueCount(), overview.dueProcessingBacklog());
        assertEquals(1, deviceSummary.receivedPaymentEvents());
        assertEquals(1, deviceSummary.unmatchedPayments());

        jdbc.update("""
                update payment_gateway_matching_outbox
                set available_at=timestampadd(SECOND, -1, utc_timestamp(6))
                where id=?
                """, outboxId);
        var due = processingBacklogs.snapshot(overdueAfterSeconds);
        assertEquals(scheduled.dueCount() + 1, due.dueCount());
        assertEquals(scheduled.overdueCount(), due.overdueCount());

        jdbc.update("""
                update payment_gateway_matching_outbox
                set available_at=timestampadd(SECOND, ?, utc_timestamp(6))
                where id=?
                """, -overdueAfterSeconds - 1, outboxId);
        var overdue = processingBacklogs.snapshot(overdueAfterSeconds);
        assertEquals(due.overdueCount() + 1, overdue.overdueCount());
    }

    @Test
    void staleSmsAndDeliveryObservationsCannotReportCurrentHealth() throws Exception {
        TestGateway gateway = registerGateway();
        submitGatewayEvent(gateway, "STALE-TELEMETRY-" + runId, new BigDecimal("10.00"),
                null, "PAYMENT", "INCOMING", Instant.now().minusSeconds(10));
        String deviceIdentifier = gateway.device().get("deviceIdentifier").asText();
        jdbc.update("""
                update payment_gateway_devices
                set last_heartbeat_at=timestampadd(HOUR, -3, utc_timestamp(6)),
                    last_successful_event_delivery_at=timestampadd(HOUR, -3, utc_timestamp(6)),
                    pending_event_count=0, sms_permission_available=false
                where device_identifier=?
                """, deviceIdentifier);

        var overview = gatewayAdminQueries.overview();
        var smsPermission = overview.healthIndicators().stream()
                .filter(indicator -> "PAYMENT_GATEWAY_SMS_PERMISSION".equals(indicator.id()))
                .findFirst().orElseThrow();
        var eventDelivery = overview.healthIndicators().stream()
                .filter(indicator -> "PAYMENT_GATEWAY_EVENT_DELIVERY".equals(indicator.id()))
                .findFirst().orElseThrow();

        assertEquals("UNKNOWN", smsPermission.category());
        assertEquals("NOT_OBSERVED", smsPermission.state());
        assertEquals("WARNING", eventDelivery.category());
        assertEquals("DELIVERY_EVIDENCE_STALE", eventDelivery.state());
    }

    @Test
    void dailyReconciliationEventFilterHasAnIndexForItsProviderAndTimeScope() {
        List<String> indexedColumns = jdbc.query("""
                select column_name
                from information_schema.statistics
                where table_schema=database()
                  and table_name='payment_gateway_events'
                  and index_name='ix_payment_gateway_event_reconciliation'
                order by seq_in_index
                """, (row, index) -> row.getString("column_name"));

        assertEquals(List.of("payment_provider", "event_kind", "transaction_direction",
                "ingestion_status", "currency", "provider_transaction_at"), indexedColumns);
    }

    @AfterEach
    void cleanUp() {
        if (admin == null) return;
        List<Long> playerIds = new ArrayList<>();
        if (player != null) playerIds.add(player.getId());
        additionalUsers.forEach(user -> playerIds.add(user.getId()));
        for (Long playerId : playerIds) {
            jdbc.update("delete from payment_gateway_exceptions where deposit_claim_id in "
                    + "(select id from deposit_claims where player_id=?)", playerId);
            jdbc.update("delete from deposit_payment_claim_conflicts where competing_player_id=? "
                    + "or existing_deposit_claim_id in (select id from deposit_claims where player_id=?)",
                    playerId, playerId);
            jdbc.update("delete from deposit_payment_match_selections where deposit_claim_id in "
                    + "(select id from deposit_claims where player_id=?)", playerId);
            jdbc.update("delete from deposit_payment_matches where deposit_claim_id in "
                    + "(select id from deposit_claims where player_id=?)", playerId);
            jdbc.update("delete from deposit_accounting_journal_lines where journal_id in "
                    + "(select id from deposit_accounting_journals where deposit_claim_id in "
                    + "(select id from deposit_claims where player_id=?))", playerId);
            jdbc.update("delete from deposit_accounting_journals where deposit_claim_id in "
                    + "(select id from deposit_claims where player_id=?)", playerId);
            jdbc.update("delete from deposit_verification_attempts where deposit_claim_id in "
                    + "(select id from deposit_claims where player_id=?)", playerId);
            jdbc.update("delete from deposit_claims where player_id=?", playerId);
            jdbc.update("delete from idempotency_records where actor_id=?", playerId);
        }
        for (Long claimId : depositClaimIds) {
            jdbc.update("delete from notification_events where event_key=?", "deposit:" + claimId + ":submitted");
        }
        jdbc.update("delete from payment_gateway_exceptions where payment_event_id in "
                + "(select id from payment_gateway_events where gateway_device_id in "
                + "(select id from payment_gateway_devices where registered_by_user_id=?))", admin.getId());
        jdbc.update("delete from deposit_payment_match_selections where payment_event_id in "
                + "(select id from payment_gateway_events where gateway_device_id in "
                + "(select id from payment_gateway_devices where registered_by_user_id=?))", admin.getId());
        jdbc.update("delete from deposit_payment_matches where payment_event_id in "
                + "(select id from payment_gateway_events where gateway_device_id in "
                + "(select id from payment_gateway_devices where registered_by_user_id=?))", admin.getId());
        jdbc.update("delete from payment_gateway_enrollment_invitations where created_by_user_id=?", admin.getId());
        jdbc.update("delete from payment_gateway_request_nonces where device_id in "
                + "(select id from payment_gateway_devices where registered_by_user_id=?)", admin.getId());
        jdbc.update("delete from payment_gateway_rate_windows where device_id in "
                + "(select id from payment_gateway_devices where registered_by_user_id=?)", admin.getId());
        jdbc.update("delete from payment_gateway_exceptions where payment_event_id in "
                + "(select id from payment_gateway_events where gateway_device_id in "
                + "(select id from payment_gateway_devices where registered_by_user_id=?))", admin.getId());
        jdbc.update("delete from payment_gateway_matching_outbox where payment_event_id in "
                + "(select id from payment_gateway_events where gateway_device_id in "
                + "(select id from payment_gateway_devices where registered_by_user_id=?))", admin.getId());
        jdbc.update("delete from payment_gateway_event_delivery_conflicts where payment_event_id in "
                + "(select id from payment_gateway_events where gateway_device_id in "
                + "(select id from payment_gateway_devices where registered_by_user_id=?))", admin.getId());
        jdbc.update("delete from payment_gateway_events where gateway_device_id in "
                + "(select id from payment_gateway_devices where registered_by_user_id=?)", admin.getId());
        jdbc.update("delete from payment_gateway_device_assignments where device_id in "
                + "(select id from payment_gateway_devices where registered_by_user_id=?)", admin.getId());
        jdbc.update("delete from payment_gateway_operational_alerts where gateway_device_id in "
                + "(select id from payment_gateway_devices where registered_by_user_id=?)", admin.getId());
        jdbc.update("delete from payment_gateway_devices where registered_by_user_id=?", admin.getId());
        for (Long reportId : reconciliationReportIds) {
            jdbc.update("delete from payment_gateway_daily_reconciliation_findings where report_id=?", reportId);
            jdbc.update("delete from payment_gateway_daily_reconciliation_reports where id=?", reportId);
        }
        String providerReportPrefix = "QA-" + runId + "-%";
        jdbc.update("delete from payment_gateway_provider_report_rows where import_id in "
                + "(select id from payment_gateway_provider_report_imports where report_reference like ?)",
                providerReportPrefix);
        jdbc.update("delete from payment_gateway_provider_report_imports where report_reference like ?",
                providerReportPrefix);
        jdbc.update("delete from deposit_receiving_bank_accounts where id in (?,?)", accountId, otherAccountId);
        jdbc.update("delete from idempotency_records where actor_id=?", admin.getId());
        Set<Long> userIds = new java.util.HashSet<>(playerIds);
        userIds.add(admin.getId());
        for (Long userId : userIds) {
            jdbc.update("delete from audit_log_entries where actor_user_id=?", userId);
        }
        users.deleteAllByIdInBatch(userIds);
    }

    @Test
    void onlyAdminsCanIssueInvitationsAndInvitationsExpireAndAreSingleUse() throws Exception {
        mockMvc.perform(post("/api/v1/admin/payment-gateway/enrollments")
                .header("Authorization", playerToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content(invitationBody(accountId)))
                .andExpect(status().isForbidden());

        mockMvc.perform(post("/api/v1/admin/payment-gateway/enrollments")
                .header("Authorization", playerToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(java.util.Map.of(
                        "displayName", "Invalid SIM assignment",
                        "receivingBankAccountId", accountId,
                        "paymentProvider", "TELEBIRR",
                        "singleSimAuthorized", false))))
                .andExpect(status().isForbidden());

        JsonNode expired = issueInvitation();
        jdbc.update("update payment_gateway_enrollment_invitations set expires_at=? where invitation_identifier=?",
                Timestamp.from(Instant.now().minusSeconds(1)), expired.get("invitationIdentifier").asText());
        mockMvc.perform(enrollmentRequest(expired.get("enrollmentToken").asText(), newKeyPair()))
                .andExpect(status().isConflict());

        JsonNode invitation = issueInvitation();
        KeyPair keys = newKeyPair();
        assertEquals("Gateway " + runId, invitation.get("displayName").asText());
        mockMvc.perform(enrollmentRequest(invitation.get("enrollmentToken").asText(), keys, "Unassigned phone"))
                .andExpect(status().isConflict());
        MvcResult enrolled = mockMvc.perform(enrollmentRequest(
                invitation.get("enrollmentToken").asText(), keys))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode response = objectMapper.readTree(enrolled.getResponse().getContentAsString());
        assertFalse(response.has("publicKeyBase64"));
        assertFalse(response.has("enrollmentToken"));
        String deviceIdentifier = response.get("deviceIdentifier").asText();
        jdbc.update("update payment_gateway_enrollment_invitations set expires_at=? where invitation_identifier=?",
                Timestamp.from(Instant.now().minusSeconds(1)), invitation.get("invitationIdentifier").asText());
        MvcResult recovered = mockMvc.perform(enrollmentRequest(invitation.get("enrollmentToken").asText(), keys))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode recoveredResponse = objectMapper.readTree(recovered.getResponse().getContentAsString());
        assertEquals(deviceIdentifier, recoveredResponse.get("deviceIdentifier").asText());
        assertEquals(response.get("credentialKeyId").asText(), recoveredResponse.get("credentialKeyId").asText());
        mockMvc.perform(enrollmentRequest(
                invitation.get("enrollmentToken").asText(), keys, "Changed device name"))
                .andExpect(status().isConflict());
        assertEquals(1, jdbc.queryForObject(
                "select count(*) from payment_gateway_devices where device_identifier=?",
                Integer.class, deviceIdentifier));
    }

    @Test
    void invitationCreationCanBeRecoveredAndReplacedWithoutExposingTokensOrLeavingDuplicates() throws Exception {
        String requestKey = UUID.randomUUID().toString();
        MvcResult created = mockMvc.perform(post("/api/v1/admin/payment-gateway/enrollments")
                .header("Authorization", adminToken)
                .header("Idempotency-Key", requestKey)
                .contentType(MediaType.APPLICATION_JSON)
                .content(invitationBody(accountId)))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode invitation = objectMapper.readTree(created.getResponse().getContentAsString());
        String originalToken = invitation.get("enrollmentToken").asText();
        String invitationIdentifier = invitation.get("invitationIdentifier").asText();

        JsonNode pending = objectMapper.readTree(mockMvc.perform(
                get("/api/v1/admin/payment-gateway/enrollments/recovery")
                        .header("Authorization", adminToken)
                        .header("Idempotency-Key", requestKey))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString());
        assertEquals("PENDING", pending.get("status").asText());
        assertFalse(pending.has("enrollmentToken"));
        assertEquals(invitationIdentifier, pending.get("invitationIdentifier").asText());

        mockMvc.perform(post("/api/v1/admin/payment-gateway/enrollments")
                .header("Authorization", adminToken)
                .header("Idempotency-Key", requestKey)
                .contentType(MediaType.APPLICATION_JSON)
                .content(invitationBody(accountId)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("GATEWAY_INVITATION_ALREADY_CREATED"));

        ObjectNode changedRequest = objectMapper.createObjectNode()
                .put("displayName", "Changed gateway " + runId)
                .put("receivingBankAccountId", accountId)
                .put("paymentProvider", "TELEBIRR")
                .put("singleSimAuthorized", true)
                .putNull("receivingSubscriptionId");
        mockMvc.perform(post("/api/v1/admin/payment-gateway/enrollments")
                .header("Authorization", adminToken)
                .header("Idempotency-Key", requestKey)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(changedRequest)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("GATEWAY_INVITATION_IDEMPOTENCY_CONFLICT"));

        String replacementKey = UUID.randomUUID().toString();
        JsonNode replacement = objectMapper.readTree(mockMvc.perform(
                post("/api/v1/admin/payment-gateway/enrollments/" + invitationIdentifier + "/replace")
                        .header("Authorization", adminToken)
                        .header("Idempotency-Key", replacementKey))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString());
        assertNotEquals(invitationIdentifier, replacement.get("invitationIdentifier").asText());
        assertNotEquals(originalToken, replacement.get("enrollmentToken").asText());

        JsonNode expired = objectMapper.readTree(mockMvc.perform(
                get("/api/v1/admin/payment-gateway/enrollments/recovery")
                        .header("Authorization", adminToken)
                        .header("Idempotency-Key", requestKey))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString());
        JsonNode replacementStatus = objectMapper.readTree(mockMvc.perform(
                get("/api/v1/admin/payment-gateway/enrollments/recovery")
                        .header("Authorization", adminToken)
                        .header("Idempotency-Key", replacementKey))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString());
        assertEquals("EXPIRED", expired.get("status").asText());
        assertEquals("PENDING", replacementStatus.get("status").asText());
        assertEquals(1, jdbc.queryForObject("""
                select count(*)
                from payment_gateway_enrollment_invitations
                where created_by_user_id=? and used_at is null and expires_at>utc_timestamp(6)
                """, Integer.class, admin.getId()));
        mockMvc.perform(enrollmentRequest(originalToken, newKeyPair()))
                .andExpect(status().isConflict());

        mockMvc.perform(enrollmentRequest(invitation.get("enrollmentToken").asText(), newKeyPair()))
                .andExpect(status().isConflict());
    }

    @Test
    void gatewayManagementReadsAreAdminOnlyAndExposeOverviewEventsAndDeviceAudit() throws Exception {
        mockMvc.perform(get("/api/v1/admin/payment-gateway/overview")
                .header("Authorization", playerToken))
                .andExpect(status().isForbidden());

        mockMvc.perform(get("/api/v1/admin/payment-gateway/overview")
                .header("Authorization", adminToken))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/v1/admin/payment-gateway/events")
                .header("Authorization", adminToken)
                .param("receivingAccountId", "1")
                .param("page", "0")
                .param("size", "20"))
                .andExpect(status().isOk());

        JsonNode invitation = issueInvitation();
        JsonNode device = enroll(invitation.get("enrollmentToken").asText(), newKeyPair());
        mockMvc.perform(get("/api/v1/admin/payment-gateway/devices/"
                + device.get("deviceIdentifier").asText() + "/audit")
                .header("Authorization", adminToken))
                .andExpect(status().isOk());
    }

    @Test
    void concurrentEnrollmentConsumesInvitationAtMostOnce() throws Exception {
        JsonNode invitation = issueInvitation();
        String token = invitation.get("enrollmentToken").asText();
        KeyPair firstKey = newKeyPair();
        KeyPair secondKey = newKeyPair();
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        try (var executor = Executors.newFixedThreadPool(2)) {
            var first = executor.submit(() -> enrollConcurrently(token, firstKey, ready, start));
            var second = executor.submit(() -> enrollConcurrently(token, secondKey, ready, start));
            assertTrue(ready.await(5, TimeUnit.SECONDS));
            start.countDown();
            int firstStatus = first.get(30, TimeUnit.SECONDS);
            int secondStatus = second.get(30, TimeUnit.SECONDS);
            assertNotEquals(firstStatus, secondStatus);
            assertTrue(Set.of(200, 409).contains(firstStatus));
            assertTrue(Set.of(200, 409).contains(secondStatus));
        }
    }

    @Test
    void signedRequestsBindPayloadAndDeviceAccountAndRespectRevocationAndRouteIsolation() throws Exception {
        JsonNode invitation = issueInvitation();
        KeyPair keys = newKeyPair();
        JsonNode device = enroll(invitation.get("enrollmentToken").asText(), keys);
        String deviceId = device.get("deviceIdentifier").asText();
        String path = "/api/v1/payment-gateway/devices/" + deviceId + "/events:batch";
        String eventId = UUID.randomUUID().toString();
        String body = eventBody(eventId, "UNIQUE-" + runId);
        SignedRequest signed = signPost(path, body, keys, device.get("credentialKeyId").asText());

        mockMvc.perform(gatewayRequest(signed, body)).andExpect(status().isOk());
        assertEquals(accountId, jdbc.queryForObject(
                "select receiving_bank_account_id from payment_gateway_events where event_identifier=?",
                Long.class, eventId));
        mockMvc.perform(gatewayRequest(signed, body)).andExpect(status().isConflict());

        String changedBody = body.replace("25.00", "26.00");
        mockMvc.perform(gatewayRequest(signed, changedBody)).andExpect(status().isUnauthorized());
        SignedRequest invalidSignature = new SignedRequest(signed.path(), signed.body(), signed.deviceId(),
                signed.keyId(), signed.timestamp(), signed.nonce(), "AAAA");
        mockMvc.perform(gatewayRequest(invalidSignature, body)).andExpect(status().isUnauthorized());

        String suspendedBody = eventBody(UUID.randomUUID().toString(), "SUSPENDED-" + runId);
        SignedRequest suspendedRequest = signPost(path, suspendedBody, keys,
                device.get("credentialKeyId").asText());
        mockMvc.perform(post("/api/v1/admin/payment-gateway/devices/" + deviceId + "/suspend")
                .header("Authorization", adminToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"reason\":\"Pause gateway during security review\"}"))
                .andExpect(status().isOk());
        mockMvc.perform(gatewayRequest(suspendedRequest, suspendedBody))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/v1/admin/payment-gateway/devices/" + deviceId + "/activate")
                .header("Authorization", adminToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"reason\":\"Security review completed\"}"))
                .andExpect(status().isOk());
        String reactivatedBody = eventBody(UUID.randomUUID().toString(), "REACTIVATED-" + runId);
        mockMvc.perform(gatewayRequest(
                signPost(path, reactivatedBody, keys, device.get("credentialKeyId").asText()),
                reactivatedBody))
                .andExpect(status().isOk());

        ObjectNode queuedFromV2Gateway = (ObjectNode) eventNode(
                UUID.randomUUID().toString(), "QUEUED-V2-" + runId);
        queuedFromV2Gateway.put("parserVersion", "telebirr-incoming-template-v2");
        String singlePath = "/api/v1/payment-gateway/devices/" + deviceId + "/events";
        assertEquals("ACCEPTED", submitSingle(singlePath, objectMapper.writeValueAsString(queuedFromV2Gateway),
                keys, device.get("credentialKeyId").asText()));

        String wrongAccountBody = eventBody(UUID.randomUUID().toString(), "OTHER-" + runId)
                .replace("\"source\"", "\"receivingBankAccountId\":" + otherAccountId + ",\"source\"");
        SignedRequest wrongAccount = signPost(path, wrongAccountBody, keys, device.get("credentialKeyId").asText());
        MvcResult wrongAccountResult = mockMvc.perform(gatewayRequest(wrongAccount, wrongAccountBody)).andReturn();
        if (wrongAccountResult.getResponse().getStatus() == 200) {
            String wrongEventId = objectMapper.readTree(wrongAccountBody).get("events").get(0)
                    .get("eventId").asText();
            assertEquals(accountId, jdbc.queryForObject(
                    "select receiving_bank_account_id from payment_gateway_events where event_identifier=?",
                    Long.class, wrongEventId));
        } else {
            assertTrue(wrongAccountResult.getResponse().getStatus() >= 400);
        }

        mockMvc.perform(post("/api/v1/admin/deposits")
                .header(PaymentGatewayAuthenticationFilter.DEVICE_HEADER, deviceId)
                .header(PaymentGatewayAuthenticationFilter.KEY_ID_HEADER, device.get("credentialKeyId").asText()))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(post(path)
                .header("Authorization", adminToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content(body))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(post("/api/v1/admin/payment-gateway/devices/" + deviceId + "/revoke")
                .header("Authorization", adminToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"reason\":\"Device decommissioned\"}"))
                .andExpect(status().isOk());
        SignedRequest afterRevocation = signPost(path, eventBody(UUID.randomUUID().toString(), "REVOKED-" + runId),
                keys, device.get("credentialKeyId").asText());
        mockMvc.perform(gatewayRequest(afterRevocation, afterRevocation.body()))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void assignmentChangesRetainHistoryAndValidateQueuedEventsAgainstTheirOriginalSimAndAccount()
            throws Exception {
        JsonNode invitation = issueInvitation(accountId, 17L, false);
        KeyPair keys = newKeyPair();
        JsonNode device = enroll(invitation.get("enrollmentToken").asText(), keys);
        String deviceId = device.get("deviceIdentifier").asText();
        String path = "/api/v1/payment-gateway/devices/" + deviceId + "/events";

        Instant beforeReassignment = Instant.now();
        ObjectNode oldAssignmentEvent = (ObjectNode) eventNode(
                UUID.randomUUID().toString(), "OLD-ASSIGNMENT-" + runId);
        oldAssignmentEvent.put("assignmentVersion", 1);
        oldAssignmentEvent.put("deviceSubscriptionId", 17L);
        oldAssignmentEvent.put("smsReceivedTimestamp", beforeReassignment.toString());

        mockMvc.perform(post("/api/v1/admin/payment-gateway/devices/" + deviceId + "/assignment")
                .header("Authorization", adminToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(java.util.Map.of(
                        "expectedAssignmentVersion", 1,
                        "receivingBankAccountId", otherAccountId,
                        "receivingSubscriptionId", 22,
                        "singleSimAuthorized", false,
                        "reason", "Synthetic assignment change test"))))
                .andExpect(status().isOk());

        assertEquals(2, jdbc.queryForObject(
                "select assignment_version from payment_gateway_devices where device_identifier=?",
                Integer.class, deviceId));
        assertEquals(1, jdbc.queryForObject(
                "select count(*) from payment_gateway_device_assignments "
                        + "where device_id=(select id from payment_gateway_devices where device_identifier=?) "
                        + "and assignment_version=1 and valid_until is not null",
                Integer.class, deviceId));

        mockMvc.perform(post("/api/v1/admin/payment-gateway/devices/" + deviceId + "/assignment")
                .header("Authorization", adminToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(java.util.Map.of(
                        "expectedAssignmentVersion", 1,
                        "receivingBankAccountId", accountId,
                        "receivingSubscriptionId", 17,
                        "singleSimAuthorized", false,
                        "reason", "Stale synthetic assignment change"))))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("GATEWAY_ASSIGNMENT_VERSION_CONFLICT"));
        assertEquals(2, jdbc.queryForObject(
                "select assignment_version from payment_gateway_devices where device_identifier=?",
                Integer.class, deviceId));
        assertEquals(2, jdbc.queryForObject(
                "select count(*) from payment_gateway_device_assignments "
                        + "where device_id=(select id from payment_gateway_devices where device_identifier=?)",
                Integer.class, deviceId));

        String oldEventBody = objectMapper.writeValueAsString(oldAssignmentEvent);
        assertEquals("ACCEPTED", submitSingle(path, oldEventBody, keys,
                device.get("credentialKeyId").asText()));
        assertEquals(accountId, jdbc.queryForObject(
                "select receiving_bank_account_id from payment_gateway_events where event_identifier=?",
                Long.class, oldAssignmentEvent.get("eventId").asText()));
        assertEquals(17L, jdbc.queryForObject(
                "select device_subscription_id from payment_gateway_events where event_identifier=?",
                Long.class, oldAssignmentEvent.get("eventId").asText()));
        assertEquals(1, jdbc.queryForObject(
                "select count(*) from payment_gateway_audit_events where device_id="
                        + "(select id from payment_gateway_devices where device_identifier=?) "
                        + "and action='ACCOUNT_ASSIGNMENT_CHANGED' and actor_user_id=?",
                Integer.class, deviceId, admin.getId()));

        ObjectNode wrongSimEvent = (ObjectNode) eventNode(
                UUID.randomUUID().toString(), "WRONG-SIM-" + runId);
        wrongSimEvent.put("assignmentVersion", 2);
        wrongSimEvent.put("deviceSubscriptionId", 17L);
        String wrongSimResult = submitSingle(path, objectMapper.writeValueAsString(wrongSimEvent), keys,
                device.get("credentialKeyId").asText());
        assertEquals("REJECTED", wrongSimResult);
        assertEquals(0, eventCount(wrongSimEvent.get("eventId").asText()));

        ObjectNode wrongVersionEvent = (ObjectNode) eventNode(
                UUID.randomUUID().toString(), "WRONG-VERSION-" + runId);
        wrongVersionEvent.put("assignmentVersion", 1);
        wrongVersionEvent.put("deviceSubscriptionId", 17L);
        String wrongVersionResult = submitSingle(path,
                objectMapper.writeValueAsString(wrongVersionEvent), keys,
                device.get("credentialKeyId").asText());
        assertEquals("REJECTED", wrongVersionResult);
        assertEquals(0, eventCount(wrongVersionEvent.get("eventId").asText()));
    }

    @Test
    void individualRetriesAreIdempotentAndConflictsDoNotCreateAnotherPaymentRecord() throws Exception {
        JsonNode invitation = issueInvitation();
        KeyPair keys = newKeyPair();
        JsonNode device = enroll(invitation.get("enrollmentToken").asText(), keys);
        String deviceId = device.get("deviceIdentifier").asText();
        String path = "/api/v1/payment-gateway/devices/" + deviceId + "/events";
        String eventId = UUID.randomUUID().toString();
        String body = objectMapper.writeValueAsString(eventNode(eventId, "ONE-" + runId));

        assertEquals("ACCEPTED", submitSingle(path, body, keys, device.get("credentialKeyId").asText()));
        assertEquals("DUPLICATE", submitSingle(path, body, keys, device.get("credentialKeyId").asText()));
        ObjectNode delayedReceipt = (ObjectNode) objectMapper.readTree(body);
        delayedReceipt.put("smsReceivedTimestamp", Instant.now().plusSeconds(20).toString());
        assertEquals("DUPLICATE", submitSingle(path, delayedReceipt.toString(), keys,
                device.get("credentialKeyId").asText()));
        String conflictingIdBody = body.replace("25.00", "26.00");
        assertEquals("CONFLICT",
                submitSingle(path, conflictingIdBody, keys, device.get("credentialKeyId").asText()));
        ObjectNode conflictingSimBody = (ObjectNode) objectMapper.readTree(body);
        conflictingSimBody.put("deviceSubscriptionId", 0L);
        assertEquals("DUPLICATE",
                submitSingle(path, conflictingSimBody.toString(), keys, device.get("credentialKeyId").asText()));
        String duplicateReferenceBody = objectMapper.writeValueAsString(
                eventNode(UUID.randomUUID().toString(), "ONE-" + runId));
        assertEquals("DUPLICATE",
                submitSingle(path, duplicateReferenceBody, keys, device.get("credentialKeyId").asText()));
        ObjectNode conflictingPayer = (ObjectNode) eventNode(UUID.randomUUID().toString(), "ONE-" + runId,
                new BigDecimal("25.00"), "+251911999999", "PAYMENT", "INCOMING", null);
        assertEquals("CONFLICT", submitSingle(path, conflictingPayer.toString(), keys,
                device.get("credentialKeyId").asText()));
        ObjectNode conflictingDirection = (ObjectNode) eventNode(UUID.randomUUID().toString(), "ONE-" + runId,
                new BigDecimal("25.00"), null, "PAYMENT", "OUTGOING", null);
        assertEquals("CONFLICT", submitSingle(path, conflictingDirection.toString(), keys,
                device.get("credentialKeyId").asText()));

        assertEquals(1, jdbc.queryForObject(
                "select count(*) from payment_gateway_events where event_identifier=?", Integer.class, eventId));
        assertEquals(1, jdbc.queryForObject("""
                select count(*) from payment_gateway_matching_outbox o
                join payment_gateway_events e on e.id=o.payment_event_id
                where e.event_identifier=?
                """, Integer.class, eventId));
        assertEquals(4, jdbc.queryForObject("""
                select duplicate_delivery_count from payment_gateway_events where event_identifier=?
                """, Integer.class, eventId));
        assertEquals(3, jdbc.queryForObject("""
                select conflicting_delivery_count from payment_gateway_events where event_identifier=?
                """, Integer.class, eventId));
        assertEquals(3, jdbc.queryForObject("""
                select count(*) from payment_gateway_event_delivery_conflicts where payment_event_id=(
                    select id from payment_gateway_events where event_identifier=?)
                """, Integer.class, eventId));
        assertEquals("EXCEPTION", jdbc.queryForObject(
                "select matching_status from payment_gateway_events where event_identifier=?", String.class, eventId));
    }

    @Test
    void committedRetrySurvivesProviderPauseAndUncommittedEventResumesAfterReenable() throws Exception {
        JsonNode invitation = issueInvitation();
        KeyPair keys = newKeyPair();
        JsonNode device = enroll(invitation.get("enrollmentToken").asText(), keys);
        String path = "/api/v1/payment-gateway/devices/" + device.get("deviceIdentifier").asText() + "/events";
        String committedId = UUID.randomUUID().toString();
        String committedBody = objectMapper.writeValueAsString(eventNode(committedId, "PAUSE-REPLAY-" + runId));
        assertEquals("ACCEPTED", submitSingle(path, committedBody, keys,
                device.get("credentialKeyId").asText()));

        jdbc.update("update payment_gateway_provider_settings set enabled=false where provider_name='TELEBIRR'");
        try {
            assertEquals("DUPLICATE", submitSingle(path, committedBody, keys,
                    device.get("credentialKeyId").asText()));
            ObjectNode waiting = (ObjectNode) eventNode(UUID.randomUUID().toString(), "PAUSED-" + runId);
            assertEquals("SUSPENDED", submitSingle(path, waiting.toString(), keys,
                    device.get("credentialKeyId").asText()));
            assertEquals(0, eventCount(waiting.get("eventId").asText()));

            jdbc.update("update payment_gateway_provider_settings set enabled=true where provider_name='TELEBIRR'");
            assertEquals("ACCEPTED", submitSingle(path, waiting.toString(), keys,
                    device.get("credentialKeyId").asText()));
            assertEquals(1, eventCount(waiting.get("eventId").asText()));
        } finally {
            jdbc.update("update payment_gateway_provider_settings set enabled=true where provider_name='TELEBIRR'");
        }
    }

    @Test
    void concurrentIdenticalEventsPersistAndAcknowledgeExactlyOnce() throws Exception {
        JsonNode invitation = issueInvitation();
        KeyPair keys = newKeyPair();
        JsonNode device = enroll(invitation.get("enrollmentToken").asText(), keys);
        String path = "/api/v1/payment-gateway/devices/" + device.get("deviceIdentifier").asText()
                + "/events:batch";
        String eventId = UUID.randomUUID().toString();
        String body = eventBody(eventId, "CONCURRENT-" + runId);
        String keyId = device.get("credentialKeyId").asText();
        SignedRequest firstRequest = signPost(path, body, keys, keyId);
        SignedRequest secondRequest = signPost(path, body, keys, keyId);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);

        try (var executor = Executors.newFixedThreadPool(2)) {
            var first = executor.submit(() -> submitConcurrently(firstRequest, body, ready, start));
            var second = executor.submit(() -> submitConcurrently(secondRequest, body, ready, start));
            assertTrue(ready.await(5, TimeUnit.SECONDS));
            start.countDown();
            List<String> statuses = List.of(first.get(30, TimeUnit.SECONDS), second.get(30, TimeUnit.SECONDS));
            assertEquals(1, statuses.stream().filter("ACCEPTED"::equals).count());
            assertEquals(1, statuses.stream().filter("DUPLICATE"::equals).count());
        }
        assertEquals(1, eventCount(eventId));
        assertEquals(1, jdbc.queryForObject("""
                select count(*) from payment_gateway_matching_outbox o
                join payment_gateway_events e on e.id=o.payment_event_id
                where e.event_identifier=?
                """, Integer.class, eventId));
        assertEquals(1, jdbc.queryForObject("""
                select duplicate_delivery_count from payment_gateway_events where event_identifier=?
                """, Integer.class, eventId));
    }

    @Test
    void equivalentReferenceAcrossAuthorizedDevicesIsAcknowledgedWithoutBlockingMatching() throws Exception {
        TestGateway first = registerGateway();
        TestGateway second = registerGateway();
        String reference = "CROSS-DEVICE-" + runId;
        submitGatewayEvent(first, reference, new BigDecimal("25.00"),
                null, "PAYMENT", "INCOMING", null);
        submitGatewayEvent(second, reference, new BigDecimal("25.00"),
                null, "PAYMENT", "INCOMING", null, "DUPLICATE");
        assertEquals(1, jdbc.queryForObject("""
                select count(*) from payment_gateway_events
                where normalized_transaction_reference=? and receiving_bank_account_id=?
                """, Integer.class, com.bakaroo.bingo.backend.feature.wallet.service.TelebirrReferenceNormalizer
                        .canonicalize(reference), accountId));
        assertEquals("UNMATCHED", jdbc.queryForObject("""
                select matching_status from payment_gateway_events
                where normalized_transaction_reference=? and receiving_bank_account_id=?
                """, String.class, com.bakaroo.bingo.backend.feature.wallet.service.TelebirrReferenceNormalizer
                        .canonicalize(reference), accountId));
    }

    @Test
    void concurrentEquivalentPaymentDeliveriesFromDistinctEventIdsPersistOnePayment() throws Exception {
        TestGateway gateway = registerGateway();
        String path = "/api/v1/payment-gateway/devices/" + gateway.device().get("deviceIdentifier").asText()
                + "/events:batch";
        String reference = "CONCURRENT-REF-" + runId;
        String firstBody = eventBody(UUID.randomUUID().toString(), reference);
        String secondBody = eventBody(UUID.randomUUID().toString(), reference);
        String keyId = gateway.device().get("credentialKeyId").asText();
        SignedRequest firstRequest = signPost(path, firstBody, gateway.keys(), keyId);
        SignedRequest secondRequest = signPost(path, secondBody, gateway.keys(), keyId);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        try (var executor = Executors.newFixedThreadPool(2)) {
            var first = executor.submit(() -> submitConcurrently(firstRequest, firstBody, ready, start));
            var second = executor.submit(() -> submitConcurrently(secondRequest, secondBody, ready, start));
            assertTrue(ready.await(5, TimeUnit.SECONDS));
            start.countDown();
            List<String> statuses = List.of(first.get(30, TimeUnit.SECONDS), second.get(30, TimeUnit.SECONDS));
            assertEquals(1, statuses.stream().filter("ACCEPTED"::equals).count());
            assertEquals(1, statuses.stream().filter("DUPLICATE"::equals).count());
        }
        assertEquals(1, jdbc.queryForObject("""
                select count(*) from payment_gateway_events
                where normalized_transaction_reference=? and receiving_bank_account_id=?
                """, Integer.class, com.bakaroo.bingo.backend.feature.wallet.service.TelebirrReferenceNormalizer
                        .canonicalize(reference), accountId));
    }

    @Test
    void batchReturnsEveryEventResultAndCommitsValidEventsIndependently() throws Exception {
        JsonNode invitation = issueInvitation();
        KeyPair keys = newKeyPair();
        JsonNode device = enroll(invitation.get("enrollmentToken").asText(), keys);
        String deviceId = device.get("deviceIdentifier").asText();
        String path = "/api/v1/payment-gateway/devices/" + deviceId + "/events:batch";
        String acceptedId = UUID.randomUUID().toString();
        String invalidId = UUID.randomUUID().toString();
        String invalidCurrencyId = UUID.randomUUID().toString();
        String secondAcceptedId = UUID.randomUUID().toString();
        ArrayNode events = objectMapper.createArrayNode()
                .add(eventNode(acceptedId, "BATCH-ONE-" + runId))
                .add(eventNode(invalidId, "BATCH-INVALID-" + runId))
                .add(eventNode(invalidCurrencyId, "BATCH-CURRENCY-" + runId))
                .add(eventNode(secondAcceptedId, "BATCH-TWO-" + runId));
        ((ObjectNode) events.get(1)).put("amount", "0.00");
        ((ObjectNode) events.get(2)).put("currency", "USD");
        String body = objectMapper.writeValueAsString(objectMapper.createObjectNode().set("events", events));
        SignedRequest signed = signPost(path, body, keys, device.get("credentialKeyId").asText());

        MvcResult result = mockMvc.perform(gatewayRequest(signed, body)).andExpect(status().isOk()).andReturn();
        JsonNode response = objectMapper.readTree(result.getResponse().getContentAsString());
        JsonNode eventResults = response.get("results");
        assertEquals(4, eventResults.size());
        assertEquals("ACCEPTED", eventResults.get(0).get("status").asText());
        assertEquals("REJECTED", eventResults.get(1).get("status").asText());
        assertEquals("INVALID_EVENT", eventResults.get(1).get("errorCode").asText());
        assertEquals("REJECTED", eventResults.get(2).get("status").asText());
        assertEquals("ACCEPTED", eventResults.get(3).get("status").asText());
        assertEquals(2, response.get("durablyAcceptedEventIds").size());
        assertEquals(1, eventCount(acceptedId));
        assertEquals(0, eventCount(invalidId));
        assertEquals(0, eventCount(invalidCurrencyId));
        assertEquals(1, eventCount(secondAcceptedId));
    }

    @Test
    void rollsBackTheEventWhenMatchingOutboxPersistenceFails() throws Exception {
        JsonNode invitation = issueInvitation();
        KeyPair keys = newKeyPair();
        JsonNode device = enroll(invitation.get("enrollmentToken").asText(), keys);
        String deviceId = device.get("deviceIdentifier").asText();
        String path = "/api/v1/payment-gateway/devices/" + deviceId + "/events";
        String eventId = UUID.randomUUID().toString();
        String body = objectMapper.writeValueAsString(eventNode(eventId, "ROLLBACK-" + runId));
        String triggerName = "test_gateway_outbox_failure_" + UUID.randomUUID().toString().replace("-", "");

        jdbc.execute("create trigger " + triggerName
                + " before insert on payment_gateway_matching_outbox for each row "
                + "signal sqlstate '45000' set message_text='forced test failure'");
        try {
            assertEquals("RETRY",
                    submitSingle(path, body, keys, device.get("credentialKeyId").asText()));
        } finally {
            jdbc.execute("drop trigger if exists " + triggerName);
        }

        assertEquals(0, eventCount(eventId));
        assertEquals(0, jdbc.queryForObject("""
                select count(*) from payment_gateway_matching_outbox o
                join payment_gateway_events e on e.id=o.payment_event_id
                where e.event_identifier=?
                """, Integer.class, eventId));
    }

    @Test
    void matchingOutboxRecoversDurablyAcceptedEventsAfterAnInterruptedTrigger() throws Exception {
        JsonNode invitation = issueInvitation();
        KeyPair keys = newKeyPair();
        JsonNode device = enroll(invitation.get("enrollmentToken").asText(), keys);
        String deviceId = device.get("deviceIdentifier").asText();
        String path = "/api/v1/payment-gateway/devices/" + deviceId + "/events:batch";
        String eventId = UUID.randomUUID().toString();
        String body = eventBody(eventId, "RECOVER-" + runId);
        SignedRequest signed = signPost(path, body, keys, device.get("credentialKeyId").asText());
        mockMvc.perform(gatewayRequest(signed, body)).andExpect(status().isOk());

        jdbc.update("""
                update payment_gateway_matching_outbox o
                join payment_gateway_events e on e.id=o.payment_event_id
                set o.status='RETRY', o.available_at=?, e.matching_status='UNMATCHED'
                where e.event_identifier=?
                """, Timestamp.from(Instant.now().minusSeconds(1)), eventId);
        matchingRecoveryJob.recoverPendingMatches();

        assertEquals("COMPLETED", jdbc.queryForObject("""
                select o.status from payment_gateway_matching_outbox o
                join payment_gateway_events e on e.id=o.payment_event_id
                where e.event_identifier=?
                """, String.class, eventId));
        assertEquals("UNVERIFIED", jdbc.queryForObject(
                "select verification_status from payment_gateway_events where event_identifier=?",
                String.class, eventId));
        assertEquals(0, jdbc.queryForObject(
                "select count(*) from wallet_transactions where reference_type='PAYMENT_GATEWAY_EVENT' and reference_id=?",
                Integer.class, jdbc.queryForObject(
                        "select id from payment_gateway_events where event_identifier=?", Long.class, eventId)));
    }

    @Test
    void matchesWhenDepositPrecedesPaymentWithoutVerifyingOrCrediting() throws Exception {
        TestGateway gateway = registerGateway();
        String reference = "DEPOSIT-FIRST-" + runId;
        Long claimId = createDeposit(reference, new BigDecimal("25.00"), accountId, player,
                null);
        String eventId = submitGatewayEvent(gateway, reference, new BigDecimal("25.00"),
                player.getNormalizedPhone(), "PAYMENT", "INCOMING", Instant.now().minusSeconds(10));

        assertEquals("MATCHED", matchingStatus(eventId));
        assertEquals("SMS_ASSISTED", jdbc.queryForObject(
                "select verification_mode from deposit_claims where id=?", String.class, claimId));
        assertEquals("UNVERIFIED", eventString(eventId, "verification_status"));
        assertEquals("UNKNOWN", eventString(eventId, "settlement_status"));
        assertEquals("PENDING", jdbc.queryForObject(
                "select status from deposit_claims where id=?", String.class, claimId));
        assertEquals(1, jdbc.queryForObject(
                "select count(*) from deposit_payment_match_selections where deposit_claim_id=? and payment_event_id="
                        + "(select id from payment_gateway_events where event_identifier=?)",
                Integer.class, claimId, eventId));
        assertEquals(0, jdbc.queryForObject(
                "select count(*) from deposit_accounting_journals where deposit_claim_id=?",
                Integer.class, claimId));
        assertEquals(0, jdbc.queryForObject(
                "select count(*) from wallet_transactions where reference_type='DEPOSIT_CLAIM' and reference_id=?",
                Integer.class, claimId));
    }

    @Test
    void maskedPayerSmsMatchRemainsUnverifiedAndCannotCreditDeposit() throws Exception {
        TestGateway gateway = registerGateway();
        String reference = "MASKED-PAYER-" + runId;
        Long claimId = createDeposit(reference, new BigDecimal("25.00"), accountId, player,
                player.getNormalizedPhone());
        String payerPhone = player.getNormalizedPhone();
        String maskedPayerPhone = payerPhone.substring(0, 4) + "****"
                + payerPhone.substring(payerPhone.length() - 4);
        String eventId = submitGatewayEvent(gateway, reference, new BigDecimal("25.00"),
                maskedPayerPhone, "PAYMENT", "INCOMING", Instant.now().minusSeconds(10));

        assertEquals("MATCHED", matchingStatus(eventId));
        assertEquals("MASKED_NUMBER_CONSISTENT", jdbc.queryForObject("""
                select payer_validation_status from deposit_payment_matches m
                join payment_gateway_events e on e.id=m.payment_event_id
                where m.deposit_claim_id=? and e.event_identifier=?
                """, String.class, claimId, eventId));
        assertEquals("SMS_ASSISTED", jdbc.queryForObject(
                "select verification_mode from deposit_claims where id=?", String.class, claimId));
        assertEquals("UNVERIFIED", eventString(eventId, "verification_status"));
        assertEquals("UNKNOWN", eventString(eventId, "settlement_status"));
        assertEquals("PENDING", jdbc.queryForObject(
                "select status from deposit_claims where id=?", String.class, claimId));
        assertEquals(0, jdbc.queryForObject(
                "select count(*) from deposit_verification_attempts where deposit_claim_id=?",
                Integer.class, claimId));
        assertEquals(0, jdbc.queryForObject(
                "select count(*) from deposit_accounting_journals where deposit_claim_id=?",
                Integer.class, claimId));
        assertEquals(0, jdbc.queryForObject(
                "select count(*) from wallet_transactions where reference_type='DEPOSIT_CLAIM' and reference_id=?",
                Integer.class, claimId));
    }

    @Test
    void requeuesAnEarlierPaymentWhenItsDepositArrivesLater() throws Exception {
        TestGateway gateway = registerGateway();
        String reference = "PAYMENT-FIRST-" + runId;
        String eventId = submitGatewayEvent(gateway, reference, new BigDecimal("31.25"),
                player.getNormalizedPhone(), "PAYMENT", "INCOMING", Instant.now().minusSeconds(10));
        assertEquals("UNMATCHED", matchingStatus(eventId));
        assertEquals("COMPLETED", outboxStatus(eventId));

        Long claimId = createDeposit(reference, new BigDecimal("31.25"), accountId, player,
                player.getNormalizedPhone());

        assertEquals("MATCHED", matchingStatus(eventId));
        assertEquals(1, jdbc.queryForObject(
                "select count(*) from deposit_payment_match_selections where deposit_claim_id=?",
                Integer.class, claimId));
        assertEquals("COMPLETED", outboxStatus(eventId));
    }

    @Test
    void concurrentlyArrivingDepositAndPaymentEventuallyMatch() throws Exception {
        TestGateway gateway = registerGateway();
        String reference = "SIMULTANEOUS-ARRIVAL-" + runId;
        Instant providerTime = Instant.now().minusSeconds(10);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        try (var executor = Executors.newFixedThreadPool(2)) {
            var claim = executor.submit(() -> {
                ready.countDown();
                start.await();
                return createDeposit(reference, new BigDecimal("25.00"), accountId, player,
                        player.getNormalizedPhone());
            });
            var event = executor.submit(() -> {
                ready.countDown();
                start.await();
                return submitGatewayEvent(gateway, reference, new BigDecimal("25.00"),
                        player.getNormalizedPhone(), "PAYMENT", "INCOMING", providerTime);
            });
            assertTrue(ready.await(5, TimeUnit.SECONDS));
            start.countDown();
            Long claimId = claim.get(30, TimeUnit.SECONDS);
            String eventId = event.get(30, TimeUnit.SECONDS);

            matchingRecoveryJob.recoverPendingMatches();
            assertEquals("MATCHED", matchingStatus(eventId));
            assertEquals(1, jdbc.queryForObject(
                    "select count(*) from deposit_payment_match_selections where deposit_claim_id=?",
                    Integer.class, claimId));
        }
    }

    @Test
    void exactCandidateChecksAmountPayerAccountAndRequiredTimingData() throws Exception {
        TestGateway gateway = registerGateway();
        String amountReference = "AMOUNT-MISMATCH-" + runId;
        createDeposit(amountReference, new BigDecimal("25.00"), accountId, player, player.getNormalizedPhone());
        String amountEvent = submitGatewayEvent(gateway, amountReference, new BigDecimal("26.00"),
                player.getNormalizedPhone(), "PAYMENT", "INCOMING", Instant.now().minusSeconds(10));
        assertEquals("AMOUNT_MISMATCH", eventString(amountEvent, "exception_code"));

        String payerReference = "PAYER-MISMATCH-" + runId;
        createDeposit(payerReference, new BigDecimal("25.00"), accountId, player, player.getNormalizedPhone());
        String payerEvent = submitGatewayEvent(gateway, payerReference, new BigDecimal("25.00"),
                "251922334455", "PAYMENT", "INCOMING", Instant.now().minusSeconds(10));
        assertEquals("PAYER_MISMATCH", eventString(payerEvent, "exception_code"));

        String accountReference = "ACCOUNT-MISMATCH-" + runId;
        createDeposit(accountReference, new BigDecimal("25.00"), otherAccountId, player,
                player.getNormalizedPhone());
        String accountEvent = submitGatewayEvent(gateway, accountReference, new BigDecimal("25.00"),
                player.getNormalizedPhone(), "PAYMENT", "INCOMING", Instant.now().minusSeconds(10));
        assertEquals("ACCOUNT_MISMATCH", eventString(accountEvent, "exception_code"));

        String missingReference = "MISSING-PAYER-" + runId;
        createDeposit(missingReference, new BigDecimal("25.00"), accountId, player, null);
        String missingEvent = submitGatewayEvent(gateway, missingReference, new BigDecimal("25.00"),
                null, "PAYMENT", "INCOMING", null);
        assertEquals("MISSING_MATCH_DATA", eventString(missingEvent, "exception_code"));
        assertEquals(0, jdbc.queryForObject(
                "select count(*) from deposit_payment_match_selections where payment_event_id="
                        + "(select id from payment_gateway_events where event_identifier=?)",
                Integer.class, missingEvent));
    }

    @Test
    void competingDepositReferenceClaimsRequireReviewInsteadOfChoosingTheFirstPlayer() throws Exception {
        TestGateway gateway = registerGateway();
        String reference = "COMPETING-CLAIMS-" + runId;
        Long claimId = createDeposit(reference, new BigDecimal("25.00"), accountId, player,
                player.getNormalizedPhone());
        String eventId = submitGatewayEvent(gateway, reference, new BigDecimal("25.00"),
                player.getNormalizedPhone(), "PAYMENT", "INCOMING", Instant.now().minusSeconds(10));
        assertEquals("MATCHED", matchingStatus(eventId));

        User otherPlayer = saveUser(UserRole.PLAYER, "competing-player");
        additionalUsers.add(otherPlayer);
        assertThrows(ConflictException.class, () -> createDeposit(reference, new BigDecimal("25.00"),
                accountId, otherPlayer, otherPlayer.getNormalizedPhone()));

        assertEquals("COMPETING_CLAIM", eventString(eventId, "exception_code"));
        assertEquals("EXCEPTION", matchingStatus(eventId));
        assertEquals(1, jdbc.queryForObject(
                "select count(*) from deposit_payment_claim_conflicts where normalized_transaction_reference=? "
                        + "and status='OPEN'", Integer.class,
                com.bakaroo.bingo.backend.feature.wallet.service.TelebirrReferenceNormalizer
                        .canonicalize(reference)));
        assertEquals(1, jdbc.queryForObject(
                "select count(*) from deposit_payment_match_selections where payment_event_id="
                        + "(select id from payment_gateway_events where event_identifier=?)",
                Integer.class, eventId));
        assertThrows(ConflictException.class, () -> depositFinancialService.approve(
                claimId, new BingoUserPrincipal(financeOfficer),
                new DepositApprovalRequest(reference, DepositApprovalReason.PAYMENT_RECEIVED),
                UUID.randomUUID().toString()));
    }

    @Test
    void simultaneousReferenceClaimsCommitOneClaimAndDurableConflictBeforeApprovalCanProceed() throws Exception {
        User secondPlayer = saveUser(UserRole.PLAYER, "parallel-claim-player");
        additionalUsers.add(secondPlayer);
        String reference = "PARALLEL-CLAIM-" + runId;
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        try (var executor = Executors.newFixedThreadPool(2)) {
            var first = executor.submit(() -> {
                ready.countDown();
                start.await();
                return walletService.submitDeposit(new BingoUserPrincipal(player),
                        new DepositClaimRequest(accountId, new BigDecimal("25.00"), "ETB", reference,
                                player.getNormalizedPhone(), null, null), UUID.randomUUID().toString());
            });
            var second = executor.submit(() -> {
                ready.countDown();
                start.await();
                return walletService.submitDeposit(new BingoUserPrincipal(secondPlayer),
                        new DepositClaimRequest(accountId, new BigDecimal("25.00"), "ETB", reference,
                                secondPlayer.getNormalizedPhone(), null, null), UUID.randomUUID().toString());
            });
            assertTrue(ready.await(10, TimeUnit.SECONDS));
            start.countDown();
            int successes = 0;
            for (var submission : List.of(first, second)) {
                try {
                    var response = submission.get(30, TimeUnit.SECONDS);
                    successes++;
                    depositClaimIds.add(response.body().id());
                } catch (java.util.concurrent.ExecutionException exception) {
                    assertTrue(exception.getCause() instanceof ConflictException,
                            "the losing claim must fail as an ordinary duplicate reference");
                }
            }
            assertEquals(1, successes);
        }
        Long claimId = jdbc.queryForObject(
                "select id from deposit_claims where normalized_telebirr_reference=?", Long.class,
                com.bakaroo.bingo.backend.feature.wallet.service.TelebirrReferenceNormalizer.canonicalize(reference));
        assertEquals(1, jdbc.queryForObject("select count(*) from deposit_claims "
                + "where normalized_telebirr_reference=?", Integer.class,
                com.bakaroo.bingo.backend.feature.wallet.service.TelebirrReferenceNormalizer.canonicalize(reference)));
        assertEquals(1, jdbc.queryForObject("select count(*) from deposit_payment_claim_conflicts "
                + "where normalized_transaction_reference=? and status='OPEN'", Integer.class,
                com.bakaroo.bingo.backend.feature.wallet.service.TelebirrReferenceNormalizer.canonicalize(reference)));
        assertThrows(ConflictException.class, () -> depositFinancialService.approve(claimId,
                new BingoUserPrincipal(financeOfficer), new DepositApprovalRequest(reference,
                        DepositApprovalReason.PAYMENT_RECEIVED), UUID.randomUUID().toString()));
        assertEquals(0, jdbc.queryForObject(
                "select count(*) from deposit_accounting_journals where deposit_claim_id=?",
                Integer.class, claimId));
    }

    @Test
    void parsedRecipientSuffixAndTimestampAreSupportingMatchChecks() throws Exception {
        TestGateway gateway = registerGateway();

        String matchingReference = "SUPPORTING-EVIDENCE-" + runId;
        Instant matchingTime = Instant.now().minusSeconds(10);
        createDeposit(matchingReference, new BigDecimal("25.00"), accountId, player,
                player.getNormalizedPhone(), "1234", matchingTime);
        String matchingEvent = submitGatewayEvent(gateway, matchingReference, new BigDecimal("25.00"),
                player.getNormalizedPhone(), "PAYMENT", "INCOMING", matchingTime);
        assertEquals("MATCHED", matchingStatus(matchingEvent),
                "Unexpected payment matching exception: " + eventString(matchingEvent, "exception_code"));

        String wrongRecipientReference = "WRONG-RECIPIENT-" + runId;
        createDeposit(wrongRecipientReference, new BigDecimal("25.00"), accountId, player,
                player.getNormalizedPhone(), "5678", matchingTime);
        String wrongRecipientEvent = submitGatewayEvent(gateway, wrongRecipientReference,
                new BigDecimal("25.00"), player.getNormalizedPhone(), "PAYMENT", "INCOMING", matchingTime);
        assertEquals("ACCOUNT_MISMATCH", eventString(wrongRecipientEvent, "exception_code"));

        String wrongTimeReference = "WRONG-PLAYER-TIME-" + runId;
        Instant providerTime = Instant.now().minusSeconds(10);
        createDeposit(wrongTimeReference, new BigDecimal("25.00"), accountId, player,
                player.getNormalizedPhone(), "1234", providerTime.minusSeconds(6 * 60));
        String wrongTimeEvent = submitGatewayEvent(gateway, wrongTimeReference, new BigDecimal("25.00"),
                player.getNormalizedPhone(), "PAYMENT", "INCOMING", providerTime);
        assertEquals("INVALID_TRANSACTION_TIME", eventString(wrongTimeEvent, "exception_code"));
    }

    @Test
    void openGatewayConflictBlocksFinancialApproval() {
        String reference = "APPROVAL-CONFLICT-" + runId;
        Long claimId = createDeposit(reference, new BigDecimal("25.00"), accountId, player,
                player.getNormalizedPhone());
        User competingPlayer = saveUser(UserRole.PLAYER, "approval-conflict-player");
        additionalUsers.add(competingPlayer);
        jdbc.update("""
                insert into deposit_payment_claim_conflicts
                    (normalized_transaction_reference, existing_deposit_claim_id, competing_player_id,
                     contested_amount, currency, receiving_bank_account_id, operation_id, status, created_at)
                values (?, ?, ?, 25.00, 'ETB', ?, ?, 'OPEN', ?)
                """, com.bakaroo.bingo.backend.feature.wallet.service.TelebirrReferenceNormalizer
                        .canonicalize(reference),
                claimId, competingPlayer.getId(), accountId, UUID.randomUUID().toString(),
                Timestamp.from(Instant.now()));

        assertThrows(ConflictException.class, () -> depositFinancialService.approve(
                claimId, new BingoUserPrincipal(financeOfficer),
                new DepositApprovalRequest(reference, DepositApprovalReason.PAYMENT_RECEIVED),
                UUID.randomUUID().toString()));
        assertEquals("PENDING", jdbc.queryForObject(
                "select status from deposit_claims where id=?", String.class, claimId));
        assertEquals(0, jdbc.queryForObject(
                "select count(*) from deposit_accounting_journals where deposit_claim_id=?",
                Integer.class, claimId));
    }

    @Test
    void smsMatchedPaymentCannotFundDepositWithoutIndependentVerification() throws Exception {
        TestGateway gateway = registerGateway();
        String reference = "SMS-ONLY-POSTING-" + runId;
        Long claimId = createDeposit(reference, new BigDecimal("21.00"), accountId, player,
                player.getNormalizedPhone());
        String eventId = submitGatewayEvent(gateway, reference, new BigDecimal("21.00"),
                player.getNormalizedPhone(), "PAYMENT", "INCOMING", Instant.now().minusSeconds(10));
        assertEquals("MATCHED", matchingStatus(eventId));
        assertEquals("COMPLETION_PENDING", depositFinancialService.approve(claimId,
                new BingoUserPrincipal(financeOfficer), new DepositApprovalRequest(reference,
                        DepositApprovalReason.PAYMENT_RECEIVED), UUID.randomUUID().toString()).body().status());

        User checker = financeApprover;
        ConflictException rejected = assertThrows(ConflictException.class, () ->
                depositFinancialService.confirmApproval(claimId, new BingoUserPrincipal(checker),
                        UUID.randomUUID().toString()));
        assertEquals("DEPOSIT_INDEPENDENT_EVIDENCE_REQUIRED", rejected.getCode());
        assertEquals(0, jdbc.queryForObject(
                "select count(*) from deposit_accounting_journals where deposit_claim_id=?",
                Integer.class, claimId));
        assertEquals(0, jdbc.queryForObject(
                "select count(*) from wallet_transactions where reference_type='DEPOSIT_CLAIM' and reference_id=?",
                Integer.class, claimId));
    }

    @Test
    void aReversalInvalidatesAnUnverifiedCandidateAndCannotCreditTheWallet() throws Exception {
        TestGateway gateway = registerGateway();
        String reference = "REVERSAL-" + runId;
        Long claimId = createDeposit(reference, new BigDecimal("20.00"), accountId, player,
                player.getNormalizedPhone());
        String paymentId = submitGatewayEvent(gateway, reference, new BigDecimal("20.00"),
                player.getNormalizedPhone(), "PAYMENT", "INCOMING", Instant.now().minusSeconds(10));
        assertEquals("MATCHED", matchingStatus(paymentId));

        String reversalId = submitGatewayEvent(gateway, reference, new BigDecimal("20.00"),
                player.getNormalizedPhone(), "REVERSAL", "OUTGOING", Instant.now().minusSeconds(5));

        assertEquals("EXCEPTION", matchingStatus(paymentId));
        assertEquals("PAYMENT_REVERSED", eventString(paymentId, "exception_code"));
        assertEquals("PAYMENT_REVERSED", eventString(reversalId, "exception_code"));
        assertEquals("UNVERIFIED", eventString(paymentId, "verification_status"));
        assertEquals(0, jdbc.queryForObject(
                "select count(*) from wallet_transactions where reference_type='DEPOSIT_CLAIM' and reference_id=?",
                Integer.class, claimId));
    }

    @Test
    void reversalBeforeOriginalPaymentCreatesDurableReviewAndDuplicateDoesNotCreateAnotherReversal() throws Exception {
        TestGateway gateway = registerGateway();
        String reference = "REVERSAL-FIRST-" + runId;
        Long claimId = createDeposit(reference, new BigDecimal("20.00"), accountId, player,
                player.getNormalizedPhone());
        String path = "/api/v1/payment-gateway/devices/" + gateway.device().get("deviceIdentifier").asText()
                + "/events";
        String keyId = gateway.device().get("credentialKeyId").asText();
        String reversalId = UUID.randomUUID().toString();
        ObjectNode reversal = (ObjectNode) eventNode(reversalId, reference, new BigDecimal("20.00"),
                player.getNormalizedPhone(), "REVERSAL", "OUTGOING", Instant.now().minusSeconds(5));
        String reversalBody = objectMapper.writeValueAsString(reversal);

        assertEquals("ACCEPTED", submitSingle(path, reversalBody, gateway.keys(), keyId));
        assertEquals("PAYMENT_REVERSED", eventString(reversalId, "exception_code"));
        assertEquals("DUPLICATE", submitSingle(path, reversalBody, gateway.keys(), keyId));
        assertEquals(1, jdbc.queryForObject("""
                select count(*) from payment_gateway_events
                where payment_provider='TELEBIRR' and receiving_bank_account_id=?
                  and normalized_transaction_reference=? and event_kind='REVERSAL'
                """, Integer.class, accountId,
                com.bakaroo.bingo.backend.feature.wallet.service.TelebirrReferenceNormalizer
                        .canonicalize(reference)));

        String paymentId = submitGatewayEvent(gateway, reference, new BigDecimal("20.00"),
                player.getNormalizedPhone(), "PAYMENT", "INCOMING", Instant.now().minusSeconds(10));
        assertEquals("PAYMENT_REVERSED", eventString(paymentId, "exception_code"));
        assertEquals("PENDING", jdbc.queryForObject(
                "select status from deposit_claims where id=?", String.class, claimId));
        assertEquals(0, jdbc.queryForObject(
                "select count(*) from wallet_transactions where reference_type='DEPOSIT_CLAIM' and reference_id=?",
                Integer.class, claimId));
    }

    @Test
    void concurrentMatchingAttemptsReserveExactlyOnePaymentForOneDeposit() throws Exception {
        TestGateway gateway = registerGateway();
        String reference = "MATCH-CONCURRENCY-" + runId;
        Long claimId = createDeposit(reference, new BigDecimal("25.00"), accountId, player,
                player.getNormalizedPhone());
        String eventId = submitGatewayEvent(gateway, reference, new BigDecimal("25.00"),
                player.getNormalizedPhone(), "PAYMENT", "INCOMING", Instant.now().minusSeconds(10));
        Long paymentId = jdbc.queryForObject(
                "select id from payment_gateway_events where event_identifier=?", Long.class, eventId);
        Long outboxId = jdbc.queryForObject(
                "select id from payment_gateway_matching_outbox where payment_event_id=?",
                Long.class, paymentId);
        jdbc.update("delete from deposit_payment_match_selections where deposit_claim_id=?", claimId);
        jdbc.update("delete from deposit_payment_matches where payment_event_id=?", paymentId);
        jdbc.update("update payment_gateway_events set matching_status='UNMATCHED', exception_code=NULL where id=?",
                paymentId);
        jdbc.update("update payment_gateway_matching_outbox set status='PENDING', available_at=? where id=?",
                Timestamp.from(Instant.now().minusSeconds(1)), outboxId);

        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        try (var executor = Executors.newFixedThreadPool(2)) {
            var first = executor.submit(() -> processConcurrently(outboxId, ready, start));
            var second = executor.submit(() -> processConcurrently(outboxId, ready, start));
            assertTrue(ready.await(5, TimeUnit.SECONDS));
            start.countDown();
            first.get(30, TimeUnit.SECONDS);
            second.get(30, TimeUnit.SECONDS);
        }

        assertEquals(1, jdbc.queryForObject(
                "select count(*) from deposit_payment_match_selections where deposit_claim_id=? and payment_event_id=?",
                Integer.class, claimId, paymentId));
        assertEquals(1, jdbc.queryForObject(
                "select count(*) from deposit_payment_matches where deposit_claim_id=? and payment_event_id=? "
                        + "and matching_result='EXACT'", Integer.class, claimId, paymentId));
        assertEquals("MATCHED", matchingStatus(eventId));
    }

    @Test
    void credentialRotationIsSignedAndCanBeSafelyRetried() throws Exception {
        JsonNode invitation = issueInvitation();
        KeyPair originalKey = newKeyPair();
        JsonNode device = enroll(invitation.get("enrollmentToken").asText(), originalKey);
        String deviceId = device.get("deviceIdentifier").asText();
        String oldKeyId = device.get("credentialKeyId").asText();
        KeyPair rotatedKey = newKeyPair();
        String path = "/api/v1/payment-gateway/devices/" + deviceId + "/credential:rotate";
        String body = objectMapper.writeValueAsString(java.util.Map.of(
                "publicKeyBase64", Base64.getEncoder().encodeToString(rotatedKey.getPublic().getEncoded())));
        SignedRequest initial = signPost(path, body, originalKey, oldKeyId);
        MvcResult rotated = mockMvc.perform(gatewayRequest(initial, body))
                .andExpect(status().isOk())
                .andReturn();
        String newKeyId = objectMapper.readTree(rotated.getResponse().getContentAsString())
                .get("credentialKeyId").asText();
        assertNotEquals(oldKeyId, newKeyId);

        SignedRequest retry = signPost(path, body, originalKey, oldKeyId);
        mockMvc.perform(gatewayRequest(retry, body)).andExpect(status().isOk());
        String heartbeatPath = "/api/v1/payment-gateway/devices/" + deviceId + "/heartbeat";
        String heartbeat = """
                {"applicationVersion":"0.1.0","pendingEventCount":0,"connectivity":"ONLINE",
                 "smsPermissionGranted":true,"lastSuccessfulSync":null}
                """;
        MvcResult heartbeatResponse = mockMvc.perform(
                gatewayRequest(signPost(heartbeatPath, heartbeat, rotatedKey, newKeyId), heartbeat))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode assignment = objectMapper.readTree(heartbeatResponse.getResponse().getContentAsString());
        assertEquals(1, assignment.get("assignmentVersion").asInt());
        assertEquals(accountId.longValue(), assignment.get("receivingBankAccountId").asLong());
        assertTrue(assignment.get("singleSimAuthorized").asBoolean());
        mockMvc.perform(gatewayRequest(signPost(heartbeatPath, heartbeat, originalKey, oldKeyId), heartbeat))
                .andExpect(status().isOk());
    }

    private int enrollConcurrently(String token, KeyPair keyPair, CountDownLatch ready, CountDownLatch start)
            throws Exception {
        ready.countDown();
        start.await();
        return mockMvc.perform(enrollmentRequest(token, keyPair)).andReturn().getResponse().getStatus();
    }

    private JsonNode issueInvitation() throws Exception {
        return issueInvitation(accountId, null, true);
    }

    private JsonNode issueInvitation(Long receivingAccountId, Long subscriptionId, boolean singleSimAuthorized)
            throws Exception {
        MvcResult result = mockMvc.perform(post("/api/v1/admin/payment-gateway/enrollments")
                .header("Authorization", adminToken)
                .header("Idempotency-Key", UUID.randomUUID().toString())
                .contentType(MediaType.APPLICATION_JSON)
                .content(invitationBody(receivingAccountId, subscriptionId, singleSimAuthorized)))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString());
    }

    private JsonNode enroll(String token, KeyPair keys) throws Exception {
        MvcResult result = mockMvc.perform(enrollmentRequest(token, keys))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString());
    }

    private MockHttpServletRequestBuilder enrollmentRequest(String token, KeyPair keys) throws Exception {
        return enrollmentRequest(token, keys, "Gateway " + runId);
    }

    private MockHttpServletRequestBuilder enrollmentRequest(String token, KeyPair keys, String displayName)
            throws Exception {
        String body = objectMapper.writeValueAsString(java.util.Map.of(
                "enrollmentToken", token,
                "displayName", displayName,
                "applicationVersion", "0.1.0",
                "publicKeyBase64", Base64.getEncoder().encodeToString(keys.getPublic().getEncoded())));
        return post("/api/v1/payment-gateway/enrollments")
                .with(request -> { request.setRemoteAddr(sourceAddress); return request; })
                .contentType(MediaType.APPLICATION_JSON)
                .content(body);
    }

    private MockHttpServletRequestBuilder gatewayRequest(SignedRequest signed, String body) {
        return post(signed.path())
                .contentType(MediaType.APPLICATION_JSON)
                .header(PaymentGatewayAuthenticationFilter.DEVICE_HEADER, signed.deviceId())
                .header(PaymentGatewayAuthenticationFilter.KEY_ID_HEADER, signed.keyId())
                .header(PaymentGatewayAuthenticationFilter.TIMESTAMP_HEADER, signed.timestamp())
                .header(PaymentGatewayAuthenticationFilter.NONCE_HEADER, signed.nonce())
                .header(PaymentGatewayAuthenticationFilter.SIGNATURE_HEADER, signed.signature())
                .content(body);
    }

    private SignedRequest signPost(String path, String body, KeyPair keyPair, String keyId) throws Exception {
        String timestamp = Long.toString(System.currentTimeMillis());
        String nonce = UUID.randomUUID().toString();
        byte[] requestBody = body.getBytes(StandardCharsets.UTF_8);
        byte[] canonical = PaymentGatewayRequestAuthenticationService.canonicalRequest(
                "POST", path, timestamp, nonce, keyId, requestBody);
        Signature signer = Signature.getInstance("SHA256withECDSA");
        signer.initSign(keyPair.getPrivate());
        signer.update(canonical);
        String signature = Base64.getUrlEncoder().withoutPadding().encodeToString(signer.sign());
        String deviceId = path.split("/")[5];
        return new SignedRequest(path, body, deviceId, keyId, timestamp, nonce, signature);
    }

    private String eventBody(String eventId, String reference) {
        return objectMapper.createObjectNode()
                .set("events", objectMapper.createArrayNode().add(eventNode(eventId, reference)))
                .toString();
    }

    private JsonNode eventNode(String eventId, String reference) {
        return eventNode(eventId, reference, new BigDecimal("25.00"), null,
                "PAYMENT", "INCOMING", null);
    }

    private JsonNode eventNode(String eventId, String reference, BigDecimal amount, String payerPhone,
            String eventKind, String direction, Instant providerAt) {
        ObjectNode event = objectMapper.createObjectNode()
                .put("eventId", eventId)
                .put("messageFingerprint", "a".repeat(64))
                .put("source", "TELEBIRR_SMS_UNTRUSTED")
                .put("verificationStatus", "UNVERIFIED")
                .put("eventKind", eventKind)
                .put("transactionDirection", direction)
                .put("providerTransactionReference", reference)
                .put("normalizedTransactionReference",
                        com.bakaroo.bingo.backend.feature.wallet.service.TelebirrReferenceNormalizer
                                .canonicalize(reference))
                .put("amount", amount)
                .put("currency", "ETB")
                .put("parserVersion", PaymentGatewayProviderSettingsService.PARSER_VERSION);
        event.put("assignmentVersion", 1);
        event.put("providerConfigurationVersion", providerConfigurationVersion);
        event.putNull("deviceSubscriptionId");
        if (payerPhone == null) {
            event.putNull("payerPhoneNumber");
        } else {
            event.put("payerPhoneNumber", payerPhone);
        }
        if (providerAt == null) {
            event.putNull("providerTransactionTimestamp");
        } else {
            event.put("providerTransactionTimestamp", providerAt.toString());
        }
        event.put("smsReceivedTimestamp", Instant.now().toString());
        event.putNull("deviceCapturedTimestamp");
        return event;
    }

    private TestGateway registerGateway() throws Exception {
        JsonNode invitation = issueInvitation();
        KeyPair keys = newKeyPair();
        return new TestGateway(enroll(invitation.get("enrollmentToken").asText(), keys), keys);
    }

    private String submitGatewayEvent(TestGateway gateway, String reference, BigDecimal amount,
            String payerPhone, String eventKind, String direction, Instant providerAt) throws Exception {
        return submitGatewayEvent(gateway, reference, amount, payerPhone, eventKind, direction,
                providerAt, "ACCEPTED");
    }

    private String submitGatewayEvent(TestGateway gateway, String reference, BigDecimal amount,
            String payerPhone, String eventKind, String direction, Instant providerAt, String expectedStatus)
            throws Exception {
        String eventId = UUID.randomUUID().toString();
        String path = "/api/v1/payment-gateway/devices/" + gateway.device().get("deviceIdentifier").asText()
                + "/events";
        String body = objectMapper.writeValueAsString(eventNode(eventId, reference, amount,
                payerPhone, eventKind, direction, providerAt));
        String keyId = gateway.device().get("credentialKeyId").asText();
        MvcResult result = mockMvc.perform(gatewayRequest(signPost(path, body, gateway.keys(), keyId), body))
                .andExpect(status().isOk())
                .andReturn();
        assertEquals(expectedStatus, objectMapper.readTree(result.getResponse().getContentAsString())
                .get("result").get("status").asText());
        return eventId;
    }

    private Long createDeposit(String reference, BigDecimal amount, Long receivingAccountId,
            User depositPlayer, String payerPhone) {
        return createDeposit(reference, amount, receivingAccountId, depositPlayer, payerPhone, null, null);
    }

    private Long createDeposit(String reference, BigDecimal amount, Long receivingAccountId,
            User depositPlayer, String payerPhone, String recipientAccountSuffix, Instant playerTransactionAt) {
        var result = walletService.submitDeposit(new BingoUserPrincipal(depositPlayer),
                new DepositClaimRequest(receivingAccountId, amount, "ETB", reference, payerPhone,
                        recipientAccountSuffix, playerTransactionAt),
                UUID.randomUUID().toString());
        depositClaimIds.add(result.body().id());
        return result.body().id();
    }

    private String matchingStatus(String eventId) {
        return eventString(eventId, "matching_status");
    }

    private String outboxStatus(String eventId) {
        return jdbc.queryForObject("""
                select o.status from payment_gateway_matching_outbox o
                join payment_gateway_events e on e.id=o.payment_event_id
                where e.event_identifier=?
                """, String.class, eventId);
    }

    private String eventString(String eventId, String column) {
        return jdbc.queryForObject("select " + column
                + " from payment_gateway_events where event_identifier=?", String.class, eventId);
    }

    private boolean processConcurrently(Long outboxId, CountDownLatch ready, CountDownLatch start) {
        ready.countDown();
        try {
            start.await();
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while synchronizing matching test", interrupted);
        }
        return matchingProcessor.process(outboxId);
    }

    private int eventCount(String eventId) {
        return jdbc.queryForObject(
                "select count(*) from payment_gateway_events where event_identifier=?", Integer.class, eventId);
    }

    private String submitSingle(String path, String body, KeyPair keys, String keyId) throws Exception {
        SignedRequest signed = signPost(path, body, keys, keyId);
        MvcResult response = mockMvc.perform(gatewayRequest(signed, body)).andExpect(status().isOk()).andReturn();
        return objectMapper.readTree(response.getResponse().getContentAsString())
                .get("result").get("status").asText();
    }

    private String submitConcurrently(SignedRequest signed, String body,
            CountDownLatch ready, CountDownLatch start) throws Exception {
        ready.countDown();
        start.await();
        MvcResult response = mockMvc.perform(gatewayRequest(signed, body))
                .andExpect(status().isOk())
                .andReturn();
        return objectMapper.readTree(response.getResponse().getContentAsString())
                .get("results").get(0).get("status").asText();
    }

    private String invitationBody(Long receivingAccountId) throws Exception {
        return invitationBody(receivingAccountId, null, true);
    }

    private String invitationBody(Long receivingAccountId, Long subscriptionId, boolean singleSimAuthorized)
            throws Exception {
        ObjectNode invitation = objectMapper.createObjectNode()
                .put("displayName", "Gateway " + runId)
                .put("receivingBankAccountId", receivingAccountId)
                .put("paymentProvider", "TELEBIRR")
                .put("singleSimAuthorized", singleSimAuthorized);
        if (subscriptionId == null) {
            invitation.putNull("receivingSubscriptionId");
        } else {
            invitation.put("receivingSubscriptionId", subscriptionId);
        }
        return objectMapper.writeValueAsString(invitation);
    }

    private User saveUser(UserRole role, String label) {
        String phone = String.format(java.util.Locale.ROOT, "09%08d",
                new java.security.SecureRandom().nextInt(100_000_000));
        User user = User.create(phoneNormalizer.normalize(phone), label,
                passwordEncoder.encode("GatewayTest!"), AccountStatus.ACTIVE, Set.of(role), Instant.now());
        if (role == UserRole.ADMIN) {
            user.replaceStaffRoles(Set.copyOf(staffRoleRepository.findAllById(Set.of("PAYMENT_GATEWAY_OPERATOR"))));
        } else if (role == UserRole.SUPPORT) {
            user.replaceStaffRoles(Set.copyOf(staffRoleRepository.findAllById(Set.of("CUSTOMER_SUPPORT"))));
        }
        return users.save(user);
    }

    private User saveStaffUser(UserRole identityRole, String roleKey, String label) {
        String phone = String.format(java.util.Locale.ROOT, "09%08d",
                new java.security.SecureRandom().nextInt(100_000_000));
        User user = User.create(phoneNormalizer.normalize(phone), label,
                passwordEncoder.encode("GatewayTest!"), AccountStatus.ACTIVE, Set.of(identityRole), Instant.now());
        user.replaceStaffRoles(Set.copyOf(staffRoleRepository.findAllById(Set.of(roleKey))));
        return users.save(user);
    }

    private void assertProviderReportRejected(String reportReference, String idempotencyKey,
            Instant coverageStart, Instant coverageEnd, List<? extends java.util.Map<String, String>> transactions)
            throws Exception {
        String request = objectMapper.writeValueAsString(java.util.Map.of(
                "receivingBankAccountId", accountId,
                "reportReference", reportReference,
                "coverageStart", coverageStart.toString(),
                "coverageEnd", coverageEnd.toString(),
                "transactions", transactions));
        mockMvc.perform(post("/api/v1/admin/payment-gateway/provider-reports/import")
                .header("Authorization", adminToken)
                .header("Idempotency-Key", idempotencyKey)
                .contentType(MediaType.APPLICATION_JSON)
                .content(request))
                .andExpect(status().isBadRequest());
    }

    private List<Long> activeTelebirrAccounts() {
        return jdbc.query("""
                select id from deposit_receiving_bank_accounts
                where lower(bank_name)='telebirr' and currency='ETB' and active=true
                order by id
                """, (row, index) -> row.getLong(1));
    }

    private void insertProviderReport(Long receivingAccountId, String reportReference,
            Instant coverageStart, Instant coverageEnd) {
        Instant importedAt = Instant.now();
        jdbc.update("""
                insert into payment_gateway_provider_report_imports
                    (receiving_bank_account_id, report_reference, idempotency_key,
                     request_fingerprint, coverage_start, coverage_end,
                     imported_by_user_id, imported_at, transaction_count)
                values (?, ?, ?, ?, ?, ?, ?, ?, 0)
                """, receivingAccountId, reportReference, "key-" + reportReference, "a".repeat(64),
                Timestamp.from(coverageStart), Timestamp.from(coverageEnd), admin.getId(),
                Timestamp.from(importedAt));
    }

    private LocalDate testBusinessDate(int dayOffset) {
        int offset = (int) (Long.parseLong(runId.substring(0, 8), 16) % 300);
        return LocalDate.of(2037, 1, 1).plusDays(offset + dayOffset);
    }

    private Long createAccount(Long userId, String bankName) {
        jdbc.update("""
                insert into deposit_receiving_bank_accounts
                    (bank_name, payment_provider_code, account_number_ciphertext, masked_account_number, account_holder_name,
                     currency, active, player_deposits_enabled, gateway_assignment_enabled,
                     created_by_user_id, updated_by_user_id,
                     created_at, updated_at)
                values (?, 'TELEBIRR', 'synthetic-ciphertext', '****1234', 'Gateway Test',
                        'ETB', true, true, true, ?, ?, ?, ?)
                """, bankName, userId, userId, Timestamp.from(Instant.now()), Timestamp.from(Instant.now()));
        return jdbc.queryForObject("select last_insert_id()", Long.class);
    }

    private KeyPair newKeyPair() throws Exception {
        KeyPairGenerator generator = KeyPairGenerator.getInstance("EC");
        generator.initialize(new ECGenParameterSpec("secp256r1"));
        return generator.generateKeyPair();
    }

    private record SignedRequest(String path, String body, String deviceId, String keyId, String timestamp,
            String nonce, String signature) {
    }

    private record TestGateway(JsonNode device, KeyPair keys) {
    }
}
