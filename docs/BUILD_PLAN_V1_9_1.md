# Build Plan — Version 1.9.1: User-Level NVIDIA NIM Rate Limiting, Quota Guard & Clean Redeploy

**Target Version:** `1.9.1` (`versionCode = 17`, succeeding `1.9.0` / `versionCode = 16`)
**Verification Gate:** Automated local (`verify_local.sh --with-android`) + CI (`Secret Hygiene`, `Backend Lint & Pytest`, `Frontend Unit Tests & Build Budget`, `Android Unit Tests & Lint`, `Playwright E2E`); `Strix` runs on-demand via `workflow_dispatch`.

---

## 1. Problem Statement
While outbound pacing (`acquire_nim_rate_slot` at `1.65s` min interval in `backend/app/gateway.py`) prevents rapid-fire upstream bursts at the transport layer, individual users can still trigger NVIDIA NIM's ~40 RPM restriction (`HTTP 429 Too Many Requests`) or waste server memory on the `1 GB RAM` OCI VM when:
- Multiple tabs or repeated clicks issue overlapping `/messages/stream`, `/tasks`, or `/models/probe` calls.
- Rate limits in `slowapi` are keyed strictly by IP (`get_remote_address`) rather than `user_id`.
- Multi-step Chat (`chat_max_tool_rounds`) and Agentic loops multiply a single user prompt into several upstream NIM API calls without tracking per-user 60-second NIM RPM consumption.
- Users receive no proactive cooldown/headroom feedback before hitting NIM's ceiling.

---

## 2. Implementation Phases

### Phase 1: Per-User NIM Quota & Cooldown Engine (`backend/app/`)
- **`config.py` (`Settings`):**
  - `user_nim_max_rpm: int = 24` (rolling 60s upstream NIM call ceiling per user, preserving safe headroom below NIM's ~40 RPM limit for multi-turn tool calls & retries)
  - `user_nim_min_cooldown_s: float = 1.75` (minimum gap between user-initiated turns/probes)
  - `user_nim_max_concurrent_turns: int = 1` (prevent overlapping active NIM streams per user)
- **`security.py` / `gateway.py`:**
  - Add per-user sliding-window NIM call ledger + cooldown + active-turn guard (`enforce_user_nim_budget`, `record_user_nim_call`, `release_user_nim_turn`, `get_user_nim_quota`).
  - Bypass waiting/throttling in `environment == "test"` unless explicitly enabled in quota tests so pytest remains fast.

### Phase 2: Route & Loop Integration (`backend/app/routes/` & `agent.py`)
- Enforce `enforce_user_nim_budget(user.user_id, settings)` at the entry of:
  - `POST /api/conversations/{conv_id}/messages/stream` (`routes/conversations.py`)
  - `POST /api/tasks` (`routes/tasks.py`)
  - `POST /api/models/probe` & `POST /api/models/probe-all` (`routes/models.py`)
- Return structured `HTTP 429` with `Retry-After` header and JSON `{detail, code: "USER_NIM_RATE_LIMIT", retry_after_seconds, rpm_used, rpm_limit}` before hitting NVIDIA NIM.
- Pass `user_id` into `acquire_nim_rate_slot(settings, user_id=...)` from `gateway.py`, `agent.py`, and `models_registry.py` so every outbound upstream call records accurately in the user's rolling 60s window.
- Surface live user quota snapshot (`rpm_used`, `rpm_limit`, `cooldown_remaining_s`, `active_turns`) in `GET /api/models/health` (and `GET /api/models/quota`).

### Phase 3: Client Cooldown & Countdown UX (Web + Android)
- **Web (`frontend/src/App.svelte`):**
  - Respect `HTTP 429` `retry_after_seconds` / `Retry-After` with an inline composer countdown banner (preserving the drafted prompt untouched) and disable burst re-submits during the `1.75s` turn cooldown.
  - Display subtle `RPM used / limit` headroom indicator inside the Model / Activity header or model selector.
- **Android (`android/app/`):**
  - Parse `429` `retry_after_seconds` / `Retry-After` cleanly in `ChatRepository` / `ChatViewModel` with prompt preservation and live retry countdown, bumping `versionCode = 17` / `versionName = "1.9.1"` cleanly at release time.

### Phase 4: Verification, Strix Gate & Redeployment
- **Automated Tests:**
  - Add pytest cases in `backend/tests/test_core.py` verifying per-user cooldown (`1.75s`), rolling `user_nim_max_rpm` `HTTP 429` + `Retry-After` enforcement, concurrent turn lock, and cross-user quota isolation.
  - Add Vitest coverage for client 429 countdown formatting and prompt preservation.
- **Full Pipeline Gate:**
  - Pass `bash scripts/verify_local.sh --with-android` (`pytest`, `vitest`, `vite build`, Gradle `testDebugUnitTest`).
  - Push `main` and confirm all 6 CI jobs pass in `.github/workflows/ci-and-strix.yml`, including `Strix Cybersecurity Agent Gate` (`exit code 0`, 0 validated Critical/High findings).
- **Redeployment (`v1.9.1`):**
  - Sync verified backend & built frontend assets to OCI (`/opt/agentic-os/`), run remote health + DB migration + systemd checks, publish Android OTA APK if Android files changed, and send completion summary via `@Termux_updates_bot`.
