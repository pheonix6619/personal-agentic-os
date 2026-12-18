#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
TMP_DATA="$(mktemp -d)"
trap 'rm -rf "$TMP_DATA"' EXIT

export ENVIRONMENT="test"
export AOS_ENV="test"
export SECRET_KEY="e2e-test-secret-key-minimum-32-chars-long"
export DATA_DIR="$TMP_DATA"
export DB_PATH="$TMP_DATA/agentic_os.db"
export UPLOADS_DIR="$TMP_DATA/uploads"
export WORKSPACE_DIR="$TMP_DATA/workspace"
export STATIC_DIR="$ROOT_DIR/frontend/dist"
export ALLOW_REGISTRATION="true"

cd "$ROOT_DIR/backend"
exec python3 -m uvicorn app.main:app --host 127.0.0.1 --port 8000 --workers 1
