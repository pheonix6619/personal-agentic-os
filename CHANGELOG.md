# Changelog

Versioning rule:
- Every individual feature increment receives a `+0.0.1` (`x.x.1`) bump.
- Every bundled milestone release receives a `+0.1.0` (`x.1`) bump.

## [Planned / Next Update — 2.1.0]
- **Characters & Expressive Animations:** Introduce selectable interactive assistant characters/avatars and purposeful UI/character motion & state animations (postponed from `2.0.4`).

## [2.0.10] - 2026-12-20 (`versionCode = 25` · +2 increments)
1. **NVIDIA NVCF Server-Proxied Voice Intelligence (`voice.py`, `OnDeviceVoiceCoordinator`, `BackendApiClient`):**
   - Added `/api/voice/voices`, `/api/voice/tts` (NVIDIA Magpie-Multilingual TTS with per-persona voice mapping + base-voice fallback), and `/api/voice/stt` (Parakeet TDT 0.6B v2 for English, Whisper Large-v3 for Telugu/multilingual, automatic cross-fallback) reusing each signed-in user's encrypted `nvapi-` key with zero local model downloads required.
   - Implemented pipelined sentence-streaming TTS (`speakWithServerTts` prefetching chunk `i + 1` while playing chunk `i` via `AudioTrack`) and continuous RMS-VAD phrase streaming STT (`startServerPhraseListening`) that appends live punctuated transcripts as you speak and flushes cleanly on **Done**.
   - Fixed Ultron sluggishness and mid-sentence dead air (`0.98x` cadence, removed synthetic `[pause]`/`[slow]` prompt directives from `conversations.py` and `agent.py`).
2. **Streamlined Offline Backup Catalog & Settings UI (`VoiceModels.kt`, `PreferencesStore`, `SettingsVoiceAndPluginSections.kt`):**
   - Defaulted both STT and TTS to `Server (NIM)` with `Magpie` cloud voice selector + `Kokoro` offline voice selector per personality.
   - Removed the 6 redundant downloadable local voice packs (`Silero VAD`, old `Zipformer 2023`, `Moonshine`, `Whisper Tiny/Base`, `Piper`) and kept only the **2 best offline backup models** (`zipformer_en_in_int8` STT + `kokoro_multi_lang_int8` TTS).

## [2.0.9] - 2026-12-19 (`versionCode = 24` · +1 increment)
1. **Extended STT Pause Tolerance (`OnDeviceVoiceCoordinator`):**
   - Configured `EndpointConfig` (`rule1=6.0s`, `rule2=3.8s`) on `OnlineRecognizer` (`Streaming Zipformer`) and `EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS = 4500L` / `POSSIBLY_COMPLETE = 4000L` on Android `SpeechRecognizer` so brief pauses while speaking no longer exit mid-sentence.

## [2.0.8] - 2026-12-19 (`versionCode = 23` · +1 increment)
1. **Google Keyboard-Style Live Word-by-Word STT Restoration (`OnDeviceVoiceCoordinator`, `AosComposerDock`, `PreferencesStore`, `VoiceModels`):**
   - Restored live parallel word-by-word transcription directly inside the `Ask anything...` composer input box as you speak (`livePromptPreview`), so words appear instantaneously rather than buffering silently until Done.
   - Blocked `SpeechRecognizer` errors from silently falling back to batch offline `Whisper`/`Moonshine` (`OfflineRecognizer`); restored `v2.0.0`'s direct `startSystemListening` + streaming-only `Streaming Zipformer` fallback (`zipformer_en_in_int8` default) and removed `Silero VAD` frame-gating on `OnlineRecognizer` while keeping `Kokoro v1.0 Multi-Voice` TTS intact.
2. **TTS System-Init Fallback (`OnDeviceVoiceCoordinator`):**
   - Cleaned up broken failed `TextToSpeech` instances (`shutdown()` + null reset) and added automatic fallback to installed local Sherpa TTS (`Kokoro` / `Piper`) when Android System TTS fails to initialize.

