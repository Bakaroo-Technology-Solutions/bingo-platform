import importlib.util
from pathlib import Path
import tempfile
import unittest


SCRIPT = Path(__file__).resolve().parents[1] / "provision-production-database.py"
spec = importlib.util.spec_from_file_location("provision_production_database", SCRIPT)
provision = importlib.util.module_from_spec(spec)
spec.loader.exec_module(provision)


class ProductionDatabaseProvisioningTest(unittest.TestCase):
    def test_reads_colon_delimited_resources_without_losing_url_colons(self):
        with tempfile.TemporaryDirectory() as directory:
            path = Path(directory) / "resources.txt"
            path.write_text(
                "EC2: test-host\n"
                "ssh key user name: ubuntu\n"
                "db url: jdbc:mysql://db.example.invalid\n"
                "db port: 3306\n"
                "db username: dbuser\n"
                "db password: not-a-real-secret\n",
                encoding="utf-8",
            )
            settings = provision.load_resources(path)

        self.assertEqual(provision.database_host(settings), "db.example.invalid")
        self.assertEqual(provision.ssh_target(settings), "ubuntu@test-host")

    def test_mysql_defaults_escape_values_and_require_tls_identity_verification(self):
        settings = {
            "db url": "db.example.invalid",
            "db port": "3306",
            "db username": 'db"user',
            "db password": r'p\\ass"word',
        }

        defaults = provision.mysql_defaults(settings)

        self.assertIn('user="db\\"user"', defaults)
        self.assertIn('password="p\\\\\\\\ass\\"word"', defaults)
        self.assertIn("ssl-mode=VERIFY_IDENTITY", defaults)
        self.assertIn(provision.RDS_CA_BUNDLE, defaults)
        self.assertNotIn("database=", defaults)

    def test_provisioning_is_idempotent_and_never_drops_data(self):
        self.assertIn("CREATE DATABASE IF NOT EXISTS `bingo`", provision.PROVISION_SQL)
        self.assertIn("GRANT ALL PRIVILEGES ON `bingo`.* TO CURRENT_USER", provision.PROVISION_SQL)
        self.assertNotIn("DROP DATABASE", provision.PROVISION_SQL.upper())

    def test_verifies_privilege_is_scoped_to_the_bingo_database(self):
        grants = "GRANT ALL PRIVILEGES ON `bingo`.* TO `app`@`%`"
        global_grant = "GRANT ALL PRIVILEGES ON *.* TO `app`@`%`"

        self.assertTrue(provision.has_required_grant(grants))
        self.assertFalse(provision.has_required_grant(global_grant))


if __name__ == "__main__":
    unittest.main()
