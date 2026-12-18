import importlib.util
from pathlib import Path
import contextlib
import io
from unittest.mock import patch
import unittest

CHECKS = Path(__file__).resolve().parents[1] / "flyway-deployment-checks.py"
spec = importlib.util.spec_from_file_location("flyway_deployment_checks", CHECKS)
checks = importlib.util.module_from_spec(spec)
spec.loader.exec_module(checks)


class FakeDatabase:
    def __init__(self, version, entitlement_count="0", restrictive_fk_rows="", restrictive_reference_count="0",
                 retired_agent_role_count="0"):
        self.version = str(version)
        self.entitlement_count = entitlement_count
        self.restrictive_fk_rows = restrictive_fk_rows
        self.restrictive_reference_count = restrictive_reference_count
        self.retired_agent_role_count = retired_agent_role_count
        self.calls = []
        self.multi_role_reads = 0

    def query(self, sql):
        self.calls.append(sql)
        if "information_schema.tables" in sql and "flyway_schema_history" in sql:
            return "1"
        if "MAX(CAST(version" in sql:
            return self.version
        if "success=0" in sql:
            return "0"
        if "SELECT COUNT(*) FROM user_roles WHERE role='AGENT'" in sql:
            return self.retired_agent_role_count
        if "information_schema.tables" in sql and "'bingo_rooms'" in sql:
            return "\n".join(checks.REQUIRED_PRE_V59_TABLES)
        if "information_schema.key_column_usage" in sql:
            return self.restrictive_fk_rows
        if "JOIN users u ON u.id=child." in sql:
            return self.restrictive_reference_count
        if "SELECT COUNT(*) FROM (SELECT user_id" in sql:
            self.multi_role_reads += 1
            return "2" if self.version == "58" and self.multi_role_reads == 1 else "0"
        if "settlement_path='AGENT_CASH'" in sql:
            return self.entitlement_count
        if "REGEXP" in sql:
            return "0"
        return "0"


class FlywayDeploymentChecksTest(unittest.TestCase):
    def test_deployment_runs_preflight_before_replacement_and_postflight_after_health(self):
        deploy = (Path(__file__).resolve().parents[1] / "deploy-backend.sh").read_text()
        preflight = deploy.index(" pre-v59 \"$incoming/backend.env\"")
        replace_service = deploy.index("previous_backend_healthy=false")
        postflight = deploy.index(' post-v59 "$app_root/.env"')
        health = deploy.index("if curl -fsS --max-time 3")
        self.assertLess(preflight, replace_service)
        self.assertLess(health, postflight)

    def test_pre_v59_runs_only_for_upgrade_that_reaches_v59(self):
        old_schema = FakeDatabase(58)
        checks.pre_v59(old_schema, 62)
        self.assertTrue(any("settlement_path='AGENT_CASH'" in sql for sql in old_schema.calls))

        already_upgraded = FakeDatabase(59)
        checks.pre_v59(already_upgraded, 62)
        self.assertFalse(any("settlement_path='AGENT_CASH'" in sql for sql in already_upgraded.calls))

    def test_existing_agent_roles_require_cleanup_migration_before_service_replacement(self):
        db = FakeDatabase(65, retired_agent_role_count="2")
        with self.assertRaisesRegex(RuntimeError, "candidate must include Flyway V67"):
            checks.pre_v59(db, 66)
        self.assertTrue(any("user_roles WHERE role='AGENT'" in sql for sql in db.calls))

    def test_existing_agent_roles_are_allowed_when_candidate_includes_cleanup(self):
        db = FakeDatabase(65, retired_agent_role_count="1")
        output = io.StringIO()
        with contextlib.redirect_stdout(output):
            checks.pre_v59(db, 67)
        self.assertIn("candidate includes V67 cleanup", output.getvalue())

    def test_legacy_financial_value_blocks_v59_with_diagnostic(self):
        db = FakeDatabase(58, entitlement_count="1")
        with self.assertRaisesRegex(RuntimeError, "no safe wallet mapping"):
            checks.pre_v59(db, 59)

    def test_restrictive_agent_user_history_is_reported_for_callback_preservation(self):
        db = FakeDatabase(58, restrictive_fk_rows="bingo_prize_entitlements\tclaimant_id",
                          restrictive_reference_count="1")
        output = io.StringIO()
        with contextlib.redirect_stdout(output):
            checks.pre_v59(db, 59)
        self.assertIn("restrictive historical references=1", output.getvalue())
        self.assertIn("disables referenced AGENT-only users", output.getvalue())

    def test_command_runner_exits_nonzero_on_blocker(self):
        db = FakeDatabase(58, entitlement_count="1")
        stderr = io.StringIO()
        with patch.object(checks, "parse_env", return_value={}), patch.object(
            checks, "Database", return_value=db
        ), patch.object(
            checks.sys, "argv", [str(CHECKS), "pre-v59", "unused.env", "--candidate-version", "59"]
        ), contextlib.redirect_stderr(stderr):
            self.assertEqual(checks.main(), 1)
        self.assertIn("V59 preflight blocked", stderr.getvalue())

    def test_post_v59_assertions_skip_ineligible_schema(self):
        db = FakeDatabase(58)
        checks.post_v59(db)
        self.assertEqual(len(db.calls), 2)

    def test_post_v59_assertions_run_for_eligible_schema(self):
        db = FakeDatabase(59)
        checks.post_v59(db)
        self.assertGreater(len(db.calls), 2)
        self.assertTrue(any("payout_verification_records" in sql for sql in db.calls))
        self.assertTrue(any("user_roles WHERE role='AGENT'" in sql for sql in db.calls))

    def test_post_v59_assertions_reject_residual_agent_roles(self):
        db = FakeDatabase(67, retired_agent_role_count="1")
        with self.assertRaisesRegex(RuntimeError, "retired AGENT role remains"):
            checks.post_v59(db)


if __name__ == "__main__":
    unittest.main()
