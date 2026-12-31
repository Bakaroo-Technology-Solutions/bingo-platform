package com.bakaroo.bingo.backend.feature.auth.permission;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

class StaffRoleTemplateMigrationTest {
    private static final Pattern CATALOG_ROW =
            Pattern.compile("\\('([A-Z_]+)', '[^']+', '[^']+', (?:true|false)\\)");
    private static final Pattern ROLE_PERMISSION_ROW =
            Pattern.compile("\\('([A-Z_]+)', '([A-Z_]+)'\\)");
    private static final Pattern ROLE_PERMISSION_SELECT_ROW =
            Pattern.compile("select\\s+'([A-Z_]+)'(?:\\s+as role_key)?,\\s*'([A-Z_]+)'(?:\\s+as permission_key)?",
                    Pattern.CASE_INSENSITIVE);

    @Test
    void historicalClaimAndStaffMigrationsKeepDistinctVersions() throws IOException {
        String claimRetry = readHistoryMigration("history-release", "V152__allow_retries_for_failed_player_claim_validation.sql");
        String staffRoles = readHistoryMigration("history-release", "V152.1__introduce_staff_permission_roles.sql");
        String claimWindow = readHistoryMigration("history-release", "V153__configure_final_bingo_claim_window.sql");
        String staffIdentity = readHistoryMigration("history-release", "V153.1__separate_staff_and_player_identities.sql");

        assertThat(claimRetry)
                .contains("ix_bingo_win_claims_ticket_pattern_sequence")
                .doesNotContain("staff_role_templates");
        assertThat(staffRoles).contains("create table staff_roles");
        assertThat(claimWindow).contains("claim_window_seconds");
        assertThat(staffIdentity).contains("legacy_staff_role_migration_snapshot");
        assertThat(readHistoryMigration("history-local", "V163__allow_retries_for_failed_player_claim_validation.sql"))
                .isEqualTo(claimRetry);
        assertThat(readHistoryMigration("history-local", "V152__introduce_staff_permission_roles.sql"))
                .isEqualTo(staffRoles);
        assertThat(readHistoryMigration("history-local", "V171__configure_final_bingo_claim_window.sql"))
                .isEqualTo(claimWindow);
        assertThat(readHistoryMigration("history-local", "V153__separate_staff_and_player_identities.sql"))
                .isEqualTo(staffIdentity);
    }

