package com.bakaroo.bingo.backend.feature.wallet;

import com.bakaroo.bingo.backend.MySqlIntegrationTest;
import com.bakaroo.bingo.backend.feature.wallet.service.PaymentGatewayHealthMonitor;
import com.bakaroo.bingo.backend.feature.wallet.service.PaymentGatewayProcessingRunStore;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@SpringBootTest
@ActiveProfiles("test")
class PaymentGatewaySchemaIntegrationTest extends MySqlIntegrationTest {

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    PaymentGatewayHealthMonitor healthMonitor;

    @Autowired
    PaymentGatewayProcessingRunStore processingRunStore;

    private Long playerId;
    private Long staffOneId;
    private Long staffTwoId;
    private Long accountId;
    private Long otherAccountId;
    private Long deviceId;
    private final String suffix = UUID.randomUUID().toString().replace("-", "");

    @BeforeEach
    void createFixtures() {
        playerId = createUser("player");
        staffOneId = createUser("staff-a");
        staffTwoId = createUser("staff-b");
        accountId = createAccount("main");
        otherAccountId = createAccount("other");
        deviceId = createDevice(accountId);
    }

    @AfterEach
    void removeFixtures() {
        jdbc.update("delete from payment_gateway_operational_alerts where gateway_device_id=? "
                + "or subject_key in ('PARSER_FAILURES:PARSER_FAILURES','PROCESSING_BACKLOG:PROCESSING_BACKLOG_AGE',"
                + "'PROCESSING_BACKLOG:PROCESSING_BACKLOG','MATCHING_FAILURES:MATCHING_FAILURES')", deviceId);
        if (deviceId != null) {
            jdbc.update("delete from payment_gateway_exceptions where payment_event_id in "
                    + "(select id from payment_gateway_events where gateway_device_id=?)", deviceId);
            jdbc.update("delete from deposit_accounting_journals where deposit_claim_id in "
                    + "(select id from deposit_claims where player_id=?)", playerId);
            jdbc.update("delete from wallet_transactions where wallet_id in "
                    + "(select id from wallets where owner_id=?)", playerId);
            jdbc.update("delete from wallets where owner_id=?", playerId);
            jdbc.update("delete from deposit_verification_attempts where deposit_claim_id in "
                    + "(select id from deposit_claims where player_id=?)", playerId);
            jdbc.update("delete from deposit_payment_match_selections where deposit_claim_id in "
                    + "(select id from deposit_claims where player_id=?)", playerId);
            jdbc.update("delete from deposit_payment_matches where deposit_claim_id in "
                    + "(select id from deposit_claims where player_id=?)", playerId);
            jdbc.update("delete from payment_gateway_matching_outbox where payment_event_id in "
                    + "(select id from payment_gateway_events where gateway_device_id=?)", deviceId);
            jdbc.update("delete from payment_gateway_events where gateway_device_id=?", deviceId);
            jdbc.update("delete from payment_gateway_device_assignments where device_id=?", deviceId);
            jdbc.update("delete from payment_gateway_devices where id=?", deviceId);
        }
        if (playerId != null) {
            jdbc.update("delete from deposit_claims where player_id=?", playerId);
        }
        if (accountId != null) {
            jdbc.update("delete from deposit_receiving_bank_accounts where id in (?,?)", accountId, otherAccountId);
        }
        if (playerId != null) {
            jdbc.update("delete from users where id in (?,?,?)", playerId, staffOneId, staffTwoId);
        }
    }

