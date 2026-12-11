#!/usr/bin/env bash
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
: "${SERVER:?Set SERVER to user@host}"
: "${SSH_KEY:?Set SSH_KEY}"
[[ -f "$SSH_KEY" ]] || { echo 'SSH key not found' >&2; exit 1; }
source "$ROOT/deployment/lib/pinned-ssh-host.sh"
configure_pinned_ssh_host "$SERVER" "${DEPLOY_SSH_KNOWN_HOSTS_FILE:-${RUNNER_TEMP:-${TMPDIR:-/tmp}}/bingo-known_hosts}"

DEPLOY_ENVIRONMENT="${DEPLOY_ENVIRONMENT:-prod}"
case "$DEPLOY_ENVIRONMENT" in
  test) expected_database=bingotest; expected_port=8091; scheduler_enabled=true ;;
  prod) expected_database=bingo; expected_port=8081; scheduler_enabled=false ;;
  *) echo 'DEPLOY_ENVIRONMENT must be test or prod.' >&2; exit 64 ;;
esac
[[ "${MYSQL_DATABASE:-$expected_database}" == "$expected_database" ]] ||
  { echo "MYSQL_DATABASE must be $expected_database for $DEPLOY_ENVIRONMENT." >&2; exit 1; }
[[ "${SERVER_PORT:-$expected_port}" == "$expected_port" ]] ||
  { echo "SERVER_PORT must be $expected_port for $DEPLOY_ENVIRONMENT." >&2; exit 1; }
[[ "${MYSQL_SSL_MODE:-}" == 'VERIFY_IDENTITY' ]] ||
  { echo 'Batch deployment requires MYSQL_SSL_MODE=VERIFY_IDENTITY.' >&2; exit 1; }
[[ "${MYSQL_ALLOW_PUBLIC_KEY_RETRIEVAL:-}" == 'false' ]] ||
  { echo 'Batch deployment requires MYSQL_ALLOW_PUBLIC_KEY_RETRIEVAL=false.' >&2; exit 1; }

export BINGO_BATCH_SCHEDULER_ENABLED="$scheduler_enabled"

for name in MYSQL_HOST MYSQL_USER MYSQL_PASSWORD BINGO_BATCH_SERVICE_TOKEN BINGO_BATCH_BACKEND_TOKEN; do
  [[ -n "${!name:-}" ]] || { echo "$name is required to deploy bingo-batch." >&2; exit 64; }
