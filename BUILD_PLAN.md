# Buddy Visual & Explanation Reliability Build Plan

- **Target Baseline:** `v1.5.1` (`versionCode = 12`)
- **Design References:** `SVGen` (`arXiv:2508.09168`), `AnimatedLLM` (`arXiv:2601.04213`), `algorithm-visualizer` (typed tracers), `A2UI` / `vercel-labs/json-render` (catalog-constrained UI), `jsonrepair`.
- **Execution Note:** Phases are ordered so each increment is independently testable and shippable (`+0.0.1` per phase or bundled `+0.1.0` milestone per [CHANGELOG.md](CHANGELOG.md)).

---

## Core Design Principles

1. **Visualize Only When Necessary:** Normal definitions, conceptual Q&A, syntax help, and bullet/numbered lists stay plain Markdown. Trigger visual artifacts only when step-by-step state mutation, spatial/relational topology, or quantitative comparison genuinely improves comprehension.
2. **3-Part Explanation Balance (When a Visual Is Emitted):**
   - **Intuition (2–4 crisp sentences):** Plain-English mental model before the visual.
   - **One Focused Visual on a Concrete Example:** Concrete sample input (e.g., `[4, 1, 7, 3]`), never abstract filler or empty shells.
   - **Walkthrough & Takeaways:** Concise step-synced narrative tied directly to the visual, plus complexity/edge cases only when useful.
3. **Catalog Primitives Over Raw Pixel Guessing:** Models emit declarative tracer data (`array` + `pointers`, `grid`, `nodes` + `edges`, `mermaid`, `aos-chart`), while the client owns layout, dark/light theme colors, and `~360dp` mobile sizing.

---

## Phase 1 — Smart Visual Gating & Balanced Explanation Prompts

**Scope:** Backend prompt & intent routing (`backend/app/routes/conversations.py`, `backend/app/agent.py`).

### Tasks
1. **Fix Over-Triggering & Keyword Misses in [backend/app/routes/conversations.py](backend/app/routes/conversations.py):**
   - Remove the `has_recent_html_viz` sticky carry-over trigger (lines ~450–467) so follow-up messages do not get forced into visual mode just because an earlier turn contained `html`/`svg`.
   - Refine `_VISUAL_INTENT_RE`, `_CHART_PLOT_INTENT_RE`, and `_VIDEO_ANIM_INTENT_RE` to avoid hijacking ordinary text requests (e.g., `"output of code"`, `"draw a conclusion"`).
   - Add a lightweight **Algorithm / Mechanism Detection Hint** that surfaces visual guidance *as an option* (not a mandate) for explicit step-by-step algorithm, data structure, or state-transition questions—leaving the model free to answer simple questions in plain Markdown.
2. **Standardize Prompt Contract in [backend/app/agent.py](backend/app/agent.py) (`AGENT_SYSTEM_PROMPT`) & [backend/app/routes/conversations.py](backend/app/routes/conversations.py) (`layers`):**
   - Encode explicit **When NOT to Visualize** rules (definitions, short lists, syntax explanations, direct Q&A).
   - Encode the **3-Part Explanation Balance** (Intuition -> Concrete Visual Trace -> Synced Walkthrough).
   - Document the expanded `aos-slides` schema (Phase 3) and `mermaid` / `aos-chart` schemas (Phase 5) concisely without bloating token budget.

### Acceptance Criteria
- Plain questions (`"what is binary search?"`, `"explain REST vs GraphQL in 5 points"`) produce clean Markdown/tables without spurious `aos-slides` or SVG blocks.
- Explicit walkthroughs (`"walk me through binary search on [2, 5, 8, 12, 16] looking for 12"`) produce balanced intuition + concrete visual + walkthrough.

---

## Phase 2 — Resilient JSON Repair & Stream-Safe Parsing

