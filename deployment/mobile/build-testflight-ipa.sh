#!/usr/bin/env bash
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
TEAM_ID="5YW3888543"

usage() {
  cat <<'USAGE'
Usage: build-testflight-ipa.sh <qa|prod> [--certificate path.p12] [--profile path.mobileprovision] [--output path.ipa]

Builds and signs a TestFlight IPA locally. It does not upload or publish it.
Signing assets can also be supplied through IOS_DISTRIBUTION_CERTIFICATE,
IOS_PROVISIONING_PROFILE, and IOS_DISTRIBUTION_CERTIFICATE_PASSWORD.
The password is prompted for if not supplied through the environment.

QA uses test.com.bakaroo.bingo.bingoApp and the test App Store profile.
Prod uses com.bakaroo.bingo.bingoApp and the production App Store profile.
USAGE
}

if [[ "${1:-}" == "-h" || "${1:-}" == "--help" || $# -lt 1 ]]; then
  usage
  [[ $# -ge 1 ]] && exit 0
  exit 64
fi
ENVIRONMENT="$1"
shift
case "$ENVIRONMENT" in
  qa)
    BUNDLE_ID="test.com.bakaroo.bingo.bingoApp"
    API_BASE_URL="https://api.test.bingo.bakaroo.com"
    DEFAULT_PROFILE="/Users/samuel/Projects2/Keys/TEST_Bakaroo_Bingo_App.mobileprovision"
    DEFAULT_CERTIFICATE="/Users/samuel/Projects2/Keys/bakaroo-ios-distribution-key.p12"
    ;;
  prod)
    BUNDLE_ID="com.bakaroo.bingo.bingoApp"
    API_BASE_URL="https://api.bingo.bakaroo.com"
    DEFAULT_PROFILE="/Users/samuel/Projects2/Keys/PROD_Bingo_Player_App.mobileprovision"
    DEFAULT_CERTIFICATE="/Users/samuel/Projects2/Keys/bakaroo-ios-distribution-key.p12"
    ;;
  *) echo 'Environment must be qa or prod.' >&2; usage >&2; exit 64 ;;
esac

CERTIFICATE="${IOS_DISTRIBUTION_CERTIFICATE:-$DEFAULT_CERTIFICATE}"
PROFILE="${IOS_PROVISIONING_PROFILE:-$DEFAULT_PROFILE}"
OUTPUT=""
while (($#)); do
  case "$1" in
    --certificate) (($# >= 2)) || { usage >&2; exit 64; }; CERTIFICATE="$2"; shift 2 ;;
    --profile) (($# >= 2)) || { usage >&2; exit 64; }; PROFILE="$2"; shift 2 ;;
    --output) (($# >= 2)) || { usage >&2; exit 64; }; OUTPUT="$2"; shift 2 ;;
    *) echo "Unknown argument: $1" >&2; usage >&2; exit 64 ;;
  esac
done

[[ "$(uname -s)" == Darwin ]] || { echo 'This script requires macOS with Xcode installed.' >&2; exit 1; }
for command in flutter xcodebuild security python3; do
  command -v "$command" >/dev/null || { echo "Required command not found: $command" >&2; exit 1; }
done
[[ -s "$CERTIFICATE" ]] || { echo "Signing certificate not found: $CERTIFICATE" >&2; exit 1; }
[[ -s "$PROFILE" ]] || { echo "Provisioning profile not found: $PROFILE" >&2; exit 1; }

if [[ -z "${IOS_DISTRIBUTION_CERTIFICATE_PASSWORD:-}" ]]; then
  printf 'Password for %s: ' "$CERTIFICATE" >&2
  IFS= read -r -s IOS_DISTRIBUTION_CERTIFICATE_PASSWORD
  printf '\n' >&2
fi
[[ -n "$IOS_DISTRIBUTION_CERTIFICATE_PASSWORD" ]] || { echo 'Certificate password is required.' >&2; exit 1; }

ARTIFACTS="$ROOT/deployment/mobile/artifacts"
mkdir -p "$ARTIFACTS"
TEMP_DIR="$(mktemp -d "${TMPDIR:-/tmp}/bingo-ios-${ENVIRONMENT}.XXXXXX")"
KEYCHAIN_PATH="$TEMP_DIR/build.keychain-db"
PROFILE_UUID=""
ORIGINAL_DEFAULT_KEYCHAIN="$(security default-keychain -d user | sed 's/^ *//; s/"//g')"
cleanup() {
  if [[ -n "$ORIGINAL_DEFAULT_KEYCHAIN" ]]; then
    security default-keychain -s "$ORIGINAL_DEFAULT_KEYCHAIN" >/dev/null 2>&1 || true
  fi
  security delete-keychain "$KEYCHAIN_PATH" >/dev/null 2>&1 || true
  rm -rf "$TEMP_DIR"
}
trap cleanup EXIT

PROFILE_UUID="$(python3 "$ROOT/deployment/mobile/prepare_ios_provisioning_profile.py" \
  --validate-only --profile "$PROFILE" --bundle-id "$BUNDLE_ID" --team-id "$TEAM_ID" \
  --export-options "$TEMP_DIR/ExportOptions.plist")"

KEYCHAIN_PASSWORD="$(python3 -c 'import secrets; print(secrets.token_urlsafe(32))')"
security create-keychain -p "$KEYCHAIN_PASSWORD" "$KEYCHAIN_PATH"
security default-keychain -s "$KEYCHAIN_PATH"
security unlock-keychain -p "$KEYCHAIN_PASSWORD" "$KEYCHAIN_PATH"
security set-keychain-settings -lut 21600 "$KEYCHAIN_PATH"
security import "$CERTIFICATE" -k "$KEYCHAIN_PATH" -P "$IOS_DISTRIBUTION_CERTIFICATE_PASSWORD" -T /usr/bin/codesign -T /usr/bin/security
security set-key-partition-list -S apple-tool:,apple:,codesign: -s -k "$KEYCHAIN_PASSWORD" "$KEYCHAIN_PATH"

if [[ -z "$OUTPUT" ]]; then
  OUTPUT="$ARTIFACTS/bingo-player-ios-${ENVIRONMENT}.ipa"
fi
mkdir -p "$(dirname "$OUTPUT")"

cd "$ROOT/bingo-player"
flutter pub get
flutter gen-l10n
APP_VERSION="$(python3 "$ROOT/deployment/mobile/release_provenance.py" app-version --pubspec pubspec.yaml)"
CURRENT_BUILD_NUMBER="$(sed -n 's/^version: .*+\([0-9][0-9]*\)$/\1/p' pubspec.yaml)"
[[ "$CURRENT_BUILD_NUMBER" =~ ^[1-9][0-9]*$ ]] || { echo 'Could not read a positive build number from pubspec.yaml.' >&2; exit 1; }
BUILD_NUMBER="${IOS_BUILD_NUMBER:-$((CURRENT_BUILD_NUMBER + 1))}"
[[ "$BUILD_NUMBER" =~ ^[1-9][0-9]*$ ]] || { echo 'IOS_BUILD_NUMBER must be a positive integer.' >&2; exit 1; }

python3 "$ROOT/deployment/mobile/configure_ios_bundle_id.py" "$BUNDLE_ID" --provisioning-profile-uuid "$PROFILE_UUID"
flutter build ipa --release \
  --build-name="$APP_VERSION" --build-number="$BUILD_NUMBER" \
  --export-options-plist="$TEMP_DIR/ExportOptions.plist" \
  --dart-define=BINGO_ENVIRONMENT="$ENVIRONMENT" \
  --dart-define=API_BASE_URL="$API_BASE_URL" \
  --dart-define=BINGO_TEST_ALLOW_INSECURE_HTTP=false

IPA="$(find build/ios/ipa -maxdepth 1 -name '*.ipa' -print -quit)"
[[ -s "$IPA" ]] || { echo 'ERROR: Flutter did not produce a signed IPA.' >&2; exit 1; }
ACTUAL_BUNDLE_ID="$(python3 - "$IPA" <<'PY'
import plistlib
import sys
import zipfile

with zipfile.ZipFile(sys.argv[1]) as ipa:
    app_plist = next(name for name in ipa.namelist() if name.startswith("Payload/") and name.endswith(".app/Info.plist"))
    with ipa.open(app_plist) as stream:
        print(plistlib.load(stream).get("CFBundleIdentifier", ""))
PY
)"
[[ "$ACTUAL_BUNDLE_ID" == "$BUNDLE_ID" ]] || {
  echo "ERROR: Built IPA bundle ID '$ACTUAL_BUNDLE_ID' does not match '$BUNDLE_ID'." >&2
  exit 1
}
cp "$IPA" "$OUTPUT"
shasum -a 256 "$OUTPUT" > "$OUTPUT.sha256"
if [[ -n "${GITHUB_RUN_ID:-}" && -n "${GITHUB_REF_NAME:-}" \
    && -n "${GITHUB_WORKFLOW_REF:-}" && -n "${GITHUB_SHA:-}" ]]; then
  python3 "$ROOT/deployment/mobile/release_provenance.py" write \
    --platform ios --build-number "$BUILD_NUMBER" --app-version "$APP_VERSION" \
    --application-id "$BUNDLE_ID" --api-base-url "$API_BASE_URL" \
    --output "$OUTPUT.provenance.json"
else
  python3 - "$OUTPUT.provenance.json" "$ENVIRONMENT" "$BUILD_NUMBER" "$APP_VERSION" "$BUNDLE_ID" "$API_BASE_URL" <<'PY'
import json
import sys
from pathlib import Path

output, environment, build_number, app_version, bundle_id, api_url = sys.argv[1:]
Path(output).write_text(json.dumps({
    "schema_version": 1,
    "platform": "ios",
    "build_number": build_number,
    "app_version": app_version,
    "application_id": bundle_id,
    "api_base_url": api_url,
    "build_environment": environment,
    "source": "local",
}, indent=2) + "\n", encoding="utf-8")
PY
fi
printf 'Environment: %s\nBundle ID: %s\nAPI: %s\nIPA: %s\nChecksum: %s\nProvenance: %s\nNo upload or publication was performed.\n' \
  "$ENVIRONMENT" "$BUNDLE_ID" "$API_BASE_URL" "$OUTPUT" "$OUTPUT.sha256" "$OUTPUT.provenance.json"
