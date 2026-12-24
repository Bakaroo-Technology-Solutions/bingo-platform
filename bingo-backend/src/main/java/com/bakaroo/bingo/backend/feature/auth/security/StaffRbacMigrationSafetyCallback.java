package com.bakaroo.bingo.backend.feature.auth.security;

import com.bakaroo.bingo.backend.feature.auth.permission.StaffPermission;
import com.bakaroo.bingo.backend.feature.auth.permission.StaffRoleTemplate;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;
import org.flywaydb.core.api.MigrationInfo;
import org.flywaydb.core.api.callback.Callback;
import org.flywaydb.core.api.callback.Context;
import org.flywaydb.core.api.callback.Event;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Fails closed around the non-transactional legacy RBAC migration and validates its result. */
public final class StaffRbacMigrationSafetyCallback implements Callback {
    private static final Logger log = LoggerFactory.getLogger(StaffRbacMigrationSafetyCallback.class);
    private static final String DESIGNATED_ADMIN_EMAIL = "kirshipay+admin@gmail.com";
    private static final Set<String> V156_PERMISSION_ADDITIONS = Set.of(
            "SYSTEM_ADMIN:GAME_POLICY_MANAGE",
            "SYSTEM_ADMIN:NOTIFICATION_TEMPLATE_MANAGE",
            "SYSTEM_ADMIN:NOTIFICATION_RULE_MANAGE",
            "SYSTEM_ADMIN:REWARD_CAMPAIGN_MANAGE",
            "CUSTOMER_SUPPORT:FINANCE_DEPOSIT_VIEW",
            "CUSTOMER_SUPPORT:FINANCE_WITHDRAWAL_VIEW",
            "CUSTOMER_SUPPORT:GAME_CLAIM_REVIEW");
    private static final Set<String> V157_PERMISSION_ADDITIONS = Set.of(
            "SYSTEM_ADMIN:PLAYER_VERIFY",
            "SYSTEM_ADMIN:PLAYER_STATUS_MANAGE",
            "FINANCE_APPROVER:FINANCE_DEPOSIT_POLICY_MANAGE",
            "FINANCE_APPROVER:FINANCE_WITHDRAWAL_POLICY_MANAGE",
            "FINANCE_APPROVER:FINANCE_TRANSFER_POLICY_MANAGE",
            "FINANCE_APPROVER:FINANCE_LEDGER_BACKFILL_APPLY",
            "FINANCE_APPROVER:FINANCE_PRIZE_CREDIT_CONTROL",
            "FINANCE_APPROVER:PLAYER_VERIFY",
            "CUSTOMER_SUPPORT:PLAYER_VERIFY");
    private static final Set<String> V160_ADDED_PERMISSIONS = Set.of(
            "FINANCE_LEDGER_BACKFILL_PREVIEW",
            "FINANCE_LEDGER_BACKFILL_PREPARE",
            "FINANCE_LEDGER_BACKFILL_APPROVE",
            "FINANCE_LEDGER_BACKFILL_EXECUTE");
    private static final Set<String> V160_ADDED_ROLES = Set.of(
            "FINANCE_POLICY_MANAGER",
            "FINANCE_LEDGER_PREPARER",
            "FINANCE_LEDGER_APPROVER",
            "FINANCE_LEDGER_EXECUTOR");
    private static final Set<String> V160_REMOVED_ROLE_MAPPINGS = Set.of(
            "FINANCE_APPROVER:FINANCE_DEPOSIT_POLICY_MANAGE",
            "FINANCE_APPROVER:FINANCE_WITHDRAWAL_POLICY_MANAGE",
            "FINANCE_APPROVER:FINANCE_TRANSFER_POLICY_MANAGE",
            "FINANCE_APPROVER:FINANCE_PRIZE_CREDIT_CONTROL",
            "FINANCE_APPROVER:FINANCE_LEDGER_BACKFILL_APPLY");
    private static final Set<String> PRE_V156_REQUIRED_TABLES = Set.of(
            "users", "user_roles", "staff_roles", "staff_role_permissions", "staff_permissions",
            "user_staff_roles", "legacy_staff_role_migration_snapshot");
    private final boolean requireActiveAdministrator;

    public StaffRbacMigrationSafetyCallback(boolean requireActiveAdministrator) {
        this.requireActiveAdministrator = requireActiveAdministrator;
    }

