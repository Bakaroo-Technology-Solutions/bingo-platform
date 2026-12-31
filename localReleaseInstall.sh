#!/usr/bin/env bash
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
APP_DIR="$SCRIPT_DIR/bingo-player"
PRODUCTION_CONFIG="$SCRIPT_DIR/deployment/mobile/production.json"
ANDROID_APK="$APP_DIR/build/app/outputs/flutter-apk/app-release.apk"
IOS_APP="$APP_DIR/build/ios/iphonesimulator/Runner.app"
IOS_DEVICE_APP="$APP_DIR/build/ios/iphoneos/Runner.app"
ANDROID_PACKAGE="com.bakaroo.bingo_app"
ANDROID_BUILD_ENV=()
IOS_BUNDLE_ID="com.bakaroo.bingo.bingoApp"
TARGET_PLATFORM="${1:-both}"
TARGET_ENVIRONMENT="${2:-}"
API_BASE_URL=""
API_HOST=""
API_CONFIG_ARGS=()
MOBILE_BUILD_MODE=release
LOCAL_API_PORT=""
LOCAL_API_LOOPBACK=false
ANDROID_EMULATOR_DNS_SERVERS="${ANDROID_EMULATOR_DNS_SERVERS:-8.8.8.8,1.1.1.1}"

usage() {
  echo "Usage: $(basename "$0") {android|ios|ios-physical|both} {dev|qa|prod}" >&2
  echo "Examples: $(basename "$0") android qa | $(basename "$0") android prod | $(basename "$0") ios qa | $(basename "$0") ios prod" >&2
  echo "Local examples: $(basename "$0") android dev | $(basename "$0") ios dev" >&2
  echo "Local API: auto-detects the Mac's private LAN IPv4 address on port 8080; set LOCAL_API_BASE_URL to override." >&2
  echo "The local backend launcher binds to 0.0.0.0 by default; local builds use debug mode (physical iOS uses profile mode)." >&2
  echo "Select the environment explicitly; production is never selected by default." >&2
  echo "Android emulator DNS fallback: ANDROID_EMULATOR_DNS_SERVERS (default: 8.8.8.8,1.1.1.1)" >&2
}

require_command() {
  if ! command -v "$1" >/dev/null 2>&1; then
    echo "ERROR: Required command '$1' is not available on PATH." >&2
    exit 1
  fi
}

detect_local_lan_ip() {
  local default_interface interface lan_ip
  local interfaces=()

  if [[ "$(uname -s)" == "Darwin" ]]; then
    require_command route
    require_command ipconfig
    default_interface="$(route -n get default 2>/dev/null | awk '$1 == "interface:" { print $2; exit }' || true)"
    if [[ "$default_interface" =~ ^en[0-9]+$ ]]; then
      interfaces+=("$default_interface")
    fi
    for interface in en0 en1 en2 en3 en4 en5 en6 en7 en8 en9; do
      if [[ "$interface" != "$default_interface" ]]; then
        interfaces+=("$interface")
      fi
    done
    for interface in "${interfaces[@]}"; do
      lan_ip="$(ipconfig getifaddr "$interface" 2>/dev/null || true)"
      if [[ -n "$lan_ip" ]] && python3 - "$lan_ip" <<'PYIP'
import ipaddress
import sys

try:
    address = ipaddress.ip_address(sys.argv[1])
except ValueError:
    sys.exit(1)
sys.exit(0 if isinstance(address, ipaddress.IPv4Address)
         and address.is_private and not address.is_loopback
         and not address.is_link_local and not address.is_reserved
         and not address.is_unspecified and not address.is_multicast else 1)
PYIP
      then
        printf '%s\n' "$lan_ip"
        return 0
      fi
    done
  else
    lan_ip="$(python3 - <<'PYIP'
import ipaddress
import socket

try:
    sock = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
    sock.connect(("192.0.2.1", 80))
    address = ipaddress.ip_address(sock.getsockname()[0])
    sock.close()
except (OSError, ValueError):
    raise SystemExit(1)
if (isinstance(address, ipaddress.IPv4Address) and address.is_private
        and not address.is_loopback and not address.is_link_local
        and not address.is_reserved and not address.is_unspecified
        and not address.is_multicast):
    print(address)
else:
    raise SystemExit(1)
PYIP
    )" || true
    if [[ -n "$lan_ip" ]]; then
      printf '%s\n' "$lan_ip"
      return 0
    fi
  fi

  echo "ERROR: Could not detect a private LAN IPv4 address for this Mac. Connect to Wi-Fi or Ethernet, or set LOCAL_API_BASE_URL explicitly." >&2
  return 1
}

