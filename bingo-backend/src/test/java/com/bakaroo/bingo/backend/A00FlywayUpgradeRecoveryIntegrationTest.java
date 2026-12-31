package com.bakaroo.bingo.backend;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.FlywayException;
import org.flywaydb.core.api.MigrationInfo;
import org.flywaydb.core.api.MigrationVersion;
import com.bakaroo.bingo.backend.config.V59MigrationSafetyCallback;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.AfterAll;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import java.net.URI;
import java.util.concurrent.TimeUnit;

/** Runs first and resets only bingo_qa_maven_test before testing upgrades and recovery. */
class A00FlywayUpgradeRecoveryIntegrationTest extends MySqlIntegrationTest {

    @AfterAll
    static void restoreTheGuardedDisposableSchemaForTheRemainingTests() {
        TestDatabase testDatabase = requireIsolatedTestDatabase();
        Flyway flyway = Flyway.configure()
                .callbacks(new V59MigrationSafetyCallback())
                .dataSource(new DriverManagerDataSource(
                        testDatabase.url(), testDatabase.username(), testDatabase.password()))
                .locations("classpath:db/migration/common", "classpath:db/migration/test", "classpath:db/migration/history-release")
                .defaultSchema(DATABASE)
                .schemas(DATABASE)
                .cleanDisabled(false)
                .load();
        flyway.clean();
        flyway.migrate();
        flyway.validate();
    }

    @Test
    void upgradeFromV55ReservesEveryHistoricalReferenceAndFlagsAmbiguousLegacyRows() {
        TestDatabase testDatabase = requireIsolatedTestDatabase();
        DataSource dataSource = new DriverManagerDataSource(
                testDatabase.url(), testDatabase.username(), testDatabase.password());
        Flyway current = Flyway.configure()
                .callbacks(new V59MigrationSafetyCallback())
                .dataSource(dataSource)
                .locations("classpath:db/migration/common", "classpath:db/migration/test", "classpath:db/migration/history-release")
                .defaultSchema(DATABASE)
                .schemas(DATABASE)
                .cleanDisabled(false)
                .load();
        current.clean();
        Flyway throughV55 = Flyway.configure()
                .dataSource(dataSource)
                .locations("classpath:db/migration/common", "classpath:db/migration/test", "classpath:db/migration/history-release")
                .defaultSchema(DATABASE)
                .schemas(DATABASE)
                .target(MigrationVersion.fromVersion("55"))
                .load();
        throughV55.migrate();

        JdbcTemplate jdbc = new JdbcTemplate(dataSource);
        jdbc.update("""
                insert into users (normalized_phone, display_name, password_hash, status, referral_code,
                                   created_at, updated_at)
                values ('09119990001', 'Legacy withdrawal fixture', 'not-a-login-hash', 'ACTIVE', 'LEG001',
                        now(6), now(6))
                """);
        Long playerId = jdbc.queryForObject("select id from users where normalized_phone='09119990001'", Long.class);
        Long reviewerId = playerId;
        long first = insertCompletedWithdrawal(jdbc, playerId, reviewerId, "Legacy-Ref", "LEGACY-REF",
                "TELEBIRR", null, "TELEBIRR");
        long second = insertCompletedWithdrawal(jdbc, playerId, reviewerId, " legacy-ref ", null,
                "TELEBIRR", null, "TELEBIRR");
        long sameReferenceDifferentProvider = insertCompletedWithdrawal(jdbc, playerId, reviewerId,
                "LEGACY-REF", "LEGACY-REF", "BANK", "Example Bank", "EXAMPLE BANK");
        long unknownBankProvider = insertCompletedWithdrawal(jdbc, playerId, reviewerId,
                "Provider-Unknown", null, "BANK", "", "");
        long missingReference = insertCompletedWithdrawal(jdbc, playerId, reviewerId,
                null, null, "TELEBIRR", null, null);

        current.migrate();
        assertDoesNotThrow(current::validate);
        assertEquals("AMBIGUOUS_LEGACY", jdbc.queryForObject("""
                select reservation_status from withdrawal_transfer_reference_reservations_v57
                where provider_key='TELEBIRR' and normalized_reference='LEGACYREF'
                """, String.class));
        Long telebirrReservation = jdbc.queryForObject("""
                select id from withdrawal_transfer_reference_reservations_v57
                where provider_key='TELEBIRR' and normalized_reference='LEGACYREF'
                """, Long.class);
        assertEquals(2, jdbc.queryForObject("""
                select count(*) from withdrawal_transfer_reference_reservation_sources_v57
                where reservation_id=? and withdrawal_request_id in (?, ?)
                """, Integer.class, telebirrReservation, first, second));
        assertEquals("RESERVED", jdbc.queryForObject("""
                select reservation_status from withdrawal_transfer_reference_reservations_v57
                where provider_key='EXAMPLE BANK' and normalized_reference='LEGACYREF'
                """, String.class));
        assertEquals("AMBIGUOUS_LEGACY", jdbc.queryForObject("""
                select reservation_status from withdrawal_transfer_reference_reservations_v57
                where provider_key='*' and normalized_reference='PROVIDERUNKNOWN'
                """, String.class));
        assertEquals(1, jdbc.queryForObject("""
                select count(*) from withdrawal_transfer_reference_reservation_sources_v57
                where withdrawal_request_id=?
                """, Integer.class, unknownBankProvider));
        assertEquals(1, jdbc.queryForObject("""
                select count(*) from withdrawal_transfer_reference_reservation_sources_v57
                where withdrawal_request_id=?
                """, Integer.class, sameReferenceDifferentProvider));
        assertEquals(1, jdbc.queryForObject("""
                select count(*) from withdrawal_transfer_reference_migration_issues
                where withdrawal_request_id=? and issue_code='COMPLETED_WITHOUT_REFERENCE'
                """, Integer.class, missingReference));
        assertEquals(" legacy-ref ", jdbc.queryForObject(
                "select transfer_reference from wallet_withdrawal_requests where id=?", String.class, second));
        assertEquals(5, jdbc.queryForObject(
                "select count(*) from wallet_withdrawal_requests where status='COMPLETED'", Integer.class));
    }