    @Test
    void migrationsAreAppliedAndProviderReferenceIsUniquePerReceivingAccount() {
        assertEquals(1, jdbc.queryForObject(
                "select count(*) from flyway_schema_history where version='116' and success=true", Integer.class));
        assertEquals(1, jdbc.queryForObject(
                "select count(*) from flyway_schema_history where version='117' and success=true", Integer.class));
        assertEquals(1, jdbc.queryForObject(
                "select count(*) from flyway_schema_history where version='120' and success=true", Integer.class));
        assertEquals(1, jdbc.queryForObject(
                "select count(*) from flyway_schema_history where version='121' and success=true", Integer.class));
        assertEquals(1, jdbc.queryForObject(
                "select count(*) from flyway_schema_history where version='124' and success=true", Integer.class));
        assertEquals(1, jdbc.queryForObject(
                "select count(*) from flyway_schema_history where version='127' and success=true", Integer.class));
        assertEquals(1, jdbc.queryForObject(
                "select count(*) from flyway_schema_history where version='128' and success=true", Integer.class));
        assertEquals(1, jdbc.queryForObject(
                "select count(*) from flyway_schema_history where version='129' and success=true", Integer.class));
        assertEquals(1, jdbc.queryForObject(
                "select count(*) from flyway_schema_history where version='131' and success=true", Integer.class));
        assertEquals(1, jdbc.queryForObject(
                "select count(*) from flyway_schema_history where version='133' and success=true", Integer.class));
        assertEquals(1, jdbc.queryForObject(
                "select count(*) from flyway_schema_history where version='134' and success=true", Integer.class));
        assertEquals(1, jdbc.queryForObject(
                "select count(*) from flyway_schema_history where version='135' and success=true", Integer.class));
        assertEquals(1, jdbc.queryForObject(
                "select count(*) from flyway_schema_history where version='136' and success=true", Integer.class));
        assertEquals(1, jdbc.queryForObject(
                "select count(*) from flyway_schema_history where version='150' and success=true", Integer.class));
        assertEquals(3, jdbc.queryForObject(
                "select count(*) from payment_provider_registry where provider_code in "
                        + "('TELEBIRR','CBE_BIRR','M_PESA')", Integer.class));
        assertEquals(2, jdbc.queryForObject("""
                select count(*) from payment_provider_registry
                where provider_code in ('CBE_BIRR','M_PESA')
                  and integration_status='NOT_INTEGRATED' and administratively_enabled=false
                  and json_length(supported_currencies)=0 and json_length(supported_integration_methods)=0
                  and sms_parsing_supported=false and payment_matching_supported=false
                  and trusted_verification_supported=false and automatic_approval_eligible=false
                  and reconciliation_supported=false and deposits_available=false and withdrawals_available=false
                """, Integer.class));
        assertEquals(2, jdbc.queryForObject("""
                select count(*) from information_schema.statistics
                where table_schema=database() and table_name='deposit_claims'
                  and index_name='uk_deposit_claims_provider_reference' and non_unique=0
                  and column_name in ('payment_provider','normalized_payment_reference')
                """, Integer.class));
        assertEquals(1, jdbc.queryForObject("""
                select count(*) from payment_gateway_provider_configuration_history
                where provider_name='TELEBIRR' and configuration_version=(
                    select configuration_version from payment_gateway_provider_settings where provider_name='TELEBIRR')
                  and provider_timezone='Africa/Addis_Ababa'
                """, Integer.class));
        assertEquals(1, jdbc.queryForObject("""
                select count(*) from information_schema.tables
                where table_schema=database() and table_name='payment_gateway_event_delivery_conflicts'
                """, Integer.class));
        assertEquals(45, jdbc.queryForObject("select stale_after_minutes from payment_gateway_health_settings where id=1", Integer.class));
        assertEquals(1, jdbc.queryForObject("""
                select count(*) from information_schema.columns
                where table_schema=database() and table_name='payment_gateway_devices'
                  and column_name='sms_permission_available'
                """, Integer.class));
        assertEquals("telebirr-incoming-template-v3", jdbc.queryForObject("""
                select supported_parser_version from payment_gateway_provider_settings
                where provider_name='TELEBIRR'
                """, String.class));

        insertEvent("event-a", "same-reference", accountId);
        long maskedEventId = insertEvent("event-masked-payer", "masked-payer-reference", accountId);
        jdbc.update("update payment_gateway_events set payer_phone_masked=? where id=?",
                "2519****2426", maskedEventId);
        assertEquals("2519****2426", jdbc.queryForObject(
                "select payer_phone_masked from payment_gateway_events where id=?",
                String.class, maskedEventId));
        assertThrows(DataIntegrityViolationException.class,
                () -> insertEvent("event-b", "same-reference", accountId));
        insertEvent("event-reversal", "same-reference", accountId, deviceId, "REVERSAL");
        assertThrows(DataIntegrityViolationException.class,
                () -> insertEvent("event-reversal-two", "same-reference", accountId, deviceId, "REVERSAL"));
        assertThrows(DataIntegrityViolationException.class,
                () -> insertEvent("event-a", "another-reference", accountId));
        assertThrows(DataIntegrityViolationException.class, () -> jdbc.update(
                "insert into payment_gateway_events (event_identifier,gateway_device_id,payment_provider,"
                        + "receiving_bank_account_id,normalized_transaction_reference,backend_received_at,"
                        + "created_at,updated_at) values (?,?, 'TELEBIRR', ?, ?, ?, ?, ?)",
                eventId("event-a"), deviceId, accountId, ref("different-reference"), now(), now(), now()));

        // The same provider reference remains valid for a distinct receiving account.
        Long otherDevice = createDevice(otherAccountId);
        try {
            insertEvent("event-c", "same-reference", otherAccountId, otherDevice);
        } finally {
            jdbc.update("delete from payment_gateway_events where gateway_device_id=?", otherDevice);
            jdbc.update("delete from payment_gateway_device_assignments where device_id=?", otherDevice);
            jdbc.update("delete from payment_gateway_devices where id=?", otherDevice);
        }
    }

