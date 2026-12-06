#!/usr/bin/env python3
"""Read-only deployment gates for the V59 schema boundary."""

import argparse
import os
import shlex
import subprocess
import sys
from pathlib import Path

REQUIRED_PRE_V59_TABLES = (
    "users", "user_roles", "bingo_rooms", "bingo_sessions", "bingo_prize_entitlements",
    "deposit_claims", "float_top_up_verification_attempts", "float_accounting_journal_lines",
    "float_accounting_journals", "payout_verification_records", "agent_operations",
    "agent_float_top_up_requests", "commission_accruals", "agent_float_transactions",
    "agent_floats", "commission_rules", "float_bank_statement_entries",
    "float_receiving_bank_accounts", "bingo_agents",
)
AGENT_ROLE_REPAIR_VERSION = 67


def parse_env(path):
    values = {}
    for line in Path(path).read_text().splitlines():
        if not line.strip() or line.lstrip().startswith("#") or "=" not in line:
            continue
        key, value = line.split("=", 1)
        parsed = shlex.split(value)
        if len(parsed) == 1:
            values[key] = parsed[0]
    return values


class Database:
    def __init__(self, settings):
        required = ("MYSQL_HOST", "MYSQL_PORT", "MYSQL_USER", "MYSQL_PASSWORD", "MYSQL_DATABASE")
        missing = [key for key in required if not settings.get(key)]
        if missing:
            raise RuntimeError("Database environment is missing: " + ", ".join(missing))
        ssl_mode = settings.get("MYSQL_SSL_MODE", "VERIFY_IDENTITY")
        if ssl_mode not in ("DISABLED", "VERIFY_IDENTITY"):
            raise RuntimeError("Unsupported MYSQL_SSL_MODE.")
        ssl = ["--ssl-mode=" + ssl_mode]
        if ssl_mode == "VERIFY_IDENTITY":
            ssl.append("--ssl-ca=/etc/bingo/database-ca-bundle.pem")
        else:
            ssl.append("--get-server-public-key")
        self.command = ["mysql", "--batch", "--skip-column-names", "--protocol=TCP", *ssl,
                        "--host", settings["MYSQL_HOST"], "--port", settings["MYSQL_PORT"],
                        "--user", settings["MYSQL_USER"], "--database", settings["MYSQL_DATABASE"]]
        self.environment = os.environ | {"MYSQL_PWD": settings["MYSQL_PASSWORD"]}

    def query(self, sql):
        result = subprocess.run(self.command + ["--execute", sql], check=True, capture_output=True,
                                text=True, env=self.environment)
        return result.stdout.strip()


def schema_version(db):
    if db.query("SELECT COUNT(*) FROM information_schema.tables WHERE table_schema=DATABASE() AND table_name='flyway_schema_history'") == "0":
        return 0
    value = db.query("SELECT COALESCE(MAX(CAST(version AS UNSIGNED)),0) FROM flyway_schema_history WHERE success=1 AND version REGEXP '^[0-9]+$'")
    if not value.isdigit():
        raise RuntimeError("Could not determine Flyway schema version.")
    return int(value)