    @Test
    void upgradeFromV111StagesClosedSessionsWithoutRewritingFinancialRecords() {
        TestDatabase testDatabase = requireIsolatedTestDatabase();
        DataSource dataSource = new DriverManagerDataSource(
                testDatabase.url(), testDatabase.username(), testDatabase.password());
        Flyway current = Flyway.configure()
                .callbacks(new V59MigrationSafetyCallback())
                .dataSource(dataSource)
                .locations("classpath:db/migration/common", "classpath:db/migration/test", "classpath:db/migration/history-release")
                .defaultSchema(DATABASE)
                .schemas(DATABASE)
                .cleanDisabled(false)
                .load();
        current.clean();
        Flyway throughV111 = Flyway.configure()
                .callbacks(new V59MigrationSafetyCallback())
                .dataSource(dataSource)
                .locations("classpath:db/migration/common", "classpath:db/migration/test", "classpath:db/migration/history-release")
                .defaultSchema(DATABASE)
                .schemas(DATABASE)
                .target(MigrationVersion.fromVersion("111"))
                .load();
        throughV111.migrate();

        JdbcTemplate jdbc = new JdbcTemplate(dataSource);
        String roomName = "V111 recovery fixture " + UUID.randomUUID();
        jdbc.update("""
                insert into bingo_rooms
                    (name, description, ticket_price, currency, timezone, schedule_rule,
                     session_capacity, max_tickets_per_player, ticket_sales_close_on_session_start,
                     allow_multiple_winners_per_prize, active, configured_patterns_json,
                     configured_prizes_json, created_at, updated_at)
                values (?, 'Migration fixture', 10.00, 'ETB', 'Africa/Addis_Ababa', '0 0 * * * *',
                        10, 10, true, true, true, '[\"LINE\"]',
                        '[{\"prizeType\":\"LINE\",\"amount\":10.00,\"settlementPath\":\"PLAYER_WALLET\"}]',
                        UTC_TIMESTAMP(6), UTC_TIMESTAMP(6))
                """, roomName);
        Long roomId = jdbc.queryForObject("select id from bingo_rooms where name=?", Long.class, roomName);
        jdbc.update("""
                insert into bingo_sessions
                    (room_id, session_name, state, scheduled_start_at, ticket_price_snapshot,
                     currency_snapshot, session_capacity_snapshot, max_tickets_per_player_snapshot,
                     ticket_sales_close_on_session_start, allow_multiple_winners_per_prize,
                     patterns_snapshot_json, prizes_snapshot_json, created_at, updated_at)
                values (?, 'Closed before V112', 'CLOSED', UTC_TIMESTAMP(6), 10.00,
                        'ETB', 10, 10, true, true, '[\"LINE\"]',
                        '[{\"prizeType\":\"LINE\",\"amount\":10.00,\"settlementPath\":\"PLAYER_WALLET\"}]',
                        UTC_TIMESTAMP(6), UTC_TIMESTAMP(6))
                """, roomId);
        Long sessionId = jdbc.queryForObject(
                "select id from bingo_sessions where room_id=? and session_name='Closed before V112'",
                Long.class, roomId);
        assertEquals(0, jdbc.queryForObject("""
                select count(*)
                from information_schema.tables
                where table_schema = ? and table_name = 'bingo_historical_claim_recovery_sessions'
                """, Integer.class, DATABASE));

        current.migrate();
        assertDoesNotThrow(current::validate);
        assertEquals(1, jdbc.queryForObject("""
                select count(*) from flyway_schema_history
                where version='113' and success=true
                """, Integer.class));
        assertEquals("ASSESSMENT_REQUIRED", jdbc.queryForObject("""
                select status from bingo_historical_claim_recovery_sessions where session_id=?
                """, String.class, sessionId));
        assertNotNull(jdbc.queryForObject("""
                select automatic_claim_sweep_completed_at from bingo_sessions where id=?
                """, java.sql.Timestamp.class, sessionId));
        assertEquals(0, jdbc.queryForObject(
                "select count(*) from bingo_win_claims where session_id=?", Integer.class, sessionId));
        assertEquals(0, jdbc.queryForObject(
                "select count(*) from bingo_prize_entitlements where session_id=?", Integer.class, sessionId));
    }

