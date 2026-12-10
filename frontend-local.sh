#!/usr/bin/env bash
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ADMIN_DIR="$SCRIPT_DIR/bingo-admin"
TARGET_ENVIRONMENT="${1:-}"

usage() {
  echo "Usage: $(basename "$0") {test|prod}" >&2
  echo "Builds the Admin frontend for the selected API and serves it locally." >&2
}

if [[ "$TARGET_ENVIRONMENT" == "--help" || "$TARGET_ENVIRONMENT" == "-h" ]]; then
  usage
  exit 0
fi

if (( $# != 1 )); then
  usage
  exit 64
fi

case "$TARGET_ENVIRONMENT" in
  test)
    API_BASE_URL="https://api.test.bingo.bakaroo.com"
    ;;
  prod)
    API_BASE_URL="https://api.bingo.bakaroo.com"
    echo "WARNING: Admin will use the PRODUCTION API; actions may affect production data." >&2
    ;;
  *)
    usage
    exit 64
    ;;
esac

if ! command -v npm >/dev/null 2>&1; then
  echo "ERROR: npm is required but was not found on PATH." >&2
  exit 1
fi

echo "Building Admin for $TARGET_ENVIRONMENT using $API_BASE_URL"
bash "$SCRIPT_DIR/deployment/admin/build-admin.sh" \
  --api-base-url "$API_BASE_URL" \
  --environment "$TARGET_ENVIRONMENT"

echo "Serving the local $TARGET_ENVIRONMENT Admin preview; press Ctrl+C to stop."
cd "$ADMIN_DIR"
npm run preview -- --host 127.0.0.1