## [2.0.7] - 2026-12-19 (`versionCode = 22` · +2 increments)
1. **Stop / Concurrency Race Fix (`gateway.py`, `conversations.py`, `tasks.py`, `WorkspaceViewModel`, `App.svelte`):**
   - Replaced fire-and-forget cancellation with `cancel_and_wait_turn`, ensuring `POST /cancel` awaits producer cleanup and releases per-user active turn slots (`release_user_nim_turn`) before returning.
   - Registered pre-stream cancel handles before `assemble_context`/DB setup so stopping during `Preparing response…` aborts cleanly without leaking concurrency locks, and awaited `activeCancelJob?.join()` before launching new turns on Android (plus wired `/cancel` in Web PWA `stopStreaming`).
2. **Unified Status UI & Material 3 `1.5.0` Expressive Animations (`AosAgentTelemetry`, `WorkspaceScreen`):**
   - Collapsed the 3 redundant preparing/processing banners into a single unified status row, hid the expand chevron/drawer until real thinking, memory chips, or tool steps arrive, and clipped `AnimatedContent` transitions so labels never overlap mid-stream.
   - Upgraded live status indicators to Material 3 `1.5.0` Expressive `LoadingIndicator` (morphing M3 shapes) and `LinearWavyProgressIndicator` (with `reducedMotion` fallbacks).

## [2.0.6] - 2026-12-19 (`versionCode = 21` · +3 increments)
1. **Background Response/Research & OTA Notifications (`AppNotificationCoordinator`, `MainActivity`, `WorkspaceViewModel`):**
   - Requests Android 13+ `POST_NOTIFICATIONS` permission on startup (plus Settings shortcut) and tracks app foreground/background state.
   - Pushes high-priority local notifications when a backgrounded chat reply or agent research request finishes, opening directly into that conversation when tapped.
   - Pushes OTA update available, live streaming download progress, and install-ready notifications when new releases arrive or download.
2. **Material 3 Expressive Download Progress (`AosDownloadProgress`, `BackendApiClient`, `AppUpdateDialog`, `SettingsScreen`):**
   - Replaced whole-APK memory buffering with chunked `downloadFileStreaming` + incremental SHA-256 verification and real-time byte telemetry.
   - Added Material 3 `LinearWavyProgressIndicator` (`AosDownloadProgress`, with `reducedMotion` fallback) across OTA upgrade dialogs, Settings OTA card, and offline voice model downloads.
3. **TTS Prosody Prompt Guidance & Clean Display (`SpeechScriptParser`, `AosMessageBlocks`, `markdown.js`, `conversations.py`, `agent.py`):**
   - Added lightweight speech-cadence guidance to backend chat/agent system prompts (natural `...` pauses, `*stress*`, `[pause ...]`, `[slow]`, `[fast]`, `[low]`, `[high]`, `[stress]` outside code blocks) and extended `SpeechScriptParser` to render `[stress]` and bare `[pause]`.
   - Stripped raw prosody bracket tags from visual Markdown bubbles on Android and Web PWA while keeping raw tags intact for spoken TTS playback.

## [2.0.5] - 2026-12-19 (`versionCode = 20` · +1 increment)
1. **Live Word-by-Word Auto-Sentence STT Restoration (`OnDeviceVoiceCoordinator`, `VoiceModels`, `PreferencesStore`):**
   - Restored `v2.0.0`'s live word-by-word System On-Device STT (`createOnDeviceSpeechRecognizer` + `EXTRA_PREFER_OFFLINE` default `true`, removing `EXTRA_CALLING_PACKAGE` that triggered `ERROR_CLIENT (code 5)` on Xiaomi/Android 17) so sentences auto-complete cleanly without manual Done clicks.
   - Added automatic end-of-utterance detection (`onlineRec.isEndpoint`) to `Streaming Zipformer` local STT while keeping `Kokoro v1.0 Multi-Voice` per-personality TTS and cadence/pause formatting untouched.