    @Test
    void upgradesPopulatedV13SchemaWithoutLosingPlayerAndWalletPrizeRows() {
        TestDatabase testDatabase = requireIsolatedTestDatabase();
        DataSource dataSource = new DriverManagerDataSource(
                testDatabase.url(), testDatabase.username(), testDatabase.password());
        Flyway current = Flyway.configure()
                .callbacks(new V59MigrationSafetyCallback())
                .dataSource(dataSource)
                .locations("classpath:db/migration/common", "classpath:db/migration/test", "classpath:db/migration/history-release")
                .defaultSchema(DATABASE)
                .schemas(DATABASE)
                .cleanDisabled(false)
                .load();
        current.clean();
        Flyway throughV13 = Flyway.configure()
                .dataSource(dataSource)
                .locations("classpath:db/migration/common", "classpath:db/migration/test", "classpath:db/migration/history-release")
                .defaultSchema(DATABASE)
                .schemas(DATABASE)
                .target(MigrationVersion.fromVersion("13"))
                .load();
        throughV13.migrate();

        JdbcTemplate jdbc = new JdbcTemplate(dataSource);
        String suffix = UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        String phone = String.format(java.util.Locale.ROOT, "09%09d",
                new java.security.SecureRandom().nextInt(1_000_000_000));
        jdbc.update("""
                insert into users (normalized_phone, display_name, password_hash, status,
                                   created_at, updated_at)
                values (?, 'V13 migration actor', 'not-a-login-hash', 'ACTIVE', now(6), now(6))
                """, phone);
        Long userId = jdbc.queryForObject(
                "select id from users where normalized_phone=?", Long.class, phone);
        jdbc.update("insert into user_roles(user_id, role) values (?, 'AGENT'), (?, 'PLAYER')", userId, userId);
        String actorOperationId = UUID.randomUUID().toString();
        jdbc.update("""
                insert into idempotency_records
                    (actor_id, idempotency_key, request_hash, response_status, response_body,
                     operation_id, created_at, updated_at)
                values (?, ?, 'v13-hash', 200, '{}', ?, now(6), now(6))
                """, userId, "v13-key-" + suffix, actorOperationId);

        String roomName = "V13 migration " + suffix;
        jdbc.update("""
                insert into bingo_rooms
                    (name, ticket_price, currency, timezone, schedule_rule, session_capacity,
                     max_tickets_per_player, ticket_sales_close_on_session_start,
                     allow_multiple_winners_per_prize, active, configured_patterns_json,
                     configured_prizes_json, created_at, updated_at)
                values (?, 1.00, 'ETB', 'UTC', 'manual', 10, 1, true, false, true,
                        '{}', '{}', now(6), now(6))
                """, roomName);
        Long roomId = jdbc.queryForObject(
                "select id from bingo_rooms where name=?", Long.class, roomName);
        String sessionName = "V13 migration session " + suffix;
        jdbc.update("""
                insert into bingo_sessions
                    (room_id, session_name, state, scheduled_start_at, ticket_price_snapshot,
                     currency_snapshot, session_capacity_snapshot, max_tickets_per_player_snapshot,
                     ticket_sales_close_on_session_start, allow_multiple_winners_per_prize,
                     patterns_snapshot_json, prizes_snapshot_json, created_at, updated_at)
                values (?, ?, 'SCHEDULED', now(6), 1.00, 'ETB', 10, 1, true, false,
                        '{}', '{}', now(6), now(6))
                """, roomId, sessionName);
        Long sessionId = jdbc.queryForObject(
                "select id from bingo_sessions where session_name=?", Long.class, sessionName);
        String ticketCode = "V13" + suffix.toUpperCase(java.util.Locale.ROOT);
        String ticketOperationId = UUID.randomUUID().toString();
        jdbc.update("""
                insert into bingo_tickets
                    (session_id, owner_id, public_ticket_code, operation_id, grid_json, purchased_at)
                values (?, ?, ?, ?, '{}', now(6))
                """, sessionId, userId, ticketCode, ticketOperationId);
        Long ticketId = jdbc.queryForObject(
                "select id from bingo_tickets where public_ticket_code=?", Long.class, ticketCode);
        String claimOperationId = UUID.randomUUID().toString();
        jdbc.update("""
                insert into bingo_win_claims
                    (ticket_id, session_id, claimant_id, claimed_pattern, status,
                     server_validation_passed, draw_sequence_snapshot, called_numbers_snapshot_json,
                     evidence_json, operation_id, created_at, updated_at)
                values (?, ?, ?, 'LINE', 'PENDING', true, 0, '[]', '{}', ?, now(6), now(6))
                """, ticketId, sessionId, userId, claimOperationId);
        Long claimId = jdbc.queryForObject(
                "select id from bingo_win_claims where operation_id=?", Long.class, claimOperationId);
        String entitlementOperationId = UUID.randomUUID().toString();
        jdbc.update("""
                insert into bingo_prize_entitlements
                    (win_claim_id, session_id, ticket_id, claimant_id, prize_type, settlement_path,
                     status, prize_amount, currency, operation_id, created_at)
                values (?, ?, ?, ?, 'LINE', 'PLAYER_WALLET', 'APPROVED', 1.00, 'ETB', ?, now(6))
                """, claimId, sessionId, ticketId, userId, entitlementOperationId);
        Long entitlementId = jdbc.queryForObject(
                "select id from bingo_prize_entitlements where operation_id=?", Long.class,
                entitlementOperationId);

        current.migrate();
        assertDoesNotThrow(current::validate);
        assertEquals(latestVersion(current), current.info().current().getVersion());
        assertEquals(1, jdbc.queryForObject("""
                select count(*) from idempotency_records
                where actor_id=? and idempotency_key=? and operation_id=?
                """, Integer.class, userId, "v13-key-" + suffix, actorOperationId));
        assertEquals(1, jdbc.queryForObject("select count(*) from users where id=?", Integer.class, userId));
        assertEquals(0, jdbc.queryForObject("select count(*) from user_roles where user_id=? and role='AGENT'",
                Integer.class, userId));
        assertEquals(1, jdbc.queryForObject("select count(*) from user_roles where user_id=? and role='PLAYER'",
                Integer.class, userId));
        assertEquals(1, jdbc.queryForObject("""
                select count(*) from bingo_prize_entitlements
                where id=? and operation_id=? and settlement_path='PLAYER_WALLET'
                """, Integer.class, entitlementId, entitlementOperationId));
        assertEquals(0, jdbc.queryForObject("""
                select count(*) from information_schema.columns
                where table_schema=database() and table_name='bingo_prize_entitlements'
                  and column_name='payout_code'
                """, Integer.class));
        assertEquals(0, jdbc.queryForObject("""
                select count(*) from idempotency_records record
                left join users actor on actor.id=record.actor_id
                where record.actor_id is null or actor.id is null
                """, Integer.class));
    }

