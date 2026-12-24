package com.bakaroo.bingo.backend.feature.auth;

import com.bakaroo.bingo.backend.feature.auth.permission.StaffRoleTemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.bakaroo.bingo.backend.MySqlIntegrationTest;
import com.bakaroo.bingo.backend.config.V59MigrationSafetyCallback;
import com.bakaroo.bingo.backend.feature.auth.dto.AdminLoginRequest;
import com.bakaroo.bingo.backend.feature.auth.security.DeploymentAdminBootstrapService;
import com.bakaroo.bingo.backend.feature.auth.security.StaffRbacMigrationSafetyCallback;
import com.bakaroo.bingo.backend.feature.auth.service.JwtService;
import com.bakaroo.bingo.backend.feature.user.entity.AccountStatus;
import com.bakaroo.bingo.backend.feature.user.entity.User;
import com.bakaroo.bingo.backend.feature.user.entity.UserIdentityType;
import com.bakaroo.bingo.backend.feature.user.entity.UserRole;
import com.bakaroo.bingo.backend.feature.user.repository.UserRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.MigrationVersion;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

/**
 * Destructive schema-rebuild rehearsal. Run only against the dedicated local MySQL 8 instance,
 * with BINGO_RBAC_MIGRATION_RECREATE_TEST_SCHEMA=true and the MySqlIntegrationTest guard satisfied.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class StaffRbacMigrationIntegrationTest extends MySqlIntegrationTest {
    private static final String DESIGNATED_ADMIN = "kirshipay+admin@gmail.com";
    private static final String ADMIN_PASSWORD = "MigrationAdminPass123!";
    private static final Instant CREATED_AT = Instant.parse("2025-01-02T03:04:05Z");
    private static final Instant UPDATED_AT = Instant.parse("2025-02-03T04:05:06Z");

    @Autowired JdbcTemplate jdbc;
    @Autowired UserRepository users;
    @Autowired DeploymentAdminBootstrapService adminBootstrap;
    @Autowired StaffRbacMigrationSafetyCallback rbacValidator;
    @Autowired JwtService jwtService;
    @Autowired ObjectMapper objectMapper;
    @Autowired MockMvc mockMvc;
    @MockitoBean com.bakaroo.bingo.backend.feature.auth.service.AdminAccountNotificationService notifications;

    @Test
    void mysqlRehearsesFreshInitializationUpgradeReconciliationRecoveryAndLogin() throws Exception {
        Assumptions.assumeTrue(
                "true".equalsIgnoreCase(System.getenv("BINGO_RBAC_MIGRATION_RECREATE_TEST_SCHEMA")),
                "Set BINGO_RBAC_MIGRATION_RECREATE_TEST_SCHEMA=true only for the disposable local MySQL 8 schema.");

        Flyway cleanable = flyway(null);
        cleanable.clean();

        Flyway latest = flyway(null);
        latest.migrate();
        assertThat(jdbc.queryForObject(
                "select initialization_mode from staff_rbac_initialization_state where singleton_id=1", String.class))
                .isEqualTo("FRESH");
        assertThat(jdbc.queryForObject("select count(*) from users", Integer.class)).isZero();
        assertThat(adminBootstrap.bootstrap("fresh-rbac-admin@example.test")).isTrue();
        assertDoesNotThrow(() -> validateProductionStartup(Set.of("fresh-rbac-admin@example.test")));
        assertThat(adminBootstrap.bootstrap("fresh-rbac-admin@example.test")).isFalse();
        cleanable.clean();

        Flyway beforeRoles = flyway("151");
        beforeRoles.migrate();
        SeededUser suspendedAdmin = insertLegacyUser(
                DESIGNATED_ADMIN, "SUSPENDED", "ADMIN", "Suspended designated admin");
        flyway("155").migrate();
        RuntimeException suspendedFailure = assertThrows(RuntimeException.class, () -> flyway(null).migrate());
        assertThat(causeMessages(suspendedFailure)).contains("no active authorized SYSTEM_ADMIN");
        assertThat(jdbc.queryForObject("select status from users where id=?", String.class, suspendedAdmin.id()))
                .isEqualTo("SUSPENDED");
        assertThat(jdbc.queryForObject(
                "select count(*) from user_staff_roles where user_id=?", Integer.class, suspendedAdmin.id()))
                .isZero();
        cleanable.clean();

        flyway("151").migrate();
        insertLegacyUser("support-only@example.test", "ACTIVE", "SUPPORT", "Support only");
        flyway("155").migrate();
        RuntimeException missingAdminFailure = assertThrows(RuntimeException.class, () -> flyway(null).migrate());
        assertThat(causeMessages(missingAdminFailure)).contains("no active authorized SYSTEM_ADMIN");
        assertNoSuccessfulMigration("156");
        cleanable.clean();

        flyway("151").migrate();
        SeededUser recoveryAdmin = insertLegacyUser(
                DESIGNATED_ADMIN, "ACTIVE", "ADMIN", "Designated administrator");
        flyway("155").migrate();
        execute("create table legacy_staff_role_migration_review (user_id bigint primary key)");
        RuntimeException partialDdlFailure = assertThrows(RuntimeException.class, () -> flyway(null).migrate());
        assertThat(causeMessages(partialDdlFailure)).contains("V156 review table already exists");
        execute("drop table legacy_staff_role_migration_review");
        flyway(null).repair();
        execute("insert into user_staff_roles (user_id, role_key) values (" + recoveryAdmin.id()
                + ", 'SYSTEM_ADMIN')");
        jdbc.update("update users set security_token_version=5 where id=?", recoveryAdmin.id());
        String oldToken = jwtService.generateToken(users.findByEmailIgnoreCase(DESIGNATED_ADMIN).orElseThrow());
        assertDoesNotThrow(() -> flyway(null).migrate());
        assertThat(jdbc.queryForObject("select status from users where id=?", String.class, recoveryAdmin.id()))
                .isEqualTo("ACTIVE");
        assertThat(jdbc.queryForObject(
                "select count(*) from user_staff_roles where user_id=? and role_key='SYSTEM_ADMIN'",
                Integer.class, recoveryAdmin.id())).isEqualTo(1);
        assertThat(jdbc.queryForObject(
                "select security_token_version from users where id=?", Long.class, recoveryAdmin.id()))
                .isEqualTo(6L);
        mockMvc.perform(get("/api/v1/admin/roles").header("Authorization", "Bearer " + oldToken))
                .andExpect(status().isUnauthorized());
        cleanable.clean();

        flyway("151").migrate();
        SeededUser partialV158Admin = insertLegacyUser(
                DESIGNATED_ADMIN, "ACTIVE", "ADMIN", "Designated administrator");
        flyway("156").migrate();
        execute("alter table legacy_staff_role_migration_review "
                + "add column resolution_status enum('OPEN','RESOLVED') not null default 'OPEN'");
        RuntimeException partialV158Failure = assertThrows(RuntimeException.class, () -> flyway(null).migrate());
        assertThat(causeMessages(partialV158Failure)).contains("V158 left partial DDL");
        assertThat(jdbc.queryForObject(
                "select count(*) from flyway_schema_history where version='158' and success=true",
                Integer.class)).isZero();
        execute("alter table legacy_staff_role_migration_review drop column resolution_status");
        flyway(null).repair();
        flyway(null).migrate();
        assertThat(jdbc.queryForObject(
                "select count(*) from user_staff_roles where user_id=? and role_key='SYSTEM_ADMIN'",
                Integer.class, partialV158Admin.id())).isEqualTo(1);
        assertDoesNotThrow(this::validateMigrationState);
        cleanable.clean();

        flyway("151").migrate();
        UpgradeFixture fixture = seedUpgradeFixture();
        flyway("155").migrate();
        long financeImpactUserId = insertStaffIdentity("finance-impact@example.test");
        jdbc.update("insert into user_staff_roles (user_id, role_key) values (?, 'FINANCE_APPROVER')",
                financeImpactUserId);
        execute("insert into user_staff_roles (user_id, role_key) values (" + fixture.admin().id()
                + ", 'SYSTEM_ADMIN')");
        jdbc.update("update users set security_token_version=5 where id=?", fixture.admin().id());
        String staleToken = jwtService.generateToken(users.findByEmailIgnoreCase(DESIGNATED_ADMIN).orElseThrow());

        Flyway migration = flyway(null);
        migration.migrate();
        verifyUpgradeFixture(fixture);
        assertDoesNotThrow(this::validateMigrationState);
        assertThat(jdbc.queryForObject("""
                select count(*)
                from staff_financial_permission_migration_impact
                where migration_version='160' and user_id=? and role_key='FINANCE_APPROVER'
                """, Integer.class, financeImpactUserId)).isEqualTo(5);
        assertThat(jdbc.queryForList("""
                select permission_key
                from staff_role_permissions
                where role_key='FINANCE_APPROVER'
                """, String.class)).doesNotContain(
                "FINANCE_DEPOSIT_POLICY_MANAGE",
                "FINANCE_WITHDRAWAL_POLICY_MANAGE",
                "FINANCE_TRANSFER_POLICY_MANAGE",
                "FINANCE_LEDGER_BACKFILL_APPLY",
                "FINANCE_PRIZE_CREDIT_CONTROL");
        assertThat(jdbc.queryForObject("""
                select count(*)
                from user_staff_roles
                where user_id=? and role_key in (
                    'FINANCE_POLICY_MANAGER', 'FINANCE_LEDGER_PREPARER',
                    'FINANCE_LEDGER_APPROVER', 'FINANCE_LEDGER_EXECUTOR'
                )
                """, Integer.class, financeImpactUserId)).isZero();
        assertThat(jdbc.queryForObject("""
                select count(*)
                from staff_permissions
                where permission_key='FINANCE_LEDGER_BACKFILL_APPLY'
                """, Integer.class)).isZero();

        mockMvc.perform(get("/api/v1/admin/roles").header("Authorization", "Bearer " + staleToken))
                .andExpect(status().isUnauthorized());
        String loginJson = objectMapper.writeValueAsString(new AdminLoginRequest(DESIGNATED_ADMIN, ADMIN_PASSWORD));
        String loginBody = mockMvc.perform(post("/api/v1/admin/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(loginJson))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.user.staffRoles[0]").value("SYSTEM_ADMIN"))
                .andExpect(jsonPath("$.user.effectivePermissions").isArray())
                .andReturn()
                .getResponse()
                .getContentAsString();
        JsonNode login = objectMapper.readTree(loginBody);
        assertThat(login.path("user").path("effectivePermissions").toString())
                .contains("ADMIN_ROLE_MANAGE", "DASHBOARD_VIEW")
                .doesNotContain("FINANCE_DEPOSIT_CONFIRM", "FINANCE_WITHDRAWAL_CONFIRM");
        String freshToken = login.path("accessToken").asText();
        mockMvc.perform(get("/api/v1/admin/dashboard/metrics").header("Authorization", "Bearer " + freshToken))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/v1/admin/roles").header("Authorization", "Bearer " + freshToken))
                .andExpect(status().isOk());
    }

    private UpgradeFixture seedUpgradeFixture() throws SQLException {
        SeededUser admin = insertLegacyUser(DESIGNATED_ADMIN, "ACTIVE", "ADMIN", "Designated administrator");
        SeededUser activeSupport = insertLegacyUser(
                "support-one@example.test", "ACTIVE", "SUPPORT", "Support one");
        SeededUser suspendedSupport = insertLegacyUser(
                "support-two@example.test", "SUSPENDED", "SUPPORT", "Support two");
        SeededUser otherAdmin = insertLegacyUser(
                "other-admin@example.test", "SUSPENDED", "ADMIN", "Other legacy admin");
        SeededUser conflicting = insertLegacyUserWithRoles(
                "conflicting-staff@example.test", "ACTIVE", "Conflicting staff", "ADMIN", "SUPPORT");
        SeededUser mixedPlayer = insertLegacyUserWithRoles(
                "mixed-player@example.test", "ACTIVE", "Mixed player", "PLAYER", "SUPPORT");
        SeededUser ledger = insertLegacyUser(
                "ledger-only@example.test", "ACTIVE", "LEDGER_APPLY", "Legacy ledger user");

        try (Connection connection = openConnection()) {
            try (PreparedStatement wallet = connection.prepareStatement("""
                    insert into wallets
                        (owner_id, currency, available_balance, promotional_balance, version, created_at, updated_at)
                    values (?, 'ETB', 321.00, 12.00, 7, ?, ?)
                    """)) {
                wallet.setLong(1, mixedPlayer.id());
                wallet.setTimestamp(2, Timestamp.from(CREATED_AT));
                wallet.setTimestamp(3, Timestamp.from(UPDATED_AT));
                wallet.executeUpdate();
            }
            try (PreparedStatement audit = connection.prepareStatement("""
                    insert into audit_log_entries
                        (actor_user_id, action, target_type, target_id, reason, operation_id, metadata_json, created_at)
                    values (null, 'RBAC_MIGRATION_FIXTURE', 'USER', ?, 'Preservation fixture', ?, '{}', ?)
                    """)) {
                audit.setLong(1, admin.id());
                audit.setString(2, UUID.randomUUID().toString());
                audit.setTimestamp(3, Timestamp.from(CREATED_AT));
                audit.executeUpdate();
            }
        }
        return new UpgradeFixture(admin, activeSupport, suspendedSupport, otherAdmin, conflicting, mixedPlayer, ledger);
    }

    private SeededUser insertLegacyUser(String email, String status, String primaryRole, String displayName,
            String... additionalRoles) throws SQLException {
        List<String> roles = new ArrayList<>();
        roles.add(primaryRole);
        roles.addAll(List.of(additionalRoles));
        return insertLegacyUserWithRoles(email, status, displayName, roles.toArray(String[]::new));
    }

    private SeededUser insertLegacyUserWithRoles(String email, String status, String displayName,
            String... roles) throws SQLException {
        String passwordHash = email.equalsIgnoreCase(DESIGNATED_ADMIN)
                ? new BCryptPasswordEncoder(4).encode(ADMIN_PASSWORD)
                : new BCryptPasswordEncoder(4).encode("SupportAccountPass123!");
        long userId;
        try (Connection connection = openConnection();
                PreparedStatement insert = connection.prepareStatement("""
                        insert into users
                            (normalized_phone, referral_code, email, display_name, password_hash,
                             status, created_at, updated_at)
                        values (null, ?, ?, ?, ?, ?, ?, ?)
                        """, Statement.RETURN_GENERATED_KEYS)) {
            insert.setString(1, "T" + String.format("%05d", Math.abs(email.hashCode()) % 100000));
            insert.setString(2, email);
            insert.setString(3, displayName);
            insert.setString(4, passwordHash);
            insert.setString(5, status);
            insert.setTimestamp(6, Timestamp.from(CREATED_AT));
            insert.setTimestamp(7, Timestamp.from(UPDATED_AT));
            insert.executeUpdate();
            try (ResultSet keys = insert.getGeneratedKeys()) {
                if (!keys.next()) {
                    throw new SQLException("MySQL did not return an ID for the migration fixture user");
                }
                userId = keys.getLong(1);
            }
        }
        try (Connection connection = openConnection();
                PreparedStatement insert = connection.prepareStatement(
                        "insert into user_roles (user_id, role) values (?, ?)")) {
            for (String role : roles) {
                insert.setLong(1, userId);
                insert.setString(2, role);
                insert.addBatch();
            }
            insert.executeBatch();
        }
        return new SeededUser(userId, email, passwordHash, status, List.of(roles));
    }

    private long insertStaffIdentity(String email) throws SQLException {
        String referralCode = "T" + String.format("%05d", Math.abs(email.hashCode()) % 100000);
        try (Connection connection = openConnection();
                PreparedStatement insert = connection.prepareStatement("""
                        insert into users
                            (normalized_phone, referral_code, email, display_name, password_hash,
                             status, identity_type, created_at, updated_at)
                        values (null, ?, ?, 'Finance impact fixture', 'test-hash', 'ACTIVE', 'STAFF', ?, ?)
                        """, Statement.RETURN_GENERATED_KEYS)) {
            insert.setString(1, referralCode);
            insert.setString(2, email);
            insert.setTimestamp(3, Timestamp.from(CREATED_AT));
            insert.setTimestamp(4, Timestamp.from(UPDATED_AT));
            insert.executeUpdate();
            try (ResultSet keys = insert.getGeneratedKeys()) {
                if (!keys.next()) {
                    throw new SQLException("MySQL did not return an ID for the financial impact fixture");
                }
                return keys.getLong(1);
            }
        }
    }

    private void verifyUpgradeFixture(UpgradeFixture fixture) throws Exception {
        assertUserPreserved(fixture.admin(), 6L);
        assertUserPreserved(fixture.activeSupport(), 1L);
        assertUserPreserved(fixture.suspendedSupport(), 1L);
        assertUserPreserved(fixture.otherAdmin(), 0L);
        assertUserPreserved(fixture.conflicting(), 0L);
        assertUserPreserved(fixture.mixedPlayer(), 0L);
        assertUserPreserved(fixture.ledger(), 0L);

        assertStaffRole(fixture.admin().id(), "SYSTEM_ADMIN");
        assertStaffRole(fixture.activeSupport().id(), "CUSTOMER_SUPPORT");
        assertStaffRole(fixture.suspendedSupport().id(), "CUSTOMER_SUPPORT");
        assertThat(jdbc.queryForObject(
                "select count(*) from legacy_staff_role_migration_review where resolution_status='OPEN'",
                Integer.class)).isEqualTo(4);
        assertThat(jdbc.queryForObject(
                "select count(*) from legacy_staff_role_migration_review where review_reason='CONFLICTING_LEGACY_ROLES'",
                Integer.class)).isEqualTo(1);
        assertThat(jdbc.queryForObject(
                "select count(*) from legacy_staff_role_migration_review where review_reason='IDENTITY_REQUIRES_REVIEW'",
                Integer.class)).isEqualTo(1);
        assertThat(jdbc.queryForObject(
                "select count(*) from user_roles where role in ('ADMIN','SUPPORT','LEDGER_APPLY')",
                Integer.class)).isZero();
        assertThat(jdbc.queryForObject(
                "select count(*) from user_roles where user_id=? and role='PLAYER'",
                Integer.class, fixture.mixedPlayer().id())).isEqualTo(1);
        var rejectedLegacyRole = assertThrows(org.springframework.dao.DataIntegrityViolationException.class,
                () -> jdbc.update("insert into user_roles (user_id, role) values (?, ?)",
                        fixture.admin().id(), "ADMIN"));
        assertThat(causeMessages(rejectedLegacyRole)).contains("chk_user_roles_player_only");
        assertThat(jdbc.queryForObject(
                "select initialization_mode from staff_rbac_initialization_state where singleton_id=1",
                String.class)).isEqualTo("EXISTING");
        assertThat(jdbc.queryForObject(
                "select count(*) from wallets where owner_id=? and available_balance=321.00 "
                        + "and promotional_balance=12.00 and version=7",
                Integer.class, fixture.mixedPlayer().id())).isEqualTo(1);
        assertThat(jdbc.queryForObject(
                "select count(*) from audit_log_entries where action='RBAC_MIGRATION_FIXTURE' and target_id=?",
                Integer.class, fixture.admin().id())).isEqualTo(1);
        assertThat(users.findByEmailIgnoreCase(fixture.mixedPlayer().email()).orElseThrow().getIdentityType())
                .isEqualTo(UserIdentityType.MIGRATION_HOLD);
        assertThat(users.findByEmailIgnoreCase(fixture.suspendedSupport().email()).orElseThrow().getStatus())
                .isEqualTo(AccountStatus.SUSPENDED);
    }

    private void assertUserPreserved(SeededUser expected, long securityTokenVersion) {
        User user = users.findByEmailIgnoreCase(expected.email()).orElseThrow();
        assertThat(user.getId()).isEqualTo(expected.id());
        assertThat(user.getPasswordHash()).isEqualTo(expected.passwordHash());
        assertThat(user.getStatus().name()).isEqualTo(expected.status());
        assertThat(user.getCreatedAt()).isEqualTo(CREATED_AT);
        assertThat(user.getUpdatedAt()).isEqualTo(UPDATED_AT);
        assertThat(user.getSecurityTokenVersion()).isEqualTo(securityTokenVersion);
        assertThat(user.getRoles()).isEmpty();
    }

    private void assertStaffRole(long userId, String roleKey) {
        assertThat(jdbc.queryForList(
                "select role_key from user_staff_roles where user_id=?", String.class, userId))
                .contains(roleKey);
    }

    private void validateProductionStartup(Set<String> emails) {
        StaffRbacMigrationSafetyCallback strictValidator = new StaffRbacMigrationSafetyCallback(true);
        jdbc.execute((org.springframework.jdbc.core.ConnectionCallback<Void>) connection -> {
            strictValidator.validateProductionStartup(connection, emails);
            return null;
        });
    }

    private void validateMigrationState() {
        jdbc.execute((org.springframework.jdbc.core.ConnectionCallback<Void>) connection -> {
            rbacValidator.validateMigrationState(connection);
            return null;
        });
    }

    private void assertNoSuccessfulMigration(String version) {
        assertThat(jdbc.queryForObject(
                "select count(*) from flyway_schema_history where version=? and success=true",
                Integer.class, version)).isZero();
    }

    private void execute(String sql) throws SQLException {
        try (Connection connection = openConnection(); Statement statement = connection.createStatement()) {
            statement.execute(sql);
        }
    }

    private Connection openConnection() throws SQLException {
        TestDatabase database = requireIsolatedTestDatabase();
        return DriverManager.getConnection(database.url(), database.username(), database.password());
    }

    private Flyway flyway(String target) {
        TestDatabase database = requireIsolatedTestDatabase();
        var configuration = Flyway.configure()
                .dataSource(database.url(), database.username(), database.password())
                .locations("classpath:db/migration/common", "classpath:db/migration/test")
                .schemas(DATABASE)
                .defaultSchema(DATABASE)
                .cleanDisabled(false)
                .callbacks(new V59MigrationSafetyCallback(), new StaffRbacMigrationSafetyCallback(true));
        if (target != null) {
            configuration.target(MigrationVersion.fromVersion(target));
        }
        return configuration.load();
    }

    private static String causeMessages(Throwable throwable) {
        List<String> messages = new ArrayList<>();
        for (Throwable cause = throwable; cause != null; cause = cause.getCause()) {
            messages.add(String.valueOf(cause.getMessage()));
        }
        return String.join(" | ", messages);
    }

    private record SeededUser(long id, String email, String passwordHash, String status, List<String> legacyRoles) {
    }

    private record UpgradeFixture(
            SeededUser admin,
            SeededUser activeSupport,
            SeededUser suspendedSupport,
            SeededUser otherAdmin,
            SeededUser conflicting,
            SeededUser mixedPlayer,
            SeededUser ledger) {
    }
}
