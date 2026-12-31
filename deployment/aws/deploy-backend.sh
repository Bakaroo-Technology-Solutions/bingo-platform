#!/usr/bin/env bash
set -euo pipefail
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
: "${DEPLOY_ENVIRONMENT:?Explicitly set DEPLOY_ENVIRONMENT to qa or prod}"
case "$DEPLOY_ENVIRONMENT" in
  qa|prod) ;;
  *) echo 'DEPLOY_ENVIRONMENT must be qa or prod.' >&2; exit 64 ;;
esac
if [[ "$DEPLOY_ENVIRONMENT" == qa ]]; then
  echo 'Hosted test backend deployment is disabled until it uses an isolated qa profile; no deployment was attempted.' >&2
  exit 64
fi
DEPLOY_REUSE_REMOTE_ENV="${DEPLOY_REUSE_REMOTE_ENV:-false}"
case "$DEPLOY_REUSE_REMOTE_ENV" in
  true|false) ;;
  *) echo 'DEPLOY_REUSE_REMOTE_ENV must be true or false.' >&2; exit 64 ;;
esac
if [[ "$DEPLOY_REUSE_REMOTE_ENV" != true ]]; then
  python3 "$ROOT/deployment/aws/validate-config.py"
fi
: "${SERVER:?Set SERVER to user@host}"
: "${SSH_KEY:?Set SSH_KEY}"
[[ -f "$SSH_KEY" ]] || { echo 'SSH key not found' >&2; exit 1; }
source "$ROOT/deployment/lib/pinned-ssh-host.sh"
configure_pinned_ssh_host "$SERVER" "${DEPLOY_SSH_KNOWN_HOSTS_FILE:-${RUNNER_TEMP:-${TMPDIR:-/tmp}}/bingo-known_hosts}"
case "$DEPLOY_ENVIRONMENT" in
  qa) expected_database=bingotest; expected_port=8091; expected_ssl_mode=VERIFY_IDENTITY; allow_public_key_retrieval=false ;;
  prod) expected_database=bingo; expected_port=8081; expected_ssl_mode=VERIFY_IDENTITY; allow_public_key_retrieval=false ;;
  *) echo 'DEPLOY_ENVIRONMENT must be qa or prod.' >&2; exit 64 ;;
esac
if [[ "$DEPLOY_REUSE_REMOTE_ENV" == true ]]; then
  MYSQL_SSL_MODE="${MYSQL_SSL_MODE:-$expected_ssl_mode}"
  MYSQL_ALLOW_PUBLIC_KEY_RETRIEVAL="${MYSQL_ALLOW_PUBLIC_KEY_RETRIEVAL:-$allow_public_key_retrieval}"
  export MYSQL_SSL_MODE MYSQL_ALLOW_PUBLIC_KEY_RETRIEVAL
fi
if [[ "${MYSQL_SSL_MODE:-}" != "$expected_ssl_mode" ]]; then
  echo "MYSQL_SSL_MODE must be explicitly set to $expected_ssl_mode for $DEPLOY_ENVIRONMENT." >&2
  exit 64
fi
if [[ "${MYSQL_ALLOW_PUBLIC_KEY_RETRIEVAL:-}" != "$allow_public_key_retrieval" ]]; then
  echo "MYSQL_ALLOW_PUBLIC_KEY_RETRIEVAL must be explicitly set to $allow_public_key_retrieval for $DEPLOY_ENVIRONMENT." >&2
  exit 64
fi
if [[ -n "${MYSQL_DATABASE:-}" && "$MYSQL_DATABASE" != "$expected_database" ]]; then
  echo "MYSQL_DATABASE must be $expected_database for the $DEPLOY_ENVIRONMENT deployment." >&2
  exit 1
fi
if [[ -n "${SERVER_PORT:-}" && "$SERVER_PORT" != "$expected_port" ]]; then
  echo "SERVER_PORT must be $expected_port for the $DEPLOY_ENVIRONMENT deployment." >&2
  exit 1
fi
export DEPLOY_ENVIRONMENT MYSQL_DATABASE="$expected_database"
export SPRING_PROFILES_ACTIVE=prod SERVER_PORT="$expected_port"
export SPRING_JPA_HIBERNATE_DDL_AUTO=validate
export DEPLOY_REUSE_REMOTE_ENV
work_root="${RUNNER_TEMP:-${TMPDIR:-/tmp}}"
if ! mkdir -p "$work_root" 2>/dev/null || [[ ! -w "$work_root" ]]; then
  work_root="$ROOT/.tmp"
  mkdir -p "$work_root"
fi
work="$(mktemp -d "$work_root/bingo-backend.XXXXXXXX")"
trap 'rm -rf "$work"' EXIT
umask 077
python3 - "$work/backend.env" <<'PYENV'
import os, sys, base64
if os.environ.get('DEPLOY_REUSE_REMOTE_ENV') == 'true':
    open(sys.argv[1], 'w').close()
    raise SystemExit(0)
