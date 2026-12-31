#!/usr/bin/env bash
set -euo pipefail
ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
: "${DEPLOY_ENVIRONMENT:?Explicitly set DEPLOY_ENVIRONMENT to qa or prod}"
case "$DEPLOY_ENVIRONMENT" in
  qa|prod) ;;
  *) echo 'DEPLOY_ENVIRONMENT must be qa or prod.' >&2; exit 64 ;;
esac
: "${SERVER:?Set SERVER}"
: "${SSH_KEY:?Set SSH_KEY}"
source "$ROOT/deployment/lib/pinned-ssh-host.sh"
case "${1:-all}" in
  all) apps=(admin website) ;;
  admin) apps=(admin) ;;
  website) apps=(website) ;;
  *) echo 'Usage: deploy-frontend.sh [all|admin|website]' >&2; exit 1 ;;
esac
: "${VITE_API_BASE_URL:?Set VITE_API_BASE_URL}"
deployment_environment="$DEPLOY_ENVIRONMENT"
urls=()
for app in "${apps[@]}"; do
  if [[ "$app" == admin ]]; then
    : "${ADMIN_PUBLIC_URL:?Set ADMIN_PUBLIC_URL}"
    urls+=("$ADMIN_PUBLIC_URL")
  else
    : "${PUBLIC_SITE_URL:?Set PUBLIC_SITE_URL}"
    urls+=("$PUBLIC_SITE_URL")
  fi
done
if [[ "$deployment_environment" == qa ]]; then
  python3 - "${urls[@]}" "$VITE_API_BASE_URL" <<'PY'
import sys
from urllib.parse import urlsplit

production_hosts = {'api.bingo.bakaroo.com', 'admin.bingo.bakaroo.com', 'bingo.bakaroo.com'}
if any((urlsplit(url).hostname or '').lower().rstrip('.') in production_hosts for url in sys.argv[1:]):
    raise SystemExit('QA frontend deployment cannot contact production endpoints')
PY
fi
configure_pinned_ssh_host "$SERVER" "${DEPLOY_SSH_KNOWN_HOSTS_FILE:-${RUNNER_TEMP:-${TMPDIR:-/tmp}}/bingo-known_hosts}"
# Verify each public endpoint before replacing static files.
for url in "${urls[@]}" "$VITE_API_BASE_URL"; do
  [[ "$url" == https://* ]] || { echo "URL must use HTTPS: $url" >&2; exit 1; }
  if ! curl --silent --show-error --max-time 30 --output /dev/null "$url/"; then
    echo "URL preflight failed for $url; verify the host and Nginx virtual host." >&2
    exit 1
  fi
done
# Builds are produced by GitHub Actions before deployment.
for app in "${apps[@]}"; do
  [[ -f "$ROOT/bingo-$app/dist/index.html" ]] || { echo "Build bingo-$app first" >&2; exit 1; }
done
remote="$(ssh "${SSH_OPTIONS[@]}" -i "$SSH_KEY" "$SERVER" '
  set -e
  umask 077
  staging_directory="$HOME/.cache/bingo-deploy"
  install -d -m 700 "$staging_directory"
  mktemp -d "$staging_directory/frontend.XXXXXXXX"
')"
[[ "$remote" =~ ^/home/[a-z_][a-z0-9_-]*/\.cache/bingo-deploy/frontend\.[a-zA-Z0-9]+$ ]]
cleanup() {
  ssh "${SSH_OPTIONS[@]}" -i "$SSH_KEY" "$SERVER" "rm -rf '$remote'"
}
trap cleanup EXIT
for app in "${apps[@]}"; do
  scp "${SSH_OPTIONS[@]}" -i "$SSH_KEY" -r "$ROOT/bingo-$app/dist" "$SERVER:$remote/$app"
done
ssh "${SSH_OPTIONS[@]}" -i "$SSH_KEY" "$SERVER" "sudo -n bash -s -- '$remote' '$deployment_environment' ${apps[*]}" <<'REMOTE'
set -euo pipefail
incoming="$1"
shift
deployment_environment="$1"
shift
case "$deployment_environment" in
  qa) site_root=/var/www/bingotest; legacy_prefix=/var/www/bingo-test ;;
  prod) site_root=/var/www/bingo; legacy_prefix=/var/www/bingo ;;
  *) echo 'Invalid deployment environment' >&2; exit 1 ;;
esac
for app in "$@"; do
  target="$site_root/$app"
  if [[ -d "$target" ]]; then
    rm -rf "$target.backup"
    cp -a "$target" "$target.backup"
  fi
  rm -rf "$target.new"
  mkdir -p "$target.new"
  cp -a "$incoming/$app/." "$target.new/"
  rm -rf "$target"
  mv "$target.new" "$target"
  chown -R www-data:www-data "$target"
  find "$target" -type d -exec chmod 755 {} +
  find "$target" -type f -exec chmod 644 {} +

  legacy_target="$legacy_prefix-$app"
  if [[ -e "$legacy_target" && ! -L "$legacy_target" ]]; then
    mv "$legacy_target" "$legacy_target.legacy.$(date -u +%Y%m%dT%H%M%SZ).$$"
  fi
  temporary_link="$legacy_target.new.$$"
  ln -s "$target" "$temporary_link"
  mv -Tf "$temporary_link" "$legacy_target"
done
REMOTE
for url in "${urls[@]}"; do
  curl -fsS --retry 3 --max-time 30 "$url/" >/dev/null
done
curl -fsS --retry 3 --max-time 30 "$VITE_API_BASE_URL/actuator/health" | grep -q '"status":"UP"'
