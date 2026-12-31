package com.bakaroo.bingo.backend;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.bakaroo.bingo.backend.config.V59MigrationSafetyCallback;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.FlywayException;
import org.flywaydb.core.api.MigrationInfo;
import org.flywaydb.core.api.MigrationVersion;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

class V59MigrationSafetyIntegrationTest extends MySqlIntegrationTest {

    @AfterAll
    static void cleanOnlyTheGuardedSchema() {
        flyway(false).clean();
    }

    @Test
    void retainedRestrictiveReferencesPreserveAndDisableAgentOnlyUsers() {
        Flyway current = flyway(true);
        current.clean();
        flywayThroughV58().migrate();
        JdbcTemplate jdbc = jdbc();
        long agentId = insertUser(jdbc, "AGENT-ONLY");
        long playerId = insertUser(jdbc, "ENTITLEMENT-PLAYER");
        jdbc.update("insert into user_roles(user_id, role) values (?, 'AGENT')", agentId);
        jdbc.update("insert into user_roles(user_id, role) values (?, 'PLAYER')", playerId);
        jdbc.update("""
                insert into idempotency_records
                    (actor_id, idempotency_key, request_hash, response_status, response_body,
                     operation_id, created_at, updated_at)
                values (?, ?, 'v59-blocker', 200, '{}', ?, now(6), now(6))
                """, agentId, "v59-blocker-" + UUID.randomUUID(), UUID.randomUUID().toString());
        long roomId = insertRoom(jdbc);
        long sessionId = insertSession(jdbc, roomId, "[]");
        String ticketCode = "V59REF" + UUID.randomUUID().toString().replace("-", "").substring(0, 8);
        String ticketOperationId = UUID.randomUUID().toString();
        jdbc.update("""
                insert into bingo_tickets (session_id, owner_id, public_ticket_code, operation_id, grid_json, purchased_at)
                values (?, ?, ?, ?, '{}', now(6))
                """, sessionId, playerId, ticketCode, ticketOperationId);
        Long ticketId = jdbc.queryForObject(
                "select id from bingo_tickets where public_ticket_code=?", Long.class, ticketCode);
        String claimOperationId = UUID.randomUUID().toString();
        jdbc.update("""
                insert into bingo_win_claims
                    (ticket_id, session_id, claimant_id, claimed_pattern, status, server_validation_passed,
                     draw_sequence_snapshot, called_numbers_snapshot_json, evidence_json, operation_id,
                     created_at, updated_at)
                values (?, ?, ?, 'LINE', 'PENDING', true, 0, '[]', '{}', ?, now(6), now(6))
                """, ticketId, sessionId, playerId, claimOperationId);
        Long claimId = jdbc.queryForObject(
                "select id from bingo_win_claims where operation_id=?", Long.class, claimOperationId);
        String entitlementOperationId = UUID.randomUUID().toString();
        jdbc.update("""
                insert into bingo_prize_entitlements
                    (win_claim_id, session_id, ticket_id, claimant_id, prize_type, settlement_path, status,
                     prize_amount, currency, operation_id, created_at)
                values (?, ?, ?, ?, 'LINE', 'PLAYER_WALLET', 'PENDING', 10.00, 'ETB', ?, now(6))
                """, claimId, sessionId, ticketId, agentId, entitlementOperationId);

        current.migrate();

        assertEquals(latestVersion(current), current.info().current().getVersion());
        assertEquals("DISABLED", jdbc.queryForObject(
                "select status from users where id=?", String.class, agentId));
        assertEquals(0, jdbc.queryForObject("""
                select count(*) from user_roles where user_id=? and role='AGENT'
                """, Integer.class, agentId));
        assertEquals(1, jdbc.queryForObject("""
                select count(*) from idempotency_records where actor_id=?
                """, Integer.class, agentId));
        assertEquals(1, jdbc.queryForObject("""
                select count(*) from bingo_prize_entitlements where operation_id=? and claimant_id=?
                """, Integer.class, entitlementOperationId, agentId));
        assertEquals(0, jdbc.queryForObject("""
                select count(*) from information_schema.tables
                where table_schema=database() and table_name='agent_floats'
                """, Integer.class));
    }