    @Test
    void unsupportedReversalDiagnosticCreatesAndClearsDeduplicatedDeviceAlert() {
        jdbc.update("update payment_gateway_devices set unsupported_reversal_count=2 where id=?", deviceId);
        healthMonitor.refresh();
        assertEquals(1, jdbc.queryForObject("""
                select count(*) from payment_gateway_operational_alerts
                where gateway_device_id=? and alert_type='UNSUPPORTED_REVERSAL_MESSAGES' and status='OPEN'
                """, Integer.class, deviceId));

        jdbc.update("update payment_gateway_devices set unsupported_reversal_count=0 where id=?", deviceId);
        healthMonitor.refresh();
        assertEquals("RESOLVED", jdbc.queryForObject("""
                select status from payment_gateway_operational_alerts
                where gateway_device_id=? and alert_type='UNSUPPORTED_REVERSAL_MESSAGES'
                """, String.class, deviceId));
    }

    @Test
    void healthAlertsAreDeduplicatedAndResolveWhenPersistedFailureSignalsClear() {
        long eventId = insertEvent("health-parser-failure", "health-parser-failure", accountId);
        jdbc.update("update payment_gateway_events set parsing_status='FAILED' where id=?", eventId);
        jdbc.update("""
                insert into payment_gateway_matching_outbox
                    (payment_event_id,status,attempt_count,available_at,created_at,updated_at)
                values (?,'PENDING',0,?,?,?)
                """, eventId, Timestamp.from(Instant.now().minusSeconds(600)), now(), now());
        jdbc.update("""
                update payment_gateway_devices
                set last_heartbeat_at=?, last_successful_event_delivery_at=?, pending_event_count=1
                where id=?
                """, now(), Timestamp.from(Instant.now().minusSeconds(7200)), deviceId);

        healthMonitor.refresh();
        healthMonitor.refresh();

        assertAlertIsOpen("PARSER_FAILURES", "PARSER_FAILURES:PARSER_FAILURES");
        assertAlertIsOpen("MESSAGE_DELIVERY_STALLED", "MESSAGE_DELIVERY_STALLED:DEVICE:" + deviceId);
        assertAlertIsOpen("PROCESSING_BACKLOG", "PROCESSING_BACKLOG:PROCESSING_BACKLOG_AGE");
        assertEquals(2, jdbc.queryForObject("""
                select occurrence_count from payment_gateway_operational_alerts
                where alert_type='PARSER_FAILURES' and subject_key='PARSER_FAILURES:PARSER_FAILURES'
                """, Long.class));

        jdbc.update("update payment_gateway_events set parsing_status='PARSED' where id=?", eventId);
        jdbc.update("update payment_gateway_matching_outbox set status='COMPLETED' where payment_event_id=?", eventId);
        jdbc.update("""
                update payment_gateway_devices
                set last_successful_event_delivery_at=?, pending_event_count=0 where id=?
                """, now(), deviceId);
        healthMonitor.refresh();

        assertEquals("RESOLVED", jdbc.queryForObject("""
                select status from payment_gateway_operational_alerts
                where alert_type='PARSER_FAILURES' and subject_key='PARSER_FAILURES:PARSER_FAILURES'
                """, String.class));
        assertEquals("RESOLVED", jdbc.queryForObject("""
                select status from payment_gateway_operational_alerts
                where alert_type='MESSAGE_DELIVERY_STALLED' and subject_key=?
                """, String.class, "MESSAGE_DELIVERY_STALLED:DEVICE:" + deviceId));
    }

