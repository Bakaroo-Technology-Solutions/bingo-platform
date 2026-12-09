import tempfile
import unittest
from pathlib import Path

from configure_ios_bundle_id import (
    PRODUCTION_BUNDLE_ID,
    TEST_BUNDLE_ID,
    configure_bundle_id,
)


def project_content(bundle_id):
    return "\n".join(
        [
            f"PRODUCT_BUNDLE_IDENTIFIER = {bundle_id};",
            f"PRODUCT_BUNDLE_IDENTIFIER = {bundle_id};",
            f"PRODUCT_BUNDLE_IDENTIFIER = {bundle_id};",
            f"PRODUCT_BUNDLE_IDENTIFIER = {bundle_id}.RunnerTests;",
            f"PRODUCT_BUNDLE_IDENTIFIER = {bundle_id}.RunnerTests;",
            f"PRODUCT_BUNDLE_IDENTIFIER = {bundle_id}.RunnerTests;",
        ]
    ) + "\n"


class ConfigureIosBundleIdTest(unittest.TestCase):
    def test_selects_test_id_for_app_and_runner_tests_targets(self):
        with tempfile.TemporaryDirectory() as directory:
            project = Path(directory) / "project.pbxproj"
            project.write_text(project_content(PRODUCTION_BUNDLE_ID), encoding="utf-8")

            configure_bundle_id(project, TEST_BUNDLE_ID)

            content = project.read_text(encoding="utf-8")
            self.assertEqual(content.count(f"PRODUCT_BUNDLE_IDENTIFIER = {TEST_BUNDLE_ID};"), 3)
            self.assertEqual(
                content.count(f"PRODUCT_BUNDLE_IDENTIFIER = {TEST_BUNDLE_ID}.RunnerTests;"),
                3,
            )

    def test_configures_all_checked_in_runner_build_configurations(self):
        source = (
            Path(__file__).resolve().parents[2]
            / "bingo-player/ios/Runner.xcodeproj/project.pbxproj"
        )
        with tempfile.TemporaryDirectory() as directory:
            project = Path(directory) / "project.pbxproj"
            project.write_text(source.read_text(encoding="utf-8"), encoding="utf-8")

            configure_bundle_id(project, TEST_BUNDLE_ID)

            content = project.read_text(encoding="utf-8")
            self.assertEqual(content.count(f"PRODUCT_BUNDLE_IDENTIFIER = {TEST_BUNDLE_ID};"), 3)
            self.assertEqual(
                content.count(f"PRODUCT_BUNDLE_IDENTIFIER = {TEST_BUNDLE_ID}.RunnerTests;"),
                3,
            )

    def test_configures_manual_distribution_signing_for_all_runner_configs(self):
        source = (
            Path(__file__).resolve().parents[2]
            / "bingo-player/ios/Runner.xcodeproj/project.pbxproj"
        )
        profile_uuid = "123e4567-e89b-12d3-a456-426614174000"
        with tempfile.TemporaryDirectory() as directory:
            project = Path(directory) / "project.pbxproj"
            project.write_text(source.read_text(encoding="utf-8"), encoding="utf-8")

            configure_bundle_id(project, TEST_BUNDLE_ID, profile_uuid)

            content = project.read_text(encoding="utf-8")
            self.assertEqual(content.count("CODE_SIGN_STYLE = Manual;"), 3)
            self.assertEqual(
                content.count(
                    '"CODE_SIGN_IDENTITY[sdk=iphoneos*]" = "Apple Distribution";'
                ),
                3,
            )
            self.assertEqual(
                content.count(f"PROVISIONING_PROFILE_SPECIFIER = {profile_uuid};"),
                3,
            )

    def test_switches_back_to_production_id(self):
        with tempfile.TemporaryDirectory() as directory:
            project = Path(directory) / "project.pbxproj"
            project.write_text(project_content(TEST_BUNDLE_ID), encoding="utf-8")

            configure_bundle_id(project, PRODUCTION_BUNDLE_ID)

            self.assertEqual(
                project.read_text(encoding="utf-8"),
                project_content(PRODUCTION_BUNDLE_ID),
            )

    def test_rejects_unregistered_id_without_changing_project(self):
        with tempfile.TemporaryDirectory() as directory:
            project = Path(directory) / "project.pbxproj"
            content = project_content(PRODUCTION_BUNDLE_ID)
            project.write_text(content, encoding="utf-8")

            with self.assertRaisesRegex(ValueError, "configured test or production"):
                configure_bundle_id(project, "com.example.bingo")

            self.assertEqual(project.read_text(encoding="utf-8"), content)

    def test_rejects_unexpected_project_layout(self):
        with tempfile.TemporaryDirectory() as directory:
            project = Path(directory) / "project.pbxproj"
            project.write_text(project_content(PRODUCTION_BUNDLE_ID).replace(
                f"PRODUCT_BUNDLE_IDENTIFIER = {PRODUCTION_BUNDLE_ID};", "", 1
            ), encoding="utf-8")

            with self.assertRaisesRegex(ValueError, "expected app and RunnerTests"):
                configure_bundle_id(project, TEST_BUNDLE_ID)


if __name__ == "__main__":
    unittest.main()