    @Test
    void migrationPermissionCatalogAndRoleMappingsMatchJavaTemplates() throws IOException {
        String catalogMigrations = readHistoryMigration("history-release", "V152.1__introduce_staff_permission_roles.sql")
                + readMigration("V154__add_dashboard_system_health_permission.sql")
                + readMigration("V155__grant_report_view_to_operational_roles.sql")
                + readMigration("V156__migrate_legacy_staff_roles.sql")
                + readMigration("V157__extend_staff_role_permissions.sql")
                + readMigration("V160__separate_financial_maintenance_permissions.sql");

        Set<String> migrationPermissions = capture(catalogMigrations, CATALOG_ROW, 1);
        migrationPermissions.remove("FINANCE_LEDGER_BACKFILL_APPLY");
        migrationPermissions.addAll(Set.of(
                "FINANCE_LEDGER_BACKFILL_PREVIEW",
                "FINANCE_LEDGER_BACKFILL_PREPARE",
                "FINANCE_LEDGER_BACKFILL_APPROVE",
                "FINANCE_LEDGER_BACKFILL_EXECUTE"));
        Set<String> javaPermissions = Arrays.stream(StaffPermission.values())
                .map(Enum::name)
                .collect(Collectors.toSet());
        assertThat(migrationPermissions).isEqualTo(javaPermissions);

        String v165 = readMigration("V165__consolidate_finance_staff_roles.sql");
        String v167 = readMigration("V167__retire_direct_ledger_authorization.sql");
        String consolidatedMigration = v165.substring(
                v165.indexOf("insert into tmp_finance_role_consolidation_target_permissions"),
                v165.indexOf("drop temporary table if exists tmp_finance_role_consolidation_affected_users"));
        Set<String> migrationMappings = java.util.stream.Stream.concat(
                        captureRows(consolidatedMigration, ROLE_PERMISSION_ROW).stream(),
                        captureRows(consolidatedMigration, ROLE_PERMISSION_SELECT_ROW).stream())
                .filter(row -> Set.of("FINANCE_OFFICER", "FINANCE_MANAGER").contains(row.roleKey()))
                .map(row -> row.roleKey() + ":" + row.permissionKey())
                .collect(Collectors.toSet());
        migrationMappings.addAll(captureRows(v167, ROLE_PERMISSION_ROW).stream()
                .filter(row -> Set.of("FINANCE_OFFICER", "FINANCE_MANAGER").contains(row.roleKey()))
                .map(row -> row.roleKey() + ":" + row.permissionKey())
                .collect(Collectors.toSet()));
        Set<String> javaMappings = Arrays.stream(StaffRoleTemplate.values())
                .filter(role -> Set.of("FINANCE_OFFICER", "FINANCE_MANAGER").contains(role.name()))
                .flatMap(role -> role.permissions().stream()
                        .map(permission -> role.name() + ":" + permission.name()))
                .collect(Collectors.toSet());

        assertThat(migrationMappings).isEqualTo(javaMappings);
        assertThat(StaffRoleTemplate.values()).hasSize(8);
        assertThat(Arrays.stream(StaffRoleTemplate.values()).map(Enum::name).collect(Collectors.toSet()))
                .containsExactlyInAnyOrder(
                        "SYSTEM_ADMIN", "GAME_OPERATOR", "CUSTOMER_SUPPORT", "FINANCE_OFFICER",
                        "FINANCE_MANAGER", "PAYMENT_GATEWAY_OPERATOR", "COMMUNICATIONS_MANAGER", "AUDITOR");
    }