android_api_dns_fails() {
  local serial="$1"
  local output
  output="$(adb -s "$serial" shell ping -c 1 -W 2 "$API_HOST" </dev/null 2>&1 || true)"
  grep -Eiq 'unknown host|name or service not known|temporary failure in name resolution|bad address' <<<"$output"
}

emulator_binary() {
  local sdk="${ANDROID_SDK_ROOT:-${ANDROID_HOME:-$HOME/Library/Android/sdk}}"
  if [[ -x "$sdk/emulator/emulator" ]]; then
    printf '%s\n' "$sdk/emulator/emulator"
  elif command -v emulator >/dev/null 2>&1; then
    command -v emulator
  else
    return 1
  fi
}

refresh_emulator_dns() {
  local serial="$1"
  local avd_name port emulator_bin state
  avd_name="$(adb -s "$serial" shell getprop ro.boot.qemu.avd_name </dev/null 2>/dev/null | tr -d '\r')"
  port="${serial#emulator-}"
  if [[ -z "$avd_name" || ! "$port" =~ ^[0-9]+$ ]]; then
    echo "ERROR: Cannot safely identify Android emulator $serial for a DNS refresh." >&2
    return 1
  fi
  if ! emulator_bin="$(emulator_binary)"; then
    echo "ERROR: Android emulator DNS lookup failed on $serial and the emulator executable was not found." >&2
    return 1
  fi

  echo "Android emulator $serial cannot resolve $API_HOST; restarting $avd_name with DNS servers $ANDROID_EMULATOR_DNS_SERVERS..."
  adb -s "$serial" emu kill >/dev/null
  for _ in {1..30}; do
    state="$(adb -s "$serial" get-state 2>/dev/null || true)"
    [[ "$state" != "device" ]] && break
    sleep 1
  done
  state="$(adb -s "$serial" get-state 2>/dev/null || true)"
  if [[ "$state" == "device" ]]; then
    echo "ERROR: Android emulator $serial did not stop; refusing to start a second instance." >&2
    return 1
  fi

  "$emulator_bin" -avd "$avd_name" -port "$port" \
    -dns-server "$ANDROID_EMULATOR_DNS_SERVERS" -no-snapshot-load \
    </dev/null >/dev/null 2>&1 &

  for _ in {1..120}; do
    state="$(adb -s "$serial" shell getprop sys.boot_completed </dev/null 2>/dev/null | tr -d '\r' || true)"
    [[ "$state" == "1" ]] && break
    sleep 2
  done
  state="$(adb -s "$serial" shell getprop sys.boot_completed </dev/null 2>/dev/null | tr -d '\r' || true)"
  if [[ "$state" != "1" ]]; then
    echo "ERROR: Android emulator $serial did not finish booting after the DNS refresh." >&2
    return 1
  fi
  if android_api_dns_fails "$serial"; then
    echo "ERROR: Android emulator $serial still cannot resolve $API_HOST. This network may block public DNS; configure Android Private DNS or the network's DNS resolver." >&2
    return 1
  fi
}

if [[ "$TARGET_PLATFORM" == "--help" || "$TARGET_PLATFORM" == "-h" ]]; then
  usage
  exit 0