## [2.0.4] - 2026-12-19 (`versionCode = 19` · +4 feature increments from `2.0.0`)
1. **Background Request Persistence (`ActiveTurnForegroundService`, `gateway.py`, `conversations.py`, `tasks.py`):**
   - Added short-lived `FOREGROUND_SERVICE_DATA_SYNC` service during active chat/agent turns and voice model downloads so Android/MIUI does not freeze network sockets when switching apps.
   - Added `Lifecycle.Event.ON_RESUME` active conversation sync in `WorkspaceScreen` + Battery Optimization shortcut in `SettingsScreen`.
   - Decoupled backend SSE streaming from passive socket drops (finishing SQLite persistence in background) while adding explicit `POST /api/conversations/{conv_id}/cancel` and `POST /api/tasks/{task_id}/cancel` endpoints for **Stop**.
2. **Expressive Per-Personality TTS (`SpeechScriptParser`, `Kokoro v1.0`, `BuiltInPersonaVoices`):**
   - Added `Kokoro v1.0 Multi-Voice (int8)` (`126 MB`, 54 speakers inside one bundle) alongside per-personality `PersonaVoiceProfile` mappings (`Ultron`, `J.A.R.V.I.S.`, `F.R.I.D.A.Y.`, `E.D.I.T.H.`, `Tony Stark`, `Deadpool`, plus customizable speed/pitch/pause sliders in Settings).
   - Added `SpeechScriptParser` to convert `...`, dots, paragraphs, `*emphasis*`, `[pause 500ms]`, `[slow]`, `[fast]`, `[low]`, `[high]` into timed chunks with real PCM silence gaps and System TTS `playSilentUtterance` pauses.
3. **Lightweight STT Accuracy Upgrade (`OnDeviceVoiceCoordinator`, `VoiceModelCatalog`):**
   - Activated `Silero VAD` segmentation + Android `NoiseSuppressor` / `AutomaticGainControl` on capture so silence/noise bursts no longer halllucinate spurious short words.
   - Enabled `modified_beam_search` (`maxActivePaths=4`) + dynamic BPE persona/tech hotwords, added selective-`int8` `zipformer_en_2023_int8` (`69 MB`) & `whisper_base_en_int8` (`153 MB`), and added a System STT online/offline toggle (`preferOfflineSystemStt = false` default).
4. **Workspace UI Declutter (`WorkspaceScreen.kt`, `App.svelte`):**
   - Removed the redundant `Tree` prompt-tree button/modal (`WorkspaceScreen.kt` & `App.svelte`), removed the top `Device` chip & dropdown from the chat workspace (moving Battery/TTS/Device shortcuts into Settings), and resolved Compose `VolumeUp` / `Clipboard` deprecations.

## [2.0.0] - 2026-12-19 (`versionCode = 18`)
Major Feature Release: Plugin Ecosystem, On-Device Voice & Full Codebase Audit:

- **Extensible Plugin & MCP Ecosystem (`backend/app/plugins_registry.py`, `backend/app/mcp_client.py`, `backend/app/routes/extensions.py`, `frontend/`, `android/`):**
  - Added rich built-in & declarative plugin metadata (`author`, `repository`, `license`, `category`, `required_permissions`, `resource_requirements`, `supported_modes`, `execution_scope`, `requires_confirmation`) and SQLite `plugin_execution_logs` telemetry (`Migration v10`).
  - Implemented real JSON-RPC 2.0 Streamable HTTP/SSE MCP client with SSRF validation (`validate_external_url`), encrypted header auth (`encrypt_api_key` / `decrypt_api_key`), owner-only allowlisted `stdio` transport (`403` for members), 300s `tools/list` cache, `<untrusted_mcp_output>` isolation, and live `/api/extensions/mcp/{id}/discover`.
  - Added new lightweight built-in tools: `context7_resolve_docs` (free Context7 public API), `tasks_notes_manage` (user tasks/notes + `.ics` export + `/api/extensions/tasks-notes` CRUD), and `workspace_data_inspect` (CSV & read-only SQLite `mode=ro` inspection).
  - Added permission-aware Android local device plugins (`DevicePluginExecutor`: `android_device_info`, `android_clipboard_share`, `android_app_launcher`, `android_notifications`).
  - Delivered full Web PWA parity (`ExtensionsModal.svelte`) and upgraded Android Plugin/MCP Hub (`SettingsVoiceAndPluginSections.kt`).