required=['MYSQL_HOST','MYSQL_USER','MYSQL_PASSWORD','JWT_SECRET','CORS_ALLOWED_ORIGINS','WEBSOCKET_ALLOWED_ORIGINS','ADMIN_ACCOUNT_ACTIVATION_URL','BINGO_DEPOSIT_BANK_ENCRYPTION_KEY']
settings={k:os.environ.get(k,'') for k in required}
missing=[k for k,v in settings.items() if not v or v.startswith(('REPLACE_','YOUR_'))]
if missing: raise SystemExit('Missing '+os.environ['DEPLOY_ENVIRONMENT']+' deployment settings: '+', '.join(missing))
if len(settings['JWT_SECRET']) < 32: raise SystemExit('JWT_SECRET must contain at least 32 characters')
try:
    if len(base64.b64decode(settings['BINGO_DEPOSIT_BANK_ENCRYPTION_KEY'],validate=True)) != 32: raise ValueError()
except Exception: raise SystemExit('BINGO_DEPOSIT_BANK_ENCRYPTION_KEY must be Base64 encoding of 32 bytes')
fcm_enabled=os.environ.get('APP_NOTIFICATIONS_FCM_ENABLED','false').lower() == 'true'
if fcm_enabled:
    try:
        if not os.environ.get('APP_NOTIFICATIONS_FCM_PROJECT_ID'): raise ValueError()
        if len(base64.b64decode(os.environ['APP_NOTIFICATIONS_FCM_TOKEN_ENCRYPTION_KEY'],validate=True)) != 32: raise ValueError()
        if len(base64.b64decode(os.environ['APP_NOTIFICATIONS_FCM_TOKEN_FINGERPRINT_KEY'],validate=True)) < 32: raise ValueError()
        if not os.environ.get('GOOGLE_APPLICATION_CREDENTIALS'): raise ValueError()
    except Exception: raise SystemExit('Enabled FCM requires an environment-specific project ID, Base64 AES-256 token encryption key, Base64 HMAC key (32+ bytes), and protected credential file path')
is_production=os.environ['DEPLOY_ENVIRONMENT'] == 'prod'
deployment_label='prod' if is_production else 'qa'
defaults={
    'APP_EMAIL_PROVIDER':os.environ.get('APP_EMAIL_PROVIDER', ''),'APP_EMAIL_FROM':'',
    'MICROSOFT_GRAPH_TENANT_ID':'','MICROSOFT_GRAPH_CLIENT_ID':'','MICROSOFT_GRAPH_CLIENT_SECRET':'',
    'SPRING_MAIL_USERNAME':'','SPRING_MAIL_PASSWORD':'','MYSQL_PORT':'3306',
    'MYSQL_DATABASE':os.environ['MYSQL_DATABASE'],'MYSQL_SSL_MODE':os.environ['MYSQL_SSL_MODE'],
    'MYSQL_ALLOW_PUBLIC_KEY_RETRIEVAL':os.environ['MYSQL_ALLOW_PUBLIC_KEY_RETRIEVAL'],
    'JAVA_TOOL_OPTIONS':os.environ.get('JAVA_TOOL_OPTIONS') or ('-Xms128m -Xmx384m' if os.environ['DEPLOY_ENVIRONMENT'] == 'qa' else '-Xms512m -Xmx1g'),
    'SPRING_PROFILES_ACTIVE':'prod',
    'SPRING_FLYWAY_LOCATIONS':'classpath:db/migration/common,classpath:db/migration/production,classpath:db/migration/history-release',
    'BINGO_ENV_IMPORT':'','SERVER_PORT':os.environ['SERVER_PORT'],'SERVER_ADDRESS':'127.0.0.1',
    'SPRING_JPA_HIBERNATE_DDL_AUTO':'validate','JWT_ACCESS_TOKEN_TTL_SECONDS':'3600',
    'SPRING_MAIL_HOST':'smtp.gmail.com','SPRING_MAIL_PORT':'587',
    'APP_BUSINESS_TIMEZONE':'Africa/Addis_Ababa',
    'APP_JOBS_ENABLED':os.environ.get('APP_JOBS_ENABLED') or 'true',
    'APP_JOBS_LIVE_DRAW_SWEEP_DELAY':os.environ.get('APP_JOBS_LIVE_DRAW_SWEEP_DELAY') or '1000',
    'APP_JOBS_UNCLAIMED_WIN_REPORT_DELAY':os.environ.get('APP_JOBS_UNCLAIMED_WIN_REPORT_DELAY') or '300000',
    'ADMIN_BOOTSTRAP_EMAILS':'',
    'APP_WALLET_DEPOSIT_MAXIMUM_AMOUNT':os.environ.get('APP_WALLET_DEPOSIT_MAXIMUM_AMOUNT') or '10000.00',
    'APP_WALLET_WITHDRAWAL_MINIMUM_AMOUNT':os.environ.get('APP_WALLET_WITHDRAWAL_MINIMUM_AMOUNT', ''),
    'APP_WALLET_WITHDRAWAL_MAXIMUM_AMOUNT':os.environ.get('APP_WALLET_WITHDRAWAL_MAXIMUM_AMOUNT', ''),
    'APP_PLAYER_APK_ENABLED':'true' if is_production else 'false',
    'APP_PLAYER_APK_STORAGE_DIRECTORY':'/opt/bingo-apk' if is_production else '/opt/bingotest-apk',
    'APP_PLAYER_APK_DOWNLOAD_URL':'https://bingo.bakaroo.com/download-apk' if is_production else '',
    'APP_NOTIFICATIONS_FCM_ENABLED':'false','APP_NOTIFICATIONS_EXTERNAL_DELIVERY_ENABLED':'false',
    'APP_NOTIFICATIONS_FCM_PROJECT_ID':'','APP_NOTIFICATIONS_FCM_TOKEN_ENCRYPTION_KEY':'',
    'APP_NOTIFICATIONS_FCM_TOKEN_FINGERPRINT_KEY':'','GOOGLE_APPLICATION_CREDENTIALS':'',
}
defaults['BINGO_DEPLOYMENT_ENVIRONMENT']=deployment_label
defaults.update({
    'ADMIN_INITIAL_BOOTSTRAP_ENABLED': 'false',
    'ADMIN_BOOTSTRAP_OPERATOR': '',
    'ADMIN_BOOTSTRAP_APPROVER': '',
    'ADMIN_BOOTSTRAP_IDENTITY_VERIFICATION_REFERENCE': '',
    'ADMIN_BOOTSTRAP_APPROVAL_REFERENCE': '',
    'ADMIN_BOOTSTRAP_RECOVERY_ENABLED': 'false',
    'ADMIN_BOOTSTRAP_RECOVERY_OPERATOR': '',
    'ADMIN_BOOTSTRAP_RECOVERY_APPROVER': '',
    'ADMIN_BOOTSTRAP_RECOVERY_IDENTITY_VERIFICATION_REFERENCE': '',
    'ADMIN_BOOTSTRAP_RECOVERY_APPROVAL_REFERENCE': '',
    'ADMIN_BOOTSTRAP_RECOVERY_REASON': '',
})
fixed={'BINGO_ENV_IMPORT','MYSQL_DATABASE','MYSQL_SSL_MODE','MYSQL_ALLOW_PUBLIC_KEY_RETRIEVAL','SPRING_PROFILES_ACTIVE','SPRING_FLYWAY_LOCATIONS','SERVER_PORT','SERVER_ADDRESS','SPRING_JPA_HIBERNATE_DDL_AUTO','APP_PLAYER_APK_ENABLED','APP_PLAYER_APK_STORAGE_DIRECTORY','APP_PLAYER_APK_DOWNLOAD_URL','BINGO_DEPLOYMENT_ENVIRONMENT'}
for k,v in defaults.items(): settings[k]=v if k in fixed else os.environ.get(k) or v
for k in ['APP_PAYMENT_PROVIDER_NAME','APP_PAYMENT_BUSINESS_ACCOUNT','APP_PAYMENT_INSTRUCTIONS']:
    if os.environ.get(k): settings[k]=os.environ[k]