**Scope:** Android parser ([android/app/src/main/java/com/agenticos/app/ui/components/MarkdownParser.kt](android/app/src/main/java/com/agenticos/app/ui/components/MarkdownParser.kt)) and unit tests ([android/app/src/test/java/com/agenticos/app/MarkdownParserTest.kt](android/app/src/test/java/com/agenticos/app/MarkdownParserTest.kt)).

### Tasks
1. **Add `repairJson(raw: String): String` Helper in `MarkdownParser.kt`:**
   - Strip markdown fence echoes (`json`, leading prose outside outermost `{...}` / `[...]`).
   - Strip `//` line comments and `/* ... */` block comments outside string literals.
   - Normalize curly/smart quotes (`“ ”` -> `"`) and remove trailing commas before `}` or `]`.
   - Balance unclosed strings, brackets (`]`), and braces (`}`) if a stream was truncated at token limit.
2. **Wire `repairJson()` into Structured Block Parsers:**
   - `parseSlidesJson`, `parseQuizJson`, `parseFillBlankJson`, `parseSurveyFormJson`.
3. **Graceful Streaming & Truncation Fallback:**
   - When a fenced `aos-slides` block is unclosed at end-of-message after streaming completes (`!isStreaming` or partial salvageable slides), attempt `repairJson()` and render salvaged slides instead of dumping raw JSON text or sticking on `"Building animated step slides…"`.
   - Keep `PendingStructuredArtifact` strictly for active in-flight streaming before closing fence / valid salvage.

### Acceptance Criteria
- `MarkdownParserTest.kt` covers trailing commas, `//` comments, smart quotes, truncated JSON tails, and incomplete slides without falling back to raw JSON code walls when valid slides exist.

---

## Phase 3 — Typed `aos-slides` Algorithm Tracers & Manual-First UX

**Scope:** Android domain models, parser, and visualizer (`ChatModels.kt`, `MarkdownParser.kt`, `AosSlidesVisualizer.kt`).

### Tasks
1. **Extend Slide Models in [android/app/src/main/java/com/agenticos/app/domain/model/ChatModels.kt](android/app/src/main/java/com/agenticos/app/domain/model/ChatModels.kt) (Backward-Compatible):**
   - Keep existing `VisualSlideNode` and `nodes: List<VisualSlideNode> = emptyList()`.
   - Add typed optional fields on `VisualSlideItem`:
     - `array: List<VisualArrayCell> = emptyList()` (`value: String`, `index: Int`, `state: String = "idle"` — `idle|active|comparing|swapped|done|locked`)
     - `pointers: List<VisualArrayPointer> = emptyList()` (`name: String`, `index: Int`, `colorRole: String = "signal"`)
     - `grid: VisualGridTrace? = null` (`rowHeaders`, `colHeaders`, `rows: List<List<VisualGridCell>>` where each cell has `value`, `state`)
     - `edges: List<VisualSlideEdge> = emptyList()` (`from: String`, `to: String`, `label: String = ""`, `active: Boolean = false`)
2. **Parse New Fields in `MarkdownParser.kt`:**
   - Update `parseSlidesJson` / `parseSingleSlide` to parse `array` (accepting primitives or objects), `pointers` (accepting array or map `{"low": 0, "mid": 2}`), `grid`/`matrix`, and `edges` safely, and count any of them toward `hasContent`.
3. **Render Typed Tracers & Fix Pacing in [android/app/src/main/java/com/agenticos/app/ui/components/AosSlidesVisualizer.kt](android/app/src/main/java/com/agenticos/app/ui/components/AosSlidesVisualizer.kt):**
   - **Manual-First Stepping:** Change initial `isPlaying` default from `!reducedMotion && block.slides.size > 1` to `false`. Keep Play/Pause as an opt-in button at a readable interval (`3500L` ms).
   - **Array + Pointer Renderer:** Render horizontally scrollable/compact indexed boxes (`Surface` cells with index subscript and pointer badges pinned above/below matching indices).
   - **2D Grid / DP Table Renderer:** Compact scrollable grid with sticky/styled headers and color-coded active/dependency cells.
   - **Node + Edge Graph Renderer:** Draw directed/undirected connectors between `nodes` via Compose `Canvas` when `edges` is non-empty; fall back to `FlowRow` chips when `edges` is empty.
   - Keep `codeLine` monospaced and `caption` crisp below the visual stage.