    @Test
    void v55RejectsNullAndOrphanActorsWithoutDeletingLegacyRecords() {
        TestDatabase testDatabase = requireIsolatedTestDatabase();
        DataSource dataSource = new DriverManagerDataSource(
                testDatabase.url(), testDatabase.username(), testDatabase.password());
        Flyway current = Flyway.configure()
                .callbacks(new V59MigrationSafetyCallback())
                .dataSource(dataSource)
                .locations("classpath:db/migration/common", "classpath:db/migration/test", "classpath:db/migration/history-release")
                .defaultSchema(DATABASE)
                .schemas(DATABASE)
                .cleanDisabled(false)
                .load();
        current.clean();
        Flyway throughV54 = Flyway.configure()
                .dataSource(dataSource)
                .locations("classpath:db/migration/common", "classpath:db/migration/test", "classpath:db/migration/history-release")
                .defaultSchema(DATABASE)
                .schemas(DATABASE)
                .target(MigrationVersion.fromVersion("54"))
                .load();
        throughV54.migrate();

        JdbcTemplate jdbc = new JdbcTemplate(dataSource);
        jdbc.update("""
                insert into idempotency_records
                    (actor_id, idempotency_key, request_hash, response_status, response_body,
                     operation_id, created_at, updated_at)
                values (null, 'legacy-null-actor', 'hash-null', 200, '{}', ?, now(6), now(6))
                """, UUID.randomUUID().toString());
        jdbc.update("""
                insert into idempotency_records
                    (actor_id, idempotency_key, request_hash, response_status, response_body,
                     operation_id, created_at, updated_at)
                values (9223372036854775807, 'legacy-orphan-actor', 'hash-orphan', 200, '{}', ?, now(6), now(6))
                """, UUID.randomUUID().toString());

        assertThrows(FlywayException.class, current::migrate);
        assertEquals(2, jdbc.queryForObject(
                "select count(*) from idempotency_records where idempotency_key like 'legacy-%'", Integer.class));
        assertEquals(1, jdbc.queryForObject(
                "select count(*) from idempotency_records where actor_id is null", Integer.class));
        assertEquals(1, jdbc.queryForObject("""
                select count(*) from idempotency_records record
                left join users actor on actor.id=record.actor_id
                where record.actor_id is not null and actor.id is null
                """, Integer.class));
        assertEquals(1, jdbc.queryForObject("""
                select count(*) from information_schema.columns
                where table_schema=database() and table_name='idempotency_records'
                  and column_name='actor_id' and is_nullable='YES'
                """, Integer.class));
    }