fi

if (( $# > 2 )); then
  usage
  exit 64
fi

case "$TARGET_ENVIRONMENT" in
  dev)
    if [[ -n "${LOCAL_API_BASE_URL:-}" ]]; then
      API_BASE_URL="$LOCAL_API_BASE_URL"
    else
      require_command python3
      API_BASE_URL="http://$(detect_local_lan_ip):8080"
      echo "Using detected local API: $API_BASE_URL"
    fi
    API_CONFIG_ARGS=(--dart-define="API_BASE_URL=$API_BASE_URL" --dart-define=BINGO_ENVIRONMENT=dev)
    MOBILE_BUILD_MODE=debug
    ANDROID_APK="$APP_DIR/build/app/outputs/flutter-apk/app-debug.apk"
    ANDROID_PACKAGE="com.bakaroo.bingo_app.local"
    ANDROID_BUILD_ENV=("ORG_GRADLE_PROJECT_playerApplicationId=$ANDROID_PACKAGE")
    ;;
  qa)
    API_BASE_URL="https://api.test.bingo.bakaroo.com"
    API_CONFIG_ARGS=(--dart-define="API_BASE_URL=$API_BASE_URL" --dart-define=BINGO_ENVIRONMENT=qa)
    ;;
  prod)
    API_BASE_URL="https://api.bingo.bakaroo.com"
    API_CONFIG_ARGS=(--dart-define-from-file="$PRODUCTION_CONFIG")
    if [[ ! -f "$PRODUCTION_CONFIG" ]]; then
      echo "ERROR: Production mobile configuration is missing: $PRODUCTION_CONFIG" >&2
      exit 1
    fi
    if ! grep -Fq "\"API_BASE_URL\": \"$API_BASE_URL\"" "$PRODUCTION_CONFIG"; then
      echo "ERROR: Expected the AWS production API URL in $PRODUCTION_CONFIG." >&2
      exit 1
    fi
    ;;
  *)
    usage
    exit 64
    ;;
esac
API_HOST="${API_BASE_URL#https://}"
if [[ "$TARGET_ENVIRONMENT" == dev ]]; then
  require_command python3
  local_url_metadata="$(python3 - "$API_BASE_URL" <<'PYURL'
import ipaddress
import sys
from urllib.parse import urlsplit
url = urlsplit(sys.argv[1])
try:
    port = url.port or (443 if url.scheme == 'https' else 80)
except ValueError:
    sys.exit('ERROR: Invalid local API port.')
if (url.scheme not in ('http', 'https') or not url.hostname
        or url.username is not None or url.password is not None
        or url.path not in ('', '/') or url.query or url.fragment):
    sys.exit('ERROR: LOCAL_API_BASE_URL must be an HTTP(S) origin without credentials or a path.')
host = url.hostname.lower()
try:
    address = ipaddress.ip_address(host)
except ValueError:
    address = None
loopback = host == 'localhost' or (address is not None and address.is_loopback)
local = loopback or host.endswith('.local') or (address is not None and address.is_private
    and not address.is_unspecified and not address.is_multicast and not address.is_reserved)
if not local:
    sys.exit('ERROR: LOCAL_API_BASE_URL must use localhost, a private LAN IP, or a .local hostname.')
print(host, port, str(bool(loopback)).lower())
PYURL
)"
  read -r API_HOST LOCAL_API_PORT LOCAL_API_LOOPBACK <<<"$local_url_metadata"
  require_command curl
  curl --fail --silent --show-error --max-time 5 "${API_BASE_URL%/}/actuator/health" >/dev/null || {
    echo "ERROR: Local backend is not healthy at $API_BASE_URL. Start deployment/deploy-local.sh first." >&2
    exit 1
  }
fi