done
[[ ${#BINGO_BATCH_SERVICE_TOKEN} -ge 32 && ${#BINGO_BATCH_BACKEND_TOKEN} -ge 32 ]] ||
  { echo 'Batch service tokens must each contain at least 32 characters.' >&2; exit 64; }

jar="$ROOT/bingo-batch/target/bingo-batch-0.0.1-SNAPSHOT.jar"
if [[ ! -f "$jar" ]]; then
  (cd "$ROOT/bingo-batch" && mvn -B -Dmaven.test.skip=true package)
fi
[[ -f "$jar" ]] || { echo 'Bingo batch JAR not found' >&2; exit 1; }

work_root="${RUNNER_TEMP:-${TMPDIR:-/tmp}}"
if ! mkdir -p "$work_root" 2>/dev/null || [[ ! -w "$work_root" ]]; then
  work_root="$ROOT/.tmp"
  mkdir -p "$work_root"
fi
work="$(mktemp -d "$work_root/bingo-batch.XXXXXXXX")"
trap 'rm -rf "$work"' EXIT
umask 077
python3 - "$work/batch.env" <<'PYENV'
import os
import sys

settings = {
    'MYSQL_HOST': os.environ['MYSQL_HOST'],
    'MYSQL_PORT': os.environ.get('MYSQL_PORT') or '3306',
    'MYSQL_DATABASE': os.environ['MYSQL_DATABASE'],
    'MYSQL_USER': os.environ['MYSQL_USER'],
    'MYSQL_PASSWORD': os.environ['MYSQL_PASSWORD'],
    'MYSQL_SSL_MODE': os.environ['MYSQL_SSL_MODE'],
    'MYSQL_ALLOW_PUBLIC_KEY_RETRIEVAL': os.environ['MYSQL_ALLOW_PUBLIC_KEY_RETRIEVAL'],
    'BINGO_BATCH_SERVICE_TOKEN': os.environ['BINGO_BATCH_SERVICE_TOKEN'],
    'BINGO_BATCH_BACKEND_TOKEN': os.environ['BINGO_BATCH_BACKEND_TOKEN'],
    'BINGO_BATCH_DATASOURCE_URL': (
        'jdbc:mysql://' + os.environ['MYSQL_HOST'] + ':' + (os.environ.get('MYSQL_PORT') or '3306')
        + '/' + os.environ['MYSQL_DATABASE']
        + '?createDatabaseIfNotExist=false&sslMode=' + os.environ['MYSQL_SSL_MODE']
        + '&allowPublicKeyRetrieval=' + os.environ['MYSQL_ALLOW_PUBLIC_KEY_RETRIEVAL']
        + '&serverTimezone=UTC'
    ),
    'BINGO_BATCH_BACKEND_URL': 'http://127.0.0.1:' + os.environ['SERVER_PORT'],
    'BINGO_BATCH_SERVER_ADDRESS': '127.0.0.1',
    'BINGO_BATCH_SERVER_PORT': '8092',
    'BINGO_BATCH_SCHEDULER_ENABLED': os.environ['BINGO_BATCH_SCHEDULER_ENABLED'],
    'SPRING_PROFILES_ACTIVE': os.environ.get('SPRING_PROFILES_ACTIVE') or 'prod',
    'JAVA_TOOL_OPTIONS': os.environ.get('JAVA_TOOL_OPTIONS') or '-Xms128m -Xmx384m',
    'BINGO_ENV_IMPORT': '',
}
with open(sys.argv[1], 'w') as stream:
    for key, value in settings.items():
        if any(char in value for char in ('\n', '\r', '\x00')):
            raise SystemExit('Multiline runtime setting: ' + key)
        stream.write(key + '="' + value.replace('\\', '\\\\').replace('"', '\\"') + '"\n')
PYENV

remote="$(ssh "${SSH_OPTIONS[@]}" -o ConnectTimeout=20 -i "$SSH_KEY" "$SERVER" '
  set -e
  umask 077
  staging_directory=/opt/bingo-deploy
  sudo -n install -d -o "$(id -un)" -g "$(id -gn)" -m 700 "$staging_directory"
  mktemp -d "$staging_directory/batch.XXXXXXXX"
')"
[[ "$remote" =~ ^/opt/bingo-deploy/batch\.[a-zA-Z0-9]+$ ]]
cleanup() {
  status=$?
  trap - EXIT
  ssh "${SSH_OPTIONS[@]}" -i "$SSH_KEY" "$SERVER" "rm -rf '$remote'" || status=1
  rm -rf "$work"
  exit "$status"
}
trap cleanup EXIT
scp "${SSH_OPTIONS[@]}" -i "$SSH_KEY" "$jar" "$SERVER:$remote/batch.jar"
scp "${SSH_OPTIONS[@]}" -i "$SSH_KEY" "$work/batch.env" "$ROOT/deployment/aws/bingo-batch.service" "$SERVER:$remote/"
ssh "${SSH_OPTIONS[@]}" -i "$SSH_KEY" "$SERVER" "sudo -n bash -s -- '$remote'" <<'REMOTE'
set -euo pipefail
incoming="$1"
java -version
[[ "$(java -version 2>&1)" == *'"25'* ]] || { echo 'Java 25 is required' >&2; exit 1; }
id bingo >/dev/null 2>&1 || useradd --system --home /opt/bingo --shell /usr/sbin/nologin bingo
install -d -o bingo -g bingo -m 755 /opt/bingo /opt/bingo/logs
install -d -o root -g root -m 755 /opt/bingo/runtime
install -o root -g root -m 600 "$incoming/batch.env" /opt/bingo/batch.env
install -o bingo -g bingo -m 640 "$incoming/batch.jar" /opt/bingo/batch.jar
install -o root -g root -m 644 "$incoming/bingo-batch.service" /etc/systemd/system/bingo-batch.service
systemctl daemon-reload
systemctl enable bingo-batch
systemctl restart bingo-batch
for attempt in $(seq 1 60); do
  if curl --fail --silent --show-error --max-time 3 http://127.0.0.1:8092/actuator/health >/dev/null; then
    echo 'Bingo batch health check passed.'
    exit 0
  fi
  sleep 2
done
systemctl status bingo-batch --no-pager || true
journalctl -u bingo-batch -n 100 --no-pager || true
echo 'Bingo batch health check failed.' >&2
exit 1
REMOTE