    @Test
    void guardedMySqlDumpRestorePreservesCurrentMigrationStateAndRows() throws Exception {
        TestDatabase testDatabase = requireIsolatedTestDatabase();
        DataSource dataSource = new DriverManagerDataSource(
                testDatabase.url(), testDatabase.username(), testDatabase.password());
        Flyway flyway = Flyway.configure()
                .callbacks(new V59MigrationSafetyCallback())
                .dataSource(dataSource)
                .locations("classpath:db/migration/common", "classpath:db/migration/test", "classpath:db/migration/history-release")
                .defaultSchema(DATABASE)
                .schemas(DATABASE)
                .cleanDisabled(false)
                .load();
        flyway.clean();
        flyway.migrate();
        JdbcTemplate jdbc = new JdbcTemplate(dataSource);
        String suffix = UUID.randomUUID().toString().replace("-", "").substring(0, 4);
        String phone = String.format(java.util.Locale.ROOT, "09%09d",
                new java.security.SecureRandom().nextInt(1_000_000_000));
        jdbc.update("""
                insert into users (normalized_phone, display_name, password_hash, status, referral_code,
                                   created_at, updated_at)
                values (?, 'Dump restore fixture', 'not-a-login-hash', 'ACTIVE', ?, now(6), now(6))
                """, phone, "DR" + suffix.toUpperCase(java.util.Locale.ROOT));
        Long userId = jdbc.queryForObject(
                "select id from users where normalized_phone=?", Long.class, phone);
        String idempotencyKey = "dump-restore-" + suffix;
        String operationId = UUID.randomUUID().toString();
        jdbc.update("""
                insert into idempotency_records
                    (actor_id, idempotency_key, request_hash, response_status, response_body,
                     operation_id, created_at, updated_at)
                values (?, ?, 'dump-hash', 200, '{}', ?, now(6), now(6))
                """, userId, idempotencyKey, operationId);
        Map<String, Integer> before = dumpRestoreCounts(jdbc);

        Path dump = Files.createTempFile("bingo-mysql8-dump-restore-", ".sql");
        try {
            URI mysqlUrl = URI.create(testDatabase.url().substring("jdbc:".length()));
            String host = mysqlUrl.getHost();
            String port = Integer.toString(mysqlUrl.getPort());
            runMysqlUtility(testDatabase, List.of(
                    "mysqldump", "--protocol=tcp", "--host=" + host, "--port=" + port,
                    "--user=" + testDatabase.username(), "--single-transaction", "--skip-lock-tables",
                    "--no-tablespaces", "--column-statistics=0", "--set-gtid-purged=OFF", DATABASE),
                    ProcessBuilder.Redirect.to(dump.toFile()), null, Duration.ofMinutes(3));
            boolean dumpContainsMarker;
            try (var lines = Files.lines(dump)) {
                dumpContainsMarker = lines.anyMatch(line -> line.contains(idempotencyKey));
            }
            if (Files.size(dump) == 0 || !dumpContainsMarker) {
                throw new IllegalStateException("Guarded database dump is empty or missing its fixture marker");
            }
            runMysqlUtility(testDatabase, List.of(
                    "mysql", "--protocol=tcp", "--host=" + host, "--port=" + port,
                    "--user=" + testDatabase.username(), "--database=" + DATABASE),
                    ProcessBuilder.Redirect.DISCARD, dump, Duration.ofMinutes(3));
        } finally {
            Files.deleteIfExists(dump);
        }

        assertDoesNotThrow(flyway::validate);
        assertEquals(latestVersion(flyway), flyway.info().current().getVersion());
        assertEquals(before, dumpRestoreCounts(jdbc));
        assertEquals(1, jdbc.queryForObject("""
                select count(*) from idempotency_records
                where actor_id=? and idempotency_key=? and operation_id=?
                """, Integer.class, userId, idempotencyKey, operationId));
    }

