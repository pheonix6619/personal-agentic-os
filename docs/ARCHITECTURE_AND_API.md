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

---

## v1.7.0 Upgrade — Architecture, Context Optimization, Visualization & Lifecycle

### 1. Dual-Mode Runtime Architecture (Chat Agent vs. Agentic Mode)

Both modes share a single FastAPI core (model router/gateway, modular tool registry, SQLite WAL persistence, memory service, context manager, policy tier engine, and streaming SSE infrastructure) while enforcing distinct execution policies:

| Aspect | Chat Agent (`/api/conversations/{id}/messages/stream`) | Agentic Mode (`/api/tasks/stream`) |
| --- | --- | --- |
| Default behavior | Fast single-pass streaming response; zero forced planning steps | Explicit autonomous multi-step loop (`Plan -> Act -> Observe -> Verify`) |
| Tool access | Optional Tier-1 safe tools (`web_search`, `web_fetch`, `web_fetch_batch`, `memory_search`, `document_search`, `github_analyze`, `render_html_visual`) | Full sandbox + workspace + document builders + Tier-3 HITL tools |
| Safety / Write tools | Workspace write/delete, Python sandbox, shell execution excluded | Workspace CRUD/Git, `bubblewrap` Python/shell sandbox, HITL confirmation |
| Loop & retry bounds | Bounded by `CHAT_MAX_TOOL_ROUNDS` (default `3`) | `max_steps` (`1..20`), retry & duplicate call guard (`AGENT_MAX_TOOL_RETRIES`, default `2`) |
| Telemetry | `meta`, `thinking`, `tool_start`, `tool_result`, `token`, `references`, `done` | All Chat events plus `task_progress` (`step`, `max_steps`, `completed`, `failed`, `pending`) & `approval_required` |

### 2. Chat Agent Execution Flow

1. User prompt and optional attachments enter `conversations.py`, which invokes `assemble_context(..., mode="chat")`.
2. `stream_nim_chat` (`gateway.py`) binds Tier-1 `CHAT_TOOL_NAMES` definitions filtered by active user plugin toggles via `get_tool_definitions_for_mode("chat", ...)`.
3. If the upstream model emits plain response deltas with no `tool_calls`, tokens stream immediately in one upstream round with low TTFT.
4. When live lookup or document lookup is required and the model emits `tool_calls`, the gateway validates Tier-1 policy, executes tools asynchronously, streams `tool_start`/`tool_result`/`references`, feeds observations back cleanly (up to `CHAT_MAX_TOOL_ROUNDS`), and streams the grounded final answer.

### 3. Agentic Mode Execution Flow

1. `run_agent_task` (`agent.py`) loads selective history and document context via `assemble_context(..., mode="agent")` and exposes full allowed tool definitions via `get_tool_definitions_for_mode("agent", ...)`.
2. Each step tracks normalized call signatures in `failed_call_counts` and `identical_call_counts`. Identical repeated calls beyond `AGENT_MAX_TOOL_RETRIES` (or `> 2` duplicates) are intercepted before execution and reported cleanly via `tool_result` (`status="failed"`) and an explicit observation instructing the model to switch strategy or synthesize.
3. After each tool execution, `agent.py` emits a `task_progress` SSE frame reporting `step`, `max_steps`, `completed`, `failed`, and `pending` counts.
4. Tier-3 operations (`run_shell`, `workspace_delete`, destructive git) checkpoint SQLite state and emit `approval_required` until resolved via `POST /api/tasks/{task_id}/approve`.

### 4. Context Management & Token Optimization (`backend/app/context_manager.py`)

Context assembly is completely provider-independent:
- **Intent Classification (`classify_request_intent`):** Classifies each turn into `multi_step_agent`, `document_related`, `research`, `data_analysis`, `coding_assistance`, `technical_explanation`, or `general_conversation`.
- **Selective Retrieval:**
  - General technical/conversational questions (e.g., `"What is polymorphism?"`) inject **0 document chunks** and skip irrelevant personal memory injection.
  - Document-related queries (attachments, digest/PDF references, `"compare"` queries) call `retrieve_relevant_document_chunks(...)` over `digests/*.md` and text/CSV workspace files, chunked along paragraph boundaries (`chunk_markdown_text`), keyword-scored, deduplicated, and capped (`top_k=4`, `max_total_chars=3600`). Multi-document `"compare"` prompts ensure cross-source diversity.
  - Previous conversation turns only carry compact attachment stubs after the newest turn (`rev_idx == 0` retains full digest only on the turn where it was attached).