    @Test
    void concurrentSchedulerStartsAcquireOnlyOnePersistentLease() throws Exception {
        String processKey = "payment-gateway-matching-recovery";
        String firstOwner = UUID.randomUUID().toString();
        String secondOwner = UUID.randomUUID().toString();
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        try (var executor = Executors.newFixedThreadPool(2)) {
            var first = executor.submit(() -> acquire(processKey, firstOwner, ready, start));
            var second = executor.submit(() -> acquire(processKey, secondOwner, ready, start));
            assertTrue(ready.await(5, java.util.concurrent.TimeUnit.SECONDS));
            start.countDown();
            Long firstRun = first.get(10, java.util.concurrent.TimeUnit.SECONDS);
            Long secondRun = second.get(10, java.util.concurrent.TimeUnit.SECONDS);
            assertEquals(1, java.util.stream.Stream.of(firstRun, secondRun).filter(java.util.Objects::nonNull).count());
            String owner = firstRun == null ? secondOwner : firstOwner;
            Long runId = firstRun == null ? secondRun : firstRun;
            processingRunStore.finish(processKey, owner, runId, "SUCCEEDED", 0, 0, 0, 0, 0L, null, null);
        }
    }

    private Long acquire(String processKey, String owner, CountDownLatch ready, CountDownLatch start)
            throws InterruptedException {
        ready.countDown();
        assertTrue(start.await(5, java.util.concurrent.TimeUnit.SECONDS));
        return processingRunStore.start(processKey, owner, "SCHEDULED", null, 300);
    }

    private void assertAlertIsOpen(String type, String subject) {
        assertEquals("OPEN", jdbc.queryForObject("""
                select status from payment_gateway_operational_alerts
                where alert_type=? and subject_key=?
                """, String.class, type, subject));
    }

