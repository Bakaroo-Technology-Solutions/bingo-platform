package com.bakaroo.bingo.backend.config;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import org.flywaydb.core.api.MigrationInfo;
import org.flywaydb.core.api.callback.Callback;
import org.flywaydb.core.api.callback.Context;
import org.flywaydb.core.api.callback.Event;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Guards V59 before its non-transactional MySQL DDL can partially commit. */
public final class V59MigrationSafetyCallback implements Callback {
    private static final Logger log = LoggerFactory.getLogger(V59MigrationSafetyCallback.class);
    private static final Set<String> DROPPED_TABLES = Set.of(
            "float_accounting_journal_lines", "float_accounting_journals",
            "float_top_up_verification_attempts", "payout_verification_records",
            "agent_operations", "agent_float_top_up_requests", "commission_accruals",
            "agent_float_transactions", "agent_floats", "commission_rules",
            "float_bank_statement_entries", "float_receiving_bank_accounts", "bingo_agents");
    private static final Set<String> REQUIRED_PRE_V59_TABLES = Set.of(
            "users", "user_roles", "bingo_rooms", "bingo_sessions", "bingo_prize_entitlements",
            "deposit_claims", "float_top_up_verification_attempts",
            "float_accounting_journal_lines", "float_accounting_journals", "payout_verification_records",
            "agent_operations", "agent_float_top_up_requests", "commission_accruals",
            "agent_float_transactions", "agent_floats", "commission_rules",
            "float_bank_statement_entries", "float_receiving_bank_accounts", "bingo_agents");
    @Override
    public boolean supports(Event event, Context context) {
        if (event != Event.BEFORE_EACH_MIGRATE || context == null) {
            return false;
        }
        MigrationInfo migration = context.getMigrationInfo();
        return migration != null && migration.getVersion() != null
                && "59".equals(migration.getVersion().getVersion());
    }

    @Override
    public boolean canHandleInTransaction(Event event, Context context) {
        return false;
    }

    @Override
    public void handle(Event event, Context context) {
        try {
            preflightAndPreserveReferencedUsers(context.getConnection());
        } catch (SQLException e) {
            throw new IllegalStateException("V59 preflight failed before migration DDL: " + e.getMessage(), e);
        }
    }

    @Override
    public String getCallbackName() {
        return "V59 migration safety preflight";
    }

    static void preflightAndPreserveReferencedUsers(Connection connection) throws SQLException {
        List<String> blockers = new ArrayList<>();
        missingPreV59Tables(connection).forEach(table -> blockers.add("expected pre-V59 table `" + table
                + "` is missing; restore the complete pre-V59 schema before retrying"));
        Set<Long> referencedAgentOnlyUsers = referencedAgentOnlyUsers(connection);
        int entitlementCount = countIfPresent(connection, "bingo_prize_entitlements", "settlement_path",
                "settlement_path = 'AGENT_CASH'");
        if (entitlementCount > 0) {
            blockers.add("bingo_prize_entitlements has " + entitlementCount
                    + " AGENT_CASH records; no safe PLAYER_WALLET mapping preserves cash settlement history");
        }
        addJsonBlocker(connection, blockers, "bingo_rooms", "configured_prizes_json");
        addJsonBlocker(connection, blockers, "bingo_sessions", "prizes_snapshot_json");
        if (!blockers.isEmpty()) {
            throw new IllegalStateException("V59 preflight blocked migration: " + String.join("; ", blockers));
        }

        int preservedUsers;
        try (Statement statement = connection.createStatement()) {
            preservedUsers = statement.executeUpdate("""
                    DELETE agent_role FROM user_roles agent_role
                    JOIN (
                        SELECT user_id FROM user_roles
                        WHERE role IN ('ADMIN', 'PLAYER', 'SUPPORT')
                        GROUP BY user_id
                    ) supported_roles ON supported_roles.user_id = agent_role.user_id
                    WHERE agent_role.role = 'AGENT'
                    """);
        }
        disableAndRemoveAgentRole(connection, referencedAgentOnlyUsers);
        log.info("V59 preflight passed: removed the AGENT role from {} multi-role users and disabled {} "
                + "AGENT-only users with retained historical references", preservedUsers,
                referencedAgentOnlyUsers.size());
    }

    private static List<String> missingPreV59Tables(Connection connection) throws SQLException {
        Set<String> missing = new TreeSet<>();
        for (String table : REQUIRED_PRE_V59_TABLES) {
            if (!tableExists(connection, table)) {
                missing.add(table);
            }
        }
        return List.copyOf(missing);
    }

