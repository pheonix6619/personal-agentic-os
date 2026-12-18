#!/usr/bin/env bash
set -euo pipefail

# Stage 0 Automated Local Verification Pipeline for Personal Agentic OS
ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
WITH_ANDROID=0
WITH_E2E=0

for arg in "$@"; do
  case "$arg" in
    --with-android) WITH_ANDROID=1 ;;
    --with-e2e) WITH_E2E=1 ;;
  esac
done

echo "=== [1/4] Secret & Repository Hygiene Check ==="
if git -C "$ROOT_DIR" ls-files | grep -E '(^|/)\.env$|\.jks$|\.keystore$|keystore\.properties$|local\.properties$|\.db$|\.sqlite'; then
  echo "ERROR: Forbidden secret or local runtime artifact is tracked in git."
  exit 1
fi
echo "OK: Zero tracked secret/runtime files."

echo "=== [2/4] Backend Ruff + Pytest ==="
PY_BIN="${AOS_PYTHON_VENV:-$HOME/.venv-kernel/bin/python}"
if [ ! -x "$PY_BIN" ]; then
  PY_BIN="$(command -v python3)"
fi
if "$PY_BIN" -m ruff --version >/dev/null 2>&1; then
  "$PY_BIN" -m ruff check "$ROOT_DIR/backend/app" "$ROOT_DIR/backend/tests"
else
  echo "INFO: ruff not installed locally; skipping ruff lint check."
fi
(cd "$ROOT_DIR/backend" && "$PY_BIN" -m pytest -q tests/test_core.py)

echo "=== [3/4] Frontend Vitest + Production Build ==="
FE_STAGE="$HOME/.cache/aos-frontend-verify"
rm -rf "$FE_STAGE" && mkdir -p "$FE_STAGE"
cp -r "$ROOT_DIR/frontend/." "$FE_STAGE/"
rm -rf "$FE_STAGE/node_modules" "$FE_STAGE/dist"
(
  cd "$FE_STAGE"
  npm install --no-audit --no-fund --silent
  npm test
  npm run build
  node -e '
    const fs = require("fs");
    const path = require("path");
    const entries = fs.readdirSync("dist/assets").filter((f) => f.endsWith(".js") && f.startsWith("index-"));
    for (const f of entries) {
      const kb = fs.statSync(path.join("dist/assets", f)).size / 1024;
      console.log(`Entry bundle ${f}: ${kb.toFixed(2)} kB`);
    }
  '
  if [ "$WITH_E2E" -eq 1 ]; then
    npm run test:e2e
  fi
)
rm -rf "$FE_STAGE"

if [ "$WITH_ANDROID" -eq 1 ]; then
  echo "=== [4/4] Android Unit Tests ==="
  (cd "$ROOT_DIR/android" && env -u LD_PRELOAD gradle testDebugUnitTest --no-daemon --max-workers=1 -Dorg.gradle.jvmargs="-Xmx1024m -XX:MaxMetaspaceSize=448m")
else
  echo "=== [4/4] Android Unit Tests (skipped; pass --with-android to execute) ==="
fi

echo "Stage 0 verification passed. Reminder: run Strix gate (CI or Docker host) before deploying."
