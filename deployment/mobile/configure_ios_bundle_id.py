#!/usr/bin/env python3
"""Set the Player Xcode bundle identifier for the selected store environment."""

import argparse
from pathlib import Path
import re


PRODUCTION_BUNDLE_ID = "com.bakaroo.bingo.bingoApp"
TEST_BUNDLE_ID = "test.com.bakaroo.bingo.bingoApp"
SUPPORTED_BUNDLE_IDS = (PRODUCTION_BUNDLE_ID, TEST_BUNDLE_ID)
EXPECTED_APP_TARGET_SETTINGS = 3
EXPECTED_TEST_TARGET_SETTINGS = 3

BUNDLE_IDENTIFIER_PATTERN = re.compile(
    r"(?m)^(?P<prefix>[ \t]*PRODUCT_BUNDLE_IDENTIFIER = )"
    r"(?P<bundle_id>test\.com\.bakaroo\.bingo\.bingoApp|com\.bakaroo\.bingo\.bingoApp)"
    r"(?P<test_suffix>\.RunnerTests)?;$"
)


def configure_bundle_id(project_path: Path, bundle_id: str) -> None:
    if bundle_id not in SUPPORTED_BUNDLE_IDS:
        raise ValueError("Bundle ID must be the configured test or production Player ID.")

    content = project_path.read_text(encoding="utf-8")
    matches = list(BUNDLE_IDENTIFIER_PATTERN.finditer(content))
    app_settings = [match for match in matches if match.group("test_suffix") is None]
    test_settings = [match for match in matches if match.group("test_suffix") is not None]
    existing_ids = {match.group("bundle_id") for match in matches}
    if (
        len(app_settings) != EXPECTED_APP_TARGET_SETTINGS
        or len(test_settings) != EXPECTED_TEST_TARGET_SETTINGS
        or len(existing_ids) != 1
    ):
        raise ValueError(
            "Runner project bundle ID settings did not match the expected app and RunnerTests targets."
        )

    current_bundle_id = existing_ids.pop()
    if current_bundle_id not in SUPPORTED_BUNDLE_IDS:
        raise ValueError("Runner project contains an unsupported Player bundle ID.")

    updated = BUNDLE_IDENTIFIER_PATTERN.sub(
        lambda match: (
            f"{match.group('prefix')}{bundle_id}"
            f"{match.group('test_suffix') or ''};"
        ),
        content,
    )
    if updated != content:
        project_path.write_text(updated, encoding="utf-8")


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("bundle_id")
    args = parser.parse_args()
    project_path = (
        Path(__file__).resolve().parents[2]
        / "bingo-player/ios/Runner.xcodeproj/project.pbxproj"
    )
    try:
        configure_bundle_id(project_path, args.bundle_id)
    except (OSError, ValueError) as error:
        parser.error(str(error))


if __name__ == "__main__":
    main()