- **On-Device Voice Intelligence (STT & TTS):**
  - Android hybrid architecture (`OnDeviceVoiceCoordinator` + `VoiceModelManager` + `sherpa-onnx` v2.0.4 `arm64-v8a`): zero-footprint Android System `SpeechRecognizer` / `TextToSpeech` default paired with optional downloadable offline models stored in `filesDir/voice_models/` outside Room DB (`Silero VAD int8`, `Streaming Zipformer Indian-EN int8`, `Moonshine Tiny EN quantized`, `Whisper Tiny Multilingual int8`, `Piper VITS en_US-lessac int8`), mutual exclusion, and 60s idle release.
  - Supports Indian English (`en-IN`), US English (`en-US`), Telugu (`te-IN`), and `Auto`, with inline live STT composer strip (`AosComposerDock`), assistant `Speak`/`Stop` footer button, `Auto-speak`, speech speed slider, and offline model Download/Cancel/Update/Delete manager.
  - Web PWA parity via browser Web Speech API (`frontend/src/lib/voice.js`).
- **Repository Audit, Bug Fixes & Optimizations:**
  - Removed unused dependencies (`tenacity`, `nh3`), fixed `defusedxml` parsing in `web_reach.py`, fixed missing `user_id` in `diagnose_model_unavailability`, enforced tool-allowlist check at execution, streamed OTA APK uploads in 1 MB chunks, offloaded blocking workspace `rglob` walks via `asyncio.to_thread`, and fixed `_register_artifact` FK constraint on `chat:` tasks.
  - Fixed Web PWA `PersonasModal` (`slider_key`), `PromptTreeModal` (`root`), and `App.svelte` starter-card `ReferenceError`, debounced searches (`220ms`), batched streaming updates (`45ms`), and kept entry JS bundle at `206.93 kB` (`< 300 kB`).
  - Fixed Android `AuthScreen` server URL masking and `ChatRepositoryImpl` relative attachment URL resolution; added `WebView.destroy()` cleanup (`AosMathView`, `AosVisualizerSandbox`), memoized `Theme.kt` palettes and `AosMessageBlocks.kt` inline markdown formatting, removed unreachable quiz attachment code and duplicate `agentMode` state, and added `abiFilters("arm64-v8a")` for APK size optimization.

## [1.9.1] - 2026-12-18 (`versionCode = 16` backend/web)
Security Hardening & User-Level NVIDIA NIM Rate-Limiting Update:

- **Per-User NVIDIA NIM Quota & Cooldown Guard (`backend/app/gateway.py`, `backend/app/config.py`, `backend/app/routes/`):**
  - Enforced per-user turn cooldown (`user_nim_min_cooldown_s = 1.75s`), active turn concurrency cap (`user_nim_max_concurrent_turns = 1`), and rolling 60-second outbound NIM call budget (`user_nim_max_rpm = 24`) across `/api/conversations/*/messages/stream`, `/api/tasks/stream`, `/api/tasks/*/approve`, `/api/models/probe`, and `/api/models/probe-all`, returning structured `HTTP 429` with `Retry-After`.
  - Added global `1.65s` outbound NIM request pacing (`acquire_nim_rate_slot`) across `gateway.py`, `agent.py`, `models_registry.py`, and `memory.py`, plus `GET /api/models/quota` telemetry.
  - Added client-side `429` draft preservation, `Retry-After` countdown banner, and `NIM quota` headroom indicator in `App.svelte` and `ComposerDock.svelte`.