case "$TARGET_PLATFORM" in
  android)
    install_android=true
    install_ios=false
    install_ios_simulators=false
    ;;
  ios)
    install_android=false
    install_ios=true
    install_ios_simulators=true
    ;;
  ios-physical)
    install_android=false
    install_ios=true
    install_ios_simulators=false
    ;;
  both)
    install_android=true
    install_ios=true
    install_ios_simulators=true
    ;;
  *)
    usage
    exit 64
    ;;
esac

require_command flutter
if [[ "$install_android" == true ]]; then
  require_command adb
fi
if [[ "$install_ios" == true ]]; then
  require_command xcrun
  require_command python3
fi

android_devices=()
android_device_types=()
android_unauthorized_devices=()
android_device_count=0
android_emulator_count=0
android_physical_device_count=0
if [[ "$install_android" == true ]]; then
  while IFS= read -r serial; do
    android_devices+=("$serial")
    ((android_device_count += 1))
    if [[ "$(adb -s "$serial" shell getprop ro.kernel.qemu </dev/null 2>/dev/null | tr -d '\r')" == "1" ]]; then
      android_device_types+=("emulator")
      ((android_emulator_count += 1))
    else
      android_device_types+=("physical device")
      ((android_physical_device_count += 1))
    fi
  done < <(adb devices | awk '$2 == "device" { print $1 }')

  while IFS= read -r serial; do
    android_unauthorized_devices+=("$serial")
  done < <(adb devices | awk '$2 == "unauthorized" { print $1 }')
fi

ios_devices=()
ios_device_count=0
ios_physical_devices=()
ios_physical_device_count=0
if [[ "$install_ios" == true ]]; then
  # Capture discovery before parsing so Flutter/JSON errors cannot silently look
  # like an empty device list through process substitution.
  ios_discovery="$(flutter devices --machine)"
  ios_physical_identifiers="$(python3 -c '
import json, sys
for device in json.load(sys.stdin):
    if (device.get("targetPlatform") == "ios"
            and device.get("emulator") is False
            and device.get("isSupported") is not False):
        print(device["id"])
' <<<"$ios_discovery")"
  while IFS= read -r identifier; do
    [[ -n "$identifier" ]] || continue
    ios_physical_devices+=("$identifier")
    ((ios_physical_device_count += 1))
  done <<<"$ios_physical_identifiers"

fi

if [[ "$install_ios_simulators" == true ]]; then
  while IFS= read -r identifier; do
    ios_devices+=("$identifier")
    ((ios_device_count += 1))
  done < <(
    xcrun simctl list devices booted |
      sed -nE 's/.*\(([0-9A-Fa-f-]{36})\) \(Booted\).*/\1/p'
  )
fi

if [[ "$install_android" == true && $android_device_count == 0 ]]; then
  echo "ERROR: No booted Android emulators or attached physical Android devices were found." >&2
  exit 1