### Acceptance Criteria
- Binary search, sorting, DP table, and graph/tree `aos-slides` payloads render crisp typed visuals on `360dp` portrait screens without auto-advancing away mid-read.
- Existing `nodes`-only `aos-slides` decks continue rendering identically.

---

## Phase 4 — Python-Verified Algorithm Traces in Agent Mode

**Scope:** Backend Agent tools ([backend/app/tools.py](backend/app/tools.py), [backend/app/agent.py](backend/app/agent.py)).

### Tasks
1. **Add Verified Trace Workflow / Tool (`emit_algorithm_trace` or `run_python` Schema Contract):**
   - Inside Buddy's bubblewrap Python sandbox (`_run_in_bwrap`), provide a helper module or tool `build_algorithm_trace` / `emit_algorithm_trace` (or instruct `run_python` in `AGENT_SYSTEM_PROMPT`) that validates a generated `aos-slides` JSON dict against the schema (`slides`, `array`, `pointers`, `grid`, `nodes`, `edges`, max 6 slides, non-empty captions).
   - When the agent explains a sorting, searching, graph, or DP algorithm in **Agent mode**, it computes step snapshots via Python execution on the concrete sample input so indices, swaps, and DP table values are mathematically exact.
2. **Direct Artifact / Event Attachment (Optional Optimization):**
   - Optionally emit validated trace payloads directly in tool output / SSE metadata so the model doesn't need to re-tokenize large JSON blocks verbatim.

### Acceptance Criteria
- Agent-mode step-by-step algorithm runs produce verified `aos-slides` JSON with zero off-by-one or hallucinated intermediate states.

---

## Phase 5 — Adaptive Tables + Local `Mermaid` & `Chart.js` Engine

**Scope:** Android renderers ([AosMessageBlocks.kt](android/app/src/main/java/com/agenticos/app/ui/components/AosMessageBlocks.kt), [HtmlSvgSanitizer.kt](android/app/src/main/java/com/agenticos/app/ui/components/HtmlSvgSanitizer.kt), `android/app/src/main/assets/`) and optionally web PWA ([frontend/src/lib/markdown.js](frontend/src/lib/markdown.js)).

### Tasks
1. **Content-Aware Table Sizing in [AosMessageBlocks.kt](android/app/src/main/java/com/agenticos/app/ui/components/AosMessageBlocks.kt):**
   - Replace hardcoded `.width(142.dp)` on table headers/cells with computed per-column widths based on max character length in header + rows (clamped `64.dp..230.dp`), subtle alternating row background, and right-aligned tabular numerals (`fontFeatureSettings = "tnum"`) for numeric columns.
   - Improve `MarkdownParser.kt` table parsing tolerance (support optional outer pipes, escaped `\|` inside cells/math).
2. **Local `Mermaid` + `Chart.js` Rendering in `assets/`:**
   - Bundle minified offline `mermaid.min.js` and `chart.umd.min.js` in `android/app/src/main/assets/vendor/`.
   - Add `MarkdownBlock.Mermaid(diagram: String, closed: Boolean)` and `MarkdownBlock.Chart(specJson: String, closed: Boolean)` in `MarkdownParser.kt`.
   - Render via `SandboxedHtmlWebView` using a local asset base URL (`file:///android_asset/`) with a strict CSP (`default-src 'none'; script-src 'self' 'nonce-...'; style-src 'unsafe-inline'; img-src data:;`) — keeping arbitrary LLM `<script>` injection and all remote network requests completely blocked while enabling crisp Mermaid flowcharts/sequences and interactive Chart.js bar/line/pie plots.
3. **Web Frontend Parity ([frontend/src/lib/markdown.js](frontend/src/lib/markdown.js)):**
   - Mirror `aos-slides` / `mermaid` / `aos-chart` rendering hooks in the Svelte PWA if needed.