    @Test
    void v67RemovesResidualAgentRolesWithoutDeletingUsersOrHistoricalRecords() {
        Flyway throughV66 = flywayThroughV66();
        throughV66.clean();
        throughV66.migrate();
        JdbcTemplate jdbc = jdbc();

        long agentOnlyUser = insertUser(jdbc, "RESIDUAL-AGENT-ONLY");
        long multiRoleUser = insertUser(jdbc, "RESIDUAL-MULTI-ROLE");
        jdbc.update("insert into user_roles(user_id, role) values (?, 'AGENT'), (?, 'AGENT'), (?, 'PLAYER')",
                agentOnlyUser, multiRoleUser, multiRoleUser);
        jdbc.update("""
                insert into idempotency_records
                    (actor_id, idempotency_key, request_hash, response_status, response_body,
                     operation_id, created_at, updated_at)
                values (?, ?, 'v67-agent-retention', 200, '{}', ?, now(6), now(6))
                """, agentOnlyUser, "v67-agent-" + UUID.randomUUID(), UUID.randomUUID().toString());

        Flyway current = flyway(true);
        current.migrate();

        assertEquals(latestVersion(current), current.info().current().getVersion());
        assertEquals(0, jdbc.queryForObject(
                "select count(*) from user_roles where role='AGENT'", Integer.class));
        assertEquals(1, jdbc.queryForObject(
                "select count(*) from users where id=?", Integer.class, agentOnlyUser));
        assertEquals("DISABLED", jdbc.queryForObject(
                "select status from users where id=?", String.class, agentOnlyUser));
        assertEquals(1, jdbc.queryForObject(
                "select count(*) from idempotency_records where actor_id=?", Integer.class, agentOnlyUser));
        assertEquals("ACTIVE", jdbc.queryForObject(
                "select status from users where id=?", String.class, multiRoleUser));
        assertEquals(1, jdbc.queryForObject("""
                select count(*) from user_roles where user_id=? and role='PLAYER'
                """, Integer.class, multiRoleUser));
    }

    @Test
    void supportedMultiRoleUserSurvivesAndLegacyCashConfigurationBlocks() {
        Flyway current = flyway(true);
        current.clean();
        flywayThroughV58().migrate();
        JdbcTemplate jdbc = jdbc();
        long multiRoleUser = insertUser(jdbc, "MULTI-ROLE");
        jdbc.update("insert into user_roles(user_id, role) values (?, 'AGENT'), (?, 'PLAYER')",
                multiRoleUser, multiRoleUser);
        long roomId = insertRoom(jdbc);
        long sessionId = insertSession(jdbc, roomId, "[]");
        jdbc.update("update bingo_rooms set configured_prizes_json=? where id=?",
                "[{\"prizeType\":\"LINE\",\"amount\":10.00,\"settlementPath\":\"AGENT_CASH\"}]",
                roomId);

        FlywayException failure = assertThrows(FlywayException.class, current::migrate);

        assertTrue(rootMessage(failure).contains("no safe wallet conversion exists"));
        assertEquals(1, jdbc.queryForObject("select count(*) from users where id=?", Integer.class, multiRoleUser));
        assertEquals(1, jdbc.queryForObject("""
                select count(*) from user_roles where user_id=? and role='PLAYER'
                """, Integer.class, multiRoleUser));
        assertEquals(1, jdbc.queryForObject("""
                select count(*) from user_roles where user_id=? and role='AGENT'
                """, Integer.class, multiRoleUser));
        assertEquals("[]", jdbc.queryForObject(
                "select prizes_snapshot_json from bingo_sessions where id=?", String.class, sessionId));
    }

