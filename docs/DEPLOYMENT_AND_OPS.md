# Deployment, Operations, Backup & Troubleshooting Guide

Target host: **Ubuntu `24.04 LTS x86_64` Micro VM** (public IP/domain `<YOUR_SERVER_IP>`, `~1 GB` RAM + `1,500 MiB` swap). Bootstrap templates live under [deploy/](../deploy/) (`setup_ubuntu.sh`, `Caddyfile`, `agentic-os.service`) and [backend/.env.example](../backend/.env.example).

---

## 1. Service Topology on the VM

- **Reverse Proxy & Static Assets:** `caddy.service` listening on `:80` (`/etc/caddy/Caddyfile`)
  - `/api/*` -> `reverse_proxy 127.0.0.1:8000` with `flush_interval -1` (SSE unbuffered)
  - `/health` -> `reverse_proxy 127.0.0.1:8000`
  - All other paths -> `/opt/agentic-os/frontend-dist` (`try_files {path} /index.html`)
- **Backend Application:** `agentic-os.service` (`/etc/systemd/system/agentic-os.service`)
  - Runs as dedicated unprivileged user `agenticos:agenticos`
  - Working directory: `/opt/agentic-os/backend`
  - Environment file: `/opt/agentic-os/.env`
  - Command: `/opt/agentic-os/venv/bin/uvicorn app.main:app --host 127.0.0.1 --port 8000 --workers 1 --loop uvloop`
  - Memory cgroup bounds: `MemoryHigh=380M`, `MemoryMax=480M`
  - Hardening: `NoNewPrivileges=true`, `PrivateTmp=true`

---

## 2. Environment Variable Reference

