#!/usr/bin/env bash
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
case "${1:-}" in
  ""|--build-only)
    ;;
  --help|-h)
    cat <<'EOF'
Usage: build-production-apk.sh [--build-only]

Builds and verifies a signed production APK locally. This script does not upload
or publish the APK; the build-number counter advances only after verification.
EOF
    exit 0
    ;;
  *)
    echo 'Usage: build-production-apk.sh [--build-only]' >&2
    exit 64
    ;;
esac

PRODUCTION_CONFIG="$ROOT/deployment/mobile/production.json"
BUILD_NUMBER_FILE="$ROOT/deployment/mobile/android-production-build-number"
PREVIOUS_REPORT="$ROOT/deployment/mobile/artifacts/bingo-player-android.compatibility.json"
APP_VERSION="$(python3 "$ROOT/deployment/mobile/release_provenance.py" app-version --pubspec "$ROOT/bingo-player/pubspec.yaml")"
API_BASE_URL="$(python3 -c 'import json,sys; print(json.load(open(sys.argv[1])).get("API_BASE_URL", ""))' "$PRODUCTION_CONFIG")"

if [[ "$API_BASE_URL" != "https://api.bingo.bakaroo.com" ]]; then
  echo 'ERROR: production.json must target the production Bingo API.' >&2
  exit 1
fi

CURRENT_BUILD_NUMBER="$(sed -n 's/^version: .*+\([0-9][0-9]*\)$/\1/p' "$ROOT/bingo-player/pubspec.yaml")"
[[ "$CURRENT_BUILD_NUMBER" =~ ^[1-9][0-9]*$ ]] || {
  echo 'ERROR: Could not read a positive Android build number from bingo-player/pubspec.yaml.' >&2
  exit 1
}

if [[ -f "$BUILD_NUMBER_FILE" ]]; then
  TRACKED_BUILD_NUMBER="$(<"$BUILD_NUMBER_FILE")"
  [[ "$TRACKED_BUILD_NUMBER" =~ ^[1-9][0-9]*$ ]] || {
    echo "ERROR: Invalid build number in $BUILD_NUMBER_FILE." >&2
    exit 1
  }
  if (( TRACKED_BUILD_NUMBER > CURRENT_BUILD_NUMBER )); then
    CURRENT_BUILD_NUMBER="$TRACKED_BUILD_NUMBER"
  fi
fi

if [[ -f "$PREVIOUS_REPORT" ]]; then
  PREVIOUS_BUILD_NUMBER="$(python3 -c 'import json,sys; print(json.load(open(sys.argv[1])).get("version_code", ""))' "$PREVIOUS_REPORT")"
  [[ "$PREVIOUS_BUILD_NUMBER" =~ ^[1-9][0-9]*$ ]] || {
    echo "ERROR: Invalid version code in $PREVIOUS_REPORT." >&2
    exit 1
  }
  if (( PREVIOUS_BUILD_NUMBER > CURRENT_BUILD_NUMBER )); then
    CURRENT_BUILD_NUMBER="$PREVIOUS_BUILD_NUMBER"
  fi
fi

if [[ -n "${BINGO_BUILD_NUMBER:-}" ]]; then
  [[ "$BINGO_BUILD_NUMBER" =~ ^[1-9][0-9]*$ ]] || {
    echo 'ERROR: BINGO_BUILD_NUMBER must be a positive integer.' >&2
    exit 1
  }
  if (( BINGO_BUILD_NUMBER <= CURRENT_BUILD_NUMBER )); then
    echo "ERROR: BINGO_BUILD_NUMBER ($BINGO_BUILD_NUMBER) must be greater than the current APK build number ($CURRENT_BUILD_NUMBER)." >&2
    exit 1
  fi
  BUILD_NUMBER="$BINGO_BUILD_NUMBER"
else
  BUILD_NUMBER=$((CURRENT_BUILD_NUMBER + 1))
fi
if (( BUILD_NUMBER > 2100000000 )); then
  echo 'ERROR: Android production build number exceeds the supported maximum.' >&2
  exit 1
fi

"$ROOT/bingo-player/tooling/validate_release_api_base_url.sh" "$API_BASE_URL" >/dev/null
python3 "$ROOT/deployment/mobile/prepare-android-signing.py" bingo-player --require-existing
BINGO_BUILD_NUMBER="$BUILD_NUMBER" bash "$ROOT/deployment/mobile/build-packages.sh" android

APK_PATH="$ROOT/deployment/mobile/artifacts/bingo-player-android.apk"
CHECKSUM_PATH="$APK_PATH.sha256"
[[ -s "$APK_PATH" && -s "$CHECKSUM_PATH" && -s "$PREVIOUS_REPORT" ]] || {
  echo 'ERROR: Production APK, checksum, or compatibility report was not generated.' >&2
  exit 1
}
ACTUAL_BUILD_NUMBER="$(python3 -c 'import json,sys; print(json.load(open(sys.argv[1])).get("version_code", ""))' "$PREVIOUS_REPORT")"
[[ "$ACTUAL_BUILD_NUMBER" == "$BUILD_NUMBER" ]] || {
  echo 'ERROR: The verified APK build number does not match the reserved build number.' >&2
  exit 1
}
ACTUAL_APP_VERSION="$(python3 -c 'import json,sys; print(json.load(open(sys.argv[1])).get("version", ""))' "$PREVIOUS_REPORT")"
[[ "$ACTUAL_APP_VERSION" == "$APP_VERSION" ]] || {
  echo 'ERROR: The verified APK version does not match bingo-player/pubspec.yaml.' >&2
  exit 1
}

VERSIONED_APK_PATH="$ROOT/deployment/mobile/artifacts/bingo-player-android-v${APP_VERSION}+${BUILD_NUMBER}.apk"
VERSIONED_CHECKSUM_PATH="$VERSIONED_APK_PATH.sha256"
cp "$APK_PATH" "$VERSIONED_APK_PATH"
(cd "$(dirname "$VERSIONED_APK_PATH")" && shasum -a 256 "$(basename "$VERSIONED_APK_PATH")" > "$(basename "$VERSIONED_CHECKSUM_PATH")")
printf '%s\n' "$BUILD_NUMBER" > "$BUILD_NUMBER_FILE"
printf 'Build number: %s\nApp version: %s+%s\nVersioned production APK (upload this file): %s\nChecksum: %s\n' "$BUILD_NUMBER" "$APP_VERSION" "$BUILD_NUMBER" "$VERSIONED_APK_PATH" "$VERSIONED_CHECKSUM_PATH"
printf 'Stable artifact: %s\nStable checksum: %s\n' "$APK_PATH" "$CHECKSUM_PATH"
printf 'Build complete. No upload or publication was performed.\n'
printf 'To publish it later, upload the APK from Admin > Player app > Android APK.\n'
