#!/usr/bin/env bash
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
BUILD_ONLY=false
case "${1:-}" in
  "") ;;
  --build-only) BUILD_ONLY=true ;;
  --help|-h)
    cat <<'EOF'
Usage: build-production-payment-gateway-apk.sh [--build-only]

Builds and verifies the signed production Payment Gateway APK. By default it
uploads the APK to /opt/bakaroo/payment-gateway/ on SERVER and verifies the
public download at https://bingo.bakaroo.com/download-payment-gateway-apk.
Use --build-only to skip the upload.

Uses the existing Player release signing configuration in
bingo-player/android/key.properties. Uploads also require SERVER and SSH_KEY.
EOF
    exit 0
    ;;
  *) echo 'Usage: build-production-payment-gateway-apk.sh [--build-only]' >&2; exit 64 ;;
esac

GATEWAY_ROOT="$ROOT/bingo-payment-gateway"
GRADLE_FILE="$GATEWAY_ROOT/app/build.gradle.kts"
ARTIFACT_DIR="$ROOT/deployment/mobile/artifacts/payment-gateway"
DOWNLOAD_URL="https://bingo.bakaroo.com/download-payment-gateway-apk"
REMOTE_DIRECTORY="/opt/bakaroo/payment-gateway"
EXPECTED_BACKEND="https://api.bingo.bakaroo.com"

[[ -f "$GRADLE_FILE" ]] || { echo 'Payment Gateway Gradle project was not found.' >&2; exit 1; }
grep -Fq "applicationId = \"com.bakaroo.bingogateway\"" "$GRADLE_FILE" || {
  echo 'Unexpected Payment Gateway production application ID configuration.' >&2; exit 1;
}
python3 - "$GRADLE_FILE" "$EXPECTED_BACKEND" <<'PY'
import re
import sys
from pathlib import Path

source = Path(sys.argv[1]).read_text(encoding='utf-8')
match = re.search(r'create\("prod"\)\s*\{(?P<body>.*?)\n\s*\}', source, re.S)
if not match or sys.argv[2] not in match.group('body'):
    raise SystemExit('The production gateway flavor is not pinned to the production Bingo backend.')
if 'applicationId = "com.bakaroo.bingogateway"' not in source:
    raise SystemExit('Unexpected Payment Gateway production application ID configuration.')
PY

[[ -s "$ROOT/bingo-player/android/key.properties" ]] || {
  echo 'The Player release signing configuration is missing; refusing to create or substitute a signing key.' >&2
  exit 1
}

mkdir -p "$ARTIFACT_DIR"
(
  cd "$GATEWAY_ROOT"
  ./gradlew --no-daemon :app:assembleProdRelease
)

APK_PATH="$GATEWAY_ROOT/app/build/outputs/apk/prod/release/app-prod-release.apk"
[[ -s "$APK_PATH" ]] || { echo "Production APK was not generated at $APK_PATH." >&2; exit 1; }

find_sdk_tool() {
  local tool="$1" candidate sdk_root
  if command -v "$tool" >/dev/null 2>&1; then command -v "$tool"; return 0; fi
  for sdk_root in "${ANDROID_SDK_ROOT:-}" "${ANDROID_HOME:-}" "$HOME/Library/Android/sdk"; do
    [[ -n "$sdk_root" ]] || continue
    if [[ -x "$sdk_root/cmdline-tools/latest/bin/$tool" ]]; then echo "$sdk_root/cmdline-tools/latest/bin/$tool"; return 0; fi
    if [[ -d "$sdk_root/build-tools" ]]; then
      candidate="$(find "$sdk_root/build-tools" -type f -name "$tool" -perm -111 2>/dev/null | sort -V | tail -n 1)"
      [[ -n "$candidate" ]] && { echo "$candidate"; return 0; }
    fi
  done
  return 1
}

AAPT="$(find_sdk_tool aapt)" || { echo 'Android SDK aapt is required to verify the APK.' >&2; exit 1; }
APKSIGNER="$(find_sdk_tool apksigner)" || { echo 'Android SDK apksigner is required to verify production signing.' >&2; exit 1; }
BADGING="$("$AAPT" dump badging "$APK_PATH")"
PACKAGE_ID="$(sed -n "s/^package: name='\\([^']*\\)'.*/\\1/p" <<< "$BADGING")"
VERSION_NAME="$(sed -n "s/^package:.*versionName='\\([^']*\\)'.*/\\1/p" <<< "$BADGING")"
VERSION_CODE="$(sed -n "s/^package:.*versionCode='\\([^']*\\)'.*/\\1/p" <<< "$BADGING")"
[[ "$PACKAGE_ID" == com.bakaroo.bingogateway ]] || { echo "Unexpected APK package ID: $PACKAGE_ID" >&2; exit 1; }
[[ "$VERSION_NAME" =~ ^[0-9]+\.[0-9]+(\.[0-9]+)?$ ]] || { echo "Unexpected production version name: $VERSION_NAME" >&2; exit 1; }
[[ "$VERSION_CODE" =~ ^[1-9][0-9]*$ ]] || { echo "Unexpected production version code: $VERSION_CODE" >&2; exit 1; }
"$APKSIGNER" verify --verbose "$APK_PATH" >/dev/null
SIGNER_SHA256="$("$APKSIGNER" verify --print-certs "$APK_PATH" | sed -n 's/^Signer #1 certificate SHA-256 digest: //p' | tr '[:upper:]' '[:lower:]' | tr -d ':')"
[[ "$SIGNER_SHA256" == c93eba729d142ac0d5d7c4758e8dac0073070465e84d34a1f5fd877d7347c7fe ]] || {
  echo 'Production APK signature does not match the established Player release signing key.' >&2
  exit 1
}