    @Test
    void supportedMultiRoleUserAndCurrentFinancialRowsSurviveSuccessfulV59() {
        Flyway current = flyway(true);
        current.clean();
        flywayThroughV58().migrate();
        JdbcTemplate jdbc = jdbc();
        long userId = insertUser(jdbc, "SUPPORTED-ROLE");
        jdbc.update("""
                insert into user_roles(user_id, role) values
                    (?, 'AGENT'), (?, 'ADMIN'), (?, 'PLAYER'), (?, 'SUPPORT')
                """, userId, userId, userId, userId);
        long roomId = insertRoom(jdbc);
        String safeSnapshot = "[{\"prizeType\":\"LINE\",\"amount\":10.00,"
                + "\"settlementPath\":\"PLAYER_WALLET\",\"maxWinners\":1}]";
        jdbc.update("update bingo_rooms set configured_prizes_json=? where id=?", safeSnapshot, roomId);

        current.migrate();

        assertEquals(1, jdbc.queryForObject("select count(*) from users where id=?", Integer.class, userId));
        assertEquals(0, jdbc.queryForObject("""
                select count(*) from user_roles where user_id=? and role='AGENT'
                """, Integer.class, userId));
        assertEquals(1, jdbc.queryForObject("""
                select count(*) from user_roles where user_id=? and role='PLAYER'
                """, Integer.class, userId));
        assertEquals(safeSnapshot,
                jdbc.queryForObject("select configured_prizes_json from bingo_rooms where id=?", String.class, roomId));
        assertEquals(0, jdbc.queryForObject("""
                select count(*) from information_schema.tables
                where table_schema=database() and table_name in
                    ('agent_floats','agent_operations','bingo_agents','commission_rules')
                """, Integer.class));
        assertEquals(0, jdbc.queryForObject("""
                select count(*) from information_schema.columns
                where table_schema=database() and ((table_name='users' and column_name='agent_pin_hash')
                    or (table_name='bingo_prize_entitlements' and column_name='payout_code'))
                """, Integer.class));
        assertEquals("59", jdbc.queryForObject("""
                select version from flyway_schema_history where version='59' and success=1
                """, String.class));
    }

    @Test
    void legacyAgentCashEntitlementBlocksWithoutChangingItsFinancialMeaning() {
        Flyway current = flyway(true);
        current.clean();
        flywayThroughV58().migrate();
        JdbcTemplate jdbc = jdbc();
        long playerId = insertUser(jdbc, "LEGACY-CASH-PLAYER");
        long roomId = insertRoom(jdbc);
        long sessionId = insertSession(jdbc, roomId,
                "[{\"prizeType\":\"LINE\",\"amount\":10.00,\"settlementPath\":\"PLAYER_WALLET\"}]");
        String ticketCode = "V59CASH" + UUID.randomUUID().toString().replace("-", "").substring(0, 8);
        String ticketOperationId = UUID.randomUUID().toString();
        jdbc.update("""
                insert into bingo_tickets (session_id, owner_id, public_ticket_code, operation_id, grid_json, purchased_at)
                values (?, ?, ?, ?, '{}', now(6))
                """, sessionId, playerId, ticketCode, ticketOperationId);
        Long ticketId = jdbc.queryForObject(
                "select id from bingo_tickets where public_ticket_code=?", Long.class, ticketCode);
        String claimOperationId = UUID.randomUUID().toString();
        jdbc.update("""
                insert into bingo_win_claims
                    (ticket_id, session_id, claimant_id, claimed_pattern, status, server_validation_passed,
                     draw_sequence_snapshot, called_numbers_snapshot_json, evidence_json, operation_id,
                     created_at, updated_at)
                values (?, ?, ?, 'LINE', 'PENDING', true, 0, '[]', '{}', ?, now(6), now(6))
                """, ticketId, sessionId, playerId, claimOperationId);
        Long claimId = jdbc.queryForObject(
                "select id from bingo_win_claims where operation_id=?", Long.class, claimOperationId);
        String entitlementOperationId = UUID.randomUUID().toString();
        jdbc.update("""
                insert into bingo_prize_entitlements
                    (win_claim_id, session_id, ticket_id, claimant_id, prize_type, settlement_path, status,
                     prize_amount, currency, operation_id, created_at)
                values (?, ?, ?, ?, 'LINE', 'AGENT_CASH', 'APPROVED', 10.00, 'ETB', ?, now(6))
                """, claimId, sessionId, ticketId, playerId, entitlementOperationId);

        FlywayException failure = assertThrows(FlywayException.class, current::migrate);

        assertTrue(rootMessage(failure).contains(
                "bingo_prize_entitlements has 1 AGENT_CASH records"));
        assertEquals("AGENT_CASH", jdbc.queryForObject("""
                select settlement_path from bingo_prize_entitlements where operation_id=?
                """, String.class, entitlementOperationId));
        assertEquals(1, jdbc.queryForObject("""
                select count(*) from information_schema.tables
                where table_schema=database() and table_name='agent_floats'
                """, Integer.class));
    }