- **Inline `<tool_call>` XML Parser & Synthesis Guard (`gateway.py`, `agent.py`):**
  - Fixed tool-budget/synthesis `<tool_call>tool_name<arg_key>...` XML leaks (observed with `poolside/laguna-xs-2.1`) via streaming `_ToolCallTagFilter`, `extract_inline_tool_calls`, and tool-free fallback synthesis.
- **Security Hardening (`config.py`, `main.py`, `security.py`, `web_reach.py`, `tools.py`, `markdown.js`):**
  - Removed hardcoded `secret_key` fallback and enforced `validate_runtime_security` fail-fast check in production (`environment == "production"`).
  - Hardened SSRF prevention via DNS-pinned `ssrf_safe_get` across `web_reach.py`, restricted `bubblewrap` `/proc` and `/dev` mounts to `--tmpfs` + minimal device nodes, and replaced `script-src 'unsafe-inline'` + wildcard `postMessage(..., '*')` with CSP nonces and explicit `parentOrigin`.
- **CI Update (`.github/workflows/ci-and-strix.yml`):**
  - Made `Strix Cybersecurity Agent Gate` manual (`workflow_dispatch` only) per user preference while keeping automated Secret Hygiene, Ruff/Pytest, Vitest/Vite build budget, Android Unit Tests/Lint, and Playwright E2E running on every push.

## [1.9.0] - 2026-12-18 (`versionCode = 16`)
Automated Pipeline, Strix Security Gate, Transport Hardening & Web Parity Release:

- **Automated CI & Strix Cybersecurity Gate (`.github/workflows/ci-and-strix.yml`, `.agents/rules/strix-predeploy.md`, `scripts/verify_local.sh`):**
  - Added multi-job CI workflow gating PRs and releases on secret hygiene, `ruff` + `pytest`, `vitest` + `vite build` entry-chunk budget (`< 300 kB`), Android unit tests, Playwright E2E, and headless Strix pentesting (`strix -n -t ./ --scan-mode quick --max-budget 10`).
  - Added `scripts/verify_local.sh` for fast local pre-push checks across secret hygiene, backend `pytest`, frontend `vitest` + bundle verification, and optional `--with-android`.
- **Transport Hardening & Automated SQLite Backups (`deploy/Caddyfile`, `deploy/setup_ubuntu.sh`, `deploy/backup_sqlite.sh`, `deploy/agentic-os-backup.*`):**
  - Added HTTP security headers (`X-Content-Type-Options`, `X-Frame-Options`, `Referrer-Policy`) and optional domain HTTPS (`AOS_DOMAIN` -> automatic TLS + `COOKIE_SECURE=true`) in `setup_ubuntu.sh`.
  - Added online `.backup` SQLite snapshots (`backup_sqlite.sh`) with gzip compression, `agenticos` ownership, 7-day rolling retention, and daily `systemd` timer (`agentic-os-backup.timer`).
- **Modular Web PWA, Bundle Code-Splitting & Feature Parity (`frontend/src/`, `vite.config.js`):**
  - Split monolithic `App.svelte` into focused components (`ComposerDock.svelte`, `PersonasModal.svelte`, `SourcesModal.svelte`, `PromptTreeModal.svelte`, `ActivityWindow.svelte`) and pure helpers (`promptTree.js`).
  - Added Rollup `manualChunks` splitting `katex`, `highlight.js`, and `marked`/`dompurify` into cached chunks (`index` entry reduced cleanly below `200 kB`).
  - Wired `/api/personas/*` (persistent `activePersonaId`, evolution approval, 1-tap rollback) and **PDF / Document** upload into the unified Clip (`📎`) attachment menu.
- **Automated Frontend Unit, Playwright E2E & Android Compose UI Test Suites:**
  - Added `vitest` unit tests (`frontend/src/lib/__tests__/frontendCore.test.js`), Playwright E2E harness (`frontend/playwright.config.js`, `frontend/tests/e2e.spec.mjs`), and Android Jetpack Compose UI tests (`android/app/src/androidTest/java/com/agenticos/app/AosComposeUiTest.kt`).

