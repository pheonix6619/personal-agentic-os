#!/usr/bin/env bash
set -euo pipefail

# Bootstrap Personal Agentic OS on Ubuntu 24.04 (self-hosted 1 GB RAM safe setup)
# Run from the repository root as root or via sudo: `sudo bash deploy/setup_ubuntu.sh`

APP_ROOT="/opt/agentic-os"
REPO_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"

apt-get update
apt-get install -y --no-install-recommends \
  python3 python3-venv python3-pip bubblewrap ripgrep git sqlite3 caddy openssl

if ! id -u agenticos >/dev/null 2>&1; then
  useradd --system --home-dir "$APP_ROOT" --shell /usr/sbin/nologin agenticos
fi

mkdir -p "$APP_ROOT/backend" "$APP_ROOT/data/uploads" "$APP_ROOT/data/workspace" "$APP_ROOT/data/releases" "$APP_ROOT/frontend-dist"
cp -r "$REPO_DIR/backend/app" "$APP_ROOT/backend/"
cp -r "$REPO_DIR/backend/scripts" "$APP_ROOT/backend/"
cp "$REPO_DIR/backend/requirements.txt" "$APP_ROOT/backend/"

if [ ! -d "$APP_ROOT/venv" ]; then
  python3 -m venv "$APP_ROOT/venv"
fi
"$APP_ROOT/venv/bin/pip" install --no-cache-dir -r "$APP_ROOT/backend/requirements.txt"

if [ ! -f "$APP_ROOT/.env" ]; then
  SECRET="$(openssl rand -hex 32)"
  sed "s/REPLACE_WITH_64_CHAR_RANDOM_SECRET/$SECRET/" "$REPO_DIR/backend/.env.example" > "$APP_ROOT/.env"
  chmod 0600 "$APP_ROOT/.env"
fi

if [ -d "$REPO_DIR/frontend/dist" ]; then
  cp -r "$REPO_DIR/frontend/dist/"* "$APP_ROOT/frontend-dist/"
fi

cp "$REPO_DIR/deploy/agentic-os.service" /etc/systemd/system/agentic-os.service
cp "$REPO_DIR/deploy/backup_sqlite.sh" "$APP_ROOT/backup_sqlite.sh"
chmod 0750 "$APP_ROOT/backup_sqlite.sh"
cp "$REPO_DIR/deploy/agentic-os-backup.service" /etc/systemd/system/agentic-os-backup.service
cp "$REPO_DIR/deploy/agentic-os-backup.timer" /etc/systemd/system/agentic-os-backup.timer

if [ -n "${AOS_DOMAIN:-}" ]; then
  sed "s|^:80 {|${AOS_DOMAIN} {|" "$REPO_DIR/deploy/Caddyfile" > /etc/caddy/Caddyfile
  if grep -q '^COOKIE_SECURE=' "$APP_ROOT/.env"; then
    sed -i 's|^COOKIE_SECURE=.*|COOKIE_SECURE=true|' "$APP_ROOT/.env"
  else
    echo "COOKIE_SECURE=true" >> "$APP_ROOT/.env"
  fi
else
  cp "$REPO_DIR/deploy/Caddyfile" /etc/caddy/Caddyfile
fi

chown -R agenticos:agenticos "$APP_ROOT"
chmod -R a+rX "$APP_ROOT/frontend-dist"

systemctl daemon-reload
systemctl enable --now agentic-os.service
systemctl enable --now agentic-os-backup.timer
systemctl restart caddy

echo "Done! Check health at: curl -s http://127.0.0.1/health"