    @Test
    void sessionPrizeSnapshotWithLegacyAgentCashBlocksV59() {
        Flyway current = flyway(true);
        current.clean();
        flywayThroughV58().migrate();
        JdbcTemplate jdbc = jdbc();
        long roomId = insertRoom(jdbc);
        long sessionId = insertSession(jdbc, roomId,
                "[{\"prizeType\":\"LINE\",\"amount\":10.00,\"settlementPath\":\"AGENT_CASH\"}]");

        FlywayException failure = assertThrows(FlywayException.class, current::migrate);

        assertTrue(rootMessage(failure).contains("bingo_sessions.prizes_snapshot_json has 1"));
        assertEquals(1, jdbc.queryForObject("""
                select count(*) from bingo_sessions where id=? and prizes_snapshot_json like '%AGENT_CASH%'
                """, Integer.class, sessionId));
        assertEquals(1, jdbc.queryForObject("""
                select count(*) from information_schema.tables
                where table_schema=database() and table_name='agent_floats'
                """, Integer.class));
    }

    @Test
    void partiallyAppliedV59RequiresPreMigrationRestoreBeforeRetry() throws Exception {
        Flyway unguarded = flyway(false);
        unguarded.clean();
        flywayThroughV58().migrate();
        JdbcTemplate jdbc = jdbc();
        long agentId = insertUser(jdbc, "PARTIAL-V59");
        jdbc.update("insert into user_roles(user_id, role) values (?, 'AGENT')", agentId);
        String key = "v59-partial-" + UUID.randomUUID();
        jdbc.update("""
                insert into idempotency_records
                    (actor_id, idempotency_key, request_hash, response_status, response_body,
                     operation_id, created_at, updated_at)
                values (?, ?, 'v59-partial', 200, '{}', ?, now(6), now(6))
                """, agentId, key, UUID.randomUUID().toString());

        TestDatabase database = requireIsolatedTestDatabase();
        Path preV59Backup = Files.createTempFile("bingo-v59-pre-migration-backup-", ".sql");
        try {
            runMysqlUtility(database, List.of("mysqldump", "--protocol=tcp", "--host=127.0.0.1",
                    "--port=" + databasePort(database), "--user=" + database.username(), "--single-transaction",
                    "--skip-lock-tables", "--no-tablespaces", "--column-statistics=0", "--set-gtid-purged=OFF",
                    DATABASE), ProcessBuilder.Redirect.to(preV59Backup.toFile()), null);
            assertTrue(Files.size(preV59Backup) > 0);
            assertThrows(FlywayException.class, unguarded::migrate);
            assertEquals(0, jdbc.queryForObject("""
                    select count(*) from information_schema.tables
                    where table_schema=database() and table_name='agent_floats'
                    """, Integer.class));
            assertEquals(1, jdbc.queryForObject("""
                    select count(*) from information_schema.columns
                    where table_schema=database() and table_name='users' and column_name='agent_pin_hash'
                    """, Integer.class));
            assertEquals(1, jdbc.queryForObject("""
                    select count(*) from flyway_schema_history where version='59' and success=0
                    """, Integer.class));

            Flyway guarded = flyway(true);
            guarded.repair();
            assertEquals(0, jdbc.queryForObject(
                    "select count(*) from flyway_schema_history where version='59' and success=0", Integer.class));
            FlywayException blockedRetry = assertThrows(FlywayException.class, guarded::migrate);
            assertTrue(rootMessage(blockedRetry).contains("V59 preflight blocked migration"));
            assertEquals(1, jdbc.queryForObject("select count(*) from idempotency_records where idempotency_key=?",
                    Integer.class, key));
            jdbc.update("delete from idempotency_records where idempotency_key=?", key);
            FlywayException unreconciledRetry = assertThrows(FlywayException.class, guarded::migrate);
            assertTrue(rootMessage(unreconciledRetry).contains("float_top_up_verification_attempts"));

            // A repaired history row does not undo MySQL DDL. Restore application
            // tables and flyway_schema_history from the synthetic V58 backup.
            guarded.clean();
            runMysqlUtility(database, List.of("mysql", "--protocol=tcp", "--host=127.0.0.1", "--port=" + databasePort(database),
                    "--user=" + database.username(), "--database=" + DATABASE),
                    ProcessBuilder.Redirect.DISCARD, preV59Backup);
            Flyway restored = flyway(true);
            assertEquals(MigrationVersion.fromVersion("58"), restored.info().current().getVersion());
            jdbc = jdbc();
            assertEquals(1, jdbc.queryForObject(
                    "select count(*) from flyway_schema_history where version='58' and success=1", Integer.class));
            assertEquals(1, jdbc.queryForObject("select count(*) from idempotency_records where idempotency_key=?",
                    Integer.class, key));
            jdbc.update("delete from idempotency_records where idempotency_key=?", key);
            guarded.migrate();
            assertEquals(latestVersion(guarded), guarded.info().current().getVersion());
            assertEquals(0, jdbc.queryForObject("select count(*) from users where id=?", Integer.class, agentId));
            assertEquals(1, jdbc.queryForObject("""
                    select count(*) from flyway_schema_history where version='59' and success=1
                    """, Integer.class));
            assertEquals(0, jdbc.queryForObject("""
                    select count(*) from information_schema.columns
                    where table_schema=database() and table_name='users' and column_name='agent_pin_hash'
                    """, Integer.class));
        } finally {
            Files.deleteIfExists(preV59Backup);
        }
    }