- **Token Budget & Trimming:** Available input budget is `max(2048, MAX_CONTEXT_TOKENS - RESERVED_RESPONSE_TOKENS)`. `_select_history_under_budget` trims oldest history turns cleanly while always preserving the newest user turn and system prompt.
- **Safe Observability (`context_stats`):** Emitted inside `done` SSE events (and `retrieved_docs` on `user_saved`) when `EXPOSE_DEBUG_CONTEXT_STATS=true`: includes `intent`, `system_prompt_tokens`, `history_tokens`, `memory_tokens`, `document_tokens`, `tool_result_tokens`, `total_input_tokens`, `token_budget`, `retrieved_document_count`, `retrieved_memory_count`, `history_turns_included`, `history_turns_total`, and `context_retrieval_ms`. Private system prompts and hidden chain-of-thought are never leaked in `context_stats`.

### 5. Visualization Engine (`aos-viz` & Rich Renderers)

- **Unified Envelope (`aos-viz` / JSON):** Supports fenced ` ```aos-viz `, ` ```viz `, ` ```diagram `, or explicit JSON envelopes matching:
  `{"type":"diagram","format":"mermaid|svg|chart|slides|html","title":"...","content":"...|{...}","description":"..."}`
- **Client Rendering & Security:**
  - **Android:** `MarkdownBlockParser.parseUnifiedVizEnvelope` dispatches cleanly to nonce-locked offline `mermaid@10.9.3` (`SandboxedMermaidWebView`, `securityLevel:'strict'`), CSP-locked SVG/HTML sandbox (`HtmlSvgSanitizer`, `script-src 'none'`), native Compose `Canvas` charts (`AosCanvasChartCard`), interactive `SlidesPlayerBody`, and KaTeX formulas. Chart and Mermaid cards include a `"Copy"` / `"Source"` action with temporary `"Copied"` confirmation.
  - **Web PWA (`frontend/src/lib/markdown.js`):** Renders fenced code, DOMPurify-sanitized HTML, KaTeX display/inline math, and sandboxed `srcdoc` `aos-viz` frames (`default-src 'none'`, isolated iframe origin) with adaptive dark/light CSS variables.
  - **Safe Fallback:** Malformed or empty visualization envelopes safely fall back to formatted code blocks.

### 6. Streaming Request Lifecycle & Copy Controls

- **Single Mutually-Exclusive Lifecycle:** Android (`RequestLifecycleState`: `IDLE`, `PREPARING`, `THINKING`, `TOOL_EXECUTION`, `RESPONDING`, `COMPLETED`, `CANCELLED`, `FAILED`) and Svelte PWA ensure at most one active indicator renders at any time. Thinking spinners and live peek boxes collapse automatically once `TokenDelta` begins `RESPONDING`.
- **Copy Controls:** Both user prompt bubbles and assistant replies (preserving raw Markdown, math, and code blocks) include one-tap Copy buttons with temporary `"Copied"` confirmation and clipboard failure reporting.

### 7. Updated SSE Events & Environment Variables

- **New / Extended SSE Frames:**
  - `user_saved`: includes `retrieved_docs` count alongside `message_id`, `conversation_title`, `recalled_items`.
  - `task_progress`: `{ "task_id", "step", "max_steps", "completed", "failed", "pending" }`.
  - `done`: includes `timing` breakdown and `context_stats` object (when `EXPOSE_DEBUG_CONTEXT_STATS=true`).
- **Environment Configuration (`backend/.env`):**
  - `MAX_CONTEXT_TOKENS` (default `16384`) — total context token ceiling.
  - `RESERVED_RESPONSE_TOKENS` (default `2048`) — output token reserve subtracted from input budget.
  - `CHAT_MAX_TOOL_ROUNDS` (default `3`) — maximum upstream tool-call passes in Chat Agent mode.
  - `AGENT_MAX_TOOL_RETRIES` (default `2`) — maximum retries for identical failing calls in Agentic Mode.
  - `EXPOSE_DEBUG_CONTEXT_STATS` (default `true`) — include non-sensitive `context_stats` telemetry in `done` events.

---

## v1.8.0 Upgrade — Tree Branching, Unified Composer & Activity Telemetry

### 1. SQLite Schema v9 Tree-Based Conversation Model (`backend/app/db.py`, `conversations.py`)
- Added `parent_message_id`, `branch_group_id`, `branch_index`, `is_active_branch`, and `prompt_tree_json` columns on `messages` (with tree lookup indexes).
- Editing a user prompt (`SendMessageBody.edit_message_id`) creates a sibling branch under the same `branch_group_id` and marks the replaced branch's descendants inactive (`is_active_branch = 0`) while keeping all prior branches queryable.
- Added `POST /api/conversations/{conv_id}/branches/select` (`SelectBranchBody`) to toggle active conversation branches and re-hydrate sibling metadata (`siblings` arrays) cleanly in `GET /api/conversations/{conv_id}`.

### 2. Hierarchical Prompt Tree Parsing (`context_manager.py`, `PromptTreeModels.kt`, `PromptTreeCard.kt`)
- `build_prompt_tree(query_text, intent, retrieved_chunks, recalled_memories)` decomposes complex prompts into root intent, subtask clauses, search/document/compute/tool branches, and persists JSON in `prompt_tree_json` plus emits `prompt_tree` inside `user_saved` SSE frames.
- Clients render a **Tree** chip opening an interactive modal sheet (`PromptTreeCard` on Android, Prompt Tree dialog on Web PWA).

### 3. Unified Composer, Think/Tools Policies & Activity Window
- `SendMessageBody` (`conversations.py`) and `StartTaskBody` (`tasks.py`) accept explicit boolean flags `enable_tools` and `enable_thinking`, backed by persisted client preferences (`PreferencesStore` on Android, `localStorage` on Web PWA).
- Both Android (`AosAgentTelemetry`) and Web PWA (`App.svelte`) merge streaming thinking, web searches, tool calls, and context preparation inside a bounded scrollable activity window that automatically collapses upon completion.
- Reference attribution renders inline as an ultra-minimal domain-icon `"N sources"` chip opening a modal sheet with full titles, snippets, and URLs.

---

## v2.0.0 Upgrade — Plugin & MCP Ecosystem, On-Device Voice & Audit
- **Plugin & MCP Architecture (`backend/app/plugins_registry.py`, `backend/app/mcp_client.py`):** Unified registry enforcing Chat vs. Agentic tool modes, dynamic MCP tool discovery (`POST /api/extensions/mcp/{id}/discover`), read-only vs. write policy tiering (`evaluate_tool_policy`), SSRF/AES-GCM credential isolation, owner-only allowlisted `stdio` MCP, declarative plugin install/uninstall (`/api/extensions/plugins/install`), and `plugin_execution_logs` SQLite telemetry (Migration v10).
- **Android Hybrid On-Device Voice (`OnDeviceVoiceCoordinator`, `VoiceModelManager`):** Supports Android System `SpeechRecognizer`/`TextToSpeech` (0 MB overhead) alongside on-demand downloadable `sherpa-onnx` v2.0.4 (`arm64-v8a`) models in `filesDir/voice_models/` (outside Room DB) with mutually exclusive STT/TTS lifecycle and 60s native memory release. Supports `en-IN`, `en-US`, and `te-IN` (with Android System TTS handling Telugu output cleanly).

## v1.9.0 Upgrade — Automated Pipeline, Strix Security Gate, TLS/Backups & Web Parity

### 1. Automated 5-Stage Verification & Strix Gate
- **CI Matrix ([.github/workflows/ci-and-strix.yml](file:///storage/emulated/0/Download/kernel/.github/workflows/ci-and-strix.yml)):** Runs `secret-hygiene`, `backend-check` (`ruff` + `pytest`), `frontend-check` (`vitest` + `vite build` entry chunk `< 300 kB`), `android-check` (`testDebugUnitTest`), `e2e-playwright`, and `strix-security-gate` (`strix -n -t ./ --scan-mode quick --max-budget 10`).
- **Local Pre-Push Script ([scripts/verify_local.sh](file:///storage/emulated/0/Download/kernel/scripts/verify_local.sh)):** Orchestrates secret hygiene, backend tests, and frontend Vitest + bundle verification before remote push or release builds.
- **Policy Enforcement ([.agents/rules/strix-predeploy.md](file:///storage/emulated/0/Download/kernel/.agents/rules/strix-predeploy.md)):** Halts production deploys unless Strix exits `0`.

### 2. Transport Security & Automated SQLite Backups
- **Caddy Security Headers ([deploy/Caddyfile](file:///storage/emulated/0/Download/kernel/deploy/Caddyfile)):** Sets `X-Content-Type-Options: nosniff`, `X-Frame-Options: SAMEORIGIN`, and `Referrer-Policy: strict-origin-when-cross-origin`; `deploy/setup_ubuntu.sh` enables automatic Let's Encrypt HTTPS + `COOKIE_SECURE=true` when `AOS_DOMAIN` is configured.
- **Online Backups ([deploy/backup_sqlite.sh](file:///storage/emulated/0/Download/kernel/deploy/backup_sqlite.sh), [agentic-os-backup.timer](file:///storage/emulated/0/Download/kernel/deploy/agentic-os-backup.timer)):** Runs daily WAL-safe `.backup` snapshots into `/opt/agentic-os/data/backups/` with gzip compression and 7-day rolling rotation.

### 3. Modular Web PWA & Test Suites
- Extracted `ComposerDock.svelte`, `PersonasModal.svelte`, `SourcesModal.svelte`, `PromptTreeModal.svelte`, `ActivityWindow.svelte`, and `promptTree.js`; added Rollup `manualChunks` splitting `katex`, `highlight.js`, and `marked`/`dompurify`; wired `/api/personas/*` + PDF upload in the Clip (`📎`) menu; added Vitest (`frontend/src/lib/__tests__/frontendCore.test.js`), Playwright (`frontend/tests/e2e.spec.mjs`), and Jetpack Compose UI tests (`android/app/src/androidTest/java/com/agenticos/app/AosComposeUiTest.kt`).
