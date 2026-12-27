#!/usr/bin/env bash
set -euo pipefail

AVDS=(Pixel_6 Pixel_7 Pixel_8 Pixel_8_Pro Pixel_9 Pixel_9_Pro_XL)
BOOT_TIMEOUT_SECONDS="${ANDROID_EMULATOR_BOOT_TIMEOUT_SECONDS:-300}"
SDK_ROOT="${ANDROID_SDK_ROOT:-${ANDROID_HOME:-}}"

if [[ -z "$SDK_ROOT" ]]; then
  for candidate in "$HOME/Library/Android/sdk" "$HOME/Android/Sdk"; do
    if [[ -d "$candidate" ]]; then
      SDK_ROOT="$candidate"
      break
    fi
  done
fi

if [[ -z "$SDK_ROOT" || ! -x "$SDK_ROOT/emulator/emulator" || ! -x "$SDK_ROOT/platform-tools/adb" ]]; then
  echo 'ERROR: Android SDK emulator and platform tools were not found. Set ANDROID_SDK_ROOT.' >&2
  exit 1
fi

EMULATOR="$SDK_ROOT/emulator/emulator"
ADB="$SDK_ROOT/platform-tools/adb"
AVAILABLE_AVDS="$("$EMULATOR" -list-avds)"

find_serial_for_avd() {
  local avd_name="$1"
  local serial state running_name

  while read -r serial state; do
    [[ "$serial" =~ ^emulator-[0-9]+$ && "$state" == 'device' ]] || continue
    running_name="$("$ADB" -s "$serial" emu avd name 2>/dev/null | tr -d '\r' | sed -n '1p' || true)"
    if [[ "$running_name" == "$avd_name" ]]; then
      printf '%s\n' "$serial"
      return 0
    fi
  done < <("$ADB" devices | awk 'NR > 1 {print $1, $2}')
  return 1
}

for avd in "${AVDS[@]}"; do
  if ! grep -Fxq "$avd" <<<"$AVAILABLE_AVDS"; then
    echo "ERROR: Required AVD '$avd' is not configured. Create it in Android Studio Device Manager first." >&2
    exit 1
  fi
done

for avd in "${AVDS[@]}"; do
  serial="$(find_serial_for_avd "$avd" || true)"
  if [[ -n "$serial" ]]; then
    boot_state="$("$ADB" -s "$serial" shell getprop sys.boot_completed 2>/dev/null | tr -d '\r' || true)"
    if [[ "$boot_state" == '1' ]]; then
      printf '%s is already booted (%s).\n' "$avd" "$serial"
      continue
    fi
    printf 'Waiting for %s (%s) to finish booting...\n' "$avd" "$serial"
  else
    log_file="${TMPDIR:-/tmp}/${avd}.emulator.log"
    printf 'Starting %s... (emulator log: %s)\n' "$avd" "$log_file"
    nohup "$EMULATOR" -avd "$avd" -no-audio -no-boot-anim >"$log_file" 2>&1 </dev/null &
  fi

  deadline=$((SECONDS + BOOT_TIMEOUT_SECONDS))
  while (( SECONDS < deadline )); do
    serial="$(find_serial_for_avd "$avd" || true)"
    if [[ -n "$serial" ]]; then
      boot_state="$("$ADB" -s "$serial" shell getprop sys.boot_completed 2>/dev/null | tr -d '\r' || true)"
      if [[ "$boot_state" == '1' ]]; then
        printf '%s booted (%s).\n' "$avd" "$serial"
        break
      fi
    fi
    sleep 2
  done

  if (( SECONDS >= deadline )); then
    echo "ERROR: $avd did not finish booting within ${BOOT_TIMEOUT_SECONDS}s." >&2
    exit 1
  fi
done

echo 'All requested Pixel emulators are ready.'