settings['DEPLOY_ENVIRONMENT']=os.environ['DEPLOY_ENVIRONMENT']
with open(sys.argv[1],'w') as f:
    for k,v in settings.items():
        if any(c in v for c in ['\n','\r','\x00']): raise SystemExit('Multiline runtime setting: '+k)
        # systemd EnvironmentFile quoting, without invoking a shell.
        f.write(k+'="'+v.replace('\\','\\\\').replace('"','\\"')+'"\n')
PYENV
jar="$ROOT/bingo-backend/target/bingo-backend-0.0.1-SNAPSHOT.jar"
if [[ ! -f "$jar" ]]; then
  (cd "$ROOT/bingo-backend" && mvn -B -Dmaven.test.skip=true clean package)
fi
[[ -f "$jar" ]] || { echo 'Bingo backend JAR not found' >&2; exit 1; }
remote="$(ssh "${SSH_OPTIONS[@]}" -o ConnectTimeout=20 -i "$SSH_KEY" "$SERVER" '
  set -e
  umask 077
  staging_directory=/opt/bingo-deploy
  sudo -n install -d -o "$(id -un)" -g "$(id -gn)" -m 700 "$staging_directory"
  mktemp -d "$staging_directory/backend.XXXXXXXX"
')"
[[ "$remote" =~ ^/opt/bingo-deploy/backend\.[a-zA-Z0-9]+$ ]]
cleanup() {
  status=$?
  trap - EXIT
  ssh "${SSH_OPTIONS[@]}" -i "$SSH_KEY" "$SERVER" "rm -rf '$remote'" || status=1
  rm -rf "$work"
  exit "$status"
}
trap cleanup EXIT
scp "${SSH_OPTIONS[@]}" -i "$SSH_KEY" "$jar" "$SERVER:$remote/backend.jar"
scp "${SSH_OPTIONS[@]}" -i "$SSH_KEY" "$work/backend.env" "$ROOT/deployment/aws/bingo-backend.service" "$ROOT/deployment/aws/setup-rds-truststore.sh" "$ROOT/deployment/aws/verify-test-database.py" "$ROOT/deployment/aws/flyway-deployment-checks.py" "$SERVER:$remote/"
ssh "${SSH_OPTIONS[@]}" -i "$SSH_KEY" "$SERVER" "sudo -n bash -s -- '$remote' '$SERVER_PORT' '$DEPLOY_ENVIRONMENT' '$DEPLOY_REUSE_REMOTE_ENV'" <<'REMOTE'
set -euo pipefail
incoming="$1"
server_port="$2"
deployment_environment="$3"
reuse_remote_env="$4"
[[ "$server_port" =~ ^[0-9]{4,5}$ ]] || { echo 'Invalid backend health-check port' >&2; exit 1; }
case "$deployment_environment" in
  qa) app_root=/opt/bingotest; apk_root=/opt/bingotest-apk; service_name=bingo-backend-test ;;
  prod) app_root=/opt/bingo; apk_root=/opt/bingo-apk; service_name=bingo-backend ;;
  *) echo 'Invalid deployment environment' >&2; exit 1 ;;