    @Test
    void eventMustUseItsEnrolledDeviceAccountAndCannotBeMarkedAsVerifiedSms() {
        assertThrows(DataIntegrityViolationException.class,
                () -> insertEvent("wrong-account", "reference-a", otherAccountId));
        assertThrows(DataIntegrityViolationException.class,
                () -> insertEvent("missing-device", "reference-b", accountId, Long.MAX_VALUE));

        assertThrows(org.springframework.jdbc.UncategorizedSQLException.class, () -> jdbc.update(
                "insert into payment_gateway_events (event_identifier,gateway_device_id,payment_provider,"
                        + "receiving_bank_account_id,normalized_transaction_reference,backend_received_at,"
                        + "created_at,updated_at,verification_status) values (?,?,?,?,?,?,?,?,'VERIFIED')",
                eventId("verified-sms"), deviceId, "TELEBIRR", accountId, ref("verified-ref"), now(), now(), now()));

        assertThrows(org.springframework.jdbc.UncategorizedSQLException.class, () -> jdbc.update(
                "insert into payment_gateway_events (event_identifier,gateway_device_id,payment_provider,"
                        + "receiving_bank_account_id,backend_received_at,created_at,updated_at,"
                        + "payer_phone_fingerprint,payer_phone_fingerprint_key_id) "
                        + "values (?,?,'TELEBIRR',?,?,?,?,?,?)",
                eventId("phone-without-retention"), deviceId, accountId, now(), now(), now(),
                "A".repeat(64), "test-key"));
        Timestamp receivedAt = now();
        jdbc.update("insert into payment_gateway_events (event_identifier,gateway_device_id,payment_provider,"
                        + "receiving_bank_account_id,backend_received_at,created_at,updated_at,"
                        + "payer_phone_fingerprint,payer_phone_fingerprint_key_id,"
                        + "payer_phone_fingerprint_expires_at) values (?,?,'TELEBIRR',?,?,?,?,?,?,?)",
                eventId("phone-with-expiry"), deviceId, accountId, receivedAt, receivedAt, receivedAt,
                "B".repeat(64), "test-key", Timestamp.from(Instant.now().plusSeconds(86_400)));
    }

    @Test
    void trustedVerificationUsesExistingAttemptSchemaWithoutPromotingSmsEvent() {
        long claimId = createClaim("verification-claim");
        long eventId = insertEvent("verification-event", "verification-reference", accountId);
        Timestamp verifiedAt = now();
        jdbc.update("insert into deposit_payment_matches (deposit_claim_id,payment_event_id,matching_result,"
                        + "matched_at,created_at,updated_at) values (?,?,'EXACT',?,?,?)",
                claimId, eventId, verifiedAt, verifiedAt, verifiedAt);
        assertThrows(org.springframework.jdbc.UncategorizedSQLException.class, () -> jdbc.update(
                "insert into deposit_verification_attempts (deposit_claim_id,reviewer_user_id,outcome,"
                        + "evidence_source,created_at,payment_event_id,verification_method,evidence_reference,"
                        + "verified_at,responsible_system) values (?,null,'MATCHED','TELEBIRR_PROVIDER_API',?,?,?,?,?,?)",
                claimId, verifiedAt, eventId, "PROVIDER_API", "trusted-provider-tx", verifiedAt, "telebirr-api"));

        jdbc.update("insert into deposit_verification_attempts (deposit_claim_id,reviewer_user_id,outcome,"
                        + "evidence_source,created_at,verification_method,evidence_reference,verified_at,"
                        + "responsible_system) values (?,null,'MATCHED','TELEBIRR_PROVIDER_API',?,"
                        + "'PROVIDER_API','trusted-provider-tx',?,'telebirr-api')",
                claimId, verifiedAt, verifiedAt);

        assertEquals("UNVERIFIED", jdbc.queryForObject(
                "select verification_status from payment_gateway_events where id=?", String.class, eventId));
        assertEquals(1, jdbc.queryForObject(
                "select count(*) from deposit_verification_attempts where deposit_claim_id=? "
                        + "and outcome='MATCHED' and payment_event_id is null",
                Integer.class, claimId));
        assertThrows(org.springframework.jdbc.UncategorizedSQLException.class, () -> jdbc.update(
                "insert into deposit_verification_attempts (deposit_claim_id,reviewer_user_id,outcome,"
                        + "evidence_source,created_at,payment_event_id,verification_method) "
                        + "values (?,null,'MATCHED','SMS_MATCH',? ,?,'MANUAL_STATEMENT')",
                claimId, verifiedAt, eventId));
        assertThrows(org.springframework.jdbc.UncategorizedSQLException.class, () -> jdbc.update(
                "insert into deposit_verification_attempts (deposit_claim_id,reviewer_user_id,outcome,"
                        + "evidence_source,created_at,verification_method) "
                        + "values (?,null,'NOT_MATCHED','MANUAL_REVIEW',?,'MANUAL_STATEMENT')",
                claimId, verifiedAt));
    }

