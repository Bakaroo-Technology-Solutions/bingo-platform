#!/usr/bin/env bash
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
APK_PATH="${1:?Usage: publish-production-apk.sh <versioned-apk> <compatibility-report>}"
REPORT_PATH="${2:?Usage: publish-production-apk.sh <versioned-apk> <compatibility-report>}"
SERVER="${SERVER:?SERVER must be set to the production SSH target}"
SSH_KEY="${SSH_KEY:?SSH_KEY must point to the configured production SSH key}"
KNOWN_HOSTS="${DEPLOY_SSH_KNOWN_HOSTS_FILE:?Pinned SSH known-hosts file is required}"
RUN_ID="${GITHUB_RUN_ID:-0}"
RUN_ATTEMPT="${GITHUB_RUN_ATTEMPT:-1}"

[[ -s "$APK_PATH" && -s "$REPORT_PATH" ]] || { echo 'APK and compatibility report must exist.' >&2; exit 1; }
[[ "$RUN_ID" =~ ^[0-9]+$ && "$RUN_ATTEMPT" =~ ^[0-9]+$ ]] || {
  echo 'GitHub run identifiers must be numeric.' >&2
  exit 1
}

read -r APP_VERSION BUILD_NUMBER APK_SHA256 APK_SIZE < <(python3 - "$APK_PATH" "$REPORT_PATH" <<'PY'
import hashlib
import json
import re
import sys
from pathlib import Path

apk = Path(sys.argv[1])
report = json.loads(Path(sys.argv[2]).read_text(encoding='utf-8'))
version = report.get('version', '')
build = str(report.get('version_code', ''))
if not re.fullmatch(r'[0-9]+(?:\.[0-9]+){1,2}', version):
    raise SystemExit('Compatibility report has an invalid app version.')
if not re.fullmatch(r'[1-9][0-9]*', build):
    raise SystemExit('Compatibility report has an invalid build number.')
if report.get('package') != 'com.bakaroo.bingo_app' or report.get('min_sdk') != 24:
    raise SystemExit('Compatibility report does not describe the production Player APK.')
if report.get('signer_sha256') != 'c93eba729d142ac0d5d7c4758e8dac0073070465e84d34a1f5fd877d7347c7fe':
    raise SystemExit('Compatibility report signing certificate does not match the pinned Player release key.')
digest = hashlib.sha256(apk.read_bytes()).hexdigest()
if report.get('sha256') != digest:
    raise SystemExit('Compatibility report checksum does not match the APK.')
size = apk.stat().st_size
if size <= 0 or size > 100 * 1024 * 1024:
    raise SystemExit('APK must be 100 MB or smaller.')
print(version, build, digest, size)
PY
)

TRANSFER_TOKEN="$(python3 -c 'import secrets; print(secrets.token_hex(16))')"
REMOTE_APK="/tmp/bingo-player-android-${RUN_ID}-${RUN_ATTEMPT}-${TRANSFER_TOKEN}.apk"
source "$ROOT/deployment/lib/pinned-ssh-host.sh"
configure_pinned_ssh_host "$SERVER" "$KNOWN_HOSTS"
scp "${SSH_OPTIONS[@]}" -i "$SSH_KEY" "$APK_PATH" "$SERVER:$REMOTE_APK"

ssh "${SSH_OPTIONS[@]}" -i "$SSH_KEY" "$SERVER" "sudo -n bash -s -- '$REMOTE_APK' '$APP_VERSION' '$BUILD_NUMBER' '$APK_SHA256' '$RUN_ID-$RUN_ATTEMPT'" <<'REMOTE'
set -euo pipefail
incoming="$1"
app_version="$2"
build_number="$3"
expected_sha256="$4"
run_suffix="$5"
apk_root=/opt/bingo-apk
apk_name="bingo-player-android-v${app_version}+${build_number}.apk"
versioned_apk="$apk_root/$apk_name"
current_apk="$apk_root/bingo-player-android.apk"
backup_directory="$apk_root/backups"
temporary_apk="$apk_root/.${apk_name}.${run_suffix}.tmp"
temporary_alias="$apk_root/.bingo-player-android-current-${run_suffix}.tmp"
temporary_backup=''

[[ "$app_version" =~ ^[0-9]+(\.[0-9]+){1,2}$ ]] || { echo 'Invalid APK app version.' >&2; exit 1; }
[[ "$build_number" =~ ^[1-9][0-9]*$ ]] || { echo 'Invalid APK build number.' >&2; exit 1; }
[[ "$expected_sha256" =~ ^[a-f0-9]{64}$ ]] || { echo 'Invalid APK checksum.' >&2; exit 1; }
[[ "$run_suffix" =~ ^[0-9]+-[0-9]+$ ]] || { echo 'Invalid publish run identifier.' >&2; exit 1; }
[[ "$incoming" =~ ^/tmp/bingo-player-android-[0-9]+-[0-9]+-[a-f0-9]{32}\.apk$ && -f "$incoming" && ! -L "$incoming" ]] || {
  echo 'The staged APK is missing or has an invalid path.' >&2
  exit 1
}
trap 'rm -f -- "$incoming" "$temporary_apk" "$temporary_alias"; if [[ -n "$temporary_backup" ]]; then rm -f -- "$temporary_backup"; fi' EXIT