esac
case "$reuse_remote_env" in
  true)
    [[ -s "$app_root/.env" ]] || { echo 'Cannot reuse a missing backend environment file.' >&2; exit 1; }
    cp -p "$app_root/.env" "$incoming/backend.env"
    python3 - "$incoming/backend.env" "$deployment_environment" <<'PY'
import os
import stat
import sys
from pathlib import Path

environment_file = Path(sys.argv[1])
deployment_environment = sys.argv[2]
overrides = {
    'SPRING_PROFILES_ACTIVE': 'prod',
    'DEPLOY_ENVIRONMENT': 'prod',
    'SPRING_FLYWAY_LOCATIONS': 'classpath:db/migration/common,classpath:db/migration/production,classpath:db/migration/history-release',
    'BINGO_DEPLOYMENT_ENVIRONMENT': 'prod' if deployment_environment == 'prod' else 'qa',
    'APP_PLAYER_APK_ENABLED': 'true' if deployment_environment == 'prod' else 'false',
    'APP_PLAYER_APK_STORAGE_DIRECTORY': '/opt/bingo-apk' if deployment_environment == 'prod' else '/opt/bingotest-apk',
    'APP_PLAYER_APK_DOWNLOAD_URL': 'https://bingo.bakaroo.com/download-apk' if deployment_environment == 'prod' else '',
}
removed_keys = {'APP_DEV_SEED_ENABLED'}
original_stat = environment_file.stat()
lines = [
    line for line in environment_file.read_text().splitlines()
    if line.split('=', 1)[0].strip() not in overrides
    and line.split('=', 1)[0].strip() not in removed_keys
]
lines.extend(f'{key}="{value}"' for key, value in overrides.items())
temporary_file = environment_file.with_name(environment_file.name + '.apk-settings')
temporary_file.write_text('\n'.join(lines) + '\n')
os.chmod(temporary_file, stat.S_IMODE(original_stat.st_mode))
os.chown(temporary_file, original_stat.st_uid, original_stat.st_gid)
os.replace(temporary_file, environment_file)
PY
    ;;
  false) ;;
  *) echo 'Invalid remote-environment reuse option' >&2; exit 1 ;;
esac
service_unit="/etc/systemd/system/$service_name.service"
java -version
[[ "$(java -version 2>&1)" == *'"25'* ]] || { echo 'Java 25 is required' >&2; exit 1; }
bash "$incoming/setup-rds-truststore.sh"
if [[ "$deployment_environment" == qa ]]; then
  python3 "$incoming/verify-test-database.py" "$incoming/backend.env"
