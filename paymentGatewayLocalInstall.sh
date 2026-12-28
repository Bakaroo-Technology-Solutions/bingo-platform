#!/usr/bin/env bash
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
APP_DIR="$SCRIPT_DIR/bingo-payment-gateway"
PACKAGE="com.bakaroo.bingogateway.local"
ACTIVITY="com.bakaroo.bingogateway.MainActivity"
BACKEND_HEALTH_URL="http://127.0.0.1:8080/actuator/health"
SELECTED_DEVICE=""

usage() {
  cat >&2 <<EOF
Usage: $(basename "$0") [--device emulator-5554]

Runs local gateway unit tests, lint, and debug APK build; installs and launches
the local gateway on every booted Android emulator, or on the selected emulator.

The local gateway connects to the backend at http://10.0.2.2:8080 from Android
emulators. Start it first with ./deployment/deploy-local.sh. Physical Android
devices are not supported by this local flavor.
EOF
}

die() {
  echo "ERROR: $*" >&2
  exit 1
}

case "${1:-}" in
  --help|-h)
    usage
    exit 0
    ;;
  --device)
    [[ $# -eq 2 ]] || { usage; exit 64; }
    SELECTED_DEVICE="$2"
    ;;
  "")
    ;;
  *)
    usage
    exit 64
    ;;
esac

for tool in adb curl; do
  command -v "$tool" >/dev/null 2>&1 || die "Required command '$tool' is not available on PATH."
done
[[ -x "$APP_DIR/gradlew" ]] || die "Payment gateway Gradle wrapper was not found at $APP_DIR/gradlew."
[[ "$APP_DIR" == "$SCRIPT_DIR/bingo-payment-gateway" ]] || die "Unexpected gateway project path."

curl --fail --silent --show-error --max-time 5 "$BACKEND_HEALTH_URL" >/dev/null \
  || die "Local backend is not healthy at $BACKEND_HEALTH_URL. Start ./deployment/deploy-local.sh first."

adb start-server >/dev/null
devices_output="$(adb devices)"
devices=()
if [[ -n "$SELECTED_DEVICE" ]]; then
  [[ "$SELECTED_DEVICE" == emulator-* ]] \
    || die "The local gateway flavor supports Android emulators only; $SELECTED_DEVICE is not an emulator."
  found_selected=false
  while read -r serial state rest; do
    if [[ "$serial" == "$SELECTED_DEVICE" ]]; then
      [[ "$state" == "device" ]] || die "Selected emulator $serial is not ready (state: ${state:-unknown})."
      devices+=("$serial")
      found_selected=true
      break
    fi
  done <<< "$devices_output"
  [[ "$found_selected" == true ]] || die "Selected emulator $SELECTED_DEVICE is not listed by adb. Boot it and retry."
else
  while read -r serial state rest; do
    [[ "$serial" == emulator-* && "$state" == "device" ]] || continue
    devices+=("$serial")
  done <<< "$devices_output"
fi

(( ${#devices[@]} > 0 )) || die "No booted Android emulators found. Start one in Android Studio or pass --device emulator-serial."

echo "Building local payment gateway (tests, lint, and APK)..."
cd "$APP_DIR"
./gradlew :app:testLocalDebugUnitTest :app:lintLocalDebug :app:assembleLocalDebug

APK_PATH="$APP_DIR/app/build/outputs/apk/local/debug/app-local-debug.apk"
if [[ ! -f "$APK_PATH" ]]; then
  APK_PATH="$(find "$APP_DIR/app/build/outputs/apk" -type f -name '*.apk' -path '*/local/debug/*' -print -quit)"
fi
[[ -n "$APK_PATH" && -f "$APK_PATH" ]] || die "Local debug APK was not produced under app/build/outputs/apk/local/debug."

failures=()
installed=0
for serial in "${devices[@]}"; do
  echo "Installing payment gateway on $serial..."
  if ! install_output="$(adb -s "$serial" install -r "$APK_PATH" 2>&1)"; then
    printf '%s\n' "$install_output" >&2
    failures+=("$serial: installation failed")
    continue
  fi
  printf '%s\n' "$install_output"

  if ! launch_output="$(adb -s "$serial" shell am start -W -n "$PACKAGE/$ACTIVITY" 2>&1)" \
    || grep -Eq '(^|[[:space:]])Error:' <<< "$launch_output"; then
    printf '%s\n' "$launch_output" >&2
    failures+=("$serial: app launch failed")
    continue
  fi
  printf '%s\n' "$launch_output"
  ((installed += 1))
done

if (( ${#failures[@]} > 0 )); then
  printf 'ERROR: Installation failed on %d emulator(s):\n' "${#failures[@]}" >&2
  printf '  - %s\n' "${failures[@]}" >&2
  exit 1
fi

echo "Installed and launched the local payment gateway on $installed emulator(s)."
echo "The app connects to the backend at $BACKEND_HEALTH_URL via Android emulator host 10.0.2.2."
