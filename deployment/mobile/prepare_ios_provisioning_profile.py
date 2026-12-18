#!/usr/bin/env python3
"""Validate, install, and configure an App Store provisioning profile for CI."""

import argparse
from datetime import datetime, timezone
import plistlib
from pathlib import Path
import re
import subprocess


def validate_profile_metadata(
    profile: dict,
    bundle_id: str,
    expected_team_id: str,
) -> str:
    profile_uuid = profile.get("UUID")
    prefixes = profile.get("ApplicationIdentifierPrefix")
    team_ids = profile.get("TeamIdentifier")
    entitlements = profile.get("Entitlements")
    if not isinstance(profile_uuid, str) or not re.fullmatch(r"[A-Fa-f0-9-]{36}", profile_uuid):
        raise ValueError("Provisioning profile does not contain a valid UUID.")
    if not isinstance(prefixes, list) or not prefixes or not isinstance(prefixes[0], str):
        raise ValueError("Provisioning profile does not contain an application identifier prefix.")
    if not isinstance(team_ids, list) or not team_ids or not isinstance(team_ids[0], str):
        raise ValueError("Provisioning profile does not contain a team identifier.")
    if team_ids[0] != expected_team_id:
        raise ValueError(
            f"Provisioning profile belongs to team {team_ids[0]}, not {expected_team_id}."
        )
    if not isinstance(entitlements, dict):
        raise ValueError("Provisioning profile does not contain app entitlements.")
    application_identifier = entitlements.get("application-identifier")
    expected_application_identifier = f"{prefixes[0]}.{bundle_id}"
    if application_identifier != expected_application_identifier:
        raise ValueError(
            f"Provisioning profile does not match IOS_BUNDLE_ID {bundle_id}."
        )
    expiration = profile.get("ExpirationDate")
    if not isinstance(expiration, datetime):
        raise ValueError("Provisioning profile does not contain an expiration date.")
    if expiration.replace(tzinfo=timezone.utc) <= datetime.now(timezone.utc):
        raise ValueError("Provisioning profile has expired.")
    return profile_uuid


def prepare_profile(
    profile_path: Path,
    bundle_id: str,
    team_id: str,
    export_options_path: Path,
    home: Path,
) -> str:
    decoded = subprocess.run(
        ["security", "cms", "-D", "-i", str(profile_path)],
        check=True,
        capture_output=True,
    ).stdout
    try:
        profile = plistlib.loads(decoded)
    except plistlib.InvalidFileException as error:
        raise ValueError("Provisioning profile could not be decoded as a plist.") from error

    profile_uuid = validate_profile_metadata(profile, bundle_id, team_id)
    profile_content = profile_path.read_bytes()
    profile_directories = (
        home / "Library/Developer/Xcode/UserData/Provisioning Profiles",
        home / "Library/MobileDevice/Provisioning Profiles",
    )
    for directory in profile_directories:
        directory.mkdir(parents=True, exist_ok=True)
        (directory / f"{profile_uuid}.mobileprovision").write_bytes(profile_content)

    export_options = {
        "method": "app-store-connect",
        "provisioningProfiles": {bundle_id: profile_uuid},
        "signingCertificate": "Apple Distribution",
        "signingStyle": "manual",
        "teamID": team_id,
    }
    export_options_path.parent.mkdir(parents=True, exist_ok=True)
    with export_options_path.open("wb") as stream:
        plistlib.dump(export_options, stream)
    return profile_uuid


def validate_profile_file(
    profile_path: Path,
    bundle_id: str,
    team_id: str,
) -> str:
    """Validate a profile without installing it into the current user's Xcode state."""
    decoded = subprocess.run(
        ["security", "cms", "-D", "-i", str(profile_path)],
        check=True,
        capture_output=True,
    ).stdout
    try:
        profile = plistlib.loads(decoded)
    except plistlib.InvalidFileException as error:
        raise ValueError("Provisioning profile could not be decoded as a plist.") from error
    if profile.get("ProvisionsAllDevices") or profile.get("ProvisionedDevices"):
        raise ValueError("Provisioning profile must be an App Store distribution profile.")
    if profile.get("get-task-allow") or profile.get("Entitlements", {}).get("get-task-allow"):
        raise ValueError("Provisioning profile must not allow debugging.")
    return validate_profile_metadata(profile, bundle_id, team_id)


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--profile", required=True, type=Path)
    parser.add_argument("--bundle-id", required=True)
    parser.add_argument("--team-id", required=True)
    parser.add_argument("--export-options", required=True, type=Path)
    parser.add_argument("--home", type=Path, default=Path.home())
    parser.add_argument("--validate-only", action="store_true")
    args = parser.parse_args()
    try:
        if args.validate_only:
            profile_uuid = validate_profile_file(args.profile, args.bundle_id, args.team_id)
            export_options = {
                "method": "app-store-connect",
                "provisioningProfiles": {args.bundle_id: profile_uuid},
                "signingCertificate": "Apple Distribution",
                "signingStyle": "manual",
                "teamID": args.team_id,
            }
            args.export_options.parent.mkdir(parents=True, exist_ok=True)
            with args.export_options.open("wb") as stream:
                plistlib.dump(export_options, stream)
            print(profile_uuid)
        else:
            print(
                prepare_profile(
                    args.profile,
                    args.bundle_id,
                    args.team_id,
                    args.export_options,
                    args.home,
                )
            )
    except (OSError, ValueError, subprocess.CalledProcessError) as error:
        parser.error(str(error) if not isinstance(error, subprocess.CalledProcessError)
                     else "Could not decode the provisioning profile with security cms.")


if __name__ == "__main__":
    main()