fi
backup_production_database() (
  set -euo pipefail
  umask 077
  local env_file="$1"
  local backup_directory=/var/backups/bingo/mysql
  local config_file temporary_dump timestamp backup_file
  command -v mysqldump >/dev/null 2>&1 || {
    echo 'mysqldump is required; refusing production deployment without a database backup.' >&2
    exit 1
  }
  [[ -f /etc/bingo/database-ca-bundle.pem ]] || {
    echo 'RDS CA bundle is required for the production database backup.' >&2
    exit 1
  }
  install -d -o root -g root -m 700 "$backup_directory"
  config_file="$(mktemp /run/bingo-db-backup.XXXXXXXX.cnf)"
  temporary_dump=""
  cleanup_backup_files() {
    rm -f -- "$config_file"
    if [[ -n "$temporary_dump" ]]; then rm -f -- "$temporary_dump"; fi
  }
  trap cleanup_backup_files EXIT
  python3 - "$env_file" "$config_file" <<'PY'
import os
import shlex
import sys
from pathlib import Path

settings = {}
for line in Path(sys.argv[1]).read_text().splitlines():
    if '=' not in line or line.lstrip().startswith('#'):
        continue
    key, value = line.split('=', 1)
    parsed = shlex.split(value)
    if len(parsed) == 1:
        settings[key] = parsed[0]

required = ('MYSQL_HOST', 'MYSQL_PORT', 'MYSQL_USER', 'MYSQL_PASSWORD', 'MYSQL_DATABASE')
missing = [key for key in required if not settings.get(key)]
if missing:
    raise SystemExit('Production database backup settings are missing: ' + ', '.join(missing))
if settings['MYSQL_DATABASE'] != 'bingo':
    raise SystemExit('Refusing production database backup: MYSQL_DATABASE must be bingo.')
if settings.get('MYSQL_SSL_MODE') != 'VERIFY_IDENTITY':
    raise SystemExit('Production database backup requires MYSQL_SSL_MODE=VERIFY_IDENTITY.')
if not settings['MYSQL_PORT'].isdigit():
    raise SystemExit('MYSQL_PORT must be numeric for the production database backup.')

def option_value(value):
    if any(character in value for character in ('\n', '\r', '\0')):
        raise SystemExit('Multiline database setting cannot be written to the MySQL client file.')
    return '"' + value.replace('\\', '\\\\').replace('"', '\\"').replace('#', '\\#') + '"'

options = {
    'protocol': 'TCP',
    'host': settings['MYSQL_HOST'],
    'port': settings['MYSQL_PORT'],
    'user': settings['MYSQL_USER'],
    'password': settings['MYSQL_PASSWORD'],
    'ssl-mode': 'VERIFY_IDENTITY',
    'ssl-ca': '/etc/bingo/database-ca-bundle.pem',
}
with open(sys.argv[2], 'w', encoding='utf-8') as stream:
    stream.write('[client]\n')
    for key, value in options.items():
        stream.write(f'{key}={option_value(value)}\n')
os.chmod(sys.argv[2], 0o600)
PY
  timestamp="$(date -u +%Y%m%dT%H%M%SZ)"
  backup_file="$backup_directory/bingo-$timestamp.sql.gz"
  [[ ! -e "$backup_file" ]] || {
    echo "Production database backup already exists for $timestamp; refusing to overwrite it." >&2
    exit 1
  }
  temporary_dump="$(mktemp "$backup_directory/.bingo-$timestamp.XXXXXXXX.sql.gz")"
  mysqldump --defaults-extra-file="$config_file" \
    --single-transaction --skip-lock-tables --triggers \
    --hex-blob --no-tablespaces --set-gtid-purged=OFF --default-character-set=utf8mb4 \
    --databases bingo | gzip -1 > "$temporary_dump"
  gzip -t "$temporary_dump"
  [[ -s "$temporary_dump" ]] || {
    echo 'Production database backup is empty; refusing deployment.' >&2
    exit 1
  }
  chmod 600 "$temporary_dump"
  mv -- "$temporary_dump" "$backup_file"
  temporary_dump=""
  sha256sum "$backup_file" > "$backup_file.sha256"
  chmod 600 "$backup_file.sha256"
  sha256sum --check "$backup_file.sha256" >/dev/null
  echo "Created verified pre-migration production database backup: $backup_file"
)
if [[ "$deployment_environment" == prod ]]; then
  backup_production_database "$incoming/backend.env"
fi
id bingo >/dev/null 2>&1 || useradd --system --home /opt/bingo --shell /usr/sbin/nologin bingo
python3 - "$incoming/backend.env" <<'PYFCM'
import grp, os, shlex, stat, sys
from pathlib import Path
settings = {}
for line in Path(sys.argv[1]).read_text().splitlines():
    if '=' in line and not line.lstrip().startswith('#'):
        key, value = line.split('=', 1)
        parsed = shlex.split(value)
        if len(parsed) == 1: settings[key] = parsed[0]
if settings.get('APP_NOTIFICATIONS_FCM_ENABLED', 'false').lower() == 'true':
    credential = Path(settings.get('GOOGLE_APPLICATION_CREDENTIALS', ''))
    if not credential.is_file(): raise SystemExit('Enabled FCM credential file is missing on the target host.')
    metadata = credential.stat()
    if metadata.st_uid != 0 or metadata.st_gid != grp.getgrnam('bingo').gr_gid:
        raise SystemExit('FCM credential file must be owned by root:bingo.')
    if stat.S_IMODE(metadata.st_mode) != 0o640:
        raise SystemExit('FCM credential file must have mode 0640.')
PYFCM
install -d -o bingo -g bingo -m 755 "$app_root" "$app_root/logs" "$apk_root"
# Keep relative config imports away from the root-only systemd environment file.
install -d -o root -g root -m 755 "$app_root/runtime"

read_flyway_schema_version() {
  python3 - "$app_root/.env" <<'PY'
import os
import shlex
import subprocess
import sys
from pathlib import Path

settings = {}
for line in Path(sys.argv[1]).read_text().splitlines():
    if '=' not in line or line.lstrip().startswith('#'):
        continue
    key, value = line.split('=', 1)
    parsed = shlex.split(value)
    if len(parsed) == 1:
        settings[key] = parsed[0]

required = ['MYSQL_HOST', 'MYSQL_PORT', 'MYSQL_USER', 'MYSQL_PASSWORD', 'MYSQL_DATABASE']
missing = [key for key in required if not settings.get(key)]
if missing:
    raise SystemExit('Current backend environment is missing database settings: ' + ', '.join(missing))

environment = os.environ | {'MYSQL_PWD': settings['MYSQL_PASSWORD']}
ssl_mode = settings.get('MYSQL_SSL_MODE', 'VERIFY_IDENTITY')
if ssl_mode != 'VERIFY_IDENTITY':
    raise SystemExit('MYSQL_SSL_MODE must be VERIFY_IDENTITY in the current backend environment.')
ssl_arguments = ['--ssl-mode=VERIFY_IDENTITY', '--ssl-ca=/etc/bingo/database-ca-bundle.pem']
base = [
    'mysql', '--batch', '--skip-column-names', '--protocol=TCP',
    *ssl_arguments,
    '--host', settings['MYSQL_HOST'], '--port', settings['MYSQL_PORT'],
    '--user', settings['MYSQL_USER'], '--database', settings['MYSQL_DATABASE'],
]
table_query = (
    "SELECT COUNT(*) FROM information_schema.tables "
    "WHERE table_schema = DATABASE() AND table_name = 'flyway_schema_history'"
)
table = subprocess.run(base + ['--execute', table_query], check=True, capture_output=True, text=True, env=environment)
if table.stdout.strip() == '0':
    print(0)
    raise SystemExit

version_query = (
    "SELECT COALESCE(MAX(CAST(version AS UNSIGNED)), 0) "
    "FROM flyway_schema_history WHERE success = 1 AND version REGEXP '^[0-9]+$'"
)
version = subprocess.run(base + ['--execute', version_query], check=True, capture_output=True, text=True, env=environment)
result = version.stdout.strip()
if not result.isdigit():
    raise SystemExit('Could not determine the current Flyway schema version.')
print(result)
PY
}

