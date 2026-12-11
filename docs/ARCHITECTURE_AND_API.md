# System Architecture, API Reference, Dependencies & Release Info

## 1. Architecture Overview

Personal Agentic OS runs as a lightweight, single-node FastAPI + SQLite + static Svelte 5 PWA tuned for a 1 GB RAM / 1 vCPU VM:

```
Browser / Mobile PWA (http://<YOUR_SERVER_IP>/)
   │  Static Svelte 5 + Tailwind v4 + KaTeX + Marked + DOMPurify
   ▼
Caddy (:80, gzip/zstd, flush_interval -1 for SSE)
   │
   ▼
FastAPI Single Worker (127.0.0.1:8000, uvloop, MemoryMax=480M)
   ├── Auth & CSRF (/api/auth/*) ── Argon2id + 7-day sessions + Recovery codes
   ├── Model Registry (/api/models/*) ── 11 NIM models, EWMA TTFT ranking, circuit breakers
   ├── Chat & Memory (/api/conversations/*, /api/memory/*) ── Sticky auto-routing, <think> splitter, weighted BM25 FTS5
   ├── Media Pipeline (/api/files/*) ── Client + Pillow compression (<=165 KB for NIM VLMs)
   └── Agent Harness (/api/tasks/*, /api/artifacts/*)
          ├── Plan → Act → Observe → Verify loop with SQLite step checkpoints
          ├── 4-Tier Policy Engine + Single-use HMAC Tier-3 HITL approvals
          └── Tools: workspace CRUD, workspace_git, bubblewrap Python/shell, DDGS search, Selectolax web_fetch, GitHub REST API, Typst PDF, OpenPyXL XLSX, python-docx DOCX
   │
   ▼
SQLite WAL (/opt/agentic-os/data/agentic_os.db, Schema v5)
```

### Persistence Schema (`PRAGMA user_version = 5`)
- `users`: multi-user accounts (`owner` / `member`), Argon2id `password_hash`, `recovery_code_hash`
- `sessions`: cookie sessions + CSRF tokens
- `conversations`: `user_id`-scoped chats, `selected_model`, `pinned_model_id`, `session_summary`
- `messages` + `messages_fts` (FTS5): message content, `thinking_text`, `references_json`, `tool_runs_json`
- `memory_items` + `memory_fts` (FTS5): per-user structured memories (`profile`, `preference`, `project`, `fact`, `task_note`) weighted `bm25(memory_fts, 3.0, 2.0, 1.5)` + gated core injection (`_needs_core_profile`)
- `attachments`, `model_registry`, `model_probes`, `tasks`, `task_steps`, `approval_requests`, `artifacts`, `audit_log`

---

## 2. REST & SSE API Inventory

### Health & Models
- `GET /health` — SQLite connectivity, worker RSS MB, circuit states, key configuration check
- `GET /api/models`, `GET /api/models/health` — Ranked model list + RPM count
- `POST /api/models/probe` — Trigger 1-token live latency probe on stalest model (`6/minute` limit)

### Auth & Credentials
- `GET /api/auth/status` — `{initialized, allow_registration}`
- `POST /api/auth/bootstrap` — Initial owner creation
- `POST /api/auth/register` — Multi-user Sign Up (`member` role, returns one-time recovery code)
- `POST /api/auth/login` — Sign In (sets HTTP-only session cookie + CSRF token)
- `POST /api/auth/change-password` — Update username and/or password (requires current password)
- `POST /api/auth/recovery-code/regenerate` — Rotate one-time recovery code
- `POST /api/auth/reset-password` — Reset password using username + recovery code
- `POST /api/auth/logout`, `GET /api/auth/me` — Session teardown and current user profile

### Conversations, Media & Memory
- `GET /api/conversations`, `POST /api/conversations` — List/FTS-search and create chats
- `GET /api/conversations/{conv_id}`, `PATCH /api/conversations/{conv_id}`, `DELETE /api/conversations/{conv_id}` — Fetch history (`references`, `tool_runs`, `thinking_text`), update title/model/`reset_pin`, delete
- `POST /api/conversations/{conv_id}/messages/stream` — SSE stream emitting `user_saved`, `meta`, `thinking`, `token`, `error`, `done`
- `POST /api/files/upload`, `GET /api/files/{attachment_id}` — User-scoped image upload & retrieval
- `GET /api/memory`, `POST /api/memory`, `PATCH /api/memory/{memory_id}`, `DELETE /api/memory/{memory_id}` — Weighted FTS5 memory CRUD

### Agent Execution & Deliverables
- `POST /api/tasks/stream` — Start autonomous agentic task (`references`, `thinking`, `tool_start`, `tool_result`, `artifact_created`, `approval_required`, `token`, `done`)
- `POST /api/tasks/{task_id}/approve` — Resolve single-use HMAC Tier-3 approval (`run_shell`, `workspace_delete`) and resume SSE stream
- `GET /api/tasks/{task_id}` — Fetch task status and `task_steps`
- `GET /api/artifacts`, `GET /api/artifacts/{artifact_id}/download` — List and download generated PDF/XLSX/DOCX files

---

## 3. Dependency Inventory

### Backend ([requirements.txt](file:///storage/emulated/0/Download/kernel/backend/requirements.txt))
- **Web / ASGI:** `fastapi`, `uvicorn`, `uvloop`, `httptools`, `pydantic-settings`, `python-multipart`
- **Persistence & HTTP:** `aiosqlite`, `httpx`, `httpx-sse`, `tenacity`
- **Security:** `pwdlib[argon2]`, `itsdangerous`, `slowapi`, `nh3`, `defusedxml`
- **Media & Agent Tools:** `pillow`, `ddgs`, `selectolax`, `typst`, `openpyxl`, `python-docx`
- **Testing:** `pytest`, `pytest-asyncio`

### Frontend ([package.json](file:///storage/emulated/0/Download/kernel/frontend/package.json))
- **Runtime:** `svelte` (`^5.0.0`), `dompurify` (`^3.2.0`), `marked` (`^15.0.0`), `highlight.js` (`^11.11.0`), `katex` (`^0.16.21`)
- **Build:** `vite` (`^6.0.0`), `@sveltejs/vite-plugin-svelte`, `tailwindcss` (`^4.0.0`), `@tailwindcss/vite`, `vite-plugin-pwa`

---

## 4. Release Information (`v1.0.0`)

- **Version:** `1.0.0` (Phase 1–8 Complete)
- **Verified Automated Suite:** `9 passed in 8.28s` (`pytest -v tests/test_core.py` inside `MemoryMax=450M`)
- **Live Memory Footprint:** Worker RSS `86.39 MB`; VM RAM `289 MiB` used / `952 MiB` total; Swap `0 MiB` used
- **Key Operational Caveats:**
  - Served over HTTP (`http://<YOUR_SERVER_IP>/`) by default or HTTPS when configured with a domain in `deploy/Caddyfile`.
  - Real-time web search (`DDGS`) and NIM inference depend on upstream external availability.