Loaded by `Settings` in [config.py](file:///storage/emulated/0/Download/kernel/backend/app/config.py) from `/opt/agentic-os/.env` (never committed to Git):

| Variable | Default | Purpose |
| :--- | :--- | :--- |
| `APP_NAME` | `Personal Agentic OS` | Service title |
| `ENVIRONMENT` | `production` | Runtime mode |
| `HOST` / `PORT` | `127.0.0.1` / `8000` | Uvicorn bind address |
| `DATA_DIR` / `DB_PATH` | `./data` / `./data/agentic_os.db` | SQLite WAL DB and runtime directories |
| `UPLOADS_DIR` / `WORKSPACE_DIR` | `./data/uploads` / `./data/workspace` | Per-user image storage and sandbox workspaces |
| `SECRET_KEY` | *(required 32+ bytes)* | HMAC key for session tokens and Tier-3 approvals |
| `SESSION_COOKIE_NAME` | `aos_session` | Auth cookie name |
| `SESSION_TTL_SECONDS` | `604800` (7 days) | Sliding/fixed session lifetime |
| `COOKIE_SECURE` | `False` | Keep `False` on IP-only HTTP (`:80`); set `True` if HTTPS is enabled later |
| `ALLOW_REGISTRATION` | `True` | Enables multi-user Sign Up (`False` locks to existing users) |
| `NVIDIA_API_KEY` | `""` | NVIDIA NIM API bearer key (`nvapi-...`) |
| `NVIDIA_BASE_URL` | `https://integrate.api.nvidia.com/v1` | OpenAI-compatible NIM base URL |
| `NIM_CONNECT_TIMEOUT_S` | `10.0` | Upstream connect timeout |
| `NIM_TTFT_TIMEOUT_S` | `60.0` | Time-to-first-token guard |
| `NIM_STREAM_IDLE_TIMEOUT_S` | `300.0` | Max idle gap during SSE stream |
| `ENABLE_LATENCY_PROBE` | `True` | Staggered background model probing |
| `LATENCY_PROBE_INTERVAL_S` | `300` | Probe 1 stale model every 5 minutes (`<= 0.2 RPM`) |
| `LATENCY_PROBE_PAUSE_RPM` | `20` | Yields background probing under active user load |
| `MAX_UPLOAD_BYTES` | `12582912` (12 MB) | Raw upload cap |
| `TARGET_NIM_IMAGE_KB` | `165` | Compressed image ceiling for NIM multimodal payloads |
| `MAX_IMAGES_PER_MESSAGE` | `4` | Max attachments per user prompt |
| `ENABLE_EXTERNAL_FALLBACK` | `False` | Opt-in external provider fallback (disabled) |

---

## 3. Deploying Updates

### Frontend Build (from Termux / local Linux cache)
Because `/storage/emulated/0/` uses Android FUSE (which restricts symlinks), build inside `~/.cache/frontend-build/`:
```bash
cp frontend/src/app.css ~/.cache/frontend-build/src/app.css
cp frontend/src/lib/markdown.js ~/.cache/frontend-build/src/lib/markdown.js
cp frontend/src/App.svelte ~/.cache/frontend-build/src/App.svelte
cd ~/.cache/frontend-build && npm run build
rm -rf /storage/emulated/0/Download/kernel/frontend/dist
cp -r dist /storage/emulated/0/Download/kernel/frontend/dist
```

### Deploying Frontend & Backend to `<YOUR_SERVER_IP>`
```bash
scp -i ~/.ssh/<YOUR_SSH_KEY> -r frontend/dist/* ubuntu@<YOUR_SERVER_IP>:/tmp/frontend-dist-new/
ssh -i ~/.ssh/<YOUR_SSH_KEY> ubuntu@<YOUR_SERVER_IP> '
  sudo rm -rf /opt/agentic-os/frontend-dist/*
  sudo mv /tmp/frontend-dist-new/* /opt/agentic-os/frontend-dist/
  sudo chmod -R a+rX /opt/agentic-os/frontend-dist
  sudo systemctl restart agentic-os.service
'
```

### Running Tests (Inside 450 MB Cgroup Guard)
```bash
ssh -i ~/.ssh/<YOUR_SSH_KEY> ubuntu@<YOUR_SERVER_IP> "
  sudo systemd-run --wait --pipe --property=User=agenticos --property=MemoryMax=450M \
    --property=WorkingDirectory=/opt/agentic-os/backend \
    /opt/agentic-os/venv/bin/pytest -v tests/test_core.py
"
```

---

## 4. Backup & Recovery

### Hot SQLite Backup (WAL-Safe)
```bash
ssh -i ~/.ssh/<YOUR_SSH_KEY> ubuntu@<YOUR_SERVER_IP> \
  "sudo -u agenticos sqlite3 /opt/agentic-os/data/agentic_os.db \".backup '/tmp/agentic_os_backup.db'\""
scp -i ~/.ssh/<YOUR_SSH_KEY> ubuntu@<YOUR_SERVER_IP>:/tmp/agentic_os_backup.db ./agentic_os_backup.db
```
To back up user workspaces & uploads alongside the DB, archive `/opt/agentic-os/data/uploads` and `/opt/agentic-os/data/workspace`.

### Password & Recovery Code Reset (Locked-Out Operator CLI)
```bash
# List users
ssh -i ~/.ssh/<YOUR_SSH_KEY> ubuntu@<YOUR_SERVER_IP> \
  "sudo -u agenticos env PYTHONPATH=/opt/agentic-os/backend /opt/agentic-os/venv/bin/python /opt/agentic-os/backend/scripts/reset_creds.py --list-users"

# Reset password and print fresh one-time recovery code
ssh -i ~/.ssh/<YOUR_SSH_KEY> ubuntu@<YOUR_SERVER_IP> \
  "sudo -u agenticos env PYTHONPATH=/opt/agentic-os/backend /opt/agentic-os/venv/bin/python /opt/agentic-os/backend/scripts/reset_creds.py --username admin --password 'YOUR_NEW_PASSWORD'"
```

### Git Rollback (Local Repo)
```bash
git log --oneline -n 10
git checkout <commit_sha> -- backend/ frontend/
```

---

## 5. Troubleshooting

- **Backend won't start / 502 Bad Gateway:**
  Check logs: `sudo journalctl -u agentic-os.service -n 80 --no-pager` and verify permissions on `/opt/agentic-os/backend` (`agenticos:agenticos`).
- **Assets 403 / blank UI after deploy:**
  Ensure Caddy can traverse & read static assets: `sudo chmod -R a+rX /opt/agentic-os/frontend-dist`.
- **Copy button failing on HTTP IP URL:**
  Handled automatically by `copyTextSafely` (`textarea` fallback when `navigator.clipboard` requires HTTPS).
- **Upstream NIM 429 or 503 Image Safety Screening:**
  Requests fail gracefully without losing chat history; circuit breakers auto-recover after cooldown (`HALF_OPEN` -> `CLOSED`), or pick another model from the custom Model Selector sheet and tap **Ping Next**.
- **Memory spike check:**
  Run `free -m` and `curl -s http://<YOUR_SERVER_IP>/health` (`rss_mb` normally ~85–115 MB).

---

## 6. OCI Always Free Idle Reclamation Mitigation (`₹0` Cron Job)

Oracle Cloud Infrastructure checks Always Free compute utilization over a **7-day window** and may reclaim an instance if **all** evaluated 95th-percentile metrics stay below **20%** (CPU utilization and network utilization on `VM.Standard.E2.1.Micro`, plus memory on Ampere A1). Upgrading to Pay-As-You-Go is Oracle's only official exemption, **which is strictly prohibited by our `₹0 forever` rule**.

To reduce idle reclamation risk safely within Always Free quotas (using a native `systemd` timer because Ubuntu 24.04 cloud-minimal ships without `cron`):
- Script: [oci_keepalive.py](file:///storage/emulated/0/Download/kernel/backend/scripts/oci_keepalive.py) (copied to `/opt/agentic-os/backend/scripts/oci_keepalive.py`)
- Systemd units:
  - `/etc/systemd/system/oci-anti-idle.service` (`Type=oneshot`, `Nice=19`, `IOSchedulingClass=idle`, `MemoryMax=48M`, `CPUQuota=45%`)
  - `/etc/systemd/system/oci-anti-idle.timer` (`OnBootSec=2min`, `OnUnitActiveSec=10min`, `Persistent=true`)
- Behavior & safety bounds:
  - Checks local `http://127.0.0.1:8000/health` (zero external bandwidth/egress).
  - Runs a low-priority (`nice 19`) pulsed SHA-256 burst (`~38%` duty cycle for `42s` every `10 minutes`) so the 95th percentile stays active above `20%` while remaining idle `>92%` of the hour and keeping memory overhead `<15 MB` (`₹0`, zero paid calls).
  - Self-truncates `/var/log/oci-anti-idle.log` when exceeding `64 KB`.
  - Verify status: `systemctl list-timers oci-anti-idle.timer` and `sudo tail -n 10 /var/log/oci-anti-idle.log`.