    @Test
    void systemAdminAndCustomerSupportKeepFinancialActionsSeparated() {
        assertThat(StaffRoleTemplate.SYSTEM_ADMIN.permissions())
                .contains(
                        StaffPermission.PLAYER_VERIFY,
                        StaffPermission.PLAYER_STATUS_MANAGE,
                        StaffPermission.GAME_POLICY_MANAGE,
                        StaffPermission.NOTIFICATION_RULE_MANAGE,
                        StaffPermission.REWARD_CAMPAIGN_MANAGE)
                .doesNotContain(
                        StaffPermission.FINANCE_DEPOSIT_CONFIRM,
                        StaffPermission.FINANCE_WITHDRAWAL_CONFIRM,
                        StaffPermission.FINANCE_WALLET_ADJUSTMENT_APPROVE,
                        StaffPermission.FINANCE_LEDGER_BACKFILL_APPROVE,
                        StaffPermission.FINANCE_LEDGER_BACKFILL_EXECUTE,
                        StaffPermission.GAME_CLAIM_APPROVE);

        assertThat(StaffRoleTemplate.CUSTOMER_SUPPORT.permissions())
                .contains(
                        StaffPermission.PLAYER_VERIFY,
                        StaffPermission.FINANCE_DEPOSIT_VIEW,
                        StaffPermission.FINANCE_WITHDRAWAL_VIEW,
                        StaffPermission.GAME_CLAIM_REVIEW)
                .doesNotContain(
                        StaffPermission.FINANCE_DEPOSIT_CONFIRM,
                        StaffPermission.FINANCE_WITHDRAWAL_CONFIRM,
                        StaffPermission.FINANCE_WALLET_ADJUSTMENT_APPROVE,
                        StaffPermission.FINANCE_LEDGER_BACKFILL_PREVIEW,
                        StaffPermission.FINANCE_LEDGER_BACKFILL_PREPARE,
                        StaffPermission.FINANCE_LEDGER_BACKFILL_APPROVE,
                        StaffPermission.FINANCE_LEDGER_BACKFILL_EXECUTE,
                        StaffPermission.GAME_CLAIM_APPROVE);

        assertThat(StaffRoleTemplate.FINANCE_OFFICER.permissions())
                .contains(
                        StaffPermission.FINANCE_DEPOSIT_EVIDENCE_RECORD,
                        StaffPermission.FINANCE_DEPOSIT_VERIFY,
                        StaffPermission.FINANCE_DEPOSIT_APPROVAL_PREPARE,
                        StaffPermission.FINANCE_WITHDRAWAL_PREPARE,
                        StaffPermission.FINANCE_TRANSFER_VIEW,
                        StaffPermission.FINANCE_WALLET_ADJUSTMENT_REQUEST,
                        StaffPermission.GAME_CLAIM_REVIEW,
                        StaffPermission.GATEWAY_RECONCILIATION_VIEW,
                        StaffPermission.REPORT_VIEW,
                        StaffPermission.FINANCE_LEDGER_BACKFILL_PREVIEW,
                        StaffPermission.FINANCE_LEDGER_BACKFILL_PREPARE,
                        StaffPermission.FINANCE_LEDGER_BACKFILL_EXECUTE)
                .doesNotContain(
                        StaffPermission.FINANCE_DEPOSIT_CONFIRM,
                        StaffPermission.FINANCE_DEPOSIT_REJECT,
                        StaffPermission.FINANCE_WITHDRAWAL_CONFIRM,
                        StaffPermission.FINANCE_WITHDRAWAL_REJECT,
                        StaffPermission.FINANCE_WALLET_ADJUSTMENT_APPROVE,
                        StaffPermission.GAME_CLAIM_APPROVE,
                        StaffPermission.FINANCE_DEPOSIT_POLICY_MANAGE,
                        StaffPermission.FINANCE_LEDGER_BACKFILL_APPROVE,
                        StaffPermission.ADMIN_AUDIT_VIEW,
                        StaffPermission.PLAYER_VIEW,
                        StaffPermission.REWARD_GRANT_VIEW);

        assertThat(StaffRoleTemplate.FINANCE_MANAGER.permissions())
                .contains(
                        StaffPermission.FINANCE_DEPOSIT_CONFIRM,
                        StaffPermission.FINANCE_WITHDRAWAL_CONFIRM,
                        StaffPermission.FINANCE_WALLET_ADJUSTMENT_APPROVE,
                        StaffPermission.FINANCE_WALLET_ADJUSTMENT_REJECT,
                        StaffPermission.GAME_CLAIM_APPROVE,
                        StaffPermission.GAME_CLAIM_REJECT,
                        StaffPermission.FINANCE_DEPOSIT_POLICY_MANAGE,
                        StaffPermission.FINANCE_WITHDRAWAL_POLICY_MANAGE,
                        StaffPermission.FINANCE_TRANSFER_POLICY_MANAGE,
                        StaffPermission.FINANCE_PRIZE_CREDIT_CONTROL,
                        StaffPermission.FINANCE_LEDGER_VIEW,
                        StaffPermission.FINANCE_LEDGER_BACKFILL_APPROVE,
                        StaffPermission.ADMIN_AUDIT_VIEW,
                        StaffPermission.GATEWAY_RECONCILIATION_VIEW,
                        StaffPermission.REPORT_VIEW)
                .doesNotContain(
                        StaffPermission.FINANCE_DEPOSIT_EVIDENCE_RECORD,
                        StaffPermission.FINANCE_DEPOSIT_VERIFY,
                        StaffPermission.FINANCE_DEPOSIT_APPROVAL_PREPARE,
                        StaffPermission.FINANCE_WITHDRAWAL_PREPARE,
                        StaffPermission.FINANCE_WALLET_ADJUSTMENT_REQUEST,
                        StaffPermission.FINANCE_LEDGER_BACKFILL_PREVIEW,
                        StaffPermission.FINANCE_LEDGER_BACKFILL_PREPARE,
                        StaffPermission.FINANCE_LEDGER_BACKFILL_EXECUTE);
        assertThat(StaffRoleTemplate.AUDITOR.permissions())
                .contains(
                        StaffPermission.FINANCE_LEDGER_VIEW,
                        StaffPermission.GATEWAY_RECONCILIATION_VIEW,
                        StaffPermission.ADMIN_AUDIT_VIEW)
                .doesNotContain(
                        StaffPermission.FINANCE_LEDGER_BACKFILL_PREVIEW,
                        StaffPermission.FINANCE_LEDGER_BACKFILL_PREPARE,
                        StaffPermission.FINANCE_LEDGER_BACKFILL_APPROVE,
                        StaffPermission.FINANCE_LEDGER_BACKFILL_EXECUTE,
                        StaffPermission.GATEWAY_RECONCILIATION_MANAGE);
    }