    @Override
    public boolean supports(Event event, Context context) {
        MigrationInfo migration = context == null ? null : context.getMigrationInfo();
        if (migration == null || migration.getVersion() == null) {
            return false;
        }
        String version = migration.getVersion().getVersion();
        return (event == Event.BEFORE_EACH_MIGRATE
                && ("156".equals(version) || "158".equals(version) || "160".equals(version)))
                || (event == Event.AFTER_EACH_MIGRATE && ("158".equals(version) || "160".equals(version)));
    }

    @Override
    public boolean canHandleInTransaction(Event event, Context context) {
        return false;
    }

    @Override
    public void handle(Event event, Context context) {
        try {
            if (event == Event.BEFORE_EACH_MIGRATE) {
                String version = context.getMigrationInfo().getVersion().getVersion();
                switch (version) {
                    case "156" -> preflightV156(context.getConnection());
                    case "158" -> preflightV158(context.getConnection());
                    case "160" -> preflightV160(context.getConnection());
                    default -> throw new IllegalStateException("Unsupported staff RBAC preflight version " + version);
                }
            } else {
                validateAfterMigration(context.getConnection(),
                        "160".equals(context.getMigrationInfo().getVersion().getVersion()));
            }
        } catch (SQLException exception) {
            throw new IllegalStateException("Staff RBAC migration safety check failed: " + exception.getMessage(),
                    exception);
        }
    }

    @Override
    public String getCallbackName() {
        return "Staff RBAC migration safety";
    }

    public void validateProductionStartup(Connection connection, Set<String> bootstrapEmails) throws SQLException {
        validateMigrationState(connection);
        if ("FRESH".equals(initializationMode(connection))
                && countActiveSystemAdministrators(connection) == 0
                && !hasPendingBootstrapAdministrator(connection, bootstrapEmails)) {
            throw new IllegalStateException("Fresh production database has no active SYSTEM_ADMIN or pending "
                    + "SYSTEM_ADMIN bootstrap account; verify ADMIN_BOOTSTRAP_EMAILS and activation delivery.");
        }
    }

    public void validateMigrationState(Connection connection) throws SQLException {
        validateAfterMigration(connection, true);
    }

    private void preflightV156(Connection connection) throws SQLException {
        List<String> blockers = new ArrayList<>();
        for (String table : PRE_V156_REQUIRED_TABLES) {
            if (!tableExists(connection, table)) {
                blockers.add("required pre-V156 table `" + table + "` is missing");
            }
        }
        if (tableExists(connection, "legacy_staff_role_migration_review")) {
            blockers.add("the V156 review table already exists; inspect and recover partial V156 DDL before retrying");
        }
        if (!blockers.isEmpty()) {
            throw new IllegalStateException("Staff RBAC V156 preflight blocked migration: "
                    + String.join("; ", blockers));
        }

        long userCount = count(connection, "select count(*) from users");
        long legacyAccounts = snapshotUserCount(connection);
        long activeAdmins = countActiveSystemAdministrators(connection);
        long designatedIdentityCount = count(connection, """
                select count(*)
                from users
                where lower(trim(coalesce(email, ''))) = ?
                """, DESIGNATED_ADMIN_EMAIL);
        long activeDesignatedCandidates = count(connection, """
                select count(*)
                from (
                    select u.id
                    from users u
                    join legacy_staff_role_migration_snapshot legacy on legacy.user_id = u.id
                    where lower(trim(coalesce(u.email, ''))) = ?
                      and u.identity_type = 'STAFF'
                      and u.status = 'ACTIVE'
                    group by u.id
                    having count(*) = 1 and max(legacy.role) = 'ADMIN'
                ) candidates
                """, DESIGNATED_ADMIN_EMAIL);
        long conflicts = count(connection, """
                select count(*) from (
                    select u.id
                    from users u
                    join legacy_staff_role_migration_snapshot legacy on legacy.user_id = u.id
                    group by u.id, u.identity_type
                    having count(*) > 1 or u.identity_type <> 'STAFF'
                ) conflicting_accounts
                """);
        long inactive = count(connection, """
                select count(*) from (
                    select u.id
                    from users u
                    join legacy_staff_role_migration_snapshot legacy on legacy.user_id = u.id
                    where u.status <> 'ACTIVE'
                    group by u.id
                ) inactive_accounts
                """);
        long eligibleSupport = count(connection, """
                select count(*) from (
                    select u.id
                    from users u
                    join legacy_staff_role_migration_snapshot legacy on legacy.user_id = u.id
                    where u.identity_type = 'STAFF'
                    group by u.id
                    having count(*) = 1 and max(legacy.role) = 'SUPPORT'
                ) support_accounts
                """);
        long expectedMigrated = eligibleSupport + activeDesignatedCandidates;
        long unresolved = Math.max(0, legacyAccounts - expectedMigrated);
        boolean missingAdministrator = userCount > 0 && activeAdmins == 0 && activeDesignatedCandidates == 0;
        validatePreV157Mappings(connection, blockers);
        log.info("Staff RBAC V156 preflight: legacyAccounts={}, expectedMigrated={}, unresolved={}, "
                        + "inactive={}, conflicting={}, missingAdministrator={}, activeSystemAdmins={}",
                legacyAccounts, expectedMigrated, unresolved, inactive, conflicts, missingAdministrator, activeAdmins);

        if (designatedIdentityCount > 1) {
            blockers.add("multiple existing identities match the designated administrator address");
        }
        if (requireActiveAdministrator && missingAdministrator) {
            blockers.add("existing database has no active authorized SYSTEM_ADMIN and no active unambiguous "
                    + "designated legacy ADMIN; resolve the migration review before retrying");
        }
        if (!blockers.isEmpty()) {
            throw new IllegalStateException("Staff RBAC V156 preflight blocked migration: "
                    + String.join("; ", blockers));
        }
    }