    private static int databasePort(TestDatabase database) {
        String authority = database.url().substring("jdbc:mysql://".length()).split("/", 2)[0];
        int separator = authority.lastIndexOf(':');
        return separator < 0 ? 3306 : Integer.parseInt(authority.substring(separator + 1));
    }

    private static void runMysqlUtility(TestDatabase database, List<String> command,
            ProcessBuilder.Redirect output, Path input) throws Exception {
        ProcessBuilder builder = new ProcessBuilder(command)
                .redirectError(ProcessBuilder.Redirect.DISCARD)
                .redirectOutput(output);
        if (input != null) {
            builder.redirectInput(input.toFile());
        }
        builder.environment().put("MYSQL_PWD", database.password());
        Process process = builder.start();
        if (!process.waitFor(Duration.ofMinutes(3).toSeconds(), TimeUnit.SECONDS)) {
            process.destroyForcibly();
            throw new IllegalStateException("Guarded pre-V59 backup/restore command exceeded its time limit");
        }
        if (process.exitValue() != 0) {
            throw new IllegalStateException("Guarded pre-V59 backup/restore command failed with exit code "
                    + process.exitValue());
        }
    }

    private static Flyway flyway(boolean safetyCallback) {
        TestDatabase database = requireIsolatedTestDatabase();
        DataSource dataSource = new DriverManagerDataSource(database.url(), database.username(), database.password());
        var configuration = Flyway.configure()
                .dataSource(dataSource)
                .locations("classpath:db/migration/common", "classpath:db/migration/test", "classpath:db/migration/history-release")
                .defaultSchema(DATABASE)
                .schemas(DATABASE)
                .cleanDisabled(false);
        if (safetyCallback) {
            configuration.callbacks(new V59MigrationSafetyCallback());
        }
        return configuration.load();
    }