## [1.8.0] - 2026-12-18 (`versionCode = 15`)
Feature & UX Milestone Release (incremental over `1.7.0`):

- **Compact Reference Visualization (`AosAgentTelemetry.kt`, `WorkspaceScreen.kt`, `App.svelte`):**
  - Compressed inline citation cards into an ultra-minimal `"N sources"` chip with overlapping domain initial badges (hiding verbose URLs and snippets inline).
  - Tapping the chip opens a modal Sources sheet showing domain pills, full titles, snippets, and clickable external URLs.
- **Unified Composer Controls & Attachment Sheet (`AosComposerDock.kt`, `AosAttachmentSheet.kt`, `PreferencesStore.kt`, `App.svelte`):**
  - Replaced separate Camera, Gallery, and PDF buttons with a single clip (`📎`) attachment sheet integrating recent Photo Gallery previews (when media permission is granted), Photo Picker, Camera, and PDF / Doc upload.
  - Replaced the separate Chat / Agent mode toggle with persistent **Think** (`thinkingEnabled`) and **Tools** (`toolsEnabled`) toggles directly in the composer; complex multi-step prompts automatically route to `/api/tasks/stream` when **Tools** is enabled.
- **Inline Edit, Copy & Resend Ergonomics (`WorkspaceViewModel.kt`, `WorkspaceScreen.kt`, `App.svelte`):**
  - Removed the Clear button completely across composer and message views.
  - Added an **Edit** (pencil icon) button beside **Copy** on user message capsules supporting inline prompt editing (`Save & Regenerate` / `Cancel`).
  - Placed **Copy** on the far left of the assistant footer and **Resend** (shown on `partial_interrupted`, `failed`, or `cancelled` turns) on the far right.
- **Scrollable Activity Window & Auto-Collapse (`AosAgentTelemetry.kt`, `App.svelte`):**
  - Unified Thinking and Tool execution telemetry into a compact bounded (`~132.dp` Android / `max-h-36` Web) scrollable live activity window across *Thinking*, *Searching*, *Executing tools*, and *Processing information* states, automatically collapsing into a 1-line summary link when streaming finishes.
- **Tree-Based Prompt Parsing & Conversation Branching (`db.py`, `context_manager.py`, `conversations.py`, `PromptTreeModels.kt`, `PromptTreeCard.kt`):**
  - Added SQLite Schema v9 tree columns (`parent_message_id`, `branch_group_id`, `branch_index`, `is_active_branch`, `prompt_tree_json`) and `POST /api/conversations/{conv_id}/branches/select` so edited prompts preserve sibling subtrees (`< 1/N >` branch switcher).
  - Added `build_prompt_tree` / `PromptTreeParser` to structure prompts into root intent and subtask branches, viewable via the `"Tree"` modal sheet.
- **Active Persona Persistence (`LocalPersonalityStore.kt`, `WorkspaceViewModel.kt`):**
  - Preserved the user's last actively selected persona permanently across restarts, syncs, and new conversations by removing automatic default resets.

## [1.7.0] - 2026-12-18 (`versionCode = 14`)
Intelligence, Context Optimization, Visualization & Chat UX Milestone Release:

- **Dual-Mode Chat Agent & Agentic Separation (`gateway.py`, `conversations.py`, `agent.py`, `tools.py`):**
  - **Chat Agent:** Answers direct queries in a single fast streaming pass while supporting optional Tier-1 tools (`web_search`, `web_fetch`, `web_fetch_batch`, `memory_search`, `document_search`, `github_analyze`, `render_html_visual`) up to `CHAT_MAX_TOOL_ROUNDS = 3` cleanly, never exposing Agent-only shell/file-write tools.
  - **Agentic Mode:** Explicit autonomous loop (`Plan -> Act -> Observe -> Verify`) with retry/duplicate loop limits (`AGENT_MAX_TOOL_RETRIES = 2`), structured `task_progress` SSE telemetry (`completed`, `failed`, `pending`), Tier-3 HITL approvals, and cancellation safety.