    private static void preflightV158(Connection connection) throws SQLException {
        List<String> blockers = new ArrayList<>();
        if (!tableExists(connection, "legacy_staff_role_migration_review")) {
            blockers.add("V156 review table is missing; complete or restore the legacy role migration first");
        }
        boolean partialReviewColumns = false;
        for (String column : List.of("resolution_status", "resolved_at", "resolved_by_user_id", "resolution_reason")) {
            partialReviewColumns |= columnExists(connection, "legacy_staff_role_migration_review", column);
        }
        if (partialReviewColumns || tableExists(connection, "staff_rbac_initialization_state")
                || tableExists(connection, "staff_rbac_recovery_audit")) {
            blockers.add("V158 left partial DDL; reconcile its objects before Flyway repair or retry");
        }
        if (!blockers.isEmpty()) {
            throw new IllegalStateException("Staff RBAC V158 preflight blocked migration: "
                    + String.join("; ", blockers));
        }
    }

    private static void preflightV160(Connection connection) throws SQLException {
        List<String> blockers = new ArrayList<>();
        for (String table : List.of(
                "users", "staff_permissions", "staff_roles", "staff_role_permissions",
                "staff_role_delegation_permissions", "user_staff_roles")) {
            if (!tableExists(connection, table)) {
                blockers.add("required V160 RBAC table `" + table + "` is missing");
            }
        }
        if (!blockers.isEmpty()) {
            throw new IllegalStateException("Staff RBAC V160 preflight blocked migration: "
                    + String.join("; ", blockers));
        }
    }