assert_no_failed_flyway_migrations() {
  python3 - "$app_root/.env" <<'PY'
import os
import shlex
import subprocess
import sys
from pathlib import Path

settings = {}
for line in Path(sys.argv[1]).read_text().splitlines():
    if '=' not in line or line.lstrip().startswith('#'):
        continue
    key, value = line.split('=', 1)
    parsed = shlex.split(value)
    if len(parsed) == 1:
        settings[key] = parsed[0]

required = ['MYSQL_HOST', 'MYSQL_PORT', 'MYSQL_USER', 'MYSQL_PASSWORD', 'MYSQL_DATABASE']
missing = [key for key in required if not settings.get(key)]
if missing:
    raise SystemExit('Current backend environment is missing database settings: ' + ', '.join(missing))

environment = os.environ | {'MYSQL_PWD': settings['MYSQL_PASSWORD']}
ssl_mode = settings.get('MYSQL_SSL_MODE', 'VERIFY_IDENTITY')
if ssl_mode != 'VERIFY_IDENTITY':
    raise SystemExit('MYSQL_SSL_MODE must be VERIFY_IDENTITY in the current backend environment.')
ssl_arguments = ['--ssl-mode=VERIFY_IDENTITY', '--ssl-ca=/etc/bingo/database-ca-bundle.pem']
base = [
    'mysql', '--batch', '--skip-column-names', '--protocol=TCP',
    *ssl_arguments,
    '--host', settings['MYSQL_HOST'], '--port', settings['MYSQL_PORT'],
    '--user', settings['MYSQL_USER'], '--database', settings['MYSQL_DATABASE'],
]
table_query = (
    "SELECT COUNT(*) FROM information_schema.tables "
    "WHERE table_schema = DATABASE() AND table_name = 'flyway_schema_history'"
)
table = subprocess.run(base + ['--execute', table_query], check=True, capture_output=True, text=True, env=environment)
if table.stdout.strip() == '0':
    raise SystemExit

query = (
    "SELECT COALESCE(GROUP_CONCAT(version ORDER BY installed_rank SEPARATOR ', '), '') "
    "FROM flyway_schema_history WHERE success = 0"
)
result = subprocess.run(base + ['--execute', query], check=True, capture_output=True, text=True, env=environment)
failed_versions = result.stdout.strip()
if failed_versions:
    raise SystemExit(
        'Refusing deployment: Flyway has failed migration(s): ' + failed_versions
        + '. Repair the failed migration through the approved database workflow before deploying.'
    )
PY
}