- **Selective Context Manager & Token Observability (`context_manager.py`, `memory.py`):**
  - Added provider-independent intent classifier (`multi_step_agent`, `document_related`, `research`, `data_analysis`, `coding_assistance`, `technical_explanation`, `general_conversation`), selective memory gating, deduplicated top-K document chunk retrieval across uploaded digests, and configurable token budgets (`MAX_CONTEXT_TOKENS = 16384`, `RESERVED_RESPONSE_TOKENS = 2048`).
  - Emits safe `context_stats` metrics (`intent`, `system_prompt_tokens`, `history_tokens`, `memory_tokens`, `document_tokens`, `total_input_tokens`, `token_budget`, `retrieved_document_count`, `context_retrieval_ms`) without exposing private system prompts.
- **Unified `aos-viz` Visualization Engine (`MarkdownParser.kt`, `AosVisualizerSandbox.kt`, `AosCanvasChartCard.kt`, `frontend/src/lib/markdown.js`):**
  - Supports structured `aos-viz` JSON envelopes (`mermaid`, `svg`, `chart`, `slides`, `html`) alongside dedicated fences with strict CSP / SVG sanitization, malformed fallback, dark/light themes, and one-tap **Copy source** (`"Copied"`) buttons.
- **Single-Lifecycle Request States & Message Copy (`ChatModels.kt`, `WorkspaceViewModel.kt`, `WorkspaceScreen.kt`, `AosAgentTelemetry.kt`, `App.svelte`):**
  - Replaced dual simultaneous Thinking + Responding indicators with mutually-exclusive `RequestLifecycleState` (`IDLE -> PREPARING -> THINKING -> TOOL_EXECUTION -> RESPONDING -> COMPLETED / CANCELLED / FAILED`).
  - Added Copy controls with temporary `"Copied"` confirmation and clipboard fallback/error handling to both user prompt bubbles and assistant responses.

## [1.6.0] - 2026-12-18 (`versionCode = 13`)
Visual, Canvas & Agent-Reach Milestone Release (Phases 1–5 bundled over `1.5.1`, including `1.5.2`–`1.5.6` increments):

- **`1.5.2` — Agent-Reach Web Skill (`backend/app/web_reach.py`):** Multi-backend `reach_search` (Exa MCP highlights + DDGS + Wikipedia), 5-tier SSRF-safe `reach_fetch` (GitHub raw, Reddit JSON, YouTube transcripts, JSON-LD/semantic DOM extraction, Jina Reader, Exa, fresh open-web search recovery), and checklist **`web_fetch_batch`** (`75%` gate + automatic search recovery).
- **`1.5.3` — Smart Visual Gating & Python Trace Verification (`conversations.py`, `tools.py`, `agent.py`):** Removed sticky `has_recent_html_viz` carry-over and `"output of code"` false chart triggers; added `3-Part Explanation Balance` guidance and `build_algorithm_trace` tool inside `_run_in_bwrap`.
- **`1.5.4` — Resilient `repairJson` & Stream-Safe Parsing (`MarkdownParser.kt`, `AosMessageBlocks.kt`):** Added `repairJson()` (comments, smart quotes, trailing commas, truncated JSON salvage) and `isStreaming` handling so truncated blocks never get stuck on loading placeholders.
- **`1.5.5` — Typed `aos-slides` Tracers & Manual Stepping (`ChatModels.kt`, `AosSlidesVisualizer.kt`):** Added `array + pointers`, `2D grid`, and Compose `Canvas` `nodes + edges` stages, defaulting playback to manual-first (`isPlaying = false`, `3500L` ms opt-in).
- **`1.5.6` — Adaptive Tables, Native Compose `Canvas` Charts (`aos-chart`) & Offline `Mermaid`:** Dynamic `68.dp..224.dp` column widths + `tnum` numerals (`AosMessageBlocks.kt`), pure Compose `Canvas` bar/line/pie/donut renderer (`AosCanvasChartCard.kt`), and nonce-locked offline `mermaid@10.9.3` WebView (`HtmlSvgSanitizer.kt`, `AosVisualizerSandbox.kt`).