    @Test
    void v165RecordsTheOriginalImpactBeforeChangingAssignmentsAndRequiresApprovalForExpansion()
            throws IOException {
        String migration = readMigration("V165__consolidate_finance_staff_roles.sql");

        assertThat(migration.indexOf("insert ignore into staff_finance_role_consolidation_impact"))
                .isLessThan(migration.indexOf("delete from user_staff_roles"));
        assertThat(migration)
                .contains(
                        "'FINANCE_APPROVER', 'FINANCE_MANAGER'",
                        "'FINANCE_POLICY_MANAGER', 'FINANCE_MANAGER'",
                        "'FINANCE_LEDGER_PREPARER', 'LEDGER_BACKFILL_PREPARER'",
                        "'FINANCE_LEDGER_APPROVER', 'LEDGER_BACKFILL_APPROVER'",
                        "'FINANCE_LEDGER_EXECUTOR', 'LEDGER_BACKFILL_EXECUTOR'",
                        "approval_required_role_keys",
                        "previous_security_token_version",
                        "resulting_security_token_version",
                        "'APPROVAL_REQUIRED'",
                        "'STALE'",
                        "FINANCE_ROLE_CONSOLIDATION")
                .doesNotContain("delete from users", "update users set status", "update users set password_hash");
    }

    @Test
    void v166RetiresLedgerRolesWithoutExpandingFinanceRolesOrAutomaticallyReplacingAssignments()
            throws IOException {
        String migration = readMigration("V166__consolidate_ledger_backfill_access.sql");

        assertThat(migration)
                .contains(
                        "('LEDGER_BACKFILL_PREPARER', 'FINANCE_OFFICER')",
                        "('LEDGER_BACKFILL_APPROVER', 'FINANCE_MANAGER')",
                        "('LEDGER_BACKFILL_EXECUTOR', 'FINANCE_OFFICER')",
                        "('FINANCE_LEDGER_PREPARER', 'FINANCE_OFFICER')",
                        "('FINANCE_LEDGER_APPROVER', 'FINANCE_MANAGER')",
                        "('FINANCE_LEDGER_EXECUTOR', 'FINANCE_OFFICER')",
                        "user_staff_permission_grants",
                        "requested_direct_permissions",
                        "'STALE'",
                        "LEDGER_ROLE_CONSOLIDATION",
                        "security_token_version = account.security_token_version + 1",
                        "system_protected = false",
                        "active = false")
                .doesNotContain("insert into user_staff_roles", "update users set status",
                        "update users set password_hash", "delete from users");
        assertThat(StaffRoleTemplate.values()).hasSize(8);
    }

    @Test
    void v168AddsStructuredAssignmentReasonsWithoutRewritingHistoricalReasons()
            throws IOException {
        String migration = readMigration("V168__standardize_staff_role_assignment_reasons.sql");

        assertThat(migration)
                .contains(
                        "add column reason_code varchar(40) null",
                        "add column reason_details varchar(500) null",
                        "chk_staff_role_access_requests_reason_code",
                        "chk_staff_role_access_requests_other_details",
                        "'NEW_STAFF_ONBOARDING'",
                        "'OTHER'")
                .doesNotContain("update staff_role_access_requests", "TEMPORARY_ASSIGNMENT");
    }

