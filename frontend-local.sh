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
    PREVIEW_PORT=4273
    ;;
  prod)
    API_BASE_URL="https://api.bingo.bakaroo.com"
    PREVIEW_PORT=4274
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

# Dedicated new origins avoid inheriting sessions from the old shared :4173 preview.
PREVIEW_ORIGIN="http://127.0.0.1:$PREVIEW_PORT"
# Every invocation owns its output, including repeated builds of the same environment.
BUILD_DIR="$(mktemp -d "${TMPDIR:-/tmp}/bingo-admin-$TARGET_ENVIRONMENT.XXXXXX")"
trap 'rm -rf -- "$BUILD_DIR"' EXIT

echo "Building Admin for $TARGET_ENVIRONMENT using $API_BASE_URL"
bash "$SCRIPT_DIR/deployment/admin/build-admin.sh" \
  --api-base-url "$PREVIEW_ORIGIN" \
  --environment "$TARGET_ENVIRONMENT" \
  --out-dir "$BUILD_DIR"

echo "Serving $TARGET_ENVIRONMENT Admin at $PREVIEW_ORIGIN (API: $API_BASE_URL); press Ctrl+C to stop."
cd "$ADMIN_DIR"
ADMIN_PREVIEW_API_TARGET="$API_BASE_URL" npm run preview -- \
  --config preview-local.config.ts --host 127.0.0.1 \
  --port "$PREVIEW_PORT" --strictPort --outDir "$BUILD_DIR"