### Acceptance Criteria
- Narrow ID columns and wide description columns in Markdown tables size naturally without wasted whitespace.
- Flowcharts/sequences (`mermaid`) and charts (`aos-chart`) render cleanly in dark & light themes offline with zero LLM coordinate guessing.

---

## Verification Checklist (Run After Each Phase)

### Backend
```bash
cd /storage/emulated/0/Download/kernel/backend
pytest -q
```

### Android Unit Tests & Build
```bash
cd /storage/emulated/0/Download/kernel/android
./gradlew testDebugUnitTest
./gradlew assembleDebug
```

### Manual Smoke Prompts (Chat & Agent Mode)
1. **No unnecessary visual:** `"What is the difference between a process and a thread in 4 bullet points?"` -> Clean Markdown bullets/table, **no** `aos-slides`.
2. **1D Array + Pointers:** `"Walk me through binary search on [2, 5, 8, 12, 16, 23] searching for 16"` -> Intuition + `aos-slides` with `array` & `pointers` + walkthrough, manual stepping works.
3. **2D DP Grid:** `"Explain 0/1 Knapsack step by step on a small example"` -> Intuition + `aos-slides` with `grid` + recurrence walkthrough.
4. **Diagram / Chart (Phase 5):** `"Draw a flowchart of OAuth2 authorization code flow"` -> `mermaid` diagram; `"Compare sorting complexities in a chart"` -> `aos-chart` / Markdown table.
5. **Truncated / Dirty JSON:** Unit test `MarkdownParser` with trailing commas, comments, smart quotes, and cut-off closing fence.

---

# v1.9.0 Build Plan — Security Gates, Test Automation, HTTPS Hardening & Web Parity

- **Target Baseline:** `v1.8.0` (`versionCode = 15`) -> **Target Release:** `v1.9.0` (`versionCode = 16`)
- **Pre-Deploy Gate Policy:** Enforced in [.agents/rules/strix-predeploy.md](.agents/rules/strix-predeploy.md) — every deployment starting in `v1.9.0` requires passing Strix (`usestrix/strix`) autonomous security scan, backend/frontend/Android test gates, and linter checks prior to release.

## Why Each Gap Matters (Reasoning & Risk Analysis)

