import importlib.util
from pathlib import Path
import tempfile
import unittest


SCRIPT = Path(__file__).resolve().parents[1] / "provision-production-database.py"
spec = importlib.util.spec_from_file_location("provision_production_database", SCRIPT)
provision = importlib.util.module_from_spec(spec)
spec.loader.exec_module(provision)


def valid_settings():
    return {
        "ec2": "test-host",
        "ssh key user name": "ubuntu",
        "db url": "jdbc:mysql://prod-db.example.invalid:3306/bingo",
        "db port": "3306",
        "db username": "bingo_app",
        "db password": "app-password",
        "db bootstrap username": "bingo_admin",
        "db bootstrap password": "bootstrap-password",
        "db app account host": "%",
        "production db host": "prod-db.example.invalid",
        "production db port": "3306",
        "production db app username": "bingo_app",
        "production db app account host": "%",
    }


class ProductionDatabaseProvisioningTest(unittest.TestCase):
    def test_reads_colon_delimited_resources_without_losing_url_colons(self):
        settings = valid_settings()
        with tempfile.TemporaryDirectory() as directory:
            path = Path(directory) / "resources.txt"
            path.write_text(
                "\n".join(f"{key}: {value}" for key, value in settings.items()),
                encoding="utf-8",
            )
            loaded = provision.load_resources(path)

        self.assertEqual(provision.database_host(loaded), "prod-db.example.invalid")
        self.assertEqual(provision.ssh_target(loaded), "ubuntu@test-host")
        provision.validate_production_target(loaded)

    def test_mysql_defaults_escape_values_and_require_tls_identity_verification(self):
        settings = valid_settings()
        settings["db username"] = 'db"user'
        settings["db password"] = r'p\\ass"word'

        defaults = provision.mysql_defaults(settings)

        self.assertIn('user="db\\"user"', defaults)
        self.assertIn('password="p\\\\\\\\ass\\"word"', defaults)
        self.assertIn("ssl-mode=VERIFY_IDENTITY", defaults)
        self.assertIn(provision.RDS_CA_BUNDLE, defaults)
        self.assertNotIn("database=", defaults)

    def test_bootstrap_connection_uses_a_distinct_account(self):
        defaults = provision.mysql_defaults(valid_settings(), account="bootstrap")

        self.assertIn('user="bingo_admin"', defaults)
        self.assertIn('password="bootstrap-password"', defaults)
        self.assertNotIn('password="app-password"', defaults)

    def test_mysql_client_ignores_user_defaults_and_login_path_files(self):
        self.assertIn('mysql --defaults-file="$config_file"', provision.REMOTE_TEMPLATE)
        self.assertIn('--no-login-paths', provision.REMOTE_TEMPLATE)
        self.assertNotIn("--defaults-extra-file", provision.REMOTE_TEMPLATE)

    def test_production_target_requires_expected_schema_host_port_and_account(self):
        provision.validate_production_target(valid_settings())
        mutations = (
            ("db url", "jdbc:mysql://prod-db.example.invalid:3306/bingotest"),
            ("db url", "jdbc:mysql://test-db.example.invalid:3306/bingo"),
            ("db url", "jdbc:mysql://prod-db.example.invalid:3307/bingo"),
            ("db port", "3307"),
            ("db username", "test_app"),
            ("db app account host", "10.0.0.1"),
        )
        for key, value in mutations:
            with self.subTest(key=key, value=value):
                settings = valid_settings()
                settings[key] = value
                with self.assertRaises(ValueError):
                    provision.validate_production_target(settings)

    def test_explicit_ssh_username_and_host_are_both_validated(self):
        settings = valid_settings()
        settings["ec2"] = "root@test-host"
        with self.assertRaisesRegex(ValueError, "does not match"):
            provision.ssh_target(settings)

        settings["ssh key user name"] = "--bad"
        settings["ec2"] = "--bad@test-host"
        with self.assertRaisesRegex(ValueError, "username is invalid"):
            provision.ssh_target(settings)

        settings["ssh key user name"] = "ubuntu"
        settings["ec2"] = "ubuntu@host;touch-file"
        with self.assertRaisesRegex(ValueError, "EC2 host is invalid"):
            provision.ssh_target(settings)

    def test_provisioning_is_idempotent_and_grants_only_the_explicit_app_account(self):
        sql = provision.provisioning_sql("bingo_app", "%")

        self.assertIn("CREATE DATABASE IF NOT EXISTS `bingo`", sql)
        self.assertIn("GRANT ALL PRIVILEGES ON `bingo`.* TO 'bingo_app'@'%'", sql)
        self.assertIn("SHOW GRANTS FOR 'bingo_app'@'%'", sql)
        self.assertNotIn("CURRENT_USER", sql)
        self.assertNotIn("DROP DATABASE", sql.upper())

    def test_readiness_uses_explicit_grantee_and_does_not_claim_hidden_schema_is_absent(self):
        sql = provision.readiness_sql("bingo_app", "%")

        self.assertIn(provision.EXISTS_SQL, sql)
        self.assertIn("SHOW GRANTS FOR 'bingo_app'@'%'", sql)
        self.assertNotIn("CURRENT_USER", sql)

    def test_verifies_privilege_is_scoped_to_the_bingo_database_and_app_account(self):
        grants = "GRANT ALL PRIVILEGES ON `bingo`.* TO `bingo_app`@`%`"
        global_grant = "GRANT ALL PRIVILEGES ON *.* TO `bingo_app`@`%`"
        other_account = "GRANT ALL PRIVILEGES ON `bingo`.* TO `other_app`@`%`"

        self.assertTrue(provision.has_required_grant(grants, "bingo_app", "%"))
        self.assertFalse(provision.has_required_grant(global_grant, "bingo_app", "%"))
        self.assertFalse(provision.has_required_grant(other_account, "bingo_app", "%"))


if __name__ == "__main__":
    unittest.main()
