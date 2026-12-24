#!/usr/bin/env bash
set -euo pipefail
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
PLATFORM="${1:-android}"
APP="${2:-bingo-player}"
case "$PLATFORM" in android|ios) ;; *) echo 'Usage: build-packages.sh android|ios [bingo-player]' >&2; exit 1;; esac
case "$APP" in bingo-player) apps=(bingo-player);; *) echo 'Only the Bingo Player client is available for mobile builds.' >&2; exit 1;; esac
output="$ROOT/deployment/mobile/artifacts"
mkdir -p "$output"
for app in "${apps[@]}"; do
  cd "$ROOT/$app"
  flutter pub get
  flutter gen-l10n
  build_number="${BINGO_BUILD_NUMBER:-$(sed -n 's/^version: .*+\([0-9][0-9]*\)$/\1/p' pubspec.yaml)}"
  [[ "$build_number" =~ ^[1-9][0-9]*$ ]] || { echo 'A positive BINGO_BUILD_NUMBER is required' >&2; exit 1; }
  app_version="$(python3 "$ROOT/deployment/mobile/release_provenance.py" app-version --pubspec pubspec.yaml)"
  if [[ "$PLATFORM" == android ]]; then
    python3 "$ROOT/deployment/mobile/prepare-android-signing.py" "$app"
    build_args=(--release --build-name="$app_version" --build-number="$build_number" --target-platform=android-arm,android-arm64,android-x64 --target=lib/main.dart)
    if [[ "$app" == bingo-player ]]; then
      build_args+=(--dart-define=BINGO_PLAYER_PURCHASES_ENABLED=true)
      if [[ -n "${FIREBASE_PROJECT_ID:-}${FIREBASE_API_KEY:-}${FIREBASE_APP_ID:-}${FIREBASE_MESSAGING_SENDER_ID:-}" ]]; then
        for key in FIREBASE_PROJECT_ID FIREBASE_API_KEY FIREBASE_APP_ID FIREBASE_MESSAGING_SENDER_ID; do
          [[ -n "${!key:-}" ]] || { echo "Missing Firebase Android setting: $key" >&2; exit 1; }
        done
        export ANDROID_PACKAGE_NAME="${ANDROID_PACKAGE_NAME:-${ORG_GRADLE_PROJECT_playerApplicationId:-com.bakaroo.bingo_app}}"
        python3 - <<'PYFIREBASE'
import json, os
project = os.environ['FIREBASE_PROJECT_ID']
configuration = {
    'project_info': {
        'project_number': os.environ['FIREBASE_MESSAGING_SENDER_ID'],
        'project_id': project,
        'storage_bucket': os.environ.get('FIREBASE_STORAGE_BUCKET') or f'{project}.appspot.com',
    },
    'client': [{
        'client_info': {
            'mobilesdk_app_id': os.environ['FIREBASE_APP_ID'],
            'android_client_info': {'package_name': os.environ['ANDROID_PACKAGE_NAME']},
        },
        'api_key': [{'current_key': os.environ['FIREBASE_API_KEY']}],
        'services': {},
    }],
    'configuration_version': '1',
}
with open('android/app/google-services.json', 'w', encoding='utf-8') as stream:
    json.dump(configuration, stream)
PYFIREBASE
        build_args+=(--dart-define=FIREBASE_API_KEY="$FIREBASE_API_KEY")
        build_args+=(--dart-define=FIREBASE_APP_ID="$FIREBASE_APP_ID")
        build_args+=(--dart-define=FIREBASE_PROJECT_ID="$FIREBASE_PROJECT_ID")
        build_args+=(--dart-define=FIREBASE_MESSAGING_SENDER_ID="$FIREBASE_MESSAGING_SENDER_ID")
      fi
    fi
    flutter build apk "${build_args[@]}" --dart-define-from-file="$ROOT/deployment/mobile/production.json"
    python3 "$ROOT/deployment/mobile/verify-android-package.py" build/app/outputs/flutter-apk/app-release.apk "$app" --previous "$output/$app-android.apk" --report "$output/$app-android.compatibility.json"
    cp build/app/outputs/flutter-apk/app-release.apk "$output/$app-android.apk"
    (cd "$output" && shasum -a 256 "$app-android.apk" > "$app-android.apk.sha256")
  else
    export_options="$ROOT/deployment/mobile/signing/$app-ExportOptions.plist"
    [[ -f "$export_options" ]] || { echo "Missing Ad Hoc export/signing configuration: $export_options" >&2; exit 1; }
    flutter build ipa --release --build-name="$app_version" --build-number="$build_number" --target=lib/main.dart --export-options-plist="$export_options" --dart-define-from-file="$ROOT/deployment/mobile/production.json"
    ipa="$(find build/ios/ipa -name '*.ipa' -print -quit)"
    [[ -n "$ipa" ]] || { echo 'No signed IPA produced' >&2; exit 1; }
    cp "$ipa" "$output/$app-ios.ipa"
    (cd "$output" && shasum -a 256 "$app-ios.ipa" > "$app-ios.ipa.sha256")
  fi
done
