#!/usr/bin/env bash
set -euo pipefail
SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
API_PORT=8091
SITE_DOMAIN=test.bingo.bakaroo.com
ADMIN_DOMAIN=admin.test.bingo.bakaroo.com
API_DOMAIN=api.test.bingo.bakaroo.com
CERT_NAME=bingo-test-platform
export API_PORT SITE_DOMAIN ADMIN_DOMAIN API_DOMAIN
[[ "$EUID" -eq 0 ]] || { echo 'Run setup-test-web-host.sh as root' >&2; exit 1; }
for command in certbot curl envsubst nginx; do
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
install -d -m 755 /var/www/letsencrypt/.well-known/acme-challenge
cat > "$work/http.conf" <<EOFHTTP
server {
    listen 80;
    listen [::]:80;
    server_name $SITE_DOMAIN;
    location ^~ /.well-known/acme-challenge/ {
        root /var/www/letsencrypt;
        default_type "text/plain";
    }
    location = /healthz { return 200 "ok\n"; }
    root /var/www/bingotest/website;
    index index.html;
    location / { try_files \$uri \$uri/ \$uri.html =404; }
}
server {
    listen 80;
    listen [::]:80;
    server_name $ADMIN_DOMAIN;
    location ^~ /.well-known/acme-challenge/ {
        root /var/www/letsencrypt;
        default_type "text/plain";
    }
    location = /healthz { return 200 "ok\n"; }
    root /var/www/bingotest/admin;
    index index.html;
    location / { try_files \$uri \$uri/ /index.html; }
}
server {
    listen 80;
    listen [::]:80;
    server_name $API_DOMAIN;
    location ^~ /.well-known/acme-challenge/ {
        root /var/www/letsencrypt;
        default_type "text/plain";
    }
    location = /healthz { return 200 "ok\n"; }
    location / {
        proxy_pass http://127.0.0.1:$API_PORT;
        include /etc/nginx/proxy_params;
    }
}
EOFHTTP
changed=true
install -m 644 "$work/http.conf" "$config"
ln -sfn "$config" "$link"
nginx -t
systemctl reload nginx
certbot certonly --non-interactive --webroot -w /var/www/letsencrypt \
  --cert-name "$CERT_NAME" --keep-until-expiring \
  --deploy-hook 'nginx -t && systemctl reload nginx' \
  -d "$SITE_DOMAIN" -d "$ADMIN_DOMAIN" -d "$API_DOMAIN"
envsubst '${API_PORT}' < "$SCRIPT_DIR/nginx-bingo-test.conf.template" > "$work/test.conf"
install -m 644 "$work/test.conf" "$config"
nginx -t
systemctl reload nginx
for domain in "$SITE_DOMAIN" "$ADMIN_DOMAIN" "$API_DOMAIN"; do
  curl --fail --silent --show-error --max-time 30 --retry 12 --retry-all-errors --retry-delay 2 \
    "https://$domain/healthz" >/dev/null
done
if ! systemctl is-enabled --quiet certbot.timer && ! systemctl is-enabled --quiet snap.certbot.renew.timer; then
  systemctl enable --now certbot.timer
fi
changed=false
echo 'Bingo test Nginx routing and verified HTTPS are ready'
