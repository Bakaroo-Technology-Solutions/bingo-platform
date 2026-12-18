#!/usr/bin/env bash
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
REPO_ROOT="$(cd "$SCRIPT_DIR/../.." && pwd)"
source "$REPO_ROOT/deployment/lib/common.sh"

ADMIN_OUT_DIR="$REPO_ROOT/bingo-admin/dist"
VITE_API_BASE_URL_VALUE="${VITE_API_BASE_URL:-}"
VITE_DEPLOY_ENVIRONMENT_VALUE="${VITE_DEPLOY_ENVIRONMENT:-${DEPLOY_ENVIRONMENT:-}}"

while [[ $# -gt 0 ]]; do
  case "$1" in
    --api-base-url)
      VITE_API_BASE_URL_VALUE="$2"
      shift
      ;;
    --out-dir)
      ADMIN_OUT_DIR="$2"
      shift
      ;;
    --environment)
      VITE_DEPLOY_ENVIRONMENT_VALUE="$2"
      shift
      ;;
    --help|-h)
      cat <<'EOF'
Usage: build-admin.sh --api-base-url https://bingo.example.com [--environment test|prod] [--out-dir directory]

Environment variables:
  VITE_API_BASE_URL  Public origin used by the Vite build.
  VITE_DEPLOY_ENVIRONMENT  Optional test or prod banner selection.
EOF
      exit 0
      ;;
    *)
      die "Unknown argument: $1"
      ;;
  esac
  shift
done

[[ -n "$VITE_API_BASE_URL_VALUE" ]] || die "VITE_API_BASE_URL is required"
if [[ -z "$VITE_DEPLOY_ENVIRONMENT_VALUE" && "$VITE_API_BASE_URL_VALUE" == *test.bingo.bakaroo.com* ]]; then
  VITE_DEPLOY_ENVIRONMENT_VALUE=test
fi
case "$VITE_DEPLOY_ENVIRONMENT_VALUE" in
  ""|test|prod) ;;
  *) die "VITE_DEPLOY_ENVIRONMENT must be test or prod" ;;
esac

require_command npm

cd "$REPO_ROOT/bingo-admin"

if [[ -f package-lock.json ]]; then
  npm ci
else
  npm install
fi

VITE_API_BASE_URL="$VITE_API_BASE_URL_VALUE" \
  VITE_DEPLOY_ENVIRONMENT="$VITE_DEPLOY_ENVIRONMENT_VALUE" \
  npm run build -- --outDir "$ADMIN_OUT_DIR"

[[ -f "$ADMIN_OUT_DIR/index.html" ]] || die "Admin build did not produce $ADMIN_OUT_DIR/index.html"

printf '%s\n' "$ADMIN_OUT_DIR"
