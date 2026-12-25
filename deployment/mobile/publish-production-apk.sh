#!/usr/bin/env bash
set -euo pipefail

APK_PATH="${1:?Usage: publish-production-apk.sh <versioned-apk> <compatibility-report>}"
REPORT_PATH="${2:?Usage: publish-production-apk.sh <versioned-apk> <compatibility-report>}"
API_BASE_URL="${PRODUCTION_API_BASE_URL:-https://api.bingo.bakaroo.com}"
ADMIN_EMAIL="${APK_PUBLISH_ADMIN_EMAIL:?APK_PUBLISH_ADMIN_EMAIL must be set to the production APK publisher account}"
ADMIN_PASSWORD="${APK_PUBLISH_ADMIN_PASSWORD:?APK_PUBLISH_ADMIN_PASSWORD must be set to the production APK publisher account password}"

[[ -s "$APK_PATH" && -s "$REPORT_PATH" ]] || { echo 'APK and compatibility report must exist.' >&2; exit 1; }
[[ "$API_BASE_URL" =~ ^https://[a-zA-Z0-9.-]+(:[0-9]+)?$ ]] || {
  echo 'The production API base URL must be an HTTPS origin.' >&2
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

temporary_directory="$(mktemp -d)"
trap 'rm -rf "$temporary_directory"' EXIT
chmod 700 "$temporary_directory"
login_request="$temporary_directory/login.json"
login_response="$temporary_directory/login-response.json"
upload_response="$temporary_directory/upload-response.json"

APK_PUBLISH_ADMIN_EMAIL="$ADMIN_EMAIL" APK_PUBLISH_ADMIN_PASSWORD="$ADMIN_PASSWORD" \
python3 - > "$login_request" <<'PY'
import json
import os
print(json.dumps({
    'email': os.environ['APK_PUBLISH_ADMIN_EMAIL'],
    'password': os.environ['APK_PUBLISH_ADMIN_PASSWORD'],
}))
PY
chmod 600 "$login_request"

curl --silent --show-error --fail-with-body \
  --connect-timeout 15 --max-time 60 \
  -H 'Content-Type: application/json' \
  --data-binary "@$login_request" \
  "$API_BASE_URL/api/v1/admin/login" > "$login_response"

access_token="$(python3 - "$login_response" <<'PY'
import json
import sys
from pathlib import Path
response = json.loads(Path(sys.argv[1]).read_text(encoding='utf-8'))
token = response.get('accessToken', '')
if not isinstance(token, str) or not token:
    raise SystemExit('Admin login response did not contain an access token.')
print(token)
PY
)"

curl --silent --show-error --fail-with-body \
  --connect-timeout 15 --max-time 600 \
  -H "Authorization: Bearer $access_token" \
  -F "file=@$APK_PATH;type=application/vnd.android.package-archive" \
  "$API_BASE_URL/api/v1/admin/player-app/apk" > "$upload_response"
unset access_token

python3 - "$upload_response" "$APP_VERSION" "$BUILD_NUMBER" "$APK_SHA256" "$APK_SIZE" <<'PY'
import json
import sys
from pathlib import Path

response = json.loads(Path(sys.argv[1]).read_text(encoding='utf-8'))
expected = {
    'fileName': f'bingo-player-android-v{sys.argv[2]}+{sys.argv[3]}.apk',
    'sha256': sys.argv[4],
    'sizeBytes': int(sys.argv[5]),
}
if response.get('enabled') is not True or response.get('available') is not True:
    raise SystemExit('Admin API did not report an available APK release.')
for field, value in expected.items():
    if response.get(field) != value:
        raise SystemExit(f'Admin API published APK metadata does not match the build ({field}).')
print(f"Published {expected['fileName']} through the Admin APK upload endpoint.")
PY