fi
if [[ "$install_android" == true && ${#android_unauthorized_devices[@]} -gt 0 ]]; then
  echo "ERROR: Android device(s) require USB debugging authorization: ${android_unauthorized_devices[*]}. Unlock the phone and accept its USB debugging prompt; no installation was attempted." >&2
  exit 1
fi
if [[ "$install_ios" == true && $ios_device_count == 0 && $ios_physical_device_count == 0 ]]; then
  echo "ERROR: No booted iOS simulators or attached physical iOS devices were found. Unlock your iPhone, trust this Mac, enable Developer Mode, and check flutter devices." >&2
  exit 1
fi

if [[ "$TARGET_ENVIRONMENT" == dev && "$LOCAL_API_LOOPBACK" == true && $ios_physical_device_count -gt 0 ]]; then
  echo "ERROR: Physical iPhones cannot reach the Mac through localhost. Unset LOCAL_API_BASE_URL to use the detected LAN address, or set it to the Mac's private LAN IPv4 address. The backend must be started with its LAN bind enabled; deployment/deploy-local.sh does this by default." >&2
  exit 1
fi

echo "Installing for $TARGET_PLATFORM ($TARGET_ENVIRONMENT): discovered $android_emulator_count booted Android emulator(s), $android_physical_device_count attached physical Android device(s), $ios_physical_device_count attached physical iOS device(s), and $ios_device_count booted iOS simulator(s)."
if [[ "$install_android" == true ]]; then
  for index in "${!android_devices[@]}"; do
    echo "  Android ${android_device_types[$index]}: ${android_devices[$index]}"
    serial="${android_devices[$index]}"
    if [[ "$TARGET_ENVIRONMENT" == dev ]]; then
      if [[ "$LOCAL_API_LOOPBACK" == true ]]; then
        echo "Forwarding Android $serial port $LOCAL_API_PORT to the Mac backend..."
        adb -s "$serial" reverse "tcp:$LOCAL_API_PORT" "tcp:$LOCAL_API_PORT"
      fi
    elif android_api_dns_fails "$serial"; then
      if [[ "${android_device_types[$index]}" == "emulator" ]]; then
        refresh_emulator_dns "$serial"
      else
        echo "ERROR: Physical Android device $serial cannot resolve $API_HOST. Check its current Wi-Fi DNS or configure Android Private DNS." >&2
        exit 1
      fi
    fi
  done
fi
if [[ "$install_ios" == true ]]; then
  for identifier in ${ios_devices[@]+"${ios_devices[@]}"}; do
    echo "  iOS simulator: $identifier"
  done
  if (( ios_physical_device_count > 0 )); then
    for identifier in "${ios_physical_devices[@]}"; do
      echo "  iOS physical device: $identifier"
    done
  fi
fi

cd "$APP_DIR"
failures=()
installed_android=0
installed_ios=0

if [[ "$install_android" == true ]]; then
  echo "Building Android $MOBILE_BUILD_MODE APK with $API_BASE_URL..."
  env "${ANDROID_BUILD_ENV[@]}" flutter build apk "--$MOBILE_BUILD_MODE" \
    "${API_CONFIG_ARGS[@]}" \
    --dart-define=BINGO_PLAYER_PURCHASES_ENABLED=true

  for index in "${!android_devices[@]}"; do
    serial="${android_devices[$index]}"
    device_type="${android_device_types[$index]}"
    echo "Installing Android $MOBILE_BUILD_MODE on $device_type $serial..."
    if install_output="$(adb -s "$serial" install -r "$ANDROID_APK" 2>&1)"; then
      printf '%s\n' "$install_output"
    elif grep -Fq 'INSTALL_FAILED_UPDATE_INCOMPATIBLE' <<<"$install_output"; then
      printf '%s\n' "$install_output" >&2
      if [[ "$device_type" == "physical device" ]]; then
        failures+=("Android $serial: update blocked by incompatible signature; existing app was left installed")
        continue
      fi
      echo "Replacing incompatible prior signature on $serial for $ANDROID_PACKAGE..." >&2
      if ! adb -s "$serial" uninstall "$ANDROID_PACKAGE" ||
        ! adb -s "$serial" install "$ANDROID_APK"; then
        failures+=("Android $serial: replacement installation failed")
        continue
      fi
    else
      printf '%s\n' "$install_output" >&2
      failures+=("Android $serial: installation failed")
      continue
    fi
    if [[ "$device_type" != "physical device" ]] &&
      ! adb -s "$serial" shell am start -n "$ANDROID_PACKAGE/com.bakaroo.bingo_app.MainActivity" >/dev/null; then
      failures+=("Android $serial: app launch failed")
      continue
    fi
    if ! adb -s "$serial" shell dumpsys package "$ANDROID_PACKAGE" |
      grep -E 'versionCode=[0-9]+' >/dev/null; then
      failures+=("Android $serial: installed package verification failed")
      continue
    fi
    adb -s "$serial" shell dumpsys package "$ANDROID_PACKAGE" |
      grep -E 'versionCode=|versionName=' |
      head -2
    ((installed_android += 1))
  done
fi

if [[ "$install_ios" == true && "$install_ios_simulators" == true && $ios_device_count -gt 0 ]]; then
  echo "Building iOS simulator app with $API_BASE_URL..."
  flutter build ios --simulator --debug \
    "${API_CONFIG_ARGS[@]}" \
    --dart-define=BINGO_PLAYER_PURCHASES_ENABLED=true

  for identifier in ${ios_devices[@]+"${ios_devices[@]}"}; do
    echo "Installing iOS simulator app on $identifier..."
    if ! xcrun simctl install "$identifier" "$IOS_APP"; then
      failures+=("iOS $identifier: installation failed")
      continue
    fi
    if ! xcrun simctl launch "$identifier" "$IOS_BUNDLE_ID"; then
      failures+=("iOS $identifier: app launch failed")
      continue
    fi
    if ! xcrun simctl get_app_container "$identifier" "$IOS_BUNDLE_ID" app >/dev/null; then
      failures+=("iOS $identifier: installed app verification failed")
      continue
    fi
    ((installed_ios += 1))
  done
fi

if [[ "$install_ios" == true && $ios_physical_device_count -gt 0 ]]; then
  echo "Building signed iOS $MOBILE_BUILD_MODE app for physical devices with $API_BASE_URL..."
  echo "Physical iOS installation requires a development team and valid signing configured in Xcode."
  # Physical devices must launch independently without a debugger.
  ios_physical_build_mode="$MOBILE_BUILD_MODE"
  # Include the environment's API argument so this array is never empty under
  # macOS Bash 3.2 with nounset enabled.
  ios_physical_config_args=("${API_CONFIG_ARGS[@]}")
  if [[ "$TARGET_ENVIRONMENT" == dev && "$ios_physical_build_mode" == debug ]]; then
    ios_physical_build_mode=profile
    ios_physical_config_args+=(--dart-define=BINGO_LOCAL_DEVELOPMENT=true)
  fi
  echo "Physical iOS uses $ios_physical_build_mode so it can launch from the home screen."
  flutter build ios "--$ios_physical_build_mode" \
    "${ios_physical_config_args[@]}" \
    --dart-define=BINGO_PLAYER_PURCHASES_ENABLED=true

  for identifier in "${ios_physical_devices[@]}"; do
    echo "Installing iOS $MOBILE_BUILD_MODE on physical device $identifier..."
    if ! xcrun devicectl device install app --device "$identifier" "$IOS_DEVICE_APP"; then
      failures+=("iOS $identifier: physical device installation failed; check device trust, Developer Mode, and signing")
      continue
    fi
    app_info_json="$(mktemp "${TMPDIR:-/tmp}/bingo-device-apps.XXXXXX.json")"
    if ! xcrun devicectl device info apps --device "$identifier" --bundle-id "$IOS_BUNDLE_ID" --json-output "$app_info_json"; then
      rm -f "$app_info_json"
      failures+=("iOS $identifier: installed app verification failed")
      continue
    fi
    if ! python3 -c 'import json,sys; data=json.load(open(sys.argv[1])); apps=data.get("result",{}).get("apps",[]); sys.exit(0 if apps else 1)' "$app_info_json"; then
      rm -f "$app_info_json"
      failures+=("iOS $identifier: installed app verification failed")
      continue
    fi
    rm -f "$app_info_json"
    ((installed_ios += 1))
  done
fi

echo "Installed $TARGET_ENVIRONMENT-configured player builds on $installed_android Android device(s) and $installed_ios iOS device(s) (simulators and physical devices)."
if (( ${#failures[@]} > 0 )); then
  printf 'ERROR: Installation failed on %d device(s):\n' "${#failures[@]}" >&2
  printf '  - %s\n' "${failures[@]}" >&2
  exit 1
fi