    private void validateAfterMigration(Connection connection, boolean includeV160) throws SQLException {
        List<String> blockers = new ArrayList<>();
        if (!tableExists(connection, "staff_rbac_initialization_state")
                || !tableExists(connection, "staff_rbac_recovery_audit")
                || !tableExists(connection, "legacy_staff_role_migration_review")) {
            throw new IllegalStateException("Staff RBAC V158 did not create its required initialization/recovery "
                    + "tables or V156 review table.");
        }
        String mode = initializationMode(connection);
        if (mode == null) {
            blockers.add("initialization mode is missing or ambiguous");
        }

        Set<String> expectedPermissions = includeV160 ? expectedPermissions() : expectedPermissionsBeforeV160();
        Set<String> actualPermissions = readColumn(connection, "select permission_key from staff_permissions");
        if (!expectedPermissions.equals(actualPermissions)) {
            blockers.add("permission catalog differs from the application catalog "
                    + differenceSummary(expectedPermissions, actualPermissions));
        }

        Set<String> expectedMappings = includeV160 ? expectedRoleMappings() : expectedRoleMappingsBeforeV160();
        Set<String> actualMappings = readRoleMappings(connection);
        if (!expectedMappings.equals(actualMappings)) {
            blockers.add("protected role permission mappings differ from the application templates "
                    + differenceSummary(expectedMappings, actualMappings));
        }
        if (includeV160 && !tableExists(connection, "staff_financial_permission_migration_impact")) {
            blockers.add("V160 financial permission impact snapshot table is missing");
        }

        long invalidAssignments = count(connection, """
                select count(*)
                from user_staff_roles assignment
                join users u on u.id = assignment.user_id
                where u.identity_type <> 'STAFF'
                """);
        if (invalidAssignments > 0) {
            blockers.add("non-staff identities have " + invalidAssignments + " staff-role assignment(s)");
        }
        long remainingLegacyRoles = count(connection, """
                select count(*)
                from user_roles
                where role in ('ADMIN', 'SUPPORT', 'LEDGER_APPLY')
                """);
        if (remainingLegacyRoles > 0) {
            blockers.add(remainingLegacyRoles + " legacy user-role assignment(s) remain outside permission-based RBAC");
        }

        ReconciliationReport report = reconciliationReport(connection);
        if (report.unclassified() > 0) {
            blockers.add(report.unclassified() + " legacy assignment account(s) are neither migrated nor in review");
        }
        if (report.invalidReviewRows() > 0) {
            blockers.add(report.invalidReviewRows() + " review row(s) do not reconcile to the legacy snapshot");
        }
        if ("EXISTING".equals(mode) && requireActiveAdministrator
                && countActiveSystemAdministrators(connection) == 0) {
            blockers.add("existing database has no active staff identity with SYSTEM_ADMIN and ADMIN_ROLE_MANAGE");
        }

        log.info("Staff RBAC migration reconciliation: mode={}, migrated={}, unresolved={}, inactive={}, "
                        + "conflicting={}, unclassified={}, invalidReviewRows={}, permissionCatalogVersion={}",
                mode, report.migrated(), report.unresolved(), report.inactive(), report.conflicting(),
                report.unclassified(), report.invalidReviewRows(), includeV160 ? "V160" : "V158");
        if (!blockers.isEmpty()) {
            throw new IllegalStateException("Staff RBAC post-migration validation failed: "
                    + String.join("; ", blockers));
        }
    }

    private static void validatePreV157Mappings(Connection connection, List<String> blockers) throws SQLException {
        Set<String> expectedPermissions = expectedPermissionsBeforeV160();
        Set<String> actualPermissions = readColumn(connection, "select permission_key from staff_permissions");
        if (!expectedPermissions.equals(actualPermissions)) {
            blockers.add("permission catalog differs from the application catalog "
                    + differenceSummary(expectedPermissions, actualPermissions));
        }
        Set<String> expectedMappings = expectedRoleMappingsBeforeV160();
        expectedMappings.removeAll(V156_PERMISSION_ADDITIONS);
        expectedMappings.removeAll(V157_PERMISSION_ADDITIONS);
        Set<String> actualMappings = readRoleMappings(connection);
        if (!expectedMappings.equals(actualMappings)) {
            blockers.add("protected role permission mappings are invalid before V156 "
                    + differenceSummary(expectedMappings, actualMappings));
        }
    }

    private static Set<String> expectedPermissions() {
        return Arrays.stream(StaffPermission.values())
                .map(Enum::name)
                .collect(Collectors.toCollection(TreeSet::new));
    }

    private static Set<String> expectedPermissionsBeforeV160() {
        Set<String> permissions = expectedPermissions();
        permissions.removeAll(V160_ADDED_PERMISSIONS);
        permissions.add("FINANCE_LEDGER_BACKFILL_APPLY");
        return permissions;
    }

    private static Set<String> expectedRoleMappings() {
        return Arrays.stream(StaffRoleTemplate.values())
                .flatMap(role -> role.permissions().stream().map(permission -> role.name() + ":" + permission.name()))
                .collect(Collectors.toCollection(TreeSet::new));
    }