    @Test
    void upgradesV115WithExistingDepositAndWalletRowsWithoutChangingFinancialValues() {
        TestDatabase testDatabase = requireIsolatedTestDatabase();
        DataSource dataSource = new DriverManagerDataSource(
                testDatabase.url(), testDatabase.username(), testDatabase.password());
        Flyway current = Flyway.configure()
                .callbacks(new V59MigrationSafetyCallback())
                .dataSource(dataSource)
                .locations("classpath:db/migration/common", "classpath:db/migration/test", "classpath:db/migration/history-release")
                .defaultSchema(DATABASE)
                .schemas(DATABASE)
                .cleanDisabled(false)
                .load();
        current.clean();
        Flyway throughV115 = Flyway.configure()
                .callbacks(new V59MigrationSafetyCallback())
                .dataSource(dataSource)
                .locations("classpath:db/migration/common", "classpath:db/migration/test", "classpath:db/migration/history-release")
                .defaultSchema(DATABASE)
                .schemas(DATABASE)
                .target(MigrationVersion.fromVersion("115"))
                .load();
        throughV115.migrate();

        JdbcTemplate jdbc = new JdbcTemplate(dataSource);
        String suffix = UUID.randomUUID().toString().replace("-", "").substring(0, 10);
        String phone = String.format(java.util.Locale.ROOT, "09%09d",
                new java.security.SecureRandom().nextInt(1_000_000_000));
        String reference = ("V115" + suffix).toUpperCase(java.util.Locale.ROOT);
        String referralCode = ("V" + suffix.substring(0, 5)).toUpperCase(java.util.Locale.ROOT);
        String depositOperation = UUID.randomUUID().toString();
        String walletOperation = UUID.randomUUID().toString();
        jdbc.update("""
                insert into users (normalized_phone, display_name, password_hash, status, referral_code,
                                   created_at, updated_at)
                values (?, 'V115 deposit fixture', 'not-a-login-hash', 'ACTIVE', ?, now(6), now(6))
                """, phone, referralCode);
        Long playerId = jdbc.queryForObject(
                "select id from users where normalized_phone=?", Long.class, phone);
        jdbc.update("""
                insert into deposit_claims
                    (player_id, submitted_cash_amount, currency, conversion_rate_snapshot,
                     calculated_credit_amount, normalized_telebirr_reference, status, submitted_at, operation_id)
                values (?, 27.50, 'ETB', 1.000000, 27.50, ?, 'APPROVED', now(6), ?)
                """, playerId, reference, depositOperation);
        Long claimId = jdbc.queryForObject(
                "select id from deposit_claims where operation_id=?", Long.class, depositOperation);
        jdbc.update("""
                insert into wallets
                    (owner_id, currency, available_balance, promotional_balance, version, created_at, updated_at)
                values (?, 'ETB', 27.50, 0.00, 0, now(6), now(6))
                """, playerId);
        Long walletId = jdbc.queryForObject("select id from wallets where owner_id=?", Long.class, playerId);
        jdbc.update("""
                insert into wallet_transactions
                    (wallet_id, operation_id, transaction_type, amount, balance_before, balance_after,
                     transferable_balance_before, transferable_balance_after,
                     promotional_balance_before, promotional_balance_after, currency,
                     reference_type, reference_id, created_at)
                values (?, ?, 'DEPOSIT_CREDIT', 27.50, 0.00, 27.50, 0.00, 27.50,
                        0.00, 0.00, 'ETB', 'DEPOSIT_CLAIM', ?, now(6))
                """, walletId, walletOperation, claimId);

        current.migrate();
        assertDoesNotThrow(current::validate);
        assertEquals(27.50, jdbc.queryForObject(
                "select available_balance from wallets where id=?", java.math.BigDecimal.class, walletId)
                .doubleValue(), 0.001);
        assertEquals(27.50, jdbc.queryForObject(
                "select amount from wallet_transactions where operation_id=?",
                java.math.BigDecimal.class, walletOperation).doubleValue(), 0.001);
        assertEquals(reference, jdbc.queryForObject(
                "select normalized_telebirr_reference from deposit_claims where id=?",
                String.class, claimId));
        assertEquals(1, jdbc.queryForObject(
                "select count(*) from flyway_schema_history where version='116' and success=true", Integer.class));
        assertEquals(1, jdbc.queryForObject(
                "select count(*) from flyway_schema_history where version='117' and success=true", Integer.class));
    }