    @Test
    void v167ArchivesDirectLedgerGrantsAndMovesAuthorizationToStandardRoles() throws IOException {
        String migration = readMigration("V167__retire_direct_ledger_authorization.sql");

        assertThat(migration)
                .contains(
                        "staff_ledger_permission_grant_history",
                        "staff_ledger_permission_consolidation_impact",
                        "('FINANCE_OFFICER', 'FINANCE_LEDGER_BACKFILL_PREVIEW')",
                        "('FINANCE_OFFICER', 'FINANCE_LEDGER_BACKFILL_PREPARE')",
                        "('FINANCE_OFFICER', 'FINANCE_LEDGER_BACKFILL_EXECUTE')",
                        "('FINANCE_MANAGER', 'FINANCE_LEDGER_BACKFILL_APPROVE')",
                        "('FINANCE_MANAGER', 'ADMIN_AUDIT_VIEW')",
                        "('AUDITOR', 'GATEWAY_RECONCILIATION_VIEW')",
                        "security_token_version = account.security_token_version + 1",
                        "request.request_type = 'DIRECT_PERMISSION'",
                        "DIRECT_LEDGER_REQUEST_RETIRED_V167",
                        "drop table user_staff_permission_grants",
                        "ck_staff_role_access_requests_no_pending_direct")
                .doesNotContain("insert into user_staff_roles", "update users set status",
                        "update users set password_hash", "delete from users");
        assertThat(StaffRoleTemplate.values()).hasSize(8);
    }

    @Test
    void v160SnapshotsRemovedFinancialGrantsWithoutAutomaticallyAssigningReplacementRoles() throws IOException {
        String migration = readMigration("V160__separate_financial_maintenance_permissions.sql");

        assertThat(migration.indexOf("insert into staff_financial_permission_migration_impact"))
                .isLessThan(migration.indexOf("delete from staff_role_permissions"));
        assertThat(migration)
                .contains("FINANCE_LEDGER_BACKFILL_APPLY", "FINANCE_LEDGER_BACKFILL_PREVIEW",
                        "FINANCE_LEDGER_BACKFILL_PREPARE", "FINANCE_LEDGER_BACKFILL_APPROVE",
                        "FINANCE_LEDGER_BACKFILL_EXECUTE")
                .doesNotContain("insert into user_staff_roles");
    }

    @Test
    void legacyRoleMigrationRequiresAnApprovedIdentityAndRecordsUnresolvedAssignments() throws IOException {
        String migration = readMigration("V156__migrate_legacy_staff_roles.sql");

        assertThat(migration)
                .contains(
                        "lower(trim(u.email)) = 'kirshipay+admin@gmail.com'",
                        "u.identity_type = 'STAFF'",
                        "having count(*) = 1 and max(legacy.role) = 'ADMIN'",
                        "having count(*) = 1 and max(legacy.role) = 'SUPPORT'",
                        "set u.security_token_version = u.security_token_version + 1",
                        "where not exists (",
                        "legacy_staff_role_migration_review",
                        "CONFLICTING_LEGACY_ROLES",
                        "ADMIN_REQUIRES_EXPLICIT_REVIEW",
                        "LEDGER_APPLY_REQUIRES_PERMISSION_REVIEW")
                .doesNotContain(
                        "delete from users",
                        "set u.status =",
                        "set u.password_hash =");
    }

    private String readMigration(String name) throws IOException {
        return readHistoryMigration("common", name);
    }

    private String readHistoryMigration(String location, String name) throws IOException {
        try (var stream = getClass().getClassLoader()
                .getResourceAsStream("db/migration/" + location + "/" + name)) {
            assertThat(stream).as("RBAC migration resource " + name).isNotNull();
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private static Set<String> capture(String sql, Pattern pattern, int group) {
        Matcher matcher = pattern.matcher(sql);
        Set<String> values = new HashSet<>();
        while (matcher.find()) {
            values.add(matcher.group(group));
        }
        return values;
    }

    private static Set<RolePermission> captureRows(String sql, Pattern pattern) {
        Matcher matcher = pattern.matcher(sql);
        Set<RolePermission> rows = new HashSet<>();
        while (matcher.find()) {
            rows.add(new RolePermission(matcher.group(1), matcher.group(2)));
        }
        return rows;
    }

    private record RolePermission(String roleKey, String permissionKey) {
    }
}