    private static Set<String> expectedRoleMappingsBeforeV160() {
        Set<String> mappings = expectedRoleMappings();
        mappings.removeIf(mapping -> V160_ADDED_ROLES.contains(mapping.substring(0, mapping.indexOf(':'))));
        mappings.addAll(V160_REMOVED_ROLE_MAPPINGS);
        return mappings;
    }
    private static ReconciliationReport reconciliationReport(Connection connection) throws SQLException {
        long migrated = count(connection, """
                select count(*)
                from (
                    select u.id, count(*) as legacy_count, max(legacy.role) as legacy_role,
                           max(u.identity_type) as identity_type, max(lower(trim(coalesce(u.email, '')))) as email
                    from users u
                    join legacy_staff_role_migration_snapshot legacy on legacy.user_id = u.id
                    group by u.id
                ) grouped_legacy
                join user_staff_roles assignment on assignment.user_id = grouped_legacy.id
                left join legacy_staff_role_migration_review review
                  on review.user_id = grouped_legacy.id and review.resolution_status = 'OPEN'
                where review.user_id is null
                  and grouped_legacy.identity_type = 'STAFF'
                  and grouped_legacy.legacy_count = 1
                  and ((grouped_legacy.legacy_role = 'ADMIN'
                        and grouped_legacy.email = ?
                        and assignment.role_key = 'SYSTEM_ADMIN')
                    or (grouped_legacy.legacy_role = 'SUPPORT'
                        and assignment.role_key = 'CUSTOMER_SUPPORT'))
                """, DESIGNATED_ADMIN_EMAIL);
        long unresolved = count(connection, """
                select count(*)
                from legacy_staff_role_migration_review
                where resolution_status = 'OPEN'
                """);
        long inactive = count(connection, """
                select count(*) from (
                    select u.id
                    from users u
                    join legacy_staff_role_migration_snapshot legacy on legacy.user_id = u.id
                    where u.status <> 'ACTIVE'
                    group by u.id
                ) inactive_accounts
                """);
        long conflicting = count(connection, """
                select count(*) from (
                    select u.id
                    from users u
                    join legacy_staff_role_migration_snapshot legacy on legacy.user_id = u.id
                    group by u.id, u.identity_type
                    having count(*) > 1 or u.identity_type <> 'STAFF'
                ) conflicting_accounts
                """);
        long unclassified = count(connection, """
                select count(*)
                from (
                    select u.id, count(*) as legacy_count, max(legacy.role) as legacy_role,
                           max(u.identity_type) as identity_type, max(lower(trim(coalesce(u.email, '')))) as email
                    from users u
                    join legacy_staff_role_migration_snapshot legacy on legacy.user_id = u.id
                    group by u.id
                ) grouped_legacy
                left join legacy_staff_role_migration_review review on review.user_id = grouped_legacy.id
                left join user_staff_roles assignment
                  on assignment.user_id = grouped_legacy.id
                 and assignment.role_key = case
                     when grouped_legacy.identity_type = 'STAFF'
                          and grouped_legacy.legacy_count = 1
                          and grouped_legacy.legacy_role = 'ADMIN'
                          and grouped_legacy.email = ? then 'SYSTEM_ADMIN'
                     when grouped_legacy.identity_type = 'STAFF'
                          and grouped_legacy.legacy_count = 1
                          and grouped_legacy.legacy_role = 'SUPPORT' then 'CUSTOMER_SUPPORT'
                     else ''
                 end
                where (review.user_id is null and assignment.user_id is null)
                   or (review.resolution_status = 'OPEN' and assignment.user_id is not null)
                   or (review.resolution_status = 'RESOLVED'
                       and (review.resolution_reason is null or review.resolved_at is null
                            or review.resolved_by_user_id is null))
                """, DESIGNATED_ADMIN_EMAIL);
        long invalidReviewRows = count(connection, """
                select count(*) from (
                    select review.user_id, review.legacy_roles, review.resolution_status,
                           review.resolved_at, review.resolved_by_user_id, review.resolution_reason,
                           group_concat(snapshot.role order by snapshot.role separator ',') as expected_roles
                    from legacy_staff_role_migration_review review
                    left join legacy_staff_role_migration_snapshot snapshot on snapshot.user_id = review.user_id
                    group by review.user_id, review.legacy_roles, review.resolution_status,
                             review.resolved_at, review.resolved_by_user_id, review.resolution_reason
                ) review_rows
                where expected_roles is null
                   or review_rows.legacy_roles <> review_rows.expected_roles
                   or (review_rows.resolution_status = 'OPEN'
                       and (review_rows.resolved_at is not null
                            or review_rows.resolved_by_user_id is not null
                            or review_rows.resolution_reason is not null))
                   or (review_rows.resolution_status = 'RESOLVED'
                       and (review_rows.resolved_at is null
                            or review_rows.resolved_by_user_id is null
                            or review_rows.resolution_reason is null))
                """);
        return new ReconciliationReport(migrated, unresolved, inactive, conflicting, unclassified, invalidReviewRows);
    }