    private static MigrationVersion latestVersion(Flyway flyway) {
        return Arrays.stream(flyway.info().all())
                .map(MigrationInfo::getVersion)
                .filter(Objects::nonNull)
                .max(MigrationVersion::compareTo)
                .orElseThrow();
    }

    private static Map<String, Integer> dumpRestoreCounts(JdbcTemplate jdbc) {
        Map<String, Integer> counts = new LinkedHashMap<>();
        for (String table : List.of("flyway_schema_history", "users", "idempotency_records",
                "wallet_withdrawal_requests",
                "deposit_accounting_journals", "deposit_accounting_journal_lines",
                "withdrawal_transfer_reference_reservations_v57",
                "withdrawal_transfer_reference_reservation_sources_v57")) {
            counts.put(table, jdbc.queryForObject("select count(*) from " + table, Integer.class));
        }
        return counts;
    }

    private static void runMysqlUtility(TestDatabase database, List<String> command,
            ProcessBuilder.Redirect output, Path input, Duration timeout) throws Exception {
        ProcessBuilder builder = new ProcessBuilder(command)
                .redirectError(ProcessBuilder.Redirect.DISCARD)
                .redirectOutput(output);
        if (input != null) {
            builder.redirectInput(input.toFile());
        }
        // Keep the password out of process arguments and all test logs.
        builder.environment().put("MYSQL_PWD", database.password());
        Process process = builder.start();
        if (!process.waitFor(timeout.toSeconds(), TimeUnit.SECONDS)) {
            process.destroyForcibly();
            throw new IllegalStateException("MySQL dump/restore command exceeded its time limit");
        }
        if (process.exitValue() != 0) {
            throw new IllegalStateException("Guarded MySQL dump/restore command failed with exit code "
                    + process.exitValue());
        }
    }