    private static Set<Long> referencedAgentOnlyUsers(Connection connection) throws SQLException {
        Set<Long> users = new TreeSet<>();
        String schema = connection.getCatalog();
        if (!tableExists(connection, "users") || !tableExists(connection, "user_roles")) {
            return users;
        }
        String foreignKeys = """
                SELECT kcu.table_name, kcu.column_name, rc.delete_rule
                FROM information_schema.key_column_usage kcu
                JOIN information_schema.referential_constraints rc
                  ON rc.constraint_schema = kcu.constraint_schema
                 AND rc.table_name = kcu.table_name
                 AND rc.constraint_name = kcu.constraint_name
                WHERE kcu.table_schema = ?
                  AND kcu.referenced_table_name = 'users'
                  AND kcu.referenced_column_name = 'id'
                  AND rc.delete_rule NOT IN ('CASCADE', 'SET NULL')
                """;
        try (PreparedStatement query = connection.prepareStatement(foreignKeys)) {
            query.setString(1, schema);
            try (ResultSet rows = query.executeQuery()) {
                while (rows.next()) {
                    String table = rows.getString(1);
                    String column = rows.getString(2);
                    if (DROPPED_TABLES.contains(table) || "user_roles".equals(table)
                            || !tableExists(connection, table)) {
                        continue;
                    }
                    String sql = "SELECT DISTINCT agent_user.id FROM `" + table.replace("`", "``") + "` child "
                            + "JOIN users agent_user ON agent_user.id = child.`" + column.replace("`", "``") + "` "
                            + "WHERE EXISTS (SELECT 1 FROM user_roles ar WHERE ar.user_id=agent_user.id AND ar.role='AGENT') "
                            + "AND NOT EXISTS (SELECT 1 FROM user_roles sr WHERE sr.user_id=agent_user.id "
                            + "AND sr.role IN ('ADMIN','PLAYER','SUPPORT'))";
                    try (Statement userQuery = connection.createStatement();
                            ResultSet result = userQuery.executeQuery(sql)) {
                        while (result.next()) {
                            users.add(result.getLong(1));
                        }
                    }
                }
            }
        }
        return users;
    }

    private static void disableAndRemoveAgentRole(Connection connection, Set<Long> userIds) throws SQLException {
        try (PreparedStatement disable = connection.prepareStatement(
                     "UPDATE users SET status='DISABLED', updated_at=CURRENT_TIMESTAMP(6) WHERE id=?");
                PreparedStatement removeRole = connection.prepareStatement(
                     "DELETE FROM user_roles WHERE user_id=? AND role='AGENT'")) {
            for (Long userId : userIds) {
                disable.setLong(1, userId);
                disable.executeUpdate();
                removeRole.setLong(1, userId);
                removeRole.executeUpdate();
            }
        }
    }

    private static void addJsonBlocker(Connection connection, List<String> blockers,
            String table, String column) throws SQLException {
        int count = countIfPresent(connection, table, column,
                "`" + column + "` REGEXP '" + "\\\"settlementPath\\\"[[:space:]]*:[[:space:]]*\\\"AGENT_CASH\\\"' ");
        if (count > 0) {
            blockers.add(table + "." + column + " has " + count
                    + " persisted AGENT_CASH prize configuration(s); no safe wallet conversion exists");
        }
    }

    private static int countIfPresent(Connection connection, String table, String column,
            String predicate) throws SQLException {
        if (!columnExists(connection, table, column)) {
            return 0;
        }
        String sql = "SELECT COUNT(*) FROM `" + table.replace("`", "``") + "` WHERE " + predicate;
        try (Statement statement = connection.createStatement(); ResultSet rows = statement.executeQuery(sql)) {
            return rows.next() ? rows.getInt(1) : 0;
        }
    }

    private static boolean tableExists(Connection connection, String table) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement("""
                SELECT 1 FROM information_schema.tables
                WHERE table_schema=? AND table_name=?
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
                SELECT 1 FROM information_schema.columns
                WHERE table_schema=? AND table_name=? AND column_name=?
                """)) {
            statement.setString(1, connection.getCatalog());
            statement.setString(2, table);
            statement.setString(3, column);
            try (ResultSet rows = statement.executeQuery()) {
                return rows.next();
            }
        }
    }
}
