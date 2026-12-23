import json
import os
import tempfile
import unittest
from unittest import mock
from pathlib import Path
from types import SimpleNamespace

from release_provenance import (
    normalize_api_base_url,
    next_build_number,
    read_app_version,
    read_build_number,
    validate_source_run,
    verify_manifest,
    write_manifest,
)


class ReleaseProvenanceTest(unittest.TestCase):
    def test_build_number_is_read_from_flutter_version(self):
        with tempfile.TemporaryDirectory() as directory:
            pubspec = Path(directory) / "pubspec.yaml"
            pubspec.write_text("version: 0.1.2+24\n", encoding="utf-8")
            self.assertEqual(read_build_number(pubspec), "24")
            self.assertEqual(read_app_version(pubspec), "0.1.2")
            self.assertEqual(next_build_number(pubspec, "100", "3"), "103")
            with self.assertRaisesRegex(ValueError, "at least the pubspec build number"):
                next_build_number(pubspec, "23", "1")
            with self.assertRaisesRegex(ValueError, "supported maximum"):
                next_build_number(pubspec, "2100000000", "1")

    def test_api_base_url_must_use_https(self):
        self.assertEqual(
            normalize_api_base_url("https://api.test.bingo.bakaroo.com/"),
            "https://api.test.bingo.bakaroo.com",
        )
        for value in (
            "http://api.bingo.bakaroo.com",
            "http://api.test.bingo.bakaroo.com",
            "http://api.test.bingo.bakaroo.com:8080",
            "http://api.test.bingo.bakaroo.com/v1",
            "https://api.test.bingo.bakaroo.com?debug=true",
            "http://api.test.bakaroo.com",
        ):
            with self.subTest(value=value), self.assertRaises(ValueError):
                normalize_api_base_url(value)

    def test_write_manifest_records_build_and_source_identity(self):
        args = SimpleNamespace(
            build_number="24",
            app_version="0.1.2",
            application_id="com.bakaroo.bingo_app",
            api_base_url="https://api.bingo.bakaroo.com",
            platform="android",
        )
        environment = {
            "GITHUB_RUN_ID": "12345",
            "GITHUB_REF_NAME": "release",
            "GITHUB_WORKFLOW_REF": (
                "Bakaroo-Technology-Solutions/bingo-platform/.github/workflows/"
                "bingo-player-android-internal-testing.yml@refs/heads/release"
            ),
            "GITHUB_SHA": "abcdef",
        }
        with tempfile.TemporaryDirectory() as directory:
            args.output = str(Path(directory) / "provenance.json")
            with mock.patch.dict(os.environ, environment, clear=False):
                write_manifest(args)
            manifest = json.loads(Path(args.output).read_text(encoding="utf-8"))
        self.assertEqual(manifest["api_base_url"], "https://api.bingo.bakaroo.com")
        self.assertEqual(manifest["source_run_id"], "12345")
        self.assertEqual(manifest["source_commit"], "abcdef")

    def test_provenance_accepts_only_matching_production_build(self):
        manifest = {
            "schema_version": 1,
            "platform": "android",
            "build_number": "24",
            "app_version": "0.1.2",
            "application_id": "com.bakaroo.bingo_app",
            "api_base_url": "https://api.bingo.bakaroo.com",
            "source_run_id": "12345",
            "source_branch": "release",
            "source_workflow_ref": (
                "Bakaroo-Technology-Solutions/bingo-platform/.github/workflows/"
                "bingo-player-android-internal-testing.yml@refs/heads/release"
            ),
            "source_commit": "abcdef",
        }
        run = {
            "id": 12345,
            "path": ".github/workflows/bingo-player-android-internal-testing.yml",
            "event": "push",
            "status": "completed",
            "conclusion": "success",
            "head_branch": "release",
            "head_sha": "abcdef",
        }
        with tempfile.TemporaryDirectory() as directory:
            manifest_path = Path(directory) / "provenance.json"
            manifest_path.write_text(json.dumps(manifest), encoding="utf-8")

            class Args:
                pass

            args = Args()
            args.manifest = manifest_path
            args.platform = "android"
            args.build_number = "24"
            args.app_version = "0.1.2"
            args.application_id = "com.bakaroo.bingo_app"
            args.source_run_id = "12345"
            args.source_workflow_path = ".github/workflows/bingo-player-android-internal-testing.yml"
            args.source_branch = "release"

            with mock.patch(
                "release_provenance._get_source_run", return_value=run
            ):
                verify_manifest(args)

            manifest["api_base_url"] = "http://api.test.bingo.bakaroo.com"
            manifest_path.write_text(json.dumps(manifest), encoding="utf-8")
            with self.assertRaisesRegex(ValueError, "HTTPS"):
                with mock.patch(
                    "release_provenance._get_source_run", return_value=run
                ):
                    verify_manifest(args)

    def test_source_run_must_be_successful_and_from_release_branch(self):
        run = {
            "id": 123,
            "path": ".github/workflows/bingo-player-ios-testflight.yml",
            "event": "workflow_dispatch",
            "status": "completed",
            "conclusion": "success",
            "head_branch": "develop",
        }
        with self.assertRaisesRegex(ValueError, "release branch"):
            validate_source_run(
                run,
                "123",
                ".github/workflows/bingo-player-ios-testflight.yml",
                "release",
            )

    def test_source_run_accepts_push_and_manual_dispatch_only(self):
        run = {
            "id": 123,
            "path": ".github/workflows/bingo-player-ios-testflight.yml",
            "status": "completed",
            "conclusion": "success",
            "head_branch": "release",
        }
        for event in ("push", "workflow_dispatch"):
            with self.subTest(event=event):
                validate_source_run(
                    {**run, "event": event},
                    "123",
                    ".github/workflows/bingo-player-ios-testflight.yml",
                    "release",
                )
        with self.assertRaisesRegex(ValueError, "branch push or manually dispatched"):
            validate_source_run(
                {**run, "event": "pull_request"},
                "123",
                ".github/workflows/bingo-player-ios-testflight.yml",
                "release",
            )

    def test_in_progress_source_run_requires_explicit_permission(self):
        run = {
            "id": 123,
            "path": ".github/workflows/bingo-player-android-internal-testing.yml",
            "event": "push",
            "status": "in_progress",
            "conclusion": None,
            "head_branch": "release",
        }
        with self.assertRaisesRegex(ValueError, "completed successfully"):
            validate_source_run(
                run,
                "123",
                ".github/workflows/bingo-player-android-internal-testing.yml",
                "release",
            )
        validate_source_run(
            run,
            "123",
            ".github/workflows/bingo-player-android-internal-testing.yml",
            "release",
            allow_in_progress=True,
        )


if __name__ == "__main__":
    unittest.main()
