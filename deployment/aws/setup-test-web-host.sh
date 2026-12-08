#!/usr/bin/env bash
set -euo pipefail
SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
API_PORT=8091
export API_PORT
[[ "$EUID" -eq 0 ]] || { echo 'Run setup-test-web-host.sh as root' >&2; exit 1; }
for command in nginx envsubst; do
  command -v "$command" >/dev/null || { echo "Missing prerequisite: $command" >&2; exit 1; }
done
work="$(mktemp -d)"
config=/etc/nginx/sites-available/bingo-test.conf
link=/etc/nginx/sites-enabled/bingo-test.conf
old_config=false
old_link=false
if [[ -e "$config" || -L "$config" ]]; then cp -a "$config" "$work/config"; old_config=true; fi
if [[ -e "$link" || -L "$link" ]]; then cp -a "$link" "$work/link"; old_link=true; fi
changed=false
cleanup() {
  status=$?
  trap - EXIT
  if [[ "$status" -ne 0 && "$changed" == true ]]; then
    rm -f "$link" "$config"
    if [[ "$old_config" == true ]]; then cp -a "$work/config" "$config"; fi
    if [[ "$old_link" == true ]]; then cp -a "$work/link" "$link"; fi
    if nginx -t; then systemctl reload nginx; else status=1; fi
  fi
  rm -rf "$work"
  exit "$status"
}
trap cleanup EXIT
envsubst '${API_PORT}' < "$SCRIPT_DIR/nginx-bingo-test.conf.template" > "$work/test.conf"
changed=true
install -m 644 "$work/test.conf" "$config"
ln -sfn "$config" "$link"
nginx -t
systemctl reload nginx
changed=false
echo 'Bingo test Nginx routing is ready on HTTP for the test subdomains'
