package com.bakaroo.bingo.backend.feature.auth;

import com.bakaroo.bingo.backend.feature.auth.permission.StaffRoleTemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.bakaroo.bingo.backend.MySqlIntegrationTest;
import com.bakaroo.bingo.backend.config.V59MigrationSafetyCallback;
import com.bakaroo.bingo.backend.feature.auth.dto.AdminLoginRequest;
import com.bakaroo.bingo.backend.feature.auth.security.DeploymentAdminBootstrapRunner;
import com.bakaroo.bingo.backend.feature.auth.security.DeploymentAdminBootstrapService;
import com.bakaroo.bingo.backend.feature.auth.security.StaffRbacInitializationValidationRunner;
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
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.MigrationVersion;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.DefaultApplicationArguments;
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
    @Autowired DataSource dataSource;
    @Autowired UserRepository users;
    @Autowired DeploymentAdminBootstrapService adminBootstrap;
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
        assertThat(jdbc.queryForObject("select count(*) from staff_rbac_migration_evidence", Integer.class)).isZero();
        var runnerOne = new DeploymentAdminBootstrapRunner(
                adminBootstrap, true, "fresh-rbac-admin@example.test", "bootstrap-operator",
                "independent-approver", "IDV-STAFF-001", "CHG-BOOTSTRAP-001",
                false, "", "", "", "", "", "prod");
        var runnerTwo = new DeploymentAdminBootstrapRunner(
                adminBootstrap, true, "fresh-rbac-admin@example.test", "bootstrap-operator",
                "independent-approver", "IDV-STAFF-001", "CHG-BOOTSTRAP-001",
                false, "", "", "", "", "", "prod");
        try (var executor = Executors.newFixedThreadPool(2)) {
            Future<?> first = executor.submit(() -> runnerOne.run(new DefaultApplicationArguments()));
            Future<?> second = executor.submit(() -> runnerTwo.run(new DefaultApplicationArguments()));
            first.get();
            second.get();
        }
        assertDoesNotThrow(this::validateProductionStartup);
        assertThat(jdbc.queryForObject(
                "select count(*) from staff_admin_initial_bootstrap where singleton_id=1", Integer.class)).isEqualTo(1);
        assertThatThrownBy(() -> jdbc.update(
                "update staff_admin_initial_bootstrap set target_email='tampered@example.test' where singleton_id=1"))
                .hasRootCauseMessage("Initial administrator bootstrap evidence is immutable");
        assertThatThrownBy(() -> jdbc.update("delete from staff_admin_initial_bootstrap where singleton_id=1"))
                .hasRootCauseMessage("Initial administrator bootstrap evidence is immutable");
        assertThat(jdbc.queryForObject("""
                select count(*) from information_schema.triggers
                where trigger_name in (
                    'trg_staff_admin_initial_bootstrap_no_update',
                    'trg_staff_admin_initial_bootstrap_no_delete',
                    'trg_staff_admin_bootstrap_recovery_no_update',
                    'trg_staff_admin_bootstrap_recovery_no_delete',
                    'trg_staff_rbac_initial_dual_control_no_update',
                    'trg_staff_rbac_initial_dual_control_no_delete')
                """, Integer.class)).isEqualTo(6);
        assertThat(jdbc.queryForObject(
                "select count(*) from users where email='fresh-rbac-admin@example.test'", Integer.class)).isEqualTo(1);
        User initialAdmin = users.findByEmailIgnoreCase("fresh-rbac-admin@example.test").orElseThrow();
        String originalPasswordHash = initialAdmin.getPasswordHash();
        long originalTokenVersion = initialAdmin.getSecurityTokenVersion();
        jdbc.update("update users set account_activation_expires_at=? where id=?",
                Timestamp.from(Instant.now().minusSeconds(1)), initialAdmin.getId());
        assertThatThrownBy(this::validateProductionStartup)
                .hasMessageContaining("no active SYSTEM_ADMIN");
        var recoveryRunner = new DeploymentAdminBootstrapRunner(
                adminBootstrap, false, "", "", "", "", "", true,
                "incident-operator", "independent-approver", "IDV-RECOVERY-001",
                "INC-RECOVERY-001", "Expired initial administrator invitation", "prod");
        recoveryRunner.run(new DefaultApplicationArguments());
        User recoveredAdmin = users.findById(initialAdmin.getId()).orElseThrow();
        assertThat(recoveredAdmin.getStatus()).isEqualTo(AccountStatus.PENDING);
        assertThat(recoveredAdmin.getIdentityType()).isEqualTo(UserIdentityType.STAFF);
        assertThat(recoveredAdmin.getStaffRoleKeys()).containsOnly("SYSTEM_ADMIN");
        assertThat(recoveredAdmin.getPasswordHash()).isEqualTo(originalPasswordHash);
        assertThat(jdbc.queryForObject(
                "select count(*) from staff_admin_bootstrap_recovery_audit", Integer.class)).isEqualTo(1);
        assertThatThrownBy(() -> jdbc.update("delete from staff_admin_bootstrap_recovery_audit where id=1"))
                .hasRootCauseMessage("Initial administrator recovery audit is append-only");
        assertThat(recoveredAdmin.getSecurityTokenVersion()).isEqualTo(originalTokenVersion);
        assertThat(recoveredAdmin.getAccountActivationExpiresAt()).isAfter(Instant.now());
        assertThat(jdbc.queryForObject(
                "select count(*) from staff_admin_bootstrap_recovery_audit", Integer.class)).isEqualTo(1);
        assertDoesNotThrow(this::validateProductionStartup);
        assertThatThrownBy(() -> recoveryRunner.run(new DefaultApplicationArguments()))
                .hasMessageContaining("Only the expired invitation");
        verify(notifications, times(2))
                .sendActivationLinkSynchronously(org.mockito.ArgumentMatchers.any(User.class),
                        org.mockito.ArgumentMatchers.anyString());
        new DeploymentAdminBootstrapRunner(
                adminBootstrap, true, "changed-email@example.test,invalid", "another-operator",
                "another-approver", "IDV-STAFF-002", "CHG-BOOTSTRAP-002",
                false, "", "", "", "", "", "prod").run(new DefaultApplicationArguments());
        assertThat(users.count()).isEqualTo(1);
        assertThat(jdbc.queryForObject(
                "select count(*) from staff_admin_initial_bootstrap where singleton_id=1", Integer.class)).isEqualTo(1);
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
        assertDoesNotThrow(this::validateProductionStartup);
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

        Flyway beforeEvidence = flyway("161");
        beforeEvidence.migrate();
        verifyUpgradeFixture(fixture);
        jdbc.update("delete from user_staff_roles where user_id=? and role_key='CUSTOMER_SUPPORT'",
                fixture.activeSupport().id());
        jdbc.update("insert into user_staff_roles (user_id, role_key) values (?, 'FINANCE_OFFICER')",
                fixture.activeSupport().id());
        jdbc.update("insert into user_staff_roles (user_id, role_key) values (?, 'GAME_OPERATOR')",
                fixture.activeSupport().id());
        jdbc.update("update users set status='DISABLED' where id=?", fixture.suspendedSupport().id());
        jdbc.update("delete from user_staff_roles where user_id=?", fixture.suspendedSupport().id());

        execute("create table staff_rbac_migration_evidence (user_id bigint not null primary key)");
        RuntimeException partialV162Failure = assertThrows(RuntimeException.class, () -> flyway(null).migrate());
        assertThat(causeMessages(partialV162Failure))
                .contains("partial V162 evidence table is missing column");
        assertNoSuccessfulMigration("162");
        execute("drop table staff_rbac_migration_evidence");
        flyway(null).repair();

        flyway("165").migrate();
        long ledgerOnlyUserId = insertStaffIdentity("ledger-only-rbac@example.test");
        long financeOfficerUserId = insertStaffIdentity("ledger-officer@example.test");
        long financeManagerUserId = insertStaffIdentity("ledger-manager@example.test");
        long financeExecutorUserId = insertStaffIdentity("ledger-executor@example.test");
        long oldLedgerTokenVersion = jdbc.queryForObject(
                "select security_token_version from users where id=?", Long.class, financeOfficerUserId);
        jdbc.update("insert into user_staff_roles (user_id, role_key) values (?, 'LEDGER_BACKFILL_PREPARER')",
                ledgerOnlyUserId);
        jdbc.update("insert into user_staff_roles (user_id, role_key) values (?, 'CUSTOMER_SUPPORT')",
                ledgerOnlyUserId);
        jdbc.update("""
                insert into staff_roles
                    (role_key, display_name, description, system_protected, active, version, created_at, updated_at)
                values ('CUSTOM_LEDGER_READER', 'Custom ledger reader', 'Read-only custom access',
                        false, true, 0, current_timestamp(6), current_timestamp(6))
                """);
        jdbc.update("""
                insert into staff_role_permissions (role_key, permission_key)
                values ('CUSTOM_LEDGER_READER', 'FINANCE_LEDGER_VIEW')
                """);
        jdbc.update("""
                insert into staff_role_delegation_permissions (role_key, permission_key, created_at)
                values ('CUSTOM_LEDGER_READER', 'FINANCE_LEDGER_VIEW', current_timestamp(6))
                """);
        jdbc.update("insert into user_staff_roles (user_id, role_key) values (?, 'CUSTOM_LEDGER_READER')",
                ledgerOnlyUserId);
        jdbc.update("""
                insert into user_staff_roles (user_id, role_key)
                values (?, 'FINANCE_OFFICER'), (?, 'LEDGER_BACKFILL_PREPARER'),
                       (?, 'FINANCE_MANAGER'), (?, 'LEDGER_BACKFILL_APPROVER'),
                       (?, 'FINANCE_OFFICER'), (?, 'LEDGER_BACKFILL_EXECUTOR')
                """, financeOfficerUserId, financeOfficerUserId,
                financeManagerUserId, financeManagerUserId,
                financeExecutorUserId, financeExecutorUserId);
        jdbc.update("""
                insert into staff_role_access_requests
                    (target_user_id, requester_user_id, status, request_version,
                     expected_security_token_version, previous_role_keys, expected_role_keys,
                     proposed_role_keys, previous_permissions, expected_permissions,
                     proposed_permissions, role_versions, reason, submitted_at)
                values (?, ?, 'PENDING', 0, 0, json_array(), json_array(),
                        json_array('LEDGER_BACKFILL_PREPARER'), json_array(), json_array(),
                        json_array('FINANCE_LEDGER_BACKFILL_PREPARE'), json_object(),
                        'Legacy pending ledger access', current_timestamp(6))
                """, ledgerOnlyUserId, fixture.admin().id());
        String preMigrationLedgerToken =
                jwtService.generateToken(users.findById(financeOfficerUserId).orElseThrow());

        execute("create table user_staff_permission_grants (user_id bigint not null primary key)");
        RuntimeException partialV166Failure = assertThrows(RuntimeException.class, () -> flyway(null).migrate());
        assertThat(causeMessages(partialV166Failure)).contains("partial V166 DDL exists");
        assertNoSuccessfulMigration("166");
        execute("drop table user_staff_permission_grants");
        flyway(null).repair();

        flyway("166").migrate();
        jdbc.update("""
                insert into staff_role_access_requests
                    (target_user_id, requester_user_id, status, request_version,
                     expected_security_token_version, previous_role_keys, expected_role_keys,
                     proposed_role_keys, previous_permissions, expected_permissions,
                     proposed_permissions, role_versions, reason, submitted_at,
                     request_type, requested_direct_permissions)
                values (?, ?, 'PENDING', 0, 0, json_array(), json_array(),
                        json_array(), json_array(), json_array(), json_array(), json_object(),
                        'Historical direct ledger access', current_timestamp(6),
                        'DIRECT_PERMISSION', json_array('FINANCE_LEDGER_BACKFILL_PREVIEW'))
                """, fixture.activeSupport().id(), fixture.admin().id());
        execute("create table staff_ledger_permission_grant_history (migration_version varchar(12))");
        RuntimeException partialV167Failure = assertThrows(RuntimeException.class, () -> flyway(null).migrate());
        assertThat(causeMessages(partialV167Failure)).contains("partial V167 DDL exists");
        assertNoSuccessfulMigration("167");
        execute("drop table staff_ledger_permission_grant_history");
        flyway(null).repair();
        flyway(null).migrate();
        assertMigrationEvidence(fixture);
        assertDoesNotThrow(this::validateProductionStartup);
        assertThat(jdbc.queryForObject(
                "select reason from staff_role_access_requests where target_user_id=? and request_type='DIRECT_PERMISSION'",
                String.class, fixture.activeSupport().id())).isEqualTo("Historical direct ledger access");
        assertThat(jdbc.queryForObject(
                "select reason_code from staff_role_access_requests where target_user_id=? and request_type='DIRECT_PERMISSION'",
                String.class, fixture.activeSupport().id())).isNull();
        assertThat(jdbc.queryForObject(
                "select reason_code from staff_role_access_requests where target_user_id=? and request_type='ROLE_ASSIGNMENT'",
                String.class, ledgerOnlyUserId)).isNull();
        assertThat(jdbc.queryForList(
                "select role_key from staff_roles where system_protected=true", String.class))
                .containsExactlyInAnyOrder(
                        "SYSTEM_ADMIN", "GAME_OPERATOR", "CUSTOMER_SUPPORT", "FINANCE_OFFICER",
                        "FINANCE_MANAGER", "PAYMENT_GATEWAY_OPERATOR", "COMMUNICATIONS_MANAGER", "AUDITOR");
        assertThat(jdbc.queryForObject(
                "select count(*) from staff_roles where system_protected=true and active=true",
                Integer.class)).isEqualTo(8);
        assertThat(jdbc.queryForObject("""
                select count(*) from staff_roles
                where role_key in (
                    'LEDGER_BACKFILL_PREPARER', 'LEDGER_BACKFILL_APPROVER', 'LEDGER_BACKFILL_EXECUTOR',
                    'FINANCE_LEDGER_PREPARER', 'FINANCE_LEDGER_APPROVER', 'FINANCE_LEDGER_EXECUTOR'
                ) and (system_protected=true or active=true)
                """, Integer.class)).isZero();
        assertThat(jdbc.queryForObject("""
                select count(*) from user_staff_roles
                where role_key in (
                    'LEDGER_BACKFILL_PREPARER', 'LEDGER_BACKFILL_APPROVER', 'LEDGER_BACKFILL_EXECUTOR',
                    'FINANCE_LEDGER_PREPARER', 'FINANCE_LEDGER_APPROVER', 'FINANCE_LEDGER_EXECUTOR'
                )
                """, Integer.class)).isZero();
        assertThat(jdbc.queryForObject("""
                select count(*) from information_schema.tables
                where table_schema=database() and table_name='user_staff_permission_grants'
                """, Integer.class)).isZero();
        assertThat(jdbc.queryForList("""
                select permission_key from staff_ledger_permission_grant_history
                where migration_version='167' and user_id=? order by permission_key
                """, String.class, financeOfficerUserId))
                .containsExactly("FINANCE_LEDGER_BACKFILL_PREPARE", "FINANCE_LEDGER_BACKFILL_PREVIEW");
        assertThat(jdbc.queryForList("""
                select permission_key from staff_ledger_permission_grant_history
                where migration_version='167' and user_id=? order by permission_key
                """, String.class, financeManagerUserId))
                .containsExactly("FINANCE_LEDGER_BACKFILL_APPROVE");
        assertThat(jdbc.queryForList("""
                select permission_key from staff_ledger_permission_grant_history
                where migration_version='167' and user_id=? order by permission_key
                """, String.class, financeExecutorUserId))
                .containsExactly("FINANCE_LEDGER_BACKFILL_EXECUTE");
        assertThat(jdbc.queryForObject("""
                select count(*) from user_staff_roles
                where user_id=? and role_key in ('FINANCE_OFFICER', 'FINANCE_MANAGER')
                """, Integer.class, ledgerOnlyUserId)).isZero();
        assertThat(jdbc.queryForObject("""
                select migration_outcome from staff_ledger_role_consolidation_impact
                where migration_version='166' and user_id=?
                """, String.class, ledgerOnlyUserId)).isEqualTo("APPROVAL_REQUIRED");
        assertThat(jdbc.queryForObject("""
                select review_status_at_capture from staff_ledger_role_consolidation_impact
                where migration_version='166' and user_id=?
                """, String.class, ledgerOnlyUserId)).isEqualTo("OPEN");
        assertThat(jdbc.queryForObject("""
                select count(*) from staff_ledger_role_consolidation_impact
                where migration_version='166' and user_id=?
                  and json_contains(recommended_finance_roles, json_quote('FINANCE_OFFICER'))
                  and json_length(additional_permissions) > 0
                """, Integer.class, ledgerOnlyUserId)).isEqualTo(1);
        assertThat(jdbc.queryForObject("""
                select count(*) from user_staff_roles
                where user_id=? and role_key='CUSTOM_LEDGER_READER'
                """, Integer.class, ledgerOnlyUserId)).isEqualTo(1);
        assertThat(jdbc.queryForObject("""
                select count(*) from staff_roles
                where role_key='CUSTOM_LEDGER_READER' and active=true and system_protected=false
                """, Integer.class)).isEqualTo(1);
        assertThat(jdbc.queryForObject("""
                select count(*) from staff_role_access_requests
                where target_user_id=? and status='STALE'
                """, Integer.class, ledgerOnlyUserId)).isEqualTo(1);
        assertThat(jdbc.queryForObject("""
                select count(*) from staff_role_access_requests
                where target_user_id=? and status='STALE'
                  and request_type='DIRECT_PERMISSION'
                  and outcome='DIRECT_LEDGER_REQUEST_RETIRED_V167'
                  and json_contains(requested_direct_permissions, json_quote('FINANCE_LEDGER_BACKFILL_PREVIEW'))
                """, Integer.class, fixture.activeSupport().id())).isEqualTo(1);
        assertThat(jdbc.queryForObject("""
                select count(*) from staff_role_access_requests
                where target_user_id=? and status='STALE'
                  and request_type='ROLE_ASSIGNMENT'
                """, Integer.class, ledgerOnlyUserId)).isEqualTo(1);
        assertThat(jdbc.queryForObject("""
                select count(*) from staff_ledger_permission_consolidation_impact
                where migration_version='167' and user_id=? and review_required=true
                  and json_length(resulting_role_keys)=2
                  and json_contains(resulting_role_keys, json_quote('CUSTOMER_SUPPORT'))
                  and json_contains(resulting_role_keys, json_quote('CUSTOM_LEDGER_READER'))
                """, Integer.class, ledgerOnlyUserId)).isEqualTo(1);
        assertThat(jdbc.queryForObject(
                "select security_token_version from users where id=?", Long.class, financeOfficerUserId))
                .isEqualTo(oldLedgerTokenVersion + 2);
        assertThat(jdbc.queryForList("""
                select permission_key from staff_role_permissions
                where permission_key in (
                    'FINANCE_LEDGER_BACKFILL_PREVIEW', 'FINANCE_LEDGER_BACKFILL_PREPARE',
                    'FINANCE_LEDGER_BACKFILL_APPROVE', 'FINANCE_LEDGER_BACKFILL_EXECUTE'
                )
                """, String.class)).containsExactlyInAnyOrder(
                "FINANCE_LEDGER_BACKFILL_PREVIEW", "FINANCE_LEDGER_BACKFILL_PREPARE",
                "FINANCE_LEDGER_BACKFILL_APPROVE", "FINANCE_LEDGER_BACKFILL_EXECUTE");
        assertThat(jdbc.queryForObject("""
                select count(*) from staff_role_permissions
                where (role_key='FINANCE_OFFICER' and permission_key in (
                    'FINANCE_LEDGER_BACKFILL_PREVIEW', 'FINANCE_LEDGER_BACKFILL_PREPARE',
                    'FINANCE_LEDGER_BACKFILL_EXECUTE'))
                   or (role_key='FINANCE_MANAGER' and permission_key in (
                    'FINANCE_LEDGER_BACKFILL_APPROVE', 'ADMIN_AUDIT_VIEW'))
                   or (role_key='AUDITOR' and permission_key='GATEWAY_RECONCILIATION_VIEW')
                """, Integer.class)).isEqualTo(6);
        mockMvc.perform(get("/api/v1/admin/roles")
                        .header("Authorization", "Bearer " + preMigrationLedgerToken))
                .andExpect(status().isUnauthorized());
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
        String rolesJson = mockMvc.perform(
                        get("/api/v1/admin/roles").header("Authorization", "Bearer " + freshToken))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        JsonNode rolesResponse = objectMapper.readTree(rolesJson);
        assertThat(rolesResponse.toString())
                .contains("SYSTEM_ADMIN", "FINANCE_OFFICER", "FINANCE_MANAGER")
                .doesNotContain(
                        "LEDGER_BACKFILL_PREPARER", "LEDGER_BACKFILL_APPROVER", "LEDGER_BACKFILL_EXECUTOR",
                        "FINANCE_LEDGER_PREPARER", "FINANCE_LEDGER_APPROVER", "FINANCE_LEDGER_EXECUTOR");

        mockMvc.perform(post("/api/v1/admin/roles/users/" + financeOfficerUserId + "/ledger-permissions")
                        .header("Authorization", "Bearer " + freshToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isNotFound());
        mockMvc.perform(post("/api/v1/admin/roles/users/" + financeOfficerUserId
                                + "/ledger-permissions/FINANCE_LEDGER_BACKFILL_EXECUTE/revoke")
                        .header("Authorization", "Bearer " + freshToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isNotFound());
        long replacementAdminId = insertStaffIdentity("replacement-admin@example.test");
        jdbc.update("insert into user_staff_roles (user_id, role_key) values (?, 'SYSTEM_ADMIN')",
                replacementAdminId);
        jdbc.update("delete from user_staff_roles where user_id=? and role_key='SYSTEM_ADMIN'",
                fixture.admin().id());
        assertDoesNotThrow(this::runStartupValidation);
        assertDoesNotThrow(this::runStartupValidation);
        assertThat(jdbc.queryForObject("""
                select mapped_role_key from staff_rbac_migration_evidence
                where migration_version='156' and user_id=?
                """, String.class, fixture.admin().id())).isEqualTo("SYSTEM_ADMIN");

        jdbc.update("delete from user_staff_roles where user_id=?", fixture.activeSupport().id());
        assertDoesNotThrow(this::runStartupValidation);
        assertThat(jdbc.queryForObject("""
                select mapped_role_key from staff_rbac_migration_evidence
                where migration_version='156' and user_id=?
                """, String.class, fixture.activeSupport().id())).isEqualTo("CUSTOMER_SUPPORT");

        resolveLegacyReview(fixture.admin().id(), fixture.ledger().id());
        assertDoesNotThrow(this::runStartupValidation);
        assertThat(jdbc.queryForList(
                "select role_key from user_staff_roles where user_id=?", String.class, fixture.ledger().id()))
                .isEmpty();
        assertThat(jdbc.queryForObject("""
                select review_status_at_capture
                from staff_rbac_migration_evidence
                where migration_version='156' and user_id=?
                """, String.class, fixture.ledger().id())).isEqualTo("OPEN");

        jdbc.update("insert into staff_role_permissions (role_key, permission_key) "
                + "values ('SYSTEM_ADMIN', 'FINANCE_DEPOSIT_CONFIRM')");
        assertThatThrownBy(this::validateProductionStartup)
                .hasMessageContaining("protected role permission mappings differ");
        jdbc.update("delete from staff_role_permissions "
                + "where role_key='SYSTEM_ADMIN' and permission_key='FINANCE_DEPOSIT_CONFIRM'");

        jdbc.update("delete from user_staff_roles where user_id=? and role_key='SYSTEM_ADMIN'",
                replacementAdminId);
        assertThatThrownBy(this::validateProductionStartup)
                .hasMessageContaining("no active staff identity with SYSTEM_ADMIN");
        jdbc.update("insert into user_staff_roles (user_id, role_key) values (?, 'SYSTEM_ADMIN')",
                fixture.admin().id());
        assertDoesNotThrow(this::runStartupValidation);

        cleanable.clean();
        flyway("163").migrate();
        execute("create table staff_admin_initial_bootstrap (singleton_id tinyint primary key)");
        RuntimeException partialV164Failure = assertThrows(RuntimeException.class, () -> flyway(null).migrate());
        assertThat(causeMessages(partialV164Failure)).contains("V164 left partial DDL table");
        assertNoSuccessfulMigration("164");
        execute("drop table staff_admin_initial_bootstrap");
        flyway(null).repair();
        flyway(null).migrate();
        assertThat(jdbc.queryForObject(
                "select count(*) from staff_admin_initial_bootstrap", Integer.class)).isZero();
        assertThat(jdbc.queryForObject(
                "select count(*) from staff_admin_bootstrap_recovery_audit", Integer.class)).isZero();
        assertThat(jdbc.queryForObject(
                "select count(*) from staff_rbac_initial_dual_control_recovery", Integer.class)).isZero();
        long dualControlTarget = insertStaffIdentity("dual-control-recovery@example.test");
        String dualControlEvidenceInsert = """
                insert into staff_rbac_initial_dual_control_recovery
                    (singleton_id, target_user_id, authorized_operator, approving_operator,
                     identity_verification_reference, approval_reference, reason, database_actor,
                     previous_security_token_version, resulting_security_token_version, created_at)
                values (1, ?, 'recovery-operator', 'independent-approver', 'IDV-DUAL-001',
                        'CHG-DUAL-001', 'Establish initial dual control', 'integration-runner',
                        0, 1, current_timestamp(6))
                """;
        jdbc.update(dualControlEvidenceInsert, dualControlTarget);
        assertThatThrownBy(() -> jdbc.update(dualControlEvidenceInsert, dualControlTarget))
                .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbc.update("""
                update staff_rbac_initial_dual_control_recovery
                set reason='Repeated recovery'
                where singleton_id=1
                """)).hasRootCauseMessage("Initial dual-control recovery evidence is immutable");
        assertThatThrownBy(() -> jdbc.update(
                "delete from staff_rbac_initial_dual_control_recovery where singleton_id=1"))
                .hasRootCauseMessage("Initial dual-control recovery evidence is immutable");
        assertThat(jdbc.queryForObject(
                "select count(*) from staff_rbac_initial_dual_control_recovery", Integer.class)).isEqualTo(1);
        cleanable.clean();
    }

    private void resolveLegacyReview(long actorUserId, long reviewedUserId) {
        String reason = "Reviewed without granting replacement permissions";
        assertThat(jdbc.update("""
                update legacy_staff_role_migration_review
                set resolution_status='RESOLVED',
                    resolved_at=current_timestamp(6),
                    resolved_by_user_id=?,
                    resolution_reason=?
                where user_id=? and resolution_status='OPEN'
                """, actorUserId, reason, reviewedUserId)).isEqualTo(1);
        jdbc.update("""
                insert into audit_log_entries
                    (actor_user_id, action, target_type, target_id, reason, operation_id, metadata_json, created_at)
                values (?, 'LEGACY_STAFF_ROLE_REVIEW_RESOLVED', 'USER', ?, ?, ?, '{}', current_timestamp(6))
                """, actorUserId, reviewedUserId, reason, UUID.randomUUID().toString());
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
        assertUserPreserved(fixture.mixedPlayer(), 0L, UserRole.PLAYER);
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
        var rejectedLegacyRole = assertThrows(org.springframework.dao.DataAccessException.class,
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

    private void assertUserPreserved(
            SeededUser expected, long securityTokenVersion, UserRole... expectedPlayerRoles) {
        User user = users.findByEmailIgnoreCase(expected.email()).orElseThrow();
        assertThat(user.getId()).isEqualTo(expected.id());
        assertThat(user.getPasswordHash()).isEqualTo(expected.passwordHash());
        assertThat(user.getStatus().name()).isEqualTo(expected.status());
        assertThat(user.getCreatedAt()).isEqualTo(CREATED_AT);
        assertThat(user.getUpdatedAt()).isEqualTo(UPDATED_AT);
        assertThat(user.getSecurityTokenVersion()).isEqualTo(securityTokenVersion);
        assertThat(user.getRoles()).containsExactlyInAnyOrder(expectedPlayerRoles);
    }

    private void assertStaffRole(long userId, String roleKey) {
        assertThat(jdbc.queryForList(
                "select role_key from user_staff_roles where user_id=?", String.class, userId))
                .contains(roleKey);
    }

    private void validateProductionStartup() {
        StaffRbacMigrationSafetyCallback strictValidator = new StaffRbacMigrationSafetyCallback(true);
        jdbc.execute((org.springframework.jdbc.core.ConnectionCallback<Void>) connection -> {
            strictValidator.validateProductionStartup(connection);
            return null;
        });
    }

    private void runStartupValidation() {
        StaffRbacInitializationValidationRunner runner = new StaffRbacInitializationValidationRunner(
                dataSource, new StaffRbacMigrationSafetyCallback(true));
        runner.run(new DefaultApplicationArguments());
    }

    private void assertMigrationEvidence(UpgradeFixture fixture) {
        assertThat(jdbc.queryForObject(
                "select count(*) from staff_rbac_migration_evidence", Integer.class))
                .isEqualTo(jdbc.queryForObject(
                        "select count(distinct user_id) from legacy_staff_role_migration_snapshot", Integer.class));
        assertEvidence(fixture.admin(), "ADMIN", "SYSTEM_ADMIN", "MIGRATED", "NOT_REQUIRED", null);
        assertEvidence(fixture.activeSupport(), "SUPPORT", "CUSTOMER_SUPPORT", "MIGRATED", "NOT_REQUIRED", null);
        assertEvidence(fixture.suspendedSupport(), "SUPPORT", "CUSTOMER_SUPPORT", "MIGRATED", "NOT_REQUIRED", null);
        assertEvidence(fixture.ledger(), "LEDGER_APPLY", null, "REVIEW_REQUIRED", "OPEN",
                "LEDGER_APPLY_REQUIRES_PERMISSION_REVIEW");

        Timestamp migrationCompletedAt = jdbc.queryForObject(
                "select installed_on from flyway_schema_history where version='156' and success=true",
                Timestamp.class);
        Timestamp adminEvidenceCompletedAt = jdbc.queryForObject("""
                select completed_at from staff_rbac_migration_evidence
                where migration_version='156' and user_id=?
                """, Timestamp.class, fixture.admin().id());
        assertThat(adminEvidenceCompletedAt).isEqualTo(migrationCompletedAt);
        assertThatThrownBy(() -> jdbc.update("""
                update staff_rbac_migration_evidence
                set mapped_role_key='FINANCE_OFFICER'
                where migration_version='156' and user_id=?
                """, fixture.admin().id()));
        assertThatThrownBy(() -> jdbc.update("""
                delete from staff_rbac_migration_evidence
                where migration_version='156' and user_id=?
                """, fixture.admin().id()));
        assertThat(jdbc.queryForList(
                "select role_key from user_staff_roles where user_id=?", String.class, fixture.activeSupport().id()))
                .containsExactly("GAME_OPERATOR");
        assertThat(jdbc.queryForObject("""
                select count(*) from staff_finance_role_consolidation_impact
                where migration_version='165' and user_id=?
                  and migration_outcome='APPROVAL_REQUIRED'
                  and review_status_at_capture='OPEN'
                  and json_contains(approval_required_role_keys, json_quote('FINANCE_OFFICER'))
                  and json_contains(proposed_role_keys, json_quote('FINANCE_OFFICER'))
                  and json_contains(applied_role_keys, json_quote('GAME_OPERATOR'))
                """, Integer.class, fixture.activeSupport().id())).isEqualTo(1);
        assertThat(jdbc.queryForObject(
                "select status from users where id=?", String.class, fixture.suspendedSupport().id()))
                .isEqualTo("DISABLED");
        assertThat(jdbc.queryForList(
                "select role_key from user_staff_roles where user_id=?", String.class,
                fixture.suspendedSupport().id())).isEmpty();
    }

    private void assertEvidence(
            SeededUser user, String legacyRoles, String mappedRole, String outcome, String reviewStatus,
            String reviewReason) {
        Map<String, Object> evidence = jdbc.queryForMap("""
                select legacy_roles, mapped_role_key, migration_outcome,
                       review_status_at_capture, review_reason
                from staff_rbac_migration_evidence
                where migration_version='156' and user_id=?
                """, user.id());
        assertThat(evidence.get("legacy_roles")).isEqualTo(legacyRoles);
        assertThat(evidence.get("mapped_role_key")).isEqualTo(mappedRole);
        assertThat(evidence.get("migration_outcome")).isEqualTo(outcome);
        assertThat(evidence.get("review_status_at_capture")).isEqualTo(reviewStatus);
        assertThat(evidence.get("review_reason")).isEqualTo(reviewReason);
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