    @Test
    void candidateMatchesAllowAmbiguityButSelectionAndJournalAreOneToOne() {
        long firstClaim = createClaim("claim-one");
        long secondClaim = createClaim("claim-two");
        long ambiguousClaim = createClaim("claim-ambiguous");
        long eventId = insertEvent("credit-event", "credit-reference", accountId);
        long secondEventId = insertEvent("credit-event-two", "credit-reference-two", accountId);
        Timestamp now = now();
        jdbc.update("insert into deposit_payment_matches (deposit_claim_id,payment_event_id,matching_result,"
                        + "matched_at,created_at,updated_at) values (?,?, 'EXACT', ?, ?, ?)",
                firstClaim, eventId, now, now, now);
        jdbc.update("insert into deposit_payment_matches (deposit_claim_id,payment_event_id,matching_result,"
                        + "matched_at,created_at,updated_at) values (?,?, 'AMBIGUOUS', ?, ?, ?)",
                ambiguousClaim, eventId, now, now, now);
        jdbc.update("insert into deposit_payment_matches (deposit_claim_id,payment_event_id,matching_result,"
                        + "matched_at,created_at,updated_at) values (?,?, 'EXACT', ?, ?, ?)",
                secondClaim, eventId, now, now, now);
        jdbc.update("insert into deposit_payment_matches (deposit_claim_id,payment_event_id,matching_result,"
                        + "matched_at,created_at,updated_at) values (?,?, 'EXACT', ?, ?, ?)",
                firstClaim, secondEventId, now, now, now);

        assertEquals(3, jdbc.queryForObject(
                "select count(*) from deposit_payment_matches where payment_event_id=?",
                Integer.class, eventId));
        selectMatch(firstClaim, eventId, "EXACT", staffOneId);
        assertThrows(org.springframework.jdbc.UncategorizedSQLException.class,
                () -> selectMatch(ambiguousClaim, eventId, "AMBIGUOUS", staffTwoId));
        assertThrows(DataIntegrityViolationException.class,
                () -> selectMatch(secondClaim, eventId, "EXACT", staffTwoId));
        assertThrows(DataIntegrityViolationException.class,
                () -> selectMatch(firstClaim, secondEventId, "EXACT", staffTwoId));

        insertDepositJournal(firstClaim, eventId, "journal-one");
        assertThrows(DataIntegrityViolationException.class,
                () -> insertDepositJournal(secondClaim, eventId, "journal-two"));
        assertEquals(1, jdbc.queryForObject("select count(*) from deposit_accounting_journals "
                + "where payment_event_id=?", Integer.class, eventId));
    }

    @Test
    void sameDepositCannotReceiveAnotherCreditUnderADifferentOperationId() {
        long claimId = createClaim("single-credit");
        jdbc.update("insert into wallets (owner_id,currency,available_balance,version,created_at,updated_at) "
                        + "values (?,'ETB',0.00,0,?,?)",
                playerId, now(), now());
        long walletId = jdbc.queryForObject("select id from wallets where owner_id=?", Long.class, playerId);

        insertDepositCredit(walletId, claimId, UUID.randomUUID().toString());
        assertThrows(DataIntegrityViolationException.class,
                () -> insertDepositCredit(walletId, claimId, UUID.randomUUID().toString()));
        assertEquals(1, jdbc.queryForObject("select count(*) from wallet_transactions "
                + "where transaction_type='DEPOSIT_CREDIT' and reference_type='DEPOSIT_CLAIM' "
                + "and reference_id=?", Integer.class, claimId));
    }