repair_failed_removed_v41_migration() {
  python3 - "$app_root/.env" "$1" "$service_name" <<'PY'
import os
import re
import shlex
import subprocess
import sys
import zipfile
from pathlib import Path

environment_file = Path(sys.argv[1])
candidate_jar = Path(sys.argv[2])
service_name = sys.argv[3]
removed_migration = 'V41__remove_legacy_prize_winner_caps.sql'

with zipfile.ZipFile(candidate_jar) as archive:
    if any(name.endswith('/' + removed_migration) for name in archive.namelist()):
        raise SystemExit('Refusing to repair Flyway V41: the candidate JAR still contains the removed migration.')

settings = {}
for line in environment_file.read_text().splitlines():
    if '=' not in line or line.lstrip().startswith('#'):
        continue
    key, value = line.split('=', 1)
    parsed = shlex.split(value)
    if len(parsed) == 1:
        settings[key] = parsed[0]

required = ['MYSQL_HOST', 'MYSQL_PORT', 'MYSQL_USER', 'MYSQL_PASSWORD', 'MYSQL_DATABASE']
missing = [key for key in required if not settings.get(key)]
if missing:
    raise SystemExit('Current backend environment is missing database settings: ' + ', '.join(missing))

environment = os.environ | {'MYSQL_PWD': settings['MYSQL_PASSWORD']}
ssl_mode = settings.get('MYSQL_SSL_MODE', 'VERIFY_IDENTITY')
if ssl_mode not in ('DISABLED', 'VERIFY_IDENTITY'):
    raise SystemExit('Unsupported MYSQL_SSL_MODE in the current backend environment.')
ssl_arguments = ['--ssl-mode=' + ssl_mode]
if ssl_mode == 'VERIFY_IDENTITY':
    ssl_arguments.append('--ssl-ca=/etc/bingo/database-ca-bundle.pem')
else:
    ssl_arguments.append('--get-server-public-key')
base = [
    'mysql', '--batch', '--skip-column-names', '--protocol=TCP',
    *ssl_arguments,
    '--host', settings['MYSQL_HOST'], '--port', settings['MYSQL_PORT'],
    '--user', settings['MYSQL_USER'], '--database', settings['MYSQL_DATABASE'],
]

table_query = (
    "SELECT COUNT(*) FROM information_schema.tables "
    "WHERE table_schema = DATABASE() AND table_name = 'flyway_schema_history'"
)
table = subprocess.run(base + ['--execute', table_query], check=True, capture_output=True, text=True, env=environment)
if table.stdout.strip() == '0':
    raise SystemExit

failed_query = (
    "SELECT version, script FROM flyway_schema_history "
    "WHERE success = 0 ORDER BY installed_rank"
)
failed = subprocess.run(base + ['--execute', failed_query], check=True, capture_output=True, text=True, env=environment)
failed_rows = [line.split('\t', 1) for line in failed.stdout.splitlines() if line]
if not failed_rows:
    raise SystemExit
if failed_rows != [['41', removed_migration]]:
    raise SystemExit(
        'Refusing automatic Flyway repair because failed migration history is not exactly V41 '
        + removed_migration + '.'
    )

subprocess.run(['systemctl', 'stop', service_name], check=True)
failed = subprocess.run(base + ['--execute', failed_query], check=True, capture_output=True, text=True, env=environment)
failed_rows = [line.split('\t', 1) for line in failed.stdout.splitlines() if line]
if not failed_rows:
    raise SystemExit
if failed_rows != [['41', removed_migration]]:
    raise SystemExit(
        'Refusing automatic Flyway repair because failed migration history changed while stopping the backend.'
    )

delete_query = (
    "DELETE FROM flyway_schema_history "
    "WHERE version = '41' AND script = 'V41__remove_legacy_prize_winner_caps.sql' AND success = 0"
)
subprocess.run(base + ['--execute', delete_query], check=True, env=environment)
print('Removed the failed V41 Flyway history entry for the deleted migration.')
PY
}

schema_version_before_deploy=""
candidate_schema_version="$(python3 - "$incoming/backend.jar" <<'PY'
import re
import sys
import zipfile

with zipfile.ZipFile(sys.argv[1]) as archive:
    versions = [
        int(match.group(1))
        for name in archive.namelist()
        if (match := re.fullmatch(r'BOOT-INF/classes/db/migration/(?:common|test|production|history-release)/V([0-9]+)__[^/]+\.sql', name))
    ]

if not versions:
    raise SystemExit('Candidate backend JAR contains no Flyway migrations.')
print(max(versions))
PY
)"
if [[ -f "$app_root/.env" ]]; then
  command -v mysql >/dev/null 2>&1 ||
    { echo 'MySQL client is required for the Flyway compatibility preflight.' >&2; exit 1; }
  [[ -f /etc/bingo/database-ca-bundle.pem ]] ||
    { echo 'RDS CA bundle is required for the Flyway compatibility preflight.' >&2; exit 1; }
  repair_failed_removed_v41_migration "$incoming/backend.jar"
  assert_no_failed_flyway_migrations
  schema_version_before_deploy="$(read_flyway_schema_version)"
  if (( schema_version_before_deploy > candidate_schema_version )); then
    echo "Refusing deployment: target schema is at Flyway V$schema_version_before_deploy, but the candidate JAR only includes migrations through V$candidate_schema_version." >&2
    echo 'Deploy a backend artifact that includes the current migration history before replacing the running service.' >&2
    exit 1
  fi
fi
if (( candidate_schema_version >= 59 )); then
  command -v mysql >/dev/null 2>&1 || { echo 'MySQL client is required for the migration-safety preflight.' >&2; exit 1; }
  [[ -f /etc/bingo/database-ca-bundle.pem ]] || { echo 'RDS CA bundle is required for the migration-safety preflight.' >&2; exit 1; }
  python3 "$incoming/flyway-deployment-checks.py" pre-v59 "$incoming/backend.env" --candidate-version "$candidate_schema_version"
fi

unit_load_state="$(systemctl show "$service_name" --property=LoadState --value)"
if [[ "$unit_load_state" == masked ]]; then
  systemctl unmask "$service_name"
  systemctl --runtime unmask "$service_name"
  systemctl daemon-reload
  unit_load_state="$(systemctl show "$service_name" --property=LoadState --value)"
fi
if [[ "$unit_load_state" == masked ]]; then
  echo "Backend systemd unit remains masked after persistent and runtime unmask; inspect $service_unit and systemd unit paths." >&2
  exit 1
fi
previous_backend_healthy=false
if systemctl is-active --quiet "$service_name" &&
   curl -fsS --max-time 3 "http://127.0.0.1:$server_port/actuator/health" 2>/dev/null | grep -q '"status":"UP"'; then
  previous_backend_healthy=true