    private static MigrationVersion latestVersion(Flyway flyway) {
        return Arrays.stream(flyway.info().all())
                .map(MigrationInfo::getVersion)
                .filter(Objects::nonNull)
                .max(MigrationVersion::compareTo)
                .orElseThrow();
    }

    private static Flyway flywayThroughV58() {
        TestDatabase database = requireIsolatedTestDatabase();
        return Flyway.configure()
                .dataSource(new DriverManagerDataSource(database.url(), database.username(), database.password()))
                .locations("classpath:db/migration/common", "classpath:db/migration/test", "classpath:db/migration/history-release")
                .defaultSchema(DATABASE)
                .schemas(DATABASE)
                .target(MigrationVersion.fromVersion("58"))
                .load();
    }

    private static Flyway flywayThroughV66() {
        TestDatabase database = requireIsolatedTestDatabase();
        return Flyway.configure()
                .dataSource(new DriverManagerDataSource(database.url(), database.username(), database.password()))
                .locations("classpath:db/migration/common", "classpath:db/migration/test", "classpath:db/migration/history-release")
                .defaultSchema(DATABASE)
                .schemas(DATABASE)
                .target(MigrationVersion.fromVersion("66"))
                .cleanDisabled(false)
                .load();
    }

    private static JdbcTemplate jdbc() {
        TestDatabase database = requireIsolatedTestDatabase();
        return new JdbcTemplate(new DriverManagerDataSource(database.url(), database.username(), database.password()));
    }

    private static long insertUser(JdbcTemplate jdbc, String label) {
        String unique = UUID.randomUUID().toString().replace("-", "").substring(0, 6).toUpperCase(java.util.Locale.ROOT);
        String phone = "09" + String.format(java.util.Locale.ROOT, "%09d",
                Math.floorMod(unique.hashCode(), 1_000_000_000));
        jdbc.update("""
                insert into users (normalized_phone, display_name, password_hash, status, referral_code,
                                   created_at, updated_at)
                values (?, ?, 'not-a-login-hash', 'ACTIVE', ?, now(6), now(6))
                """, phone, label + " " + unique, unique);
        return jdbc.queryForObject("select id from users where normalized_phone=?", Long.class, phone);
    }

    private static long insertRoom(JdbcTemplate jdbc) {
        String name = "V59 migration " + UUID.randomUUID();
        jdbc.update("""
                insert into bingo_rooms
                    (name, ticket_price, currency, timezone, schedule_rule, session_capacity,
                     max_tickets_per_player, ticket_sales_close_on_session_start,
                     allow_multiple_winners_per_prize, active, configured_patterns_json,
                     configured_prizes_json, created_at, updated_at)
                values (?, 1.00, 'ETB', 'UTC', 'manual', 10, 1, true, false, true,
                        '{}', '[]', now(6), now(6))
                """, name);
        return jdbc.queryForObject("select id from bingo_rooms where name=?", Long.class, name);
    }

    private static long insertSession(JdbcTemplate jdbc, long roomId, String prizesSnapshot) {
        String name = "V59 session " + UUID.randomUUID();
        jdbc.update("""
                insert into bingo_sessions
                    (room_id, session_name, state, scheduled_start_at, ticket_price_snapshot,
                     currency_snapshot, session_capacity_snapshot, max_tickets_per_player_snapshot,
                     ticket_sales_close_on_session_start, allow_multiple_winners_per_prize,
                     patterns_snapshot_json, prizes_snapshot_json, created_at, updated_at)
                values (?, ?, 'SCHEDULED', now(6), 1.00, 'ETB', 10, 1, true, false,
                        '[\"LINE\"]', ?, now(6), now(6))
                """, roomId, name, prizesSnapshot);
        return jdbc.queryForObject("select id from bingo_sessions where session_name=?", Long.class, name);
    }

    private static String rootMessage(Throwable failure) {
        Throwable root = failure;
        while (root.getCause() != null) {
            root = root.getCause();
        }
        return root.getMessage() == null ? "" : root.getMessage();
    }
}