    @Test
    void concurrentDuplicateTransactionReferencesHaveOneWinner() throws Exception {
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            Future<Boolean> first = executor.submit(() -> concurrentInsert("concurrent-a", ready, start));
            Future<Boolean> second = executor.submit(() -> concurrentInsert("concurrent-b", ready, start));
            ready.await();
            start.countDown();
            assertTrue(first.get() ^ second.get());
            assertEquals(1, jdbc.queryForObject("select count(*) from payment_gateway_events "
                    + "where normalized_transaction_reference=?", Integer.class, ref("race-ref")));
        } finally {
            start.countDown();
            executor.shutdownNow();
        }
    }

    private boolean concurrentInsert(String eventName, CountDownLatch ready, CountDownLatch start)
            throws InterruptedException {
        ready.countDown();
        start.await();
        try {
            insertEvent(eventName, "race-ref", accountId);
            return true;
        } catch (DataIntegrityViolationException duplicate) {
            return false;
        }
    }

    private long createUser(String label) {
        String phone = "2519" + String.format(java.util.Locale.ROOT, "%08d",
                new java.security.SecureRandom().nextInt(100_000_000));
        String referralCode = UUID.randomUUID().toString().replace("-", "")
                .substring(0, 6).toUpperCase(java.util.Locale.ROOT);
        jdbc.update("insert into users (normalized_phone,display_name,password_hash,status,referral_code,"
                        + "created_at,updated_at) values (?,?,?,'ACTIVE',?,?,?)",
                phone,
                label + suffix.substring(0, 6), "test-hash-not-a-credential", referralCode, now(), now());
        return jdbc.queryForObject("select id from users where normalized_phone=?",
                Long.class, phone);
    }

    private long createAccount(String label) {
        jdbc.update("insert into deposit_receiving_bank_accounts (bank_name,payment_provider_code,account_number_ciphertext,"
                        + "masked_account_number,account_holder_name,currency,active,player_deposits_enabled,"
                        + "created_by_user_id,updated_by_user_id,created_at,updated_at) "
                        + "values ('Test Bank','TELEBIRR','test-ciphertext','****1234','Test Holder','ETB',true,true,?,?,?,?)",
                playerId, playerId, now(), now());
        return jdbc.queryForObject("select id from deposit_receiving_bank_accounts "
                        + "where created_by_user_id=? order by id desc limit 1", Long.class, playerId);
    }

    private long createDevice(long receivingAccountId) {
        String identifier = "gateway-" + suffix + "-" + receivingAccountId;
        Timestamp registeredAt = now();
        jdbc.update("insert into payment_gateway_devices (device_identifier,display_name,payment_provider,"
                        + "receiving_bank_account_id,assignment_version,single_sim_authorized,status,registered_at,"
                        + "registered_by_user_id,created_at,updated_at) "
                        + "values (?,?,'TELEBIRR',?,1,true,'ACTIVE',?,?,?,?)",
                identifier, "Test gateway", receivingAccountId, registeredAt, staffOneId, registeredAt, registeredAt);
        Long id = jdbc.queryForObject("select id from payment_gateway_devices where device_identifier=?",
                Long.class, identifier);
        jdbc.update("insert into payment_gateway_device_assignments (device_id,assignment_version,payment_provider,"
                        + "receiving_bank_account_id,single_sim_authorized,valid_from,changed_by_user_id,created_at) "
                        + "values (?,1,'TELEBIRR',?,true,?,?,?)",
                id, receivingAccountId, registeredAt, staffOneId, registeredAt);
        return id;
    }

    private long createClaim(String label) {
        String operationId = UUID.randomUUID().toString();
        String reference = ref(label);
        jdbc.update("insert into deposit_claims (player_id,submitted_cash_amount,currency,conversion_rate_snapshot,"
                        + "calculated_credit_amount,normalized_telebirr_reference,payment_provider,"
                        + "normalized_payment_reference,status,submitted_at,operation_id,receiving_bank_account_id) "
                        + "values (?,10.00,'ETB',1.000000,10.00,?,'TELEBIRR',?,'PENDING',?,?,?)",
                playerId, reference,
                com.bakaroo.bingo.backend.feature.wallet.service.TelebirrReferenceNormalizer
                        .canonicalize(reference),
                now(), operationId, accountId);
        return jdbc.queryForObject("select id from deposit_claims where normalized_telebirr_reference=?",
                Long.class, reference);
    }

    private long insertEvent(String eventName, String transactionReference, long receivingAccountId) {
        return insertEvent(eventName, transactionReference, receivingAccountId, deviceId);
    }

    private long insertEvent(String eventName, String transactionReference, long receivingAccountId, long sourceDeviceId) {
        return insertEvent(eventName, transactionReference, receivingAccountId, sourceDeviceId, "PAYMENT");
    }

    private long insertEvent(String eventName, String transactionReference, long receivingAccountId,
            long sourceDeviceId, String eventKind) {
        String identifier = eventId(eventName);
        jdbc.update("insert into payment_gateway_events (event_identifier,gateway_device_id,payment_provider,"
                        + "receiving_bank_account_id,provider_transaction_reference,normalized_transaction_reference,"
                        + "event_kind,amount,currency,backend_received_at,created_at,updated_at) "
                        + "values (?,?,'TELEBIRR',?,?,?,?,10.00,'ETB',?,?,?)",
                identifier, sourceDeviceId, receivingAccountId, transactionReference, ref(transactionReference),
                eventKind,
                now(), now(), now());
        return jdbc.queryForObject("select id from payment_gateway_events where event_identifier=?", Long.class, identifier);
    }

    private void insertDepositJournal(long claimId, long eventId, String reference) {
        // This schema fixture models a legacy journal, not a new verified posting.
        jdbc.update("insert into deposit_accounting_journals (deposit_claim_id,posting_reference,currency,simulated,"
                        + "verifier_user_id,approver_user_id,created_at,payment_event_id,evidence_policy_version) "
                        + "values (?,?,'ETB',true,?,?,?,?,0)",
                claimId, reference + suffix.substring(0, 6), staffOneId, staffTwoId, now(), eventId);
    }

    private void selectMatch(long claimId, long eventId, String matchingResult, long actorId) {
        jdbc.update("insert into deposit_payment_match_selections "
                        + "(deposit_claim_id,payment_event_id,matching_result,selected_at,selected_by_user_id,"
                        + "selection_reason) values (?,?,?,?,?,'Synthetic schema test selection')",
                claimId, eventId, matchingResult, now(), actorId);
    }

    private void insertDepositCredit(long walletId, long claimId, String operationId) {
        jdbc.update("insert into wallet_transactions "
                        + "(wallet_id,operation_id,transaction_type,amount,balance_before,balance_after,"
                        + "transferable_balance_before,transferable_balance_after,promotional_balance_before,"
                        + "promotional_balance_after,currency,reference_type,reference_id,created_at) "
                        + "values (?,?,'DEPOSIT_CREDIT',10.00,0.00,10.00,0.00,10.00,0.00,0.00,"
                        + "'ETB','DEPOSIT_CLAIM',?,?)",
                walletId, operationId, claimId, now());
    }

    private String eventId(String label) {
        return UUID.nameUUIDFromBytes((suffix + label).getBytes(java.nio.charset.StandardCharsets.UTF_8)).toString();
    }

    private String ref(String value) {
        return (suffix + value).toUpperCase(java.util.Locale.ROOT).substring(0, Math.min(120, suffix.length() + value.length()));
    }

    private Timestamp now() {
        return Timestamp.from(Instant.now());
    }
}