fi
# Keep a complete previous application/config pair. Flyway changes are not reversed.
if [[ -f "$app_root/backend.jar" ]]; then
  cp -p "$app_root/backend.jar" "$app_root/backend.jar.previous"
  cp -p "$app_root/.env" "$app_root/.env.previous"
fi
batch_was_active=false
batch_was_enabled=false
if [[ "$app_root" == /opt/bingo ]]; then
  if systemctl is-active --quiet bingo-batch.service; then batch_was_active=true; fi
  if systemctl is-enabled --quiet bingo-batch.service; then batch_was_enabled=true; fi
fi
rollback() {
  status=$?
  trap - EXIT
  if [[ "$status" != 0 ]]; then
    if ! systemctl stop "$service_name"; then
      echo 'Cannot stop failed backend; refusing to restart the previous backend or batch runner.' >&2
      exit "$status"
    fi
    if [[ "$previous_backend_healthy" == "true" && -f "$app_root/backend.jar.previous" ]]; then
      if [[ -z "$schema_version_before_deploy" ]]; then
        echo 'Skipping automatic JAR rollback because the prior Flyway schema version is unknown.' >&2
      elif ! schema_version_after_deploy="$(read_flyway_schema_version)"; then
        echo 'Skipping automatic JAR rollback because the post-failure Flyway schema version could not be verified.' >&2
      elif (( schema_version_after_deploy > schema_version_before_deploy )); then
        echo "Skipping automatic JAR rollback because Flyway advanced from V$schema_version_before_deploy to V$schema_version_after_deploy." >&2
      elif ! assert_no_failed_flyway_migrations; then
        echo 'Skipping automatic JAR rollback because Flyway has a failed migration row; reconcile partially applied MySQL DDL before retry.' >&2
      else
        cp -p "$app_root/backend.jar.previous" "$app_root/backend.jar"
        cp -p "$app_root/.env.previous" "$app_root/.env"
        if systemctl restart "$service_name"; then
          if [[ "$batch_was_enabled" == true ]]; then
            systemctl enable bingo-batch.service || true
          fi
          if [[ "$batch_was_active" == true ]]; then
            systemctl start bingo-batch.service || true
          fi
        fi
      fi
    else
      echo 'No healthy previous backend to restore; failed release retained for diagnosis' >&2
    fi
  fi
  exit "$status"
}
trap rollback EXIT
# Retire the former separate job runner before enabling backend-local jobs.
if [[ "$app_root" == /opt/bingo ]]; then
  if [[ "$(systemctl show bingo-batch.service --property=LoadState --value)" != not-found ]]; then
    systemctl disable --now bingo-batch.service
  fi
fi
systemctl stop "$service_name" || true
install -o bingo -g bingo -m 644 "$incoming/backend.jar" "$app_root/backend.jar"
install -o root -g root -m 600 "$incoming/backend.env" "$app_root/.env"
sed "s|/opt/bingo|$app_root|g; s|bingo-backend|$service_name|g" \
  "$incoming/bingo-backend.service" > "$incoming/$service_name.rendered.service"
install -o root -g root -m 644 "$incoming/$service_name.rendered.service" "$service_unit"
systemctl daemon-reload
systemctl enable "$service_name"
systemctl restart "$service_name"
for attempt in $(seq 1 60); do
  if curl -fsS --max-time 3 "http://127.0.0.1:$server_port/actuator/health" 2>/dev/null | grep -q '"status":"UP"'; then
    if [[ -f "$app_root/.env" ]]; then
      python3 "$incoming/flyway-deployment-checks.py" post-v59 "$app_root/.env"
    fi
    echo 'Bingo backend healthy'
    exit 0
  fi
  service_state="$(systemctl show "$service_name" --property=ActiveState --value)"
  if [[ "$service_state" == "failed" || "$service_state" == "inactive" ]]; then
    echo 'Bingo backend exited during startup' >&2
    break
  fi
  sleep 2
done
echo 'Bingo backend failed health check; startup diagnostics follow' >&2
python3 - "$app_root/.env" "$service_name" <<'DIAGNOSTICS'
import re, shlex, subprocess
from pathlib import Path
import sys
secrets = []
for line in Path(sys.argv[1]).read_text().splitlines():
    if '=' not in line or line.lstrip().startswith('#'):
        continue
    key, value = line.split('=', 1)
    if re.search(r'PASSWORD|SECRET|KEY|TOKEN', key):
        parsed = shlex.split(value)
        if parsed and parsed[0]:
            secrets.append(parsed[0])
for command in [
    ['systemctl', 'show', sys.argv[2], '--property=ActiveState,SubState,Result,ExecMainStatus'],
    ['journalctl', '-u', sys.argv[2], '-n', '100', '--no-pager', '-o', 'cat'],
]:
    result = subprocess.run(command, capture_output=True, text=True)
    output = result.stdout + result.stderr
    for value in sorted(secrets, key=len, reverse=True):
        output = output.replace(value, '[REDACTED]')
    print(output)
DIAGNOSTICS
exit 1
REMOTE
