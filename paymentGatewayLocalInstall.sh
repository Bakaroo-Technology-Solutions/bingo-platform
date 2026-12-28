#!/usr/bin/env bash
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
APP_DIR="$SCRIPT_DIR/bingo-payment-gateway"
ENVIRONMENT="local"
PACKAGE=""
ACTIVITY="com.bakaroo.bingogateway.MainActivity"
BACKEND_BASE_URL=""
BACKEND_HEALTH_URL=""
FLAVOR=""
VARIANT=""
APK_PATH=""
SELECTED_DEVICE=""

usage() {
  cat <<EOF
Usage: $(basename "$0") [--environment local|test] [--device ANDROID_SERIAL]

Builds and installs the Android payment gateway for the selected backend.
By default it targets the local backend and installs on every booted Android
emulator. Use --device to select one connected Android device.

  local  Android emulator -> http://10.0.2.2:8080
         Start with ./deployment/deploy-local.sh. A physical phone cannot
         reach the emulator-only local host address.
  test   Android device -> https://api.test.bingo.bakaroo.com
         Uses the QA Android flavor. The test backend must be reachable.

This script installs Android APKs only; it does not build or install iOS apps.
EOF
}

die() {
  echo "ERROR: $*" >&2
  exit 1
}

while (($#)); do
  case "$1" in
    --help|-h)
      usage
      exit 0
      ;;
    --environment|--backend)
      [[ $# -ge 2 ]] || { usage >&2; die "Missing value for $1."; }
      ENVIRONMENT="$2"
      shift 2
      ;;
    --device)
      [[ $# -ge 2 ]] || { usage >&2; die "Missing Android serial for --device."; }
      SELECTED_DEVICE="$2"
      shift 2
      ;;
    *)
      usage >&2
      die "Unknown option: $1"
      ;;
  esac
done

case "$ENVIRONMENT" in
  local)
    FLAVOR="local"
    VARIANT="Local"
    PACKAGE="com.bakaroo.bingogateway.local"
    BACKEND_BASE_URL="http://10.0.2.2:8080"
    BACKEND_HEALTH_URL="http://127.0.0.1:8080/actuator/health"
    ;;
  test)
    FLAVOR="qa"
    VARIANT="Qa"
    PACKAGE="com.bakaroo.bingogateway.qa"
    BACKEND_BASE_URL="https://api.test.bingo.bakaroo.com"
    BACKEND_HEALTH_URL="$BACKEND_BASE_URL/actuator/health"
    ;;
  *)
    usage >&2
    die "Environment must be 'local' or 'test'."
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
  if [[ "$ENVIRONMENT" == "local" && "$SELECTED_DEVICE" != emulator-* ]]; then
    die "The local backend is reachable only from Android emulators. Use --environment test for a physical Android device."
  fi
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

(( ${#devices[@]} > 0 )) || die "No ready Android devices found. Boot an emulator or pass --device ANDROID_SERIAL."

if [[ "$ENVIRONMENT" == "test" ]]; then
  echo "Building Android payment gateway for the hosted test backend..."
else
  echo "Building Android payment gateway for the local backend..."
fi
cd "$APP_DIR"
./gradlew \
  ":app:test${VARIANT}DebugUnitTest" \
  ":app:lint${VARIANT}Debug" \
  ":app:assemble${VARIANT}Debug"

APK_PATH="$APP_DIR/app/build/outputs/apk/$FLAVOR/debug/app-$FLAVOR-debug.apk"
if [[ ! -f "$APK_PATH" ]]; then
  APK_PATH="$(find "$APP_DIR/app/build/outputs/apk" -type f -name "app-$FLAVOR-debug.apk" -path "*/$FLAVOR/debug/*" -print -quit)"
fi
[[ -n "$APK_PATH" && -f "$APK_PATH" ]] || die "$ENVIRONMENT debug APK was not produced under app/build/outputs/apk/$FLAVOR/debug."

failures=()
installed=0
for serial in "${devices[@]}"; do
  echo "Installing $ENVIRONMENT payment gateway on Android device $serial..."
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

echo "Installed and launched the $ENVIRONMENT Android payment gateway on $installed device(s)."
echo "Backend URL in the APK: $BACKEND_BASE_URL"