    private static long insertCompletedWithdrawal(JdbcTemplate jdbc, Long playerId, Long reviewerId,
            String reference, String normalizedReference, String destinationType, String bankName,
            String providerKey) {
        String operationId = UUID.randomUUID().toString();
        jdbc.update("""
                insert into wallet_withdrawal_requests
                    (player_id, operation_id, amount, currency, destination_type, account_name,
                     phone_number, bank_name, account_number, status, created_at, reviewed_by,
                     reviewed_at, transfer_reference, review_note, normalized_transfer_reference,
                     transfer_provider_key, payment_evidence)
                values (?, ?, 25.00, 'ETB', ?, 'Legacy recipient', ?, ?, ?, 'COMPLETED', now(6), ?,
                        now(6), ?, 'Historical completion', ?, ?, null)
                """, playerId, operationId, destinationType,
                "TELEBIRR".equals(destinationType) ? "251911000101" : null,
                bankName, "BANK".equals(destinationType) ? "legacy-account" : null,
                reviewerId, reference, normalizedReference, providerKey);
        return jdbc.queryForObject(
                "select id from wallet_withdrawal_requests where operation_id=?", Long.class, operationId);
    }

    @Test
    void initializesFreshSchemaUpgradesFromV6AndRepairsDetectedChecksumDrift() {
        TestDatabase testDatabase = requireIsolatedTestDatabase();
        DataSource dataSource = new DriverManagerDataSource(
                testDatabase.url(), testDatabase.username(), testDatabase.password());
        Flyway current = Flyway.configure()
                .callbacks(new V59MigrationSafetyCallback())
                .dataSource(dataSource)
                .locations("classpath:db/migration/common", "classpath:db/migration/test", "classpath:db/migration/history-release")
                .defaultSchema(DATABASE)
                .schemas(DATABASE)
                .cleanDisabled(false)
                .load();

        current.clean();
        MigrationVersion latestVersion = latestVersion(current);
        assertEquals(current.info().pending().length, current.migrate().migrationsExecuted);
        assertEquals(latestVersion, current.info().current().getVersion());
        assertDoesNotThrow(current::validate);

        current.clean();
        Flyway throughV6 = Flyway.configure()
                .dataSource(dataSource)
                .locations("classpath:db/migration/common", "classpath:db/migration/test", "classpath:db/migration/history-release")
                .defaultSchema(DATABASE)
                .schemas(DATABASE)
                .target(MigrationVersion.fromVersion("6"))
                .load();
        throughV6.migrate();
        assertEquals("6", throughV6.info().current().getVersion().getVersion());

        current.migrate();
        assertEquals(latestVersion, current.info().current().getVersion());
        assertDoesNotThrow(current::validate);

        // A later deployment of the same migrations must leave the schema history unchanged.
        assertEquals(0, current.migrate().migrationsExecuted);
        assertEquals(latestVersion, current.info().current().getVersion());

        JdbcTemplate jdbcTemplate = new JdbcTemplate(dataSource);
        Map<String, Integer> retainedMigrationChecksums = Map.of(
                "1", 1774575268,
                "5", 1189061315,
                "15", -353813855,
                "16", -786278998,
                "17", 1175864490,
                "18", -1188346441);
        for (Map.Entry<String, Integer> checksum : retainedMigrationChecksums.entrySet()) {
            assertEquals(checksum.getValue(), jdbcTemplate.queryForObject(
                    "select checksum from flyway_schema_history where version=? and success=1",
                    Integer.class, checksum.getKey()), "historical checksum V" + checksum.getKey());
        }
        Integer originalChecksum = jdbcTemplate.queryForObject(
                "select checksum from flyway_schema_history where version = '7'", Integer.class);
        assertNotNull(originalChecksum);
        jdbcTemplate.update("update flyway_schema_history set checksum = checksum + 1 where version = '7'");
        assertThrows(FlywayException.class, current::validate);
        current.repair();
        assertEquals(originalChecksum, jdbcTemplate.queryForObject(
                "select checksum from flyway_schema_history where version = '7'", Integer.class));
        assertDoesNotThrow(current::validate);
    }
}