## [1.5.1] - 2026-12-18 (`versionCode = 12`)
Hotfix Release (`+0.0.1` fixes for Agent memory, slides rendering, tool telemetry, & Stark persona cleanup):

- **Agent Multi-Turn Context & Persona Guard:** Loaded prior `messages` into `run_agent_task` (`agent.py`) so follow-ups like `"explain in words"` and `"??"` remember previous turns in Agent mode; replaced literal example numbers in `ultron.md` so exemplars never leak as answers.
- **`aos-slides` Prompt Gating & Resilient Parser:** Prohibited `aos-slides` for ordinary point lists (`agent.py`, `conversations.py`), included the exact JSON schema in `AGENT_SYSTEM_PROMPT`, and hardened `MarkdownBlockParser.parseSlidesJson` + `SlideStageContent` for alternate keys (`heading`, `text`, `content`, `points`, `steps`) while rejecting empty `"Step 1"` shells.
- **Tool Telemetry Accuracy & Search Resilience:** Flagged string-returned search/fetch errors as `"error"` instead of `"completed"`, stripped `<untrusted_*>` XML wrappers from tool UI previews (`agent.py`, `AosAgentTelemetry.kt`), updated skeleton status to show `Running <tool>…` (`WorkspaceScreen.kt`), and added multi-backend `DDGS` fallback in `tool_web_search`.
- **Legacy Preset Removal:** Removed generic built-in avatars (`friendly`, `professional`, `concise`, `teacher`, `technical`, `creative`, `critical`, `custom_starter`), leaving J.A.R.V.I.S., F.R.I.D.A.Y., E.D.I.T.H., Tony Stark, Deadpool, and Ultron with `"jarvis"` as default.

## [1.5.0] - 2026-12-17 (`versionCode = 11`)
Overall Personalities & Privacy Isolation Release (from `1.4.0`, rolled up across `+0.0.1` feature increments):

- **`1.4.1` — Markdown `.md` Personas & Self-Evolution Engine:** Added YAML-frontmatter `.md` persona store (`jarvis.md`, `friday.md`, `edith.md`, `tony_stark.md`, `ultron.md`, `deadpool.md`), 0-metadata-token compiler (`<= 3,000` chars), bounded per-persona `temperature_hint` (`0.20–0.70`), SQLite Schema v8 (`user_personas`, `persona_evolution_log`), post-turn cue analysis with protected-core locks, approval queue for major shifts, and 1-tap rollback (`/api/personas/**`).
- **`1.4.2` — Per-User API Key Enforcement & Ping Isolation:** Removed server NVIDIA NIM key fallback (`require_user_api_key = True`, `server_fallback_available = False` in backend & Android DTOs). Scoped `/api/models/probe`, `/api/models/probe-all`, background prober, and `user_model_metrics` latency/circuit breakers per `(user_id, model_id)`.
- **`1.4.3` — Memory Trust Upgrade:** Wrapped injected memories in non-binding `<user_memory_context>` tags with `confidence` and `updated_at` metadata, ranking retrieval by confidence + recency alongside BM25.
- **`1.4.4` — Single-Asterisk `*text*` Bold Headings & Stark Accent Sync:** Extended `MarkdownBlockParser` and `AosMessageBlocks` for `*Heading*` blocks and inline `*bold*` spans while preserving math expressions, plus wired Stark/AI accents into `AccentPalette` / `Theme` and added Traits & Self-Evolution controls in Settings.
- **`1.4.5` — Qwen-Style Live Thinking Animation:** Upgraded `AosAgentNarrationBar` with a 4–5 line auto-scrolling peek window and vertical alpha fade during live reasoning streaming.