actual_size="$(stat -c '%s' "$incoming")"
[[ "$actual_size" =~ ^[0-9]+$ ]] && (( actual_size > 0 && actual_size <= 104857600 )) || {
  echo 'APK must be 100 MB or smaller.' >&2
  exit 1
}
actual_sha256="$(sha256sum "$incoming" | awk '{print $1}')"
[[ "$actual_sha256" == "$expected_sha256" ]] || { echo 'Staged APK checksum changed during transfer.' >&2; exit 1; }

install -d -o bingo -g bingo -m 755 "$apk_root" "$backup_directory"
if [[ -e "$versioned_apk" || -L "$versioned_apk" ]]; then
  [[ -f "$versioned_apk" && ! -L "$versioned_apk" ]] || { echo 'Versioned APK path is not a regular file.' >&2; exit 1; }
  existing_sha256="$(sha256sum "$versioned_apk" | awk '{print $1}')"
  [[ "$existing_sha256" == "$expected_sha256" ]] || {
    echo 'An APK with this version and build number already exists with different contents.' >&2
    exit 1
  }
fi

if [[ -L "$current_apk" ]]; then
  current_name="$(readlink -- "$current_apk")"
  [[ "$current_name" =~ ^bingo-player-android-v[0-9]+(\.[0-9]+){1,2}\+[0-9]+\.apk$ ]] || {
    echo 'Current APK link does not point to a versioned release.' >&2
    exit 1
  }
  current_target="$apk_root/$current_name"
  [[ -f "$current_target" && ! -L "$current_target" ]] || { echo 'Current APK release is missing.' >&2; exit 1; }
elif [[ -f "$current_apk" ]]; then
  target_marker="$apk_root/.bingo-player-android-current"
  if [[ -e "$target_marker" ]]; then
    [[ -f "$target_marker" && ! -L "$target_marker" ]] || {
      echo 'Current APK target marker is not a regular file.' >&2
      exit 1
    }
    current_name="$(cat "$target_marker")"
    [[ "$current_name" =~ ^bingo-player-android-v[0-9]+(\.[0-9]+){1,2}\+[0-9]+\.apk$ ]] || {
      echo 'Current APK target marker does not name a versioned release.' >&2
      exit 1
    }
    current_target="$apk_root/$current_name"
    [[ -f "$current_target" && ! -L "$current_target" ]] || { echo 'Current APK release is missing.' >&2; exit 1; }
  else
    current_target="$current_apk"
  fi
elif [[ -e "$current_apk" ]]; then
  echo 'Current APK path is not a regular file or release link.' >&2
  exit 1
else
  current_target=''
fi

if [[ -n "${current_name:-}" ]]; then
  if [[ "$current_name" == "$apk_name" ]]; then
    current_sha256="$(sha256sum "$current_target" | awk '{print $1}')"
    if [[ "$current_sha256" == "$expected_sha256" ]]; then
      echo "$apk_name is already the current production APK."
      exit 0
    fi
    echo 'The current release has this version and build number with different contents.' >&2
    exit 1
  fi
  [[ "$current_name" =~ \+([0-9]+)\.apk$ ]] || { echo 'Could not read the current APK build number.' >&2; exit 1; }
  current_build_number="${BASH_REMATCH[1]}"
  if (( build_number <= current_build_number )); then
    echo "Refusing to replace APK build $current_build_number with stale build $build_number." >&2
    exit 1
  fi
fi

if [[ ! -e "$versioned_apk" ]]; then
  install -o bingo -g bingo -m 644 "$incoming" "$temporary_apk"
  mv -T "$temporary_apk" "$versioned_apk"
fi

if [[ -n "$current_target" ]]; then
  timestamp="$(date -u +%Y%m%dT%H%M%S%3NZ)"
  backup="$backup_directory/bingo-player-android-${timestamp}-${run_suffix}.apk"
  temporary_backup="$backup_directory/.bingo-player-android-backup-${run_suffix}.tmp"
  install -o bingo -g bingo -m 600 "$current_target" "$temporary_backup"
  mv -T "$temporary_backup" "$backup"
  temporary_backup=''
fi

ln -s "$apk_name" "$temporary_alias"
chown -h bingo:bingo "$temporary_alias"
mv -Tf "$temporary_alias" "$current_apk"
chown bingo:bingo "$versioned_apk"
chmod 644 "$versioned_apk"
echo "Published $apk_name to $current_apk (sha256 $expected_sha256)."
REMOTE