| Gap | Root Cause & Current State | Impact if Unfixed | `v1.9.0` Remediation Strategy |
| --- | --- | --- | --- |
| **1. No Pre-Deploy Strix / CI Gate** | Repo has no `.github/workflows/`. Termux (`NO_LOCAL_DOCKER`) and `952 MB` OCI VM (`NO_OCI_DOCKER`) cannot host `ghcr.io/usestrix/strix-sandbox`. | Regressions or security vulnerabilities (XSS, SSRF, IDOR, auth bypass) can reach production without automated exploit testing. | Add `.github/workflows/strix-security.yml` (`ubuntu-latest` + Docker) using `STRIX_LLM` + `LLM_API_KEY` secrets to run `strix -n -t ./ --scan-mode quick` alongside `pytest`, `ruff`, `npm run build`, and Gradle checks before deployment. |
| **2. HTTP `:80` Default & Manual DB Backups** | `deploy/Caddyfile` serves `:80` HTTP by default (`COOKIE_SECURE=false`); SQLite `agentic_os.db` relies on manual backup copies. | Session cookies, CSRF headers, and credentials traverse public networks unencrypted when no custom domain is configured; VM loss risks DB loss. | Parameterize TLS domain setup (automatic Caddy Let's Encrypt / DuckDNS + `Strict-Transport-Security` + `COOKIE_SECURE=true`) and add a scheduled `systemd` timer for online SQLite `.backup` + encrypted snapshot retention. |
| **3. Monolithic `App.svelte` & Web Parity** | `frontend/src/App.svelte` (~3,200 lines) bundles into a `579.97 kB` JS chunk (`> 500 kB` Vite warning) and lacks Web UI for `/api/personas/*`, `/api/extensions`, PDF upload inside the Clip menu, and interactive quiz/survey cards. | Slow initial mobile load on 3G/4G; Web PWA users cannot switch/evolve personas or upload PDFs from the unified attachment sheet. | Split `App.svelte` into modular components (`Composer.svelte`, `MessageBubble.svelte`, `SourcesModal.svelte`, `PromptTreeModal.svelte`, `PersonasDrawer.svelte`, `SettingsModal.svelte`), lazy-load KaTeX/highlight.js via dynamic `import()` (`< 250 kB` initial JS), wire `/api/personas/*` + `/api/extensions`, and add PDF/Doc pickers to the Clip sheet. |
| **4. Missing UI, E2E & Lint Suites** | `android/app/src/` has JVM tests (`21` tests) with no `androidTest/` Compose UI suite; `frontend/` has no `vitest`/`playwright` suite; `ktlint`/`ruff` are not CI-gated. | Layout regressions (inline edit, `< 1/N >` branch switcher, bounded activity scroll, modal sheets) and Kotlin style drift go undetected until manual testing. | Add Jetpack Compose UI tests (`createComposeRule()`), `vitest` unit tests + Playwright mock-SSE browser tests, and enforce `ruff check` + `ktlintCheck` in CI. |

---

## v1.9.0 Execution Phases

### Phase 1 — Strix Pre-Deploy Gate & Automated CI Pipeline (`deploy/`, `.github/workflows/`)
1. Create `.github/workflows/ci-and-strix.yml` on `ubuntu-latest`:
   - Job 1 (`backend-and-lint`): `ruff check backend/`, `pytest -v backend/tests/test_core.py`.
   - Job 2 (`frontend-check`): `npm ci && npm test && npm run build` (fail if main bundle exceeds `300 kB` gzip-adjusted budget / inspect chunk split).
   - Job 3 (`android-check`): `./gradlew ktlintCheck testDebugUnitTest`.
   - Job 4 (`strix-security-gate`): Install `strix-agent`, run headless `strix -n -t ./ --scan-mode quick --max-budget 10` (uploading `strix_runs/` SARIF/Markdown artifacts; block release on exit code `2`).
2. Wire local `.agents/rules/strix-predeploy.md` so agent workflows check Strix report status before deploying artifacts or tagging releases.

### Phase 2 — Transport TLS & Automated SQLite Backups (`deploy/`, `docs/`)
1. Extend `deploy/setup_ubuntu.sh` & `deploy/Caddyfile` with interactive/env-driven domain TLS (`AOS_DOMAIN`), security headers (`X-Frame-Options`, `X-Content-Type-Options`, `Referrer-Policy`), and `COOKIE_SECURE=true`.
2. Add `deploy/backup_sqlite.sh` + `agentic-os-backup.timer` running atomic `sqlite3 /opt/agentic-os/data/agentic_os.db ".backup ..."` + age/passphrase encryption and 7-day rolling retention.

### Phase 3 — Web PWA Modularity, Code Splitting & Feature Parity (`frontend/src/`)
1. Extract `frontend/src/lib/components/`: `ComposerDock.svelte`, `MessageCard.svelte`, `ActivityWindow.svelte`, `SourcesSheet.svelte`, `PromptTreeSheet.svelte`, `PersonasModal.svelte`, `SettingsModal.svelte`.
2. Code-split `katex`, `highlight.js`, and modal heavy code paths via dynamic `import()` to eliminate the Vite `> 500 kB` chunk warning.
3. Add `/api/personas/*` (persona selector, active persistence sync, trait evolution approval/rollback), `/api/extensions` plugin toggles, and PDF/document upload inside the Web Clip (`📎`) menu.

### Phase 4 — UI/E2E Regression Tests (`frontend/`, `android/`)
1. Add `vitest` unit tests (`markdown.js`, `api.js` SSE parser, `promptTree` client helper) and Playwright end-to-end smoke tests (login, inline prompt edit, `< 1/N >` branch switch, Clip sheet, Sources modal, Tree modal).
2. Add `android/app/src/androidTest/` Compose UI tests verifying `AosComposerDock`, `AosAttachmentSheet`, `PromptTreeCard`, inline user prompt edit (`Edit -> Save & Regenerate`), and `Sources` bottom sheet.

### Phase 5 — Final Strix Verification & Release `v1.9.0`
1. Run full CI pipeline + headless Strix scan cleanly with exit code `0`.
2. Bump Android to `versionCode = 16`, `versionName = "1.9.0"`, publish APK + Web PWA to OCI OTA (`manifest.json`), and verify live `/health` + endpoints.

---

## Automated Development & Testing Pipeline (`v1.9.0` Target Flow)

Every code change flows through 5 automated gates so regressions or vulnerabilities never reach OCI or signed APK distribution:

```
Developer / Agent Edit
  │
  ▼ [Stage 0 — Local Inner Loop (< 30s)]
  ├── Backend: ruff check backend/ && pytest -q backend/tests/test_core.py
  ├── Frontend: npx svelte-check && npm test
  └── Secret Hygiene Check: block .env, *.jks, keystore.properties, local.properties from staging
  │
  ▼ [Stage 1 — Parallel CI Build & Unit Matrix]
  ├── Job A (Backend): Python 3.12 + bubblewrap + typst/drawsvg full pytest suite (0 skipped)
  ├── Job B (Web PWA): Node 22 + vitest + vite build + initial JS chunk budget check
  └── Job C (Android): JDK + Gradle ktlintCheck + testDebugUnitTest (XML report verification)
  │
  ▼ [Stage 2 — UI & End-to-End Integration]
  ├── Playwright headless Chromium against FastAPI mocked-NIM SSE test server (stream, edit branch, Clip sheet, Sources, Tree)
  └── Android Compose UI screenshot/node assertions (androidTest / Robolectric)
  │
  ▼ [Stage 3 — Strix Cybersecurity Gate (Hard Stop on Exit Code != 0)]
  ├── Provision Docker (ubuntu-latest) -> pull ghcr.io/usestrix/strix-sandbox
  ├── strix -n -t ./ --scan-mode quick --max-budget 10 (plus staging target scan when provisioned)
  └── Upload strix_runs/ (SARIF + Markdown PoC artifacts); fail release on validated vulnerabilities
  │
  ▼ [Stage 4 — Controlled Deployment & Rollback]
  ├── Snapshot /opt/agentic-os/data/agentic_os.db (.backup) + previous /opt/agentic-os/release symlink
  ├── Deploy backend + frontend-dist -> systemctl restart agentic-os -> verify /health RSS & SQLite OK
  ├── Publish signed APK -> verify SHA-256 + byte_size -> update /api/app/latest manifest
  └── Auto-rollback symlink + restart service if /health fails within 10s
```

### Pipeline Acceptance Criteria (`1.9.0`)
- Single-command local verification script (`scripts/verify_local.sh`) orchestrates Stage 0 cleanly before pushing.
- GitHub Actions runs Stages 1–3 automatically on every PR/release tag, storing test reports, APK artifacts, and Strix SARIF output.
- Zero deployments occur when `pytest`, `vitest`/`Playwright`, `testDebugUnitTest`, or `strix` exits non-zero.

---

## Scheduled for Next Update Round (Post-`v1.9.0` Baseline)
- **Outbound LLM Request Pacing / Rate Limiter (`1.5s–2.0s` min spacing):**
  - Add a global async request pacer (`>= 1.65s` / randomized `1.5s–2.0s` interval lock, keeping bursts safely below `40 RPM`) in front of NVIDIA NIM upstream calls — both inside `backend/app/gateway.py` (for concurrent user chats + background latency probes) and as a lightweight OpenAI-compatible local throttle proxy (`LLM_API_BASE`) for multi-agent Strix runs so `HTTP 429 Too Many Requests` retries drop to ~`0`.