def pre_v59(db, candidate):
    current = schema_version(db)
    if candidate < 59 or current == 0:
        print(f"V59 preflight not applicable (schema V{current}, candidate through V{candidate}).")
        return
    if current >= 59:
        agent_roles = int(db.query("SELECT COUNT(*) FROM user_roles WHERE role='AGENT'"))
        if agent_roles and candidate < AGENT_ROLE_REPAIR_VERSION:
            raise RuntimeError(
                f"Pre-deploy check found {agent_roles} retired AGENT role link(s) at schema V{current}; "
                f"candidate must include Flyway V{AGENT_ROLE_REPAIR_VERSION} or later before replacing the backend."
            )
        if agent_roles:
            print(f"Found {agent_roles} retired AGENT role link(s); candidate includes V{AGENT_ROLE_REPAIR_VERSION} cleanup.")
        else:
            print(f"V59 preflight not applicable (schema V{current}, candidate through V{candidate}).")
        return
    failed = db.query("SELECT COUNT(*) FROM flyway_schema_history WHERE success=0") if current else "0"
    if int(failed):
        raise RuntimeError(f"V59 preflight blocked: {failed} failed Flyway history row(s); reconcile partial DDL before retry.")
    table_list = ",".join("'" + name + "'" for name in REQUIRED_PRE_V59_TABLES)
    present = set(filter(None, db.query(f"SELECT table_name FROM information_schema.tables WHERE table_schema=DATABASE() AND table_name IN ({table_list})").splitlines()))
    missing = sorted(set(REQUIRED_PRE_V59_TABLES) - present)
    blockers = [f"expected pre-V59 table(s) missing: {', '.join(missing)}"] if missing else []
    dropped = ("float_accounting_journal_lines", "float_accounting_journals", "float_top_up_verification_attempts",
               "payout_verification_records", "agent_operations", "agent_float_top_up_requests", "commission_accruals",
               "agent_float_transactions", "agent_floats", "commission_rules", "float_bank_statement_entries",
               "float_receiving_bank_accounts", "bingo_agents")
    fk_rows = db.query("SELECT kcu.table_name,kcu.column_name FROM information_schema.key_column_usage kcu JOIN information_schema.referential_constraints rc ON rc.constraint_schema=kcu.constraint_schema AND rc.table_name=kcu.table_name AND rc.constraint_name=kcu.constraint_name WHERE kcu.table_schema=DATABASE() AND kcu.referenced_table_name='users' AND kcu.referenced_column_name='id' AND rc.delete_rule NOT IN ('CASCADE','SET NULL') AND kcu.table_name<>'user_roles'")
    restrictive_references = 0
    for row in filter(None, fk_rows.splitlines()):
        table, column = row.split("\t")
        if table in dropped or table not in present:
            continue
        count = int(db.query(f"SELECT COUNT(*) FROM `{table}` child JOIN users u ON u.id=child.`{column}` WHERE EXISTS (SELECT 1 FROM user_roles r WHERE r.user_id=u.id AND r.role='AGENT') AND NOT EXISTS (SELECT 1 FROM user_roles r WHERE r.user_id=u.id AND r.role IN ('ADMIN','PLAYER','SUPPORT'))"))
        if count:
            restrictive_references += count
    multirole = int(db.query("SELECT COUNT(*) FROM (SELECT user_id FROM user_roles GROUP BY user_id HAVING SUM(role='AGENT')>0 AND SUM(role IN ('ADMIN','PLAYER','SUPPORT'))>0) x"))
    legacy_entitlements = int(db.query("SELECT COUNT(*) FROM bingo_prize_entitlements WHERE settlement_path='AGENT_CASH'"))
    legacy_room_prizes = 0
    legacy_session_prizes = 0
    for table, column in (("bingo_rooms", "configured_prizes_json"), ("bingo_sessions", "prizes_snapshot_json")):
        pattern = '"settlementPath"[[:space:]]*:[[:space:]]*"AGENT_CASH"'
        count = int(db.query(f"SELECT COUNT(*) FROM `{table}` WHERE `{column}` REGEXP '{pattern}'"))
        if table == "bingo_rooms":
            legacy_room_prizes = count
        else:
            legacy_session_prizes = count
    print("V59 preflight counts: "
          f"restrictive historical references={restrictive_references}, multi-role users={multirole}, "
          f"legacy AGENT_CASH entitlements={legacy_entitlements}, "
          f"room prize records={legacy_room_prizes}, session prize records={legacy_session_prizes}.")
    print("V59 callback preserves supported roles and disables referenced AGENT-only users while removing their AGENT role.")
    if legacy_entitlements:
        blockers.append("bingo_prize_entitlements contains AGENT_CASH settlement history with no safe wallet mapping")
    if legacy_room_prizes:
        blockers.append(f"bingo_rooms.configured_prizes_json contains {legacy_room_prizes} AGENT_CASH prize record(s) with no safe mapping")
    if legacy_session_prizes:
        blockers.append(f"bingo_sessions.prizes_snapshot_json contains {legacy_session_prizes} AGENT_CASH prize record(s) with no safe mapping")
    if blockers:
        raise RuntimeError("V59 preflight blocked migration: " + "; ".join(blockers))
    print("V59 pre-V59 references and legacy settlement values passed.")


def post_v59(db):
    current = schema_version(db)
    if current < 59:
        print(f"Post-V59 assertions skipped: schema is V{current} (< V59).")
        return
    checks = {
        "failed Flyway migrations": "SELECT COUNT(*) FROM flyway_schema_history WHERE success=0",
        "successful V59 history row": "SELECT COUNT(*)<>1 FROM flyway_schema_history WHERE version='59' AND success=1",
        "retired agent tables remain": "SELECT COUNT(*) FROM information_schema.tables WHERE table_schema=DATABASE() AND table_name IN ('bingo_agents','agent_float_transactions','agent_floats','commission_rules','float_receiving_bank_accounts','float_bank_statement_entries','agent_operations','agent_float_top_up_requests','float_top_up_verification_attempts','commission_accruals','float_accounting_journals','float_accounting_journal_lines','payout_verification_records')",
        "legacy AGENT_CASH entitlement remains": "SELECT COUNT(*) FROM bingo_prize_entitlements WHERE settlement_path='AGENT_CASH'",
        "legacy AGENT_CASH room prize remains": "SELECT COUNT(*) FROM bingo_rooms WHERE configured_prizes_json REGEXP '\\\"settlementPath\\\"[[:space:]]*:[[:space:]]*\\\"AGENT_CASH\\\"'",
        "legacy AGENT_CASH session prize remains": "SELECT COUNT(*) FROM bingo_sessions WHERE prizes_snapshot_json REGEXP '\\\"settlementPath\\\"[[:space:]]*:[[:space:]]*\\\"AGENT_CASH\\\"'",
        "retired AGENT role remains": "SELECT COUNT(*) FROM user_roles WHERE role='AGENT'",
        "missing users table": "SELECT COUNT(*)=0 FROM information_schema.tables WHERE table_schema=DATABASE() AND table_name='users'",
        "missing user_roles table": "SELECT COUNT(*)=0 FROM information_schema.tables WHERE table_schema=DATABASE() AND table_name='user_roles'",
        "missing prize entitlements": "SELECT COUNT(*)=0 FROM information_schema.tables WHERE table_schema=DATABASE() AND table_name='bingo_prize_entitlements'",
    }
    blockers = []
    for label, sql in checks.items():
        if int(db.query(sql)):
            blockers.append(label)
    if blockers:
        raise RuntimeError("Post-V59 schema assertions failed: " + ", ".join(blockers))
    print(f"Post-V59 assertions passed for schema V{current}.")


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("phase", choices=("pre-v59", "post-v59"))
    parser.add_argument("environment_file")
    parser.add_argument("--candidate-version", type=int, default=0)
    args = parser.parse_args()
    try:
        db = Database(parse_env(args.environment_file))
        if args.phase == "pre-v59":
            pre_v59(db, args.candidate_version)
        else:
            post_v59(db)
    except (OSError, ValueError, RuntimeError, subprocess.CalledProcessError) as error:
        print(str(error) or "MySQL deployment preflight failed.", file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
