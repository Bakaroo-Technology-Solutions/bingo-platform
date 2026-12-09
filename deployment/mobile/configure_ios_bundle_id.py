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
BUILD_SETTINGS_PATTERN = re.compile(r"(?m)^(?P<indent>[ \t]*)buildSettings = \{\n")


def _set_build_setting(settings: str, setting_name: str, value: str, indent: str) -> str:
    pattern = re.compile(
        rf"(?m)^(?P<indent>[ \t]*){re.escape(setting_name)} = [^\n]*$"
    )
    matches = list(pattern.finditer(settings))
    if len(matches) > 1:
        raise ValueError(f"Runner build configuration has duplicate {setting_name} settings.")
    if matches:
        match = matches[0]
        replacement = f"{match.group('indent')}{setting_name} = {value};"
        return settings[:match.start()] + replacement + settings[match.end():]
    return f"{indent}{setting_name} = {value};\n{settings}"


def _configure_manual_signing(content: str, profile_uuid: str) -> str:
    if not re.fullmatch(r"[A-Fa-f0-9-]{36}", profile_uuid):
        raise ValueError("Provisioning profile UUID is invalid.")

    app_settings = [
        match for match in BUNDLE_IDENTIFIER_PATTERN.finditer(content)
        if match.group("test_suffix") is None
    ]
    for bundle_match in reversed(app_settings):
        preceding_settings = list(BUILD_SETTINGS_PATTERN.finditer(content, 0, bundle_match.start()))
        if not preceding_settings:
            raise ValueError("Runner build settings could not be located.")
        settings_match = preceding_settings[-1]
        closing = content.find(
            f"\n{settings_match.group('indent')}}};",
            bundle_match.end(),
        )
        if closing < 0:
            raise ValueError("Runner build settings block is incomplete.")

        property_indent = f"{settings_match.group('indent')}\t"
        settings = content[settings_match.end():closing]
        for setting_name, value in (
            ("CODE_SIGN_STYLE", "Manual"),
            ('"CODE_SIGN_IDENTITY[sdk=iphoneos*]"', '"Apple Distribution"'),
            ("PROVISIONING_PROFILE_SPECIFIER", profile_uuid),
        ):
            settings = _set_build_setting(settings, setting_name, value, property_indent)
        content = content[:settings_match.end()] + settings + content[closing:]
    return content


def configure_bundle_id(
    project_path: Path,
    bundle_id: str,
    provisioning_profile_uuid: str | None = None,
) -> None:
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
    if provisioning_profile_uuid is not None:
        updated = _configure_manual_signing(updated, provisioning_profile_uuid)
    if updated != content:
        project_path.write_text(updated, encoding="utf-8")


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("bundle_id")
    parser.add_argument("--provisioning-profile-uuid")
    args = parser.parse_args()
    project_path = (
        Path(__file__).resolve().parents[2]
        / "bingo-player/ios/Runner.xcodeproj/project.pbxproj"
    )
    try:
        configure_bundle_id(
            project_path,
            args.bundle_id,
            args.provisioning_profile_uuid,
        )
    except (OSError, ValueError) as error:
        parser.error(str(error))


if __name__ == "__main__":
    main()