VERSIONED_APK="$ARTIFACT_DIR/bingo-payment-gateway-android-v${VERSION_NAME}+${VERSION_CODE}.apk"
cp "$APK_PATH" "$VERSIONED_APK"
(cd "$ARTIFACT_DIR" && shasum -a 256 "$(basename "$VERSIONED_APK")" > "$(basename "$VERSIONED_APK").sha256")
APK_SHA256="$(shasum -a 256 "$VERSIONED_APK" | awk '{print $1}')"
printf 'Verified production APK: %s\nPackage: %s\nVersion: %s+%s\nSigner: matches Player release key\nSHA-256: %s\n' \
  "$VERSIONED_APK" "$PACKAGE_ID" "$VERSION_NAME" "$VERSION_CODE" "$APK_SHA256"

if [[ "$BUILD_ONLY" == true ]]; then
  printf 'Build-only mode: upload skipped.\n'
  exit 0
fi

read_env_setting() {
  python3 - "$1" "$2" <<'PY'
import sys
from pathlib import Path

path = Path(sys.argv[1])
key = sys.argv[2]
if not path.is_file():
    raise SystemExit(0)
for line in path.read_text(encoding='utf-8').splitlines():
    name, separator, value = line.partition('=')
    if separator and name.strip() == key:
        value = value.strip()
        if len(value) >= 2 and value[0] == value[-1] and value[0] in "'\"":
            value = value[1:-1]
        if '\n' in value or '\r' in value or '\x00' in value:
            raise SystemExit(f'{key} must be a single-line value.')
        print(value, end='')
        break
PY
}

SERVER="${SERVER:-$(read_env_setting "$ROOT/bingo-backend/.env" prod-host)}"
SSH_KEY="${SSH_KEY:-$(read_env_setting "$ROOT/bingo-backend/.env" ssh-key)}"
if [[ -n "$SERVER" && "$SERVER" != *@* ]]; then SERVER="ubuntu@$SERVER"; fi
: "${SERVER:?Set SERVER to the production SSH target, for example deploy@host}"
: "${SSH_KEY:?Set SSH_KEY to the production deployment SSH private key path}"
[[ -f "$SSH_KEY" ]] || { echo 'SSH_KEY file does not exist.' >&2; exit 1; }
source "$ROOT/deployment/lib/pinned-ssh-host.sh"
configure_pinned_ssh_host "$SERVER" "${DEPLOY_SSH_KNOWN_HOSTS_FILE:-$HOME/.ssh/known_hosts}"

REMOTE_STAGE="$(ssh "${SSH_OPTIONS[@]}" -o ConnectTimeout=20 -i "$SSH_KEY" "$SERVER" '
  set -euo pipefail
  staging_directory=/opt/bingo-deploy
  sudo -n install -d -o "$(id -un)" -g "$(id -gn)" -m 700 "$staging_directory"
  mktemp -d "$staging_directory/payment-gateway.XXXXXXXX"
')"
[[ "$REMOTE_STAGE" =~ ^/opt/bingo-deploy/payment-gateway\.[a-zA-Z0-9]+$ ]] || {
  echo 'Remote staging directory response was invalid.' >&2; exit 1;
}

cleanup_remote_stage() {
  local status=$?
  trap - EXIT
  ssh "${SSH_OPTIONS[@]}" -i "$SSH_KEY" "$SERVER" "rm -rf '$REMOTE_STAGE'" >/dev/null 2>&1 || true
  exit "$status"
}
trap cleanup_remote_stage EXIT

scp "${SSH_OPTIONS[@]}" -i "$SSH_KEY" "$VERSIONED_APK" "$SERVER:$REMOTE_STAGE/payment-gateway.apk"
ssh "${SSH_OPTIONS[@]}" -i "$SSH_KEY" "$SERVER" \
  "sudo -n bash -s -- '$REMOTE_STAGE' '$REMOTE_DIRECTORY' '$(basename "$VERSIONED_APK")'" <<'REMOTE'
set -euo pipefail
stage="$1"
destination="$2"
versioned_name="$3"
[[ "$versioned_name" =~ ^bingo-payment-gateway-android-v[0-9]+\.[0-9]+(\.[0-9]+)?\+[1-9][0-9]*\.apk$ ]]
install -d -o root -g www-data -m 0755 "$destination"
for item in payment-gateway.apk "${versioned_name}"; do
  temporary="$destination/.${item}.uploading"
  install -o root -g www-data -m 0644 "$stage/payment-gateway.apk" "$temporary"
  mv -f "$temporary" "$destination/$item"
done
(cd "$destination" && sha256sum payment-gateway.apk > .payment-gateway.apk.sha256.uploading)
chown root:www-data "$destination/.payment-gateway.apk.sha256.uploading"
chmod 0644 "$destination/.payment-gateway.apk.sha256.uploading"
mv -f "$destination/.payment-gateway.apk.sha256.uploading" "$destination/payment-gateway.apk.sha256"
REMOTE

PUBLIC_SHA256="$(curl --fail --silent --show-error --location --max-time 180 "$DOWNLOAD_URL" | shasum -a 256 | awk '{print $1}')"
[[ "$PUBLIC_SHA256" == "$APK_SHA256" ]] || {
  echo 'Public download verification failed: served APK does not match the locally built APK.' >&2
  exit 1
}
printf 'Uploaded to %s/%s\nPublic download link: %s\nPublic SHA-256: %s\n' \
  "$REMOTE_DIRECTORY" "$(basename "$VERSIONED_APK")" "$DOWNLOAD_URL" "$PUBLIC_SHA256"
