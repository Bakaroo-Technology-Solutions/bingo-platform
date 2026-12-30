package com.bakaroo.bingo.backend.feature.auth.security;

import com.bakaroo.bingo.backend.feature.auth.permission.StaffPermission;
import com.bakaroo.bingo.backend.feature.auth.permission.StaffRoleTemplate;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;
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
    private static final Map<String, CatalogFingerprint> HISTORICAL_CATALOG_FINGERPRINTS = Map.of(
            "V155", new CatalogFingerprint(
                    "909d08405f1a1e5ad71892b5d51a5dc56e93f491381fbba6249205c06a27ed01",
                    "d529eda0bd5354f3c95a1d5d304c7984f9ffc6e54ddda084e8584e2f78325fdb",
                    "4e2ce6a7431e537a0545371c3fe35277cc7ab81a4d2395bdc235fab9feb356d8"),
            "V158", new CatalogFingerprint(
                    "909d08405f1a1e5ad71892b5d51a5dc56e93f491381fbba6249205c06a27ed01",
                    "d529eda0bd5354f3c95a1d5d304c7984f9ffc6e54ddda084e8584e2f78325fdb",
                    "f91b3c095310b6c42d5b94c597016e73bca24a46ee0fffd7ad985d0f644c868b"),
            "V160", new CatalogFingerprint(
                    "ed7e341553821039352850c43813a9f76facc1cbd4a1c16d1bb36c33c824c1c4",
                    "57c7a08ecf14ce5ef3c0f10a8993347e67e091877c82ac4ab21c8c2ac6a58cfa",
                    "e31e76bcb4d981d6ba30d825e34492ce32669d11365a944454ab85a24f47f605"));
    private static final Set<String> PRE_V156_REQUIRED_TABLES = Set.of(
            "users", "user_roles", "staff_roles", "staff_role_permissions", "staff_permissions",
            "user_staff_roles", "legacy_staff_role_migration_snapshot");
    private static final Set<String> V162_EVIDENCE_COLUMNS = Set.of(
            "migration_version", "user_id", "legacy_roles", "mapped_role_key", "migration_outcome",
            "review_reason", "review_status_at_capture", "review_resolved_at", "review_resolved_by_user_id",
            "review_resolution_reason", "completed_at", "recorded_at");
    private static final Map<String, Set<String>> V164_BOOTSTRAP_COLUMNS = Map.of(
            "staff_admin_initial_bootstrap", Set.of(
                    "singleton_id", "target_user_id", "target_email", "authorized_operator",
                    "approving_operator", "identity_verification_reference", "approval_reference",
                    "system_admin_permissions_sha256", "completed_at"),
            "staff_admin_bootstrap_recovery_audit", Set.of(
                    "id", "target_user_id", "authorized_operator", "approving_operator",
                    "identity_verification_reference", "approval_reference", "reason", "database_actor",
                    "previous_activation_expires_at", "resulting_activation_expires_at", "created_at"),
            "staff_rbac_initial_dual_control_recovery", Set.of(
                    "singleton_id", "target_user_id", "authorized_operator", "approving_operator",
                    "identity_verification_reference", "approval_reference", "reason", "database_actor",
                    "previous_security_token_version", "resulting_security_token_version", "created_at"));
    private static final Set<String> V164_IMMUTABILITY_TRIGGERS = Set.of(
            "trg_staff_admin_initial_bootstrap_no_update",
            "trg_staff_admin_initial_bootstrap_no_delete",
            "trg_staff_admin_bootstrap_recovery_no_update",
            "trg_staff_admin_bootstrap_recovery_no_delete",
            "trg_staff_rbac_initial_dual_control_no_update",
            "trg_staff_rbac_initial_dual_control_no_delete");
    private static final Set<String> V165_IMPACT_COLUMNS = Set.of(
            "migration_version", "user_id", "source_role_keys", "role_mapping_json",
            "previous_role_keys", "proposed_role_keys", "applied_role_keys",
            "previous_permissions", "applied_permissions", "retained_permissions",
            "removed_permissions", "additional_permissions", "approval_required_role_keys",
            "migration_outcome", "review_status_at_capture", "account_status", "identity_type",
            "previous_security_token_version", "resulting_security_token_version",
            "database_actor", "audit_operation_id", "completed_at");
    private static final Set<String> V165_IMMUTABILITY_TRIGGERS = Set.of(
            "trg_staff_finance_role_consolidation_no_update",
            "trg_staff_finance_role_consolidation_no_delete");
    private static final Map<String, Set<String>> V165_LEDGER_ROLE_MAPPINGS = Map.of(
            "LEDGER_BACKFILL_PREPARER", Set.of(
                    "FINANCE_LEDGER_VIEW", "FINANCE_LEDGER_BACKFILL_PREVIEW", "FINANCE_LEDGER_BACKFILL_PREPARE"),
            "LEDGER_BACKFILL_APPROVER", Set.of(
                    "FINANCE_LEDGER_VIEW", "FINANCE_LEDGER_BACKFILL_APPROVE"),
            "LEDGER_BACKFILL_EXECUTOR", Set.of(
                    "FINANCE_LEDGER_VIEW", "FINANCE_LEDGER_BACKFILL_EXECUTE"));
    private static final Set<String> V166_RETIRED_LEDGER_ROLES = Set.of(
            "LEDGER_BACKFILL_PREPARER", "LEDGER_BACKFILL_APPROVER", "LEDGER_BACKFILL_EXECUTOR",
            "FINANCE_LEDGER_PREPARER", "FINANCE_LEDGER_APPROVER", "FINANCE_LEDGER_EXECUTOR");
    private static final Set<String> V167_ROLE_PERMISSION_ADDITIONS = Set.of(
            "FINANCE_OFFICER:FINANCE_LEDGER_BACKFILL_PREVIEW",
            "FINANCE_OFFICER:FINANCE_LEDGER_BACKFILL_PREPARE",
            "FINANCE_OFFICER:FINANCE_LEDGER_BACKFILL_EXECUTE",
            "FINANCE_MANAGER:FINANCE_LEDGER_BACKFILL_APPROVE",
            "FINANCE_MANAGER:ADMIN_AUDIT_VIEW",
            "AUDITOR:GATEWAY_RECONCILIATION_VIEW");
    private static final Set<String> RETIRED_FINANCE_ROLE_KEYS = Set.of(
            "FINANCE_APPROVER", "FINANCE_POLICY_MANAGER", "FINANCE_LEDGER_PREPARER",
            "FINANCE_LEDGER_APPROVER", "FINANCE_LEDGER_EXECUTOR");
    private final boolean requireActiveAdministrator;
    private final boolean initialBootstrapEnabled;
    private final String bootstrapEmails;
    private final String bootstrapOperator;
    private final String bootstrapApprover;
    private final String bootstrapIdentityVerificationReference;
    private final String bootstrapApprovalReference;

    public StaffRbacMigrationSafetyCallback(boolean requireActiveAdministrator) {
        this(requireActiveAdministrator, false, "", "", "", "", "");
    }

    public StaffRbacMigrationSafetyCallback(boolean requireActiveAdministrator, boolean initialBootstrapEnabled,
            String bootstrapEmails, String bootstrapOperator, String bootstrapApprover,
            String bootstrapIdentityVerificationReference, String bootstrapApprovalReference) {
        this.requireActiveAdministrator = requireActiveAdministrator;
        this.initialBootstrapEnabled = initialBootstrapEnabled;
        this.bootstrapEmails = bootstrapEmails == null ? "" : bootstrapEmails;
        this.bootstrapOperator = bootstrapOperator == null ? "" : bootstrapOperator;
        this.bootstrapApprover = bootstrapApprover == null ? "" : bootstrapApprover;
        this.bootstrapIdentityVerificationReference = bootstrapIdentityVerificationReference == null
                ? "" : bootstrapIdentityVerificationReference;
        this.bootstrapApprovalReference = bootstrapApprovalReference == null ? "" : bootstrapApprovalReference;
    }

    @Override
    public boolean supports(Event event, Context context) {
        MigrationInfo migration = context == null ? null : context.getMigrationInfo();
        if (migration == null || migration.getVersion() == null) {
            return false;
        }
        String version = migration.getVersion().getVersion();
        return (event == Event.BEFORE_EACH_MIGRATE
                && ("156".equals(version) || "158".equals(version) || "160".equals(version)
                        || "162".equals(version) || "164".equals(version) || "165".equals(version)
                        || "166".equals(version) || "167".equals(version) || "168".equals(version)
                        || "172".equals(version)))
                || (event == Event.AFTER_EACH_MIGRATE
                        && ("158".equals(version) || "160".equals(version) || "162".equals(version)
                                || "164".equals(version) || "165".equals(version)
                                || "166".equals(version) || "167".equals(version) || "168".equals(version)
                                || "172".equals(version)));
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
                    case "162" -> preflightV162(context.getConnection());
                    case "164" -> preflightV164(context.getConnection());
                    case "165" -> preflightV165(context.getConnection());
                    case "166" -> preflightV166(context.getConnection());
                    case "167" -> preflightV167(context.getConnection());
                    case "168" -> preflightV168(context.getConnection());
                    case "172" -> preflightV172(context.getConnection());
                    default -> throw new IllegalStateException("Unsupported staff RBAC preflight version " + version);
                }
            } else {
                validateAfterMigration(context.getConnection(),
                        context.getMigrationInfo().getVersion().getVersion());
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

    public void validateProductionStartup(Connection connection) throws SQLException {
        validateRuntimeAuthorizationState(connection);
        if ("FRESH".equals(initializationMode(connection))
                && countActiveSystemAdministrators(connection) == 0
                && !hasPendingBootstrapAdministrator(connection)) {
            throw new IllegalStateException("Fresh production database has no active SYSTEM_ADMIN or pending "
                    + "SYSTEM_ADMIN account with a valid initial-bootstrap activation invitation.");
        }
    }

    public void validateRuntimeAuthorizationState(Connection connection) throws SQLException {
        List<String> blockers = new ArrayList<>();
        validateCurrentCatalog(connection, blockers);
        validateCurrentAuthorizationState(connection, blockers);
        if (tableExists(connection, "staff_ledger_permission_consolidation_impact")) {
            validateV167AuthorizationState(connection, blockers);
        } else if (tableExists(connection, "staff_ledger_role_consolidation_impact")) {
            validateV166AuthorizationState(connection, blockers);
        }
        if (tableExists(connection, "staff_role_access_requests")
                && (columnExists(connection, "staff_role_access_requests", "reason_code")
                        || columnExists(connection, "staff_role_access_requests", "reason_details"))) {
            validateV168ReasonSchema(connection, blockers);
        }
        String mode = initializationMode(connection);
        if (mode == null) {
            blockers.add("initialization mode is missing or ambiguous");
        } else if ("EXISTING".equals(mode) && requireActiveAdministrator
                && countActiveSystemAdministrators(connection) == 0
                && !hasPendingBootstrapAdministrator(connection)) {
            blockers.add("existing database has no active staff identity with SYSTEM_ADMIN and ADMIN_ROLE_MANAGE");
        }
        if (!blockers.isEmpty()) {
            throw new IllegalStateException("Staff RBAC runtime validation failed: " + String.join("; ", blockers));
        }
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
        boolean missingAdministrator = userCount > 0 && activeAdmins == 0 && activeDesignatedCandidates == 0
                && !hasAuthorizedInitialBootstrapConfiguration();
        validateHistoricalCatalog(connection, "V155", blockers);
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

    private boolean hasAuthorizedInitialBootstrapConfiguration() {
        if (!initialBootstrapEnabled) {
            return false;
        }
        try {
            configuredBootstrapEmails();
            requireBootstrapApprovalConfiguration();
            return true;
        } catch (IllegalArgumentException exception) {
            return false;
        }
    }

    private List<String> configuredBootstrapEmails() {
        List<String> emails = Arrays.stream(bootstrapEmails.split(",", -1))
                .map(String::trim)
                .map(email -> email.toLowerCase(Locale.ROOT))
                .toList();
        if (emails.isEmpty() || emails.size() > 2 || emails.stream().anyMatch(email ->
                email.isBlank() || email.length() > 255 || !email.matches("^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$"))
                || emails.stream().distinct().count() != emails.size()) {
            throw new IllegalArgumentException(
                    "Initial administrator migration requires one or two distinct valid bootstrap email addresses.");
        }
        return emails;
    }

    private void requireBootstrapApprovalConfiguration() {
        String operator = bootstrapOperator.trim();
        String approver = bootstrapApprover.trim();
        if (operator.isEmpty() || approver.isEmpty() || operator.equalsIgnoreCase(approver)
                || operator.length() > 120 || approver.length() > 120
                || bootstrapIdentityVerificationReference.trim().isEmpty()
                || bootstrapIdentityVerificationReference.trim().length() > 128
                || bootstrapApprovalReference.trim().isEmpty()
                || bootstrapApprovalReference.trim().length() > 128) {
            throw new IllegalArgumentException(
                    "Initial administrator migration requires independent operators and identity/approval references.");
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
        validateHistoricalCatalog(connection, "V158", blockers);
        if (!blockers.isEmpty()) {
            throw new IllegalStateException("Staff RBAC V160 preflight blocked migration: "
                    + String.join("; ", blockers));
        }
    }

    private static void preflightV164(Connection connection) throws SQLException {
        List<String> blockers = new ArrayList<>();
        for (String table : List.of("users", "staff_rbac_initialization_state", "staff_rbac_recovery_audit")) {
            if (!tableExists(connection, table)) {
                blockers.add("required pre-V164 table `" + table + "` is missing");
            }
        }
        for (String table : V164_BOOTSTRAP_COLUMNS.keySet()) {
            if (tableExists(connection, table)) {
                blockers.add("V164 left partial DDL table `" + table + "`; reconcile it before retry");
            }
        }
        if (!blockers.isEmpty()) {
            throw new IllegalStateException("Staff RBAC V164 preflight blocked migration: "
                    + String.join("; ", blockers));
        }
    }

    private static void preflightV165(Connection connection) throws SQLException {
        List<String> blockers = new ArrayList<>();
        for (String table : List.of(
                "users", "staff_permissions", "staff_roles", "staff_role_permissions",
                "staff_role_delegation_permissions", "user_staff_roles", "staff_role_access_requests",
                "audit_log_entries", "staff_financial_permission_migration_impact", "flyway_schema_history")) {
            if (!tableExists(connection, table)) {
                blockers.add("required V165 RBAC table `" + table + "` is missing");
            }
        }
        if (count(connection, """
                select count(*) from flyway_schema_history
                where version = '164' and success = true
                """) != 1) {
            blockers.add("successful V164 migration history is missing or ambiguous");
        }
        validateCurrentAuthorizationState(connection, blockers);
        if (tableExists(connection, "staff_finance_role_consolidation_impact")) {
            validateV165ImpactTable(connection, blockers);
        }

        List<String> historicalBlockers = new ArrayList<>();
        validateHistoricalCatalog(connection, "V160", historicalBlockers);
        if (historicalBlockers.isEmpty()) {
            if (count(connection, """
                    select count(*) from staff_roles
                    where role_key in (
                        'FINANCE_MANAGER', 'LEDGER_BACKFILL_PREPARER',
                        'LEDGER_BACKFILL_APPROVER', 'LEDGER_BACKFILL_EXECUTOR'
                    )
                    """) > 0) {
                blockers.add("a V165 target role key already exists; inspect the partial migration before retry");
            }
            if (tableExists(connection, "staff_finance_role_consolidation_impact")
                    && count(connection, "select count(*) from staff_finance_role_consolidation_impact") > 0) {
                blockers.add("V165 impact evidence exists while the historical catalog is still active");
            }
        } else {
            List<String> completedMigrationBlockers = new ArrayList<>();
            validateV166Catalog(connection, completedMigrationBlockers);
            validateV165Schema(connection, completedMigrationBlockers);
            validateV165RetiredRoles(connection, completedMigrationBlockers);
            if (completedMigrationBlockers.isEmpty()) {
                validateV165ImpactEvidence(connection, completedMigrationBlockers);
            }
            if (!completedMigrationBlockers.isEmpty()) {
                blockers.add("catalog is neither the V160 source nor a complete V165 result: "
                        + String.join("; ", completedMigrationBlockers));
            }
        }
        if (!blockers.isEmpty()) {
            throw new IllegalStateException("Staff RBAC V165 preflight blocked migration: "
                    + String.join("; ", blockers));
        }
    }

    private static void preflightV166(Connection connection) throws SQLException {
        List<String> blockers = new ArrayList<>();
        for (String table : List.of(
                "users", "staff_permissions", "staff_roles", "staff_role_permissions",
                "staff_role_delegation_permissions", "user_staff_roles", "staff_role_access_requests",
                "audit_log_entries", "flyway_schema_history")) {
            if (!tableExists(connection, table)) {
                blockers.add("required V166 RBAC table `" + table + "` is missing");
            }
        }
        if (count(connection, """
                select count(*) from flyway_schema_history
                where version = '165' and success = true
                """) != 1) {
            blockers.add("successful V165 migration history is missing or ambiguous");
        }
        if (tableExists(connection, "user_staff_permission_grants")
                || tableExists(connection, "staff_ledger_role_consolidation_impact")
                || columnExists(connection, "staff_role_access_requests", "request_type")
                || columnExists(connection, "staff_role_access_requests", "requested_direct_permissions")
                || triggerExists(connection, "trg_staff_ledger_role_consolidation_no_update")
                || triggerExists(connection, "trg_staff_ledger_role_consolidation_no_delete")) {
            blockers.add("partial V166 DDL exists; inspect and reconcile it before retrying");
        }

        validateCurrentAuthorizationState(connection, blockers);
        validateV165Schema(connection, blockers);
        validateV165RetiredRoles(connection, blockers);
        validateV165ImpactEvidence(connection, blockers);
        if (!blockers.isEmpty()) {
            throw new IllegalStateException("Staff RBAC V166 preflight blocked migration: "
                    + String.join("; ", blockers));
        }
    }

    private static void preflightV167(Connection connection) throws SQLException {
        List<String> blockers = new ArrayList<>();
        for (String table : List.of(
                "users", "staff_permissions", "staff_roles", "staff_role_permissions",
                "staff_role_delegation_permissions", "user_staff_roles", "user_staff_permission_grants",
                "staff_role_access_requests", "staff_ledger_role_consolidation_impact",
                "audit_log_entries", "flyway_schema_history")) {
            if (!tableExists(connection, table)) {
                blockers.add("required V167 RBAC table `" + table + "` is missing");
            }
        }
        if (count(connection, """
                select count(*) from flyway_schema_history
                where version = '166' and success = true
                """) != 1) {
            blockers.add("successful V166 migration history is missing or ambiguous");
        }
        if (tableExists(connection, "staff_ledger_permission_grant_history")
                || tableExists(connection, "staff_ledger_permission_consolidation_impact")
                || triggerExists(connection, "trg_staff_ledger_permission_grant_history_no_update")
                || triggerExists(connection, "trg_staff_ledger_permission_grant_history_no_delete")
                || triggerExists(connection, "trg_staff_ledger_permission_consolidation_no_update")
                || triggerExists(connection, "trg_staff_ledger_permission_consolidation_no_delete")
                || constraintExists(connection, "ck_staff_role_access_requests_no_pending_direct")) {
            blockers.add("partial V167 DDL exists; inspect and reconcile it before retrying");
        }

        validateV166Catalog(connection, blockers);
        validateV166AuthorizationState(connection, blockers);
        if (!blockers.isEmpty()) {
            throw new IllegalStateException("Staff RBAC V167 preflight blocked migration: "
                    + String.join("; ", blockers));
        }
    }

    private static void preflightV168(Connection connection) throws SQLException {
        List<String> blockers = new ArrayList<>();
        if (!tableExists(connection, "staff_role_access_requests")) {
            blockers.add("required V168 staff role access request table is missing");
        } else {
            for (String column : List.of("reason_code", "reason_details")) {
                if (columnExists(connection, "staff_role_access_requests", column)) {
                    blockers.add("partial V168 DDL column `" + column + "` already exists");
                }
            }
        }
        for (String constraint : List.of(
                "chk_staff_role_access_requests_reason_code",
                "chk_staff_role_access_requests_other_details")) {
            if (constraintExists(connection, constraint)) {
                blockers.add("partial V168 DDL constraint `" + constraint + "` already exists");
            }
        }
        if (!blockers.isEmpty()) {
            throw new IllegalStateException("Staff RBAC V168 preflight blocked migration: "
                    + String.join("; ", blockers));
        }
    }

    private static void preflightV172(Connection connection) throws SQLException {
        List<String> blockers = new ArrayList<>();
        if (!tableExists(connection, "staff_admin_initial_bootstrap")) {
            blockers.add("required V164 initial bootstrap evidence table is missing");
        }
        if (tableExists(connection, "staff_admin_initial_bootstrap_targets")) {
            blockers.add("V172 recipient evidence table already exists before migration");
        }
        if (triggerExists(connection, "trg_staff_admin_initial_bootstrap_targets_no_update")
                || triggerExists(connection, "trg_staff_admin_initial_bootstrap_targets_no_delete")) {
            blockers.add("V172 recipient evidence immutability trigger already exists before migration");
        }
        if (!blockers.isEmpty()) {
            throw new IllegalStateException("Staff RBAC V172 preflight blocked migration: "
                    + String.join("; ", blockers));
        }
    }

    private static void preflightV162(Connection connection) throws SQLException {
        List<String> blockers = new ArrayList<>();
        for (String table : List.of(
                "users", "staff_permissions", "staff_roles", "staff_role_permissions",
                "user_staff_roles", "legacy_staff_role_migration_snapshot",
                "legacy_staff_role_migration_review", "flyway_schema_history")) {
            if (!tableExists(connection, table)) {
                blockers.add("required V162 RBAC table `" + table + "` is missing");
            }
        }
        if (count(connection, """
                select count(*) from flyway_schema_history
                where version = '156' and success = true
                """) != 1) {
            blockers.add("successful V156 migration history is missing or ambiguous");
        }
        if (tableExists(connection, "staff_rbac_migration_evidence")) {
            for (String column : V162_EVIDENCE_COLUMNS) {
                if (!columnExists(connection, "staff_rbac_migration_evidence", column)) {
                    blockers.add("partial V162 evidence table is missing column `" + column + "`");
                }
            }
            if (!hasPrimaryKeyColumns(connection, "staff_rbac_migration_evidence",
                    List.of("migration_version", "user_id"))) {
                blockers.add("partial V162 evidence table has an unexpected primary key");
            }
        }
        validateHistoricalReviewSnapshot(connection, blockers);
        validateHistoricalCatalog(connection, "V160", blockers);
        if (!blockers.isEmpty()) {
            throw new IllegalStateException("Staff RBAC V162 preflight blocked migration: "
                    + String.join("; ", blockers));
        }
    }

    private void validateAfterMigration(Connection connection, String version) throws SQLException {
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

        if ("158".equals(version)) {
            validateHistoricalCatalog(connection, "V158", blockers);
        } else if ("160".equals(version)) {
            validateHistoricalCatalog(connection, "V160", blockers);
        } else if ("162".equals(version)) {
            validateHistoricalCatalog(connection, "V160", blockers);
            validateHistoricalReviewSnapshot(connection, blockers);
            validateHistoricalEvidence(connection, blockers);
        } else if ("164".equals(version)) {
            validateHistoricalCatalog(connection, "V160", blockers);
            validateHistoricalReviewSnapshot(connection, blockers);
            validateHistoricalEvidence(connection, blockers);
            validateV164Schema(connection, blockers);
        } else if ("165".equals(version)) {
            validateV166Catalog(connection, blockers);
            validateHistoricalReviewSnapshot(connection, blockers);
            validateHistoricalEvidence(connection, blockers);
            validateV164Schema(connection, blockers);
            validateV165Schema(connection, blockers);
            validateV165RetiredRoles(connection, blockers);
            validateV165ImpactEvidence(connection, blockers);
        } else if ("166".equals(version)) {
            validateV166Catalog(connection, blockers);
            validateHistoricalReviewSnapshot(connection, blockers);
            validateHistoricalEvidence(connection, blockers);
            validateV164Schema(connection, blockers);
            validateV165ImpactEvidence(connection, blockers);
            validateV166AuthorizationState(connection, blockers);
        } else if ("167".equals(version)) {
            validateCurrentCatalog(connection, blockers);
            validateHistoricalReviewSnapshot(connection, blockers);
            validateHistoricalEvidence(connection, blockers);
            validateV164Schema(connection, blockers);
            validateV165ImpactEvidence(connection, blockers);
            validateV167AuthorizationState(connection, blockers);
        } else if ("168".equals(version)) {
            validateCurrentCatalog(connection, blockers);
            validateHistoricalReviewSnapshot(connection, blockers);
            validateHistoricalEvidence(connection, blockers);
            validateV164Schema(connection, blockers);
            validateV165ImpactEvidence(connection, blockers);
            validateV167AuthorizationState(connection, blockers);
            validateV168ReasonSchema(connection, blockers);
        } else if ("172".equals(version)) {
            validateCurrentCatalog(connection, blockers);
            validateV164Schema(connection, blockers);
            validateV172BootstrapTargets(connection, blockers);
        } else {
            blockers.add("unsupported post-migration validation version " + version);
        }

        validateCurrentAuthorizationState(connection, blockers);
        if (Set.of("160", "162", "164").contains(version)
                && !tableExists(connection, "staff_financial_permission_migration_impact")) {
            blockers.add("V160 financial permission impact snapshot table is missing");
        }

        if ("EXISTING".equals(mode) && requireActiveAdministrator
                && countActiveSystemAdministrators(connection) == 0
                && !hasPendingBootstrapAdministrator(connection)
                && !hasAuthorizedInitialBootstrapConfiguration()) {
            blockers.add("existing database has no active staff identity with SYSTEM_ADMIN and ADMIN_ROLE_MANAGE");
        }

        log.info("Staff RBAC post-migration validation: version={}, mode={}, permissionCatalogVersion={}",
                version, mode, Set.of("162", "164").contains(version) ? "V160" : version);
        if (!blockers.isEmpty()) {
            throw new IllegalStateException("Staff RBAC post-migration validation failed: "
                    + String.join("; ", blockers));
        }
    }

    private static void validateV172BootstrapTargets(Connection connection, List<String> blockers)
            throws SQLException {
        String table = "staff_admin_initial_bootstrap_targets";
        for (String column : List.of("target_user_id", "target_email", "recipient_order", "authorized_operator",
                "approving_operator", "identity_verification_reference", "approval_reference",
                "system_admin_permissions_sha256", "completed_at")) {
            if (!columnExists(connection, table, column)) {
                blockers.add("V172 bootstrap target table is missing column `" + column + "`");
            }
        }
        if (!tableExists(connection, table)) {
            blockers.add("V172 bootstrap target table is missing");
        } else if (!hasPrimaryKeyColumns(connection, table, List.of("target_user_id"))) {
            blockers.add("V172 bootstrap target table has an unexpected primary key");
        }
        for (String trigger : List.of("trg_staff_admin_initial_bootstrap_targets_no_update",
                "trg_staff_admin_initial_bootstrap_targets_no_delete")) {
            if (!triggerExists(connection, trigger)) {
                blockers.add("V172 immutable bootstrap target trigger `" + trigger + "` is missing");
            }
        }
        if (tableExists(connection, table) && count(connection, """
                select count(*) from staff_admin_initial_bootstrap bootstrap
                left join staff_admin_initial_bootstrap_targets target on target.target_user_id=bootstrap.target_user_id
                where target.target_user_id is null
                """) != 0) {
            blockers.add("V172 did not preserve the legacy initial administrator bootstrap target");
        }
    }

    private static void validateV164Schema(Connection connection, List<String> blockers) throws SQLException {
        for (Map.Entry<String, Set<String>> entry : V164_BOOTSTRAP_COLUMNS.entrySet()) {
            if (!tableExists(connection, entry.getKey())) {
                blockers.add("V164 bootstrap evidence table `" + entry.getKey() + "` is missing");
                continue;
            }
            for (String column : entry.getValue()) {
                if (!columnExists(connection, entry.getKey(), column)) {
                    blockers.add("V164 bootstrap evidence table `" + entry.getKey()
                            + "` is missing column `" + column + "`");
                }
            }

        }
        if (tableExists(connection, "staff_admin_initial_bootstrap")
                && !hasPrimaryKeyColumns(connection, "staff_admin_initial_bootstrap", List.of("singleton_id"))) {
            blockers.add("V164 initial bootstrap evidence has an unexpected primary key");
        }
        if (tableExists(connection, "staff_rbac_initial_dual_control_recovery")
                && !hasPrimaryKeyColumns(
                        connection, "staff_rbac_initial_dual_control_recovery", List.of("singleton_id"))) {
            blockers.add("V164 dual-control recovery evidence has an unexpected primary key");
        }
        for (String trigger : V164_IMMUTABILITY_TRIGGERS) {
            if (!triggerExists(connection, trigger)) {
                blockers.add("V164 immutable bootstrap evidence trigger `" + trigger + "` is missing");
            }
        }
    }

    private static void validateV165Schema(Connection connection, List<String> blockers) throws SQLException {
        validateV165ImpactTable(connection, blockers);
        for (String trigger : V165_IMMUTABILITY_TRIGGERS) {
            if (!triggerExists(connection, trigger)) {
                blockers.add("V165 immutable finance role impact trigger `" + trigger + "` is missing");
                }
        }
        Set<String> expectedOperationalRoles = new TreeSet<>(V165_LEDGER_ROLE_MAPPINGS.keySet());
        Set<String> actualOperationalRoles = readColumn(connection, """
                select role_key from staff_roles
                where role_key in (
                    'LEDGER_BACKFILL_PREPARER', 'LEDGER_BACKFILL_APPROVER', 'LEDGER_BACKFILL_EXECUTOR'
                )
                  and system_protected = false
                  and active = true
                """);
        if (!expectedOperationalRoles.equals(actualOperationalRoles)) {
            blockers.add("V165 ledger operational role catalog differs from its migration templates "
                    + differenceSummary(expectedOperationalRoles, actualOperationalRoles));
        }
        Set<String> expectedOperationalMappings = V165_LEDGER_ROLE_MAPPINGS.entrySet().stream()
                .flatMap(role -> role.getValue().stream()
                        .map(permission -> role.getKey() + ":" + permission))
                .collect(Collectors.toCollection(TreeSet::new));
        Set<String> actualOperationalMappings = readRoleMappingsForKeys(connection, expectedOperationalRoles);
        if (!expectedOperationalMappings.equals(actualOperationalMappings)) {
            blockers.add("V165 ledger operational role permissions differ from their migration templates "
                    + differenceSummary(expectedOperationalMappings, actualOperationalMappings));
        }
    }

    private static void validateV165ImpactTable(Connection connection, List<String> blockers) throws SQLException {
        if (!tableExists(connection, "staff_finance_role_consolidation_impact")) {
            blockers.add("V165 finance role consolidation impact table is missing");
            return;
        }
        for (String column : V165_IMPACT_COLUMNS) {
            if (!columnExists(connection, "staff_finance_role_consolidation_impact", column)) {
                blockers.add("partial V165 impact table is missing column `" + column + "`");
            }
        }
        if (!hasPrimaryKeyColumns(
                connection, "staff_finance_role_consolidation_impact", List.of("migration_version", "user_id"))) {
            blockers.add("V165 impact table has an unexpected primary key");
        }
    }

    private static void validateV165RetiredRoles(Connection connection, List<String> blockers) throws SQLException {
        long invalidRetiredRoles = count(connection, """
                select count(*) from staff_roles
                where role_key in (
                    'FINANCE_APPROVER', 'FINANCE_POLICY_MANAGER', 'FINANCE_LEDGER_PREPARER',
                    'FINANCE_LEDGER_APPROVER', 'FINANCE_LEDGER_EXECUTOR'
                )
                  and (system_protected = true or active = true)
                """);
        long remainingAssignments = count(connection, """
                select count(*) from user_staff_roles
                where role_key in (
                    'FINANCE_APPROVER', 'FINANCE_POLICY_MANAGER', 'FINANCE_LEDGER_PREPARER',
                    'FINANCE_LEDGER_APPROVER', 'FINANCE_LEDGER_EXECUTOR'
                )
                """);
        if (invalidRetiredRoles > 0 || remainingAssignments > 0) {
            blockers.add("V165 retired finance role state is invalid (active/protected="
                    + invalidRetiredRoles + ", assigned=" + remainingAssignments + ")");
        }
    }

    private static void validateV165ImpactEvidence(Connection connection, List<String> blockers)
            throws SQLException {
                long invalidRows = count(connection, """
                        select count(*) from staff_finance_role_consolidation_impact
                        where migration_version <> '165'
                           or resulting_security_token_version <> previous_security_token_version + 1
                           or (migration_outcome = 'MIGRATED' and review_status_at_capture <> 'NOT_REQUIRED')
                           or (migration_outcome = 'APPROVAL_REQUIRED' and review_status_at_capture <> 'OPEN')
                        """);
                long permissionExpansions = count(connection, """
                        select count(*)
                        from staff_finance_role_consolidation_impact impact
                        cross join json_table(
                            impact.applied_permissions, '$[*]'
                            columns(permission_key varchar(80) path '$')
                        ) applied_permission
                        left join json_table(
                            impact.previous_permissions, '$[*]'
                            columns(permission_key varchar(80) path '$')
                        ) previous_permission
                          on previous_permission.permission_key = applied_permission.permission_key
                        where impact.migration_version = '165'
                          and previous_permission.permission_key is null
                        """);
                long missingAuditRows = count(connection, """
                        select count(*)
                        from staff_finance_role_consolidation_impact impact
                        left join audit_log_entries audit
                          on audit.operation_id = impact.audit_operation_id
                         and audit.action = 'FINANCE_ROLE_CONSOLIDATION'
                         and audit.target_type = 'USER'
                         and audit.target_id = impact.user_id
                        where impact.migration_version = '165'
                          and audit.id is null
                        """);
                if (invalidRows > 0 || permissionExpansions > 0 || missingAuditRows > 0) {
                    blockers.add("V165 impact evidence has " + invalidRows + " invalid rows, "
                            + permissionExpansions + " automatic permission expansion(s), and "
                            + missingAuditRows + " missing audit row(s)");
                }
                if (invalidRows == 0 && permissionExpansions == 0 && missingAuditRows == 0) {
                    log.info("Staff finance role consolidation evidence: migrated={}, approvalRequired={}, "
                                    + "openReviewAtCapture={}",
                            count(connection, """
                                    select count(*) from staff_finance_role_consolidation_impact
                                    where migration_version = '165' and migration_outcome = 'MIGRATED'
                                    """),
                            count(connection, """
                                    select count(*) from staff_finance_role_consolidation_impact
                                    where migration_version = '165' and migration_outcome = 'APPROVAL_REQUIRED'
                                    """),
                            count(connection, """
                                    select count(*) from staff_finance_role_consolidation_impact
                                    where migration_version = '165' and review_status_at_capture = 'OPEN'
                                    """));
                }
    }

    private static void validateV166AuthorizationState(Connection connection, List<String> blockers)
                    throws SQLException {
                validateV166Schema(connection, blockers);
                validateV166RetiredRoles(connection, blockers);
                validateV166ImpactEvidence(connection, blockers);
    }

    private static void validateV166Schema(Connection connection, List<String> blockers) throws SQLException {
                if (!tableExists(connection, "user_staff_permission_grants")) {
                    blockers.add("V166 direct staff permission grant table is missing");
                } else {
                    for (String column : List.of("user_id", "permission_key", "granted_at")) {
                        if (!columnExists(connection, "user_staff_permission_grants", column)) {
                            blockers.add("V166 direct staff permission grants are missing column `" + column + "`");
                        }
                    }
                    if (!hasPrimaryKeyColumns(connection, "user_staff_permission_grants",
                            List.of("user_id", "permission_key"))) {
                        blockers.add("V166 direct staff permission grants have an unexpected primary key");
                    }
                }
                if (tableExists(connection, "staff_role_access_requests")) {
                    for (String column : List.of("request_type", "requested_direct_permissions")) {
                        if (!columnExists(connection, "staff_role_access_requests", column)) {
                            blockers.add("V166 access requests are missing column `" + column + "`");
                        }
                    }
                } else {
                    blockers.add("V166 staff role access request table is missing");
                }
                if (!tableExists(connection, "staff_ledger_role_consolidation_impact")) {
                    blockers.add("V166 ledger role consolidation impact table is missing");
                } else {
                    for (String column : List.of(
                            "migration_version", "user_id", "source_role_keys", "recommended_finance_roles",
                            "applied_role_keys", "previous_permissions", "applied_permissions",
                            "retained_permissions", "removed_permissions", "additional_permissions",
                            "migrated_direct_permissions", "migration_outcome", "review_status_at_capture",
                            "previous_security_token_version", "resulting_security_token_version",
                            "audit_operation_id", "completed_at")) {
                        if (!columnExists(connection, "staff_ledger_role_consolidation_impact", column)) {
                            blockers.add("V166 impact evidence is missing column `" + column + "`");
                        }
                    }
                    if (!hasPrimaryKeyColumns(
                            connection, "staff_ledger_role_consolidation_impact", List.of("migration_version", "user_id"))) {
                        blockers.add("V166 impact evidence has an unexpected primary key");
                    }
                }
                for (String trigger : Set.of(
                        "trg_staff_ledger_role_consolidation_no_update",
                        "trg_staff_ledger_role_consolidation_no_delete")) {
                    if (!triggerExists(connection, trigger)) {
                        blockers.add("V166 immutable ledger impact trigger `" + trigger + "` is missing");
                    }
                }
    }

    private static void validateV166RetiredRoles(Connection connection, List<String> blockers) throws SQLException {
        String retiredRoleKeys = V166_RETIRED_LEDGER_ROLES.stream()
                .map(role -> "'" + role + "'")
                .collect(Collectors.joining(", "));
        long invalidRoles = count(connection, "select count(*) from staff_roles where role_key in ("
                + retiredRoleKeys + ") and (system_protected = true or active = true)");
        long remainingAssignments = count(connection,
                "select count(*) from user_staff_roles where role_key in (" + retiredRoleKeys + ")");
        long activeRoleBackfillPermissions = count(connection, """
                select count(*) from staff_role_permissions
                where permission_key in (
                    'FINANCE_LEDGER_BACKFILL_PREVIEW', 'FINANCE_LEDGER_BACKFILL_PREPARE',
                    'FINANCE_LEDGER_BACKFILL_APPROVE', 'FINANCE_LEDGER_BACKFILL_EXECUTE'
                )
                """);
        long invalidGrantPermissions = count(connection, """
                select count(*)
                from user_staff_permission_grants direct_grant
                join users account on account.id = direct_grant.user_id
                where account.identity_type <> 'STAFF'
                   or direct_grant.permission_key not in (
                       'FINANCE_LEDGER_VIEW', 'FINANCE_LEDGER_BACKFILL_PREVIEW',
                       'FINANCE_LEDGER_BACKFILL_PREPARE', 'FINANCE_LEDGER_BACKFILL_APPROVE',
                       'FINANCE_LEDGER_BACKFILL_EXECUTE'
                   )
                """);
        long ineligibleGrants = count(connection, """
                select count(*)
                from user_staff_permission_grants direct_grant
                where (
                    direct_grant.permission_key in (
                        'FINANCE_LEDGER_BACKFILL_PREVIEW', 'FINANCE_LEDGER_BACKFILL_PREPARE',
                        'FINANCE_LEDGER_BACKFILL_EXECUTE'
                    )
                    and not exists (
                        select 1 from user_staff_roles assignment
                        join staff_roles role on role.role_key = assignment.role_key and role.active = true
                        where assignment.user_id = direct_grant.user_id
                          and assignment.role_key = 'FINANCE_OFFICER'
                    )
                ) or (
                    direct_grant.permission_key = 'FINANCE_LEDGER_BACKFILL_APPROVE'
                    and not exists (
                        select 1 from user_staff_roles assignment
                        join staff_roles role on role.role_key = assignment.role_key and role.active = true
                        where assignment.user_id = direct_grant.user_id
                          and assignment.role_key = 'FINANCE_MANAGER'
                    )
                )
                """);
        long nonAdminDelegations = count(connection, """
                select count(*)
                from staff_role_delegation_permissions
                where permission_key in (
                    'FINANCE_LEDGER_BACKFILL_PREVIEW', 'FINANCE_LEDGER_BACKFILL_PREPARE',
                    'FINANCE_LEDGER_BACKFILL_APPROVE', 'FINANCE_LEDGER_BACKFILL_EXECUTE'
                )
                  and role_key <> 'SYSTEM_ADMIN'
                """);
        long missingAdminDelegations = count(connection, """
                select count(*)
                from staff_permissions permission
                where permission.permission_key in (
                    'FINANCE_LEDGER_BACKFILL_PREVIEW', 'FINANCE_LEDGER_BACKFILL_PREPARE',
                    'FINANCE_LEDGER_BACKFILL_APPROVE', 'FINANCE_LEDGER_BACKFILL_EXECUTE'
                )
                  and not exists (
                      select 1 from staff_role_delegation_permissions delegation
                      where delegation.role_key = 'SYSTEM_ADMIN'
                        and delegation.permission_key = permission.permission_key
                  )
                """);
        long pendingRetiredRequests = count(connection, """
                select count(*) from staff_role_access_requests
                where status = 'PENDING'
                  and (
                    json_overlaps(proposed_role_keys, json_array(
                        'LEDGER_BACKFILL_PREPARER', 'LEDGER_BACKFILL_APPROVER', 'LEDGER_BACKFILL_EXECUTOR',
                        'FINANCE_LEDGER_PREPARER', 'FINANCE_LEDGER_APPROVER', 'FINANCE_LEDGER_EXECUTOR'
                    ))
                    or json_overlaps(proposed_permissions, json_array(
                        'FINANCE_LEDGER_BACKFILL_PREVIEW', 'FINANCE_LEDGER_BACKFILL_PREPARE',
                        'FINANCE_LEDGER_BACKFILL_APPROVE', 'FINANCE_LEDGER_BACKFILL_EXECUTE'
                    ))
                  )
                """);
        if (invalidRoles > 0 || remainingAssignments > 0 || activeRoleBackfillPermissions > 0
                || invalidGrantPermissions > 0 || ineligibleGrants > 0 || nonAdminDelegations > 0
                || missingAdminDelegations > 0 || pendingRetiredRequests > 0) {
            blockers.add("V166 retired ledger role state is invalid (active/protected=" + invalidRoles
                    + ", assigned=" + remainingAssignments + ", rolePermissions=" + activeRoleBackfillPermissions
                    + ", invalidGrants=" + invalidGrantPermissions + ", ineligibleGrants=" + ineligibleGrants
                    + ", nonAdminDelegations=" + nonAdminDelegations
                    + ", missingAdminDelegations=" + missingAdminDelegations
                    + ", pendingRetiredRequests=" + pendingRetiredRequests + ")");
        }
    }

    private static void validateV166ImpactEvidence(Connection connection, List<String> blockers)
            throws SQLException {
        long invalidRows = count(connection, """
                select count(*) from staff_ledger_role_consolidation_impact
                where migration_version <> '166'
                   or resulting_security_token_version <> previous_security_token_version + 1
                   or (migration_outcome = 'MIGRATED' and review_status_at_capture <> 'NOT_REQUIRED')
                   or (migration_outcome = 'APPROVAL_REQUIRED' and review_status_at_capture <> 'OPEN')
                """);
        long permissionExpansions = count(connection, """
                select count(*)
                from staff_ledger_role_consolidation_impact impact
                cross join json_table(
                    impact.applied_permissions, '$[*]'
                    columns(permission_key varchar(80) path '$')
                ) applied_permission
                left join json_table(
                    impact.previous_permissions, '$[*]'
                    columns(permission_key varchar(80) path '$')
                ) previous_permission
                  on previous_permission.permission_key = applied_permission.permission_key
                where previous_permission.permission_key is null
                """);
        long unreviewedAdditionalPermissions = count(connection, """
                select count(*)
                from staff_ledger_role_consolidation_impact impact
                cross join json_table(
                    impact.additional_permissions, '$[*]'
                    columns(permission_key varchar(80) path '$')
                ) additional_permission
                join json_table(
                    impact.applied_permissions, '$[*]'
                    columns(permission_key varchar(80) path '$')
                ) applied_permission
                  on applied_permission.permission_key = additional_permission.permission_key
                """);
        long missingAuditRows = count(connection, """
                select count(*)
                from staff_ledger_role_consolidation_impact impact
                left join audit_log_entries audit
                  on audit.operation_id = impact.audit_operation_id
                 and audit.action = 'LEDGER_ROLE_CONSOLIDATION'
                 and audit.target_type = 'USER'
                 and audit.target_id = impact.user_id
                where audit.id is null
                """);
        if (invalidRows > 0 || permissionExpansions > 0 || unreviewedAdditionalPermissions > 0
                || missingAuditRows > 0) {
            blockers.add("V166 impact evidence has " + invalidRows + " invalid rows, "
                    + permissionExpansions + " automatic permission expansion(s), "
                    + unreviewedAdditionalPermissions + " applied unreviewed permission(s), and "
                    + missingAuditRows + " missing audit row(s)");
        }
    }

    private static void validateV166RetiredRoleCatalog(Connection connection, List<String> blockers)
            throws SQLException {
        String retiredRoleKeys = V166_RETIRED_LEDGER_ROLES.stream()
                .map(role -> "'" + role + "'")
                .collect(Collectors.joining(", "));
        long invalidRoles = count(connection, "select count(*) from staff_roles where role_key in ("
                + retiredRoleKeys + ") and (system_protected = true or active = true)");
        long remainingAssignments = count(connection,
                "select count(*) from user_staff_roles where role_key in (" + retiredRoleKeys + ")");
        long pendingRetiredRequests = count(connection, """
                select count(*) from staff_role_access_requests
                where status = 'PENDING'
                  and (
                    json_overlaps(proposed_role_keys, json_array(
                        'LEDGER_BACKFILL_PREPARER', 'LEDGER_BACKFILL_APPROVER', 'LEDGER_BACKFILL_EXECUTOR',
                        'FINANCE_LEDGER_PREPARER', 'FINANCE_LEDGER_APPROVER', 'FINANCE_LEDGER_EXECUTOR'
                    ))
                    or json_overlaps(proposed_permissions, json_array(
                        'FINANCE_LEDGER_BACKFILL_PREVIEW', 'FINANCE_LEDGER_BACKFILL_PREPARE',
                        'FINANCE_LEDGER_BACKFILL_APPROVE', 'FINANCE_LEDGER_BACKFILL_EXECUTE'
                    ))
                  )
                """);
        if (invalidRoles > 0 || remainingAssignments > 0 || pendingRetiredRequests > 0) {
            blockers.add("V166 retired role history is invalid (active/protected=" + invalidRoles
                    + ", assigned=" + remainingAssignments + ", pendingRequests=" + pendingRetiredRequests + ")");
        }
    }

    private static void validateV167AuthorizationState(Connection connection, List<String> blockers)
            throws SQLException {
        validateV167Schema(connection, blockers);
        validateV166RetiredRoleCatalog(connection, blockers);
        validateV166ImpactEvidence(connection, blockers);
        validateV167GrantHistory(connection, blockers);
        validateV167ImpactEvidenceRows(connection, blockers);
    }

    private static void validateV167Schema(Connection connection, List<String> blockers) throws SQLException {
        if (tableExists(connection, "user_staff_permission_grants")) {
            blockers.add("V167 active direct staff permission grant table still exists");
        }
        for (String table : List.of(
                "staff_ledger_permission_grant_history",
                "staff_ledger_permission_consolidation_impact")) {
            if (!tableExists(connection, table)) {
                blockers.add("V167 authorization evidence table `" + table + "` is missing");
            }
        }
        for (String column : List.of(
                "migration_version", "user_id", "permission_key", "originally_granted_at", "retired_at")) {
            if (tableExists(connection, "staff_ledger_permission_grant_history")
                    && !columnExists(connection, "staff_ledger_permission_grant_history", column)) {
                blockers.add("V167 grant history is missing column `" + column + "`");
            }
        }
        for (String column : List.of(
                "migration_version", "user_id", "previous_role_keys", "resulting_role_keys",
                "previous_effective_permissions", "resulting_effective_permissions",
                "retired_direct_permissions", "permissions_added", "permissions_removed", "review_required",
                "previous_security_token_version", "resulting_security_token_version",
                "audit_operation_id", "completed_at")) {
            if (tableExists(connection, "staff_ledger_permission_consolidation_impact")
                    && !columnExists(connection, "staff_ledger_permission_consolidation_impact", column)) {
                blockers.add("V167 impact evidence is missing column `" + column + "`");
            }
        }
        if (tableExists(connection, "staff_ledger_permission_grant_history")
                && !hasPrimaryKeyColumns(connection, "staff_ledger_permission_grant_history",
                        List.of("migration_version", "user_id", "permission_key"))) {
            blockers.add("V167 grant history has an unexpected primary key");
        }
        if (tableExists(connection, "staff_ledger_permission_consolidation_impact")
                && !hasPrimaryKeyColumns(connection, "staff_ledger_permission_consolidation_impact",
                        List.of("migration_version", "user_id"))) {
            blockers.add("V167 impact evidence has an unexpected primary key");
        }
        for (String trigger : Set.of(
                "trg_staff_ledger_permission_grant_history_no_update",
                "trg_staff_ledger_permission_grant_history_no_delete",
                "trg_staff_ledger_permission_consolidation_no_update",
                "trg_staff_ledger_permission_consolidation_no_delete")) {
            if (!triggerExists(connection, trigger)) {
                blockers.add("V167 immutable authorization evidence trigger `" + trigger + "` is missing");
            }
        }
        if (!constraintExists(connection, "ck_staff_role_access_requests_no_pending_direct")) {
            blockers.add("V167 pending direct-request constraint is missing");
        }
    }

    private static void validateV168ReasonSchema(Connection connection, List<String> blockers) throws SQLException {
        for (String column : List.of("reason_code", "reason_details")) {
            if (!tableExists(connection, "staff_role_access_requests")
                    || !columnExists(connection, "staff_role_access_requests", column)) {
                blockers.add("V168 staff role access requests are missing column `" + column + "`");
            }
        }
        for (String constraint : List.of(
                "chk_staff_role_access_requests_reason_code",
                "chk_staff_role_access_requests_other_details")) {
            if (!constraintExists(connection, constraint)) {
                blockers.add("V168 role assignment reason constraint `" + constraint + "` is missing");
            }
        }
        if (tableExists(connection, "staff_role_access_requests")
                && columnExists(connection, "staff_role_access_requests", "reason_code")
                && columnExists(connection, "staff_role_access_requests", "reason_details")) {
            long unsupportedCodes = count(connection, """
                    select count(*) from staff_role_access_requests
                    where reason_code is not null
                      and reason_code not in (
                          'NEW_STAFF_ONBOARDING', 'RESPONSIBILITY_CHANGE', 'ADDITIONAL_RESPONSIBILITIES',
                          'DEPARTMENT_TRANSFER', 'PROMOTION', 'ACCESS_CORRECTION', 'PERIODIC_ACCESS_REVIEW',
                          'SECURITY_COMPLIANCE', 'STAFF_OFFBOARDING', 'OTHER'
                      )
                    """);
            long missingOtherDetails = count(connection, """
                    select count(*) from staff_role_access_requests
                    where reason_code = 'OTHER' and nullif(trim(reason_details), '') is null
                    """);
            if (unsupportedCodes > 0) {
                blockers.add("V168 contains unsupported standardized role assignment reason codes");
            }
            if (missingOtherDetails > 0) {
                blockers.add("V168 contains OTHER role assignment requests without details");
            }
        }
    }

    private static void validateV167GrantHistory(Connection connection, List<String> blockers) throws SQLException {
        long activeDirectRequests = count(connection, """
                select count(*) from staff_role_access_requests
                where request_type = 'DIRECT_PERMISSION' and status = 'PENDING'
                """);
        long inconsistentGrantCounts = count(connection, """
                select
                    abs(
                        (select count(*) from staff_ledger_permission_grant_history
                         where migration_version = '167')
                        -
                        (select coalesce(sum(json_length(retired_direct_permissions)), 0)
                         from staff_ledger_permission_consolidation_impact
                         where migration_version = '167')
                    )
                """);
        long unreviewedDroppedGrants = count(connection, """
                select count(*)
                from staff_ledger_permission_grant_history history
                join staff_ledger_permission_consolidation_impact impact
                  on impact.migration_version = history.migration_version
                 and impact.user_id = history.user_id
                where history.migration_version = '167'
                  and not json_contains(
                      impact.resulting_effective_permissions, json_quote(history.permission_key))
                  and impact.review_required = false
                """);
        long stalePriorReviewRows = count(connection, """
                select count(*)
                from staff_ledger_role_consolidation_impact prior_impact
                left join staff_ledger_permission_consolidation_impact impact
                  on impact.migration_version = '167'
                 and impact.user_id = prior_impact.user_id
                where prior_impact.migration_version = '166'
                  and prior_impact.migration_outcome = 'APPROVAL_REQUIRED'
                  and prior_impact.review_status_at_capture = 'OPEN'
                  and (impact.user_id is null or impact.review_required = false)
                """);
        if (activeDirectRequests > 0 || inconsistentGrantCounts > 0
                || unreviewedDroppedGrants > 0 || stalePriorReviewRows > 0) {
            blockers.add("V167 grant/request reconciliation is invalid (pendingDirectRequests="
                    + activeDirectRequests + ", grantCountMismatch=" + inconsistentGrantCounts
                    + ", unreviewedDroppedGrants=" + unreviewedDroppedGrants
                    + ", uncarriedV166Reviews=" + stalePriorReviewRows + ")");
        }
    }

    private static void validateV167ImpactEvidenceRows(Connection connection, List<String> blockers)
            throws SQLException {
        long invalidRows = count(connection, """
                select count(*)
                from staff_ledger_permission_consolidation_impact impact
                where impact.migration_version <> '167'
                   or impact.resulting_security_token_version <> impact.previous_security_token_version + 1
                   or (impact.review_required = true and impact.review_reason is null)
                """);
        long missingAuditRows = count(connection, """
                select count(*)
                from staff_ledger_permission_consolidation_impact impact
                left join audit_log_entries audit
                  on audit.operation_id = impact.audit_operation_id
                 and audit.action = 'LEDGER_PERMISSION_ROLE_CONSOLIDATION'
                 and audit.target_type = 'USER'
                 and audit.target_id = impact.user_id
                where impact.migration_version = '167'
                  and audit.id is null
                """);
        long unexpectedAddedPermissions = count(connection, """
                select count(*)
                from staff_ledger_permission_consolidation_impact impact
                cross join json_table(
                    impact.permissions_added, '$[*]'
                    columns(permission_key varchar(80) path '$')
                ) added_permission
                where impact.migration_version = '167'
                  and not (
                      (json_contains(impact.resulting_role_keys, json_quote('FINANCE_OFFICER'))
                       and added_permission.permission_key in (
                           'FINANCE_LEDGER_BACKFILL_PREVIEW',
                           'FINANCE_LEDGER_BACKFILL_PREPARE',
                           'FINANCE_LEDGER_BACKFILL_EXECUTE'
                       ))
                      or (json_contains(impact.resulting_role_keys, json_quote('FINANCE_MANAGER'))
                          and added_permission.permission_key in (
                              'FINANCE_LEDGER_BACKFILL_APPROVE', 'ADMIN_AUDIT_VIEW'
                          ))
                      or (json_contains(impact.resulting_role_keys, json_quote('AUDITOR'))
                          and added_permission.permission_key = 'GATEWAY_RECONCILIATION_VIEW')
                  )
                """);
        if (invalidRows > 0 || missingAuditRows > 0 || unexpectedAddedPermissions > 0) {
            blockers.add("V167 impact evidence has " + invalidRows + " invalid rows, "
                    + missingAuditRows + " missing audit rows, and "
                    + unexpectedAddedPermissions + " unexpected permission addition(s)");
        }
    }

    private static void validateCurrentCatalog(Connection connection, List<String> blockers) throws SQLException {
        validateCatalog(connection, blockers, expectedRoleMappings());
    }

    private static void validateV166Catalog(Connection connection, List<String> blockers) throws SQLException {
        validateCatalog(connection, blockers, expectedV166RoleMappings());
    }

    private static void validateCatalog(
            Connection connection, List<String> blockers, Set<String> expectedMappings) throws SQLException {
        Set<String> expectedPermissions = expectedPermissions();
        Set<String> actualPermissions = readColumn(connection, "select permission_key from staff_permissions");
        if (!expectedPermissions.equals(actualPermissions)) {
            blockers.add("permission catalog differs from the application catalog "
                    + differenceSummary(expectedPermissions, actualPermissions));
        }

        Set<String> expectedProtectedRoles = Arrays.stream(StaffRoleTemplate.values())
                .map(Enum::name)
                .collect(Collectors.toCollection(TreeSet::new));
        Set<String> actualProtectedRoles = readColumn(connection,
                "select role_key from staff_roles where system_protected = true");
        if (!expectedProtectedRoles.equals(actualProtectedRoles)) {
            blockers.add("protected role catalog differs from the application templates "
                    + differenceSummary(expectedProtectedRoles, actualProtectedRoles));
        }
        long inactiveProtectedRoles = count(connection, """
                select count(*) from staff_roles
                where system_protected = true and active = false
                """);
        if (inactiveProtectedRoles > 0) {
            blockers.add(inactiveProtectedRoles + " protected role(s) are inactive");
        }

        Set<String> actualMappings = readRoleMappings(connection);
        if (!expectedMappings.equals(actualMappings)) {
            blockers.add("protected role permission mappings differ from the application templates "
                    + differenceSummary(expectedMappings, actualMappings));
        }
    }

    private static void validateCurrentAuthorizationState(Connection connection, List<String> blockers)
            throws SQLException {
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
        long inactiveRoleAssignments = count(connection, """
                select count(*)
                from user_staff_roles assignment
                join staff_roles role on role.role_key = assignment.role_key
                where role.active = false
                """);
        if (inactiveRoleAssignments > 0) {
            blockers.add(inactiveRoleAssignments + " staff assignment(s) reference inactive roles");
        }
    }

    private static void validateHistoricalCatalog(
            Connection connection, String version, List<String> blockers) throws SQLException {
        CatalogFingerprint expected = HISTORICAL_CATALOG_FINGERPRINTS.get(version);
        if (expected == null) {
            blockers.add("no frozen RBAC catalog fingerprint is defined for " + version);
            return;
        }
        String permissions = fingerprint(readColumn(connection, "select permission_key from staff_permissions"));
        String roles = fingerprint(readColumn(connection,
                "select role_key from staff_roles where system_protected = true"));
        String mappings = fingerprint(readRoleMappings(connection));
        if (!expected.permissions().equals(permissions)
                || !expected.protectedRoles().equals(roles)
                || !expected.roleMappings().equals(mappings)) {
            blockers.add(version + " historical RBAC catalog differs from its frozen migration baseline "
                    + "(permissionFingerprint=" + permissions
                    + ", protectedRoleFingerprint=" + roles
                    + ", mappingFingerprint=" + mappings + ")");
        }
    }

    private static void validateHistoricalReviewSnapshot(Connection connection, List<String> blockers)
            throws SQLException {
        long invalidReviewRows = count(connection, """
                select count(*)
                from (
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
        if (invalidReviewRows > 0) {
            blockers.add(invalidReviewRows + " legacy review row(s) do not reconcile to the historical snapshot");
        }
        long missingReviews = count(connection, """
                select count(*)
                from (
                    select user_id, group_concat(role order by role separator ',') as legacy_roles
                    from legacy_staff_role_migration_snapshot
                    group by user_id
                ) legacy
                left join legacy_staff_role_migration_review review on review.user_id = legacy.user_id
                where review.user_id is null
                  and legacy.legacy_roles not in ('ADMIN', 'SUPPORT')
                """);
        if (missingReviews > 0) {
            blockers.add(missingReviews + " unmigrated legacy account(s) have no preserved review record");
        }
    }

    private static void validateHistoricalEvidence(Connection connection, List<String> blockers)
            throws SQLException {
        long snapshotAccounts = count(connection, """
                select count(distinct user_id) from legacy_staff_role_migration_snapshot
                """);
        long evidenceRows = count(connection, """
                select count(*) from staff_rbac_migration_evidence where migration_version = '156'
                """);
        if (snapshotAccounts != evidenceRows) {
            blockers.add("historical migration evidence row count differs from the V153.1 snapshot");
        }
        long mismatches = count(connection, """
                select count(*)
                from (
                    select legacy.user_id,
                           group_concat(legacy.role order by legacy.role separator ',') as legacy_roles
                    from legacy_staff_role_migration_snapshot legacy
                    group by legacy.user_id
                ) source
                left join legacy_staff_role_migration_review review on review.user_id = source.user_id
                left join staff_rbac_migration_evidence evidence
                  on evidence.migration_version = '156' and evidence.user_id = source.user_id
                where evidence.user_id is null
                   or evidence.legacy_roles <> source.legacy_roles
                   or not (evidence.mapped_role_key <=> case
                       when review.user_id is null and source.legacy_roles = 'ADMIN' then 'SYSTEM_ADMIN'
                       when review.user_id is null and source.legacy_roles = 'SUPPORT' then 'CUSTOMER_SUPPORT'
                       else null
                   end)
                   or evidence.migration_outcome <> case
                       when review.user_id is null and source.legacy_roles in ('ADMIN', 'SUPPORT')
                           then 'MIGRATED'
                       else 'REVIEW_REQUIRED'
                   end
                   or not (evidence.review_reason <=> review.review_reason)
                   or not (
                       (evidence.migration_outcome = 'MIGRATED'
                           and evidence.review_status_at_capture = 'NOT_REQUIRED'
                           and evidence.review_reason is null)
                       or (evidence.migration_outcome = 'REVIEW_REQUIRED'
                           and evidence.review_status_at_capture in ('OPEN', 'RESOLVED')
                           and evidence.review_reason is not null)
                   )
                   or evidence.completed_at <> (
                       select installed_on from flyway_schema_history
                       where version = '156' and success = true
                   )
                   or evidence.migration_version <> '156'
                """);
        long extraRows = count(connection, """
                select count(*)
                from staff_rbac_migration_evidence evidence
                left join legacy_staff_role_migration_snapshot snapshot
                  on snapshot.user_id = evidence.user_id
                where evidence.migration_version <> '156' or snapshot.user_id is null
                """);
        if (mismatches > 0 || extraRows > 0) {
            blockers.add("historical migration evidence has " + mismatches
                    + " mismatched and " + extraRows + " extraneous row(s)");
        }
        if (!triggerExists(connection, "trg_staff_rbac_migration_evidence_no_update")
                || !triggerExists(connection, "trg_staff_rbac_migration_evidence_no_delete")) {
            blockers.add("historical migration evidence immutability triggers are missing");
        }
        if (snapshotAccounts == evidenceRows && mismatches == 0 && extraRows == 0) {
            log.info("Staff RBAC historical migration evidence: migrationVersion=156, migrated={}, "
                            + "reviewRequired={}, openReviewAtCapture={}, resolvedReviewAtCapture={}",
                    count(connection, """
                            select count(*) from staff_rbac_migration_evidence
                            where migration_version = '156' and migration_outcome = 'MIGRATED'
                            """),
                    count(connection, """
                            select count(*) from staff_rbac_migration_evidence
                            where migration_version = '156' and migration_outcome = 'REVIEW_REQUIRED'
                            """),
                    count(connection, """
                            select count(*) from staff_rbac_migration_evidence
                            where migration_version = '156' and review_status_at_capture = 'OPEN'
                            """),
                    count(connection, """
                            select count(*) from staff_rbac_migration_evidence
                            where migration_version = '156' and review_status_at_capture = 'RESOLVED'
                            """));
        }
    }

    private static Set<String> expectedPermissions() {
        return Arrays.stream(StaffPermission.values())
                .map(Enum::name)
                .collect(Collectors.toCollection(TreeSet::new));
    }

    private static Set<String> expectedRoleMappings() {
        return Arrays.stream(StaffRoleTemplate.values())
                .flatMap(role -> role.permissions().stream().map(permission -> role.name() + ":" + permission.name()))
                .collect(Collectors.toCollection(TreeSet::new));
    }

    private static Set<String> expectedV166RoleMappings() {
        Set<String> mappings = new TreeSet<>(expectedRoleMappings());
        mappings.removeAll(V167_ROLE_PERMISSION_ADDITIONS);
        return mappings;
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
                  and role.system_protected = true
                  and role.active = true
                  and permission.permission_key = 'ADMIN_ROLE_MANAGE'
                """);
    }

    private static boolean hasPendingBootstrapAdministrator(Connection connection) throws SQLException {
        // The bootstrap evidence table is introduced by V164. Migration callbacks
        // also run after V158, V160, and V162, so an absent table at those versions
        // means there cannot yet be a pending bootstrap administrator.
        if (!tableExists(connection, "staff_admin_initial_bootstrap")) {
            return false;
        }
        return count(connection, """
                select count(distinct u.id)
                from users u
                join staff_admin_initial_bootstrap bootstrap on bootstrap.target_user_id=u.id
                join user_staff_roles assignment on assignment.user_id = u.id
                join staff_roles role on role.role_key = assignment.role_key
                join staff_role_permissions permission on permission.role_key = role.role_key
                where u.identity_type = 'STAFF'
                  and u.status = 'PENDING'
                  and u.account_activation_token_hash is not null
                  and u.account_activation_expires_at > current_timestamp(6)
                  and role.role_key = 'SYSTEM_ADMIN'
                  and role.system_protected = true
                  and role.active = true
                  and permission.permission_key = 'ADMIN_ROLE_MANAGE'
                """) > 0;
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

    private static Set<String> readRoleMappingsForKeys(Connection connection, Set<String> roleKeys)
            throws SQLException {
        if (roleKeys.isEmpty()) {
            return Set.of();
        }
        String placeholders = roleKeys.stream().map(ignored -> "?").collect(Collectors.joining(","));
        Set<String> mappings = new TreeSet<>();
        try (PreparedStatement statement = connection.prepareStatement("""
                select mapping.role_key, mapping.permission_key
                from staff_role_permissions mapping
                where mapping.role_key in (""" + placeholders + ")")) {
            int index = 1;
            for (String roleKey : roleKeys) {
                statement.setString(index++, roleKey);
            }
            try (ResultSet rows = statement.executeQuery()) {
                while (rows.next()) {
                    mappings.add(rows.getString(1) + ":" + rows.getString(2));
                }
            }
        }
        return mappings;
    }

    static String fingerprint(Collection<String> values) {
        String canonical = values.stream().sorted().collect(Collectors.joining("\n", "", "\n"));
        try {
            return HexFormat.of().formatHex(
                    MessageDigest.getInstance("SHA-256").digest(canonical.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is required to validate the versioned RBAC catalog", exception);
        }
    }

    private static boolean hasPrimaryKeyColumns(Connection connection, String table, List<String> expected)
            throws SQLException {
        List<String> actual = new ArrayList<>();
        try (PreparedStatement statement = connection.prepareStatement("""
                select column_name
                from information_schema.statistics
                where table_schema = ? and table_name = ? and index_name = 'PRIMARY'
                order by seq_in_index
                """)) {
            statement.setString(1, connection.getCatalog());
            statement.setString(2, table);
            try (ResultSet rows = statement.executeQuery()) {
                while (rows.next()) {
                    actual.add(rows.getString(1));
                }
            }
        }
        return expected.equals(actual);
    }

    private static boolean triggerExists(Connection connection, String triggerName) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement("""
                select 1
                from information_schema.triggers
                where trigger_schema = ? and trigger_name = ?
                """)) {
            statement.setString(1, connection.getCatalog());
            statement.setString(2, triggerName);
            try (ResultSet rows = statement.executeQuery()) {
                return rows.next();
            }
        }
    }

    private static boolean constraintExists(Connection connection, String constraintName) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement("""
                select 1
                from information_schema.table_constraints
                where constraint_schema = ? and constraint_name = ?
                """)) {
            statement.setString(1, connection.getCatalog());
            statement.setString(2, constraintName);
            try (ResultSet rows = statement.executeQuery()) {
                return rows.next();
            }
        }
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

    private record CatalogFingerprint(String permissions, String protectedRoles, String roleMappings) {
    }
}