    private static long countActiveSystemAdministrators(Connection connection) throws SQLException {
        return count(connection, """
                select count(distinct u.id)
                from users u
                join user_staff_roles assignment on assignment.user_id = u.id
                join staff_roles role on role.role_key = assignment.role_key
                join staff_role_permissions permission on permission.role_key = role.role_key
                where u.identity_type = 'STAFF'
                  and u.status = 'ACTIVE'
                  and role.role_key = 'SYSTEM_ADMIN'
                  and role.active = true
                  and permission.permission_key = 'ADMIN_ROLE_MANAGE'
                """);
    }

    private static boolean hasPendingBootstrapAdministrator(Connection connection, Set<String> emails)
            throws SQLException {
        if (emails.isEmpty()) {
            return false;
        }
        String placeholders = String.join(",", java.util.Collections.nCopies(emails.size(), "?"));
        String sql = """
                select count(distinct u.id)
                from users u
                join user_staff_roles assignment on assignment.user_id = u.id
                join staff_roles role on role.role_key = assignment.role_key
                where lower(trim(coalesce(u.email, ''))) in (%s)
                  and u.identity_type = 'STAFF'
                  and u.status = 'PENDING'
                  and u.account_activation_token_hash is not null
                  and role.role_key = 'SYSTEM_ADMIN'
                  and role.active = true
                """.formatted(placeholders);
        return count(connection, sql, emails.toArray(String[]::new)) > 0;
    }

    private static String initializationMode(Connection connection) throws SQLException {
        try (Statement statement = connection.createStatement();
                ResultSet rows = statement.executeQuery("""
                        select initialization_mode
                        from staff_rbac_initialization_state
                        where singleton_id = 1
                        """)) {
            if (!rows.next()) {
                return null;
            }
            String mode = rows.getString(1);
            return rows.next() ? null : mode;
        }
    }

    private static Set<String> readColumn(Connection connection, String sql) throws SQLException {
        Set<String> values = new TreeSet<>();
        try (Statement statement = connection.createStatement(); ResultSet rows = statement.executeQuery(sql)) {
            while (rows.next()) {
                values.add(rows.getString(1));
            }
        }
        return values;
    }

    private static Set<String> readRoleMappings(Connection connection) throws SQLException {
        Set<String> mappings = new TreeSet<>();
        try (Statement statement = connection.createStatement();
                ResultSet rows = statement.executeQuery("""
                        select mapping.role_key, mapping.permission_key
                        from staff_role_permissions mapping
                        join staff_roles role on role.role_key = mapping.role_key
                        where role.system_protected = true
                        """)) {
            while (rows.next()) {
                mappings.add(rows.getString(1) + ":" + rows.getString(2));
            }
        }
        return mappings;
    }

    private static String differenceSummary(Set<String> expected, Set<String> actual) {
        Set<String> missing = new TreeSet<>(expected);
        missing.removeAll(actual);
        Set<String> unexpected = new TreeSet<>(actual);
        unexpected.removeAll(expected);
        return "(missing=" + missing + ", unexpected=" + unexpected + ")";
    }

    private static long snapshotUserCount(Connection connection) throws SQLException {
        return count(connection, """
                select count(distinct user_id)
                from legacy_staff_role_migration_snapshot
                """);
    }

    private static long count(Connection connection, String sql, String... parameters) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            for (int index = 0; index < parameters.length; index++) {
                statement.setString(index + 1, parameters[index]);
            }
            try (ResultSet rows = statement.executeQuery()) {
                return rows.next() ? rows.getLong(1) : 0;
            }
        }
    }

    private static boolean tableExists(Connection connection, String table) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement("""
                select 1
                from information_schema.tables
                where table_schema = ? and table_name = ?
                """)) {
            statement.setString(1, connection.getCatalog());
            statement.setString(2, table);
            try (ResultSet rows = statement.executeQuery()) {
                return rows.next();
            }

        }
    }

    private static boolean columnExists(Connection connection, String table, String column) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement("""
                select 1
                from information_schema.columns
                where table_schema = ? and table_name = ? and column_name = ?
                """)) {
            statement.setString(1, connection.getCatalog());
            statement.setString(2, table);
            statement.setString(3, column);
            try (ResultSet rows = statement.executeQuery()) {
                return rows.next();
            }
        }
    }

    private record ReconciliationReport(
            long migrated,
            long unresolved,
            long inactive,
            long conflicting,
            long unclassified,
            long invalidReviewRows) {
    }
}
