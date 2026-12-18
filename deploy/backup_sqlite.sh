#!/usr/bin/env bash
set -euo pipefail

# Online WAL-safe SQLite snapshot + gzip compression + 7-day rolling pruning
DB_PATH="${AOS_DB_PATH:-/opt/agentic-os/data/agentic_os.db}"
BACKUP_DIR="${AOS_BACKUP_DIR:-/opt/agentic-os/data/backups}"
RETENTION_DAYS="${AOS_BACKUP_RETENTION_DAYS:-7}"

if [ ! -f "$DB_PATH" ]; then
  echo "Database not found at $DB_PATH; skipping backup."
  exit 0
fi

mkdir -p "$BACKUP_DIR"
STAMP="$(date -u +%Y%m%dT%H%M%SZ)"
RAW_SNAP="$BACKUP_DIR/agentic_os_${STAMP}.db"
GZ_SNAP="${RAW_SNAP}.gz"

sqlite3 "$DB_PATH" ".timeout 5000" ".backup '$RAW_SNAP'"
gzip -9 "$RAW_SNAP"
chmod 0600 "$GZ_SNAP"

find "$BACKUP_DIR" -name 'agentic_os_*.db.gz' -type f -mtime +"$RETENTION_DAYS" -delete
echo "Backup written: $GZ_SNAP"
