# Personal Agentic OS — Android APK Design Specification

**Version:** 1.0 Draft  
**Target Platform:** Android (Kotlin + Jetpack Compose, Material 3, Adaptive `WindowSizeClass`)  
**Backend Server:** `http://<YOUR_SERVER_IP>/` (FastAPI + SQLite WAL/FTS5 Schema v5 + Caddy `:80`)  
**Stitch Project ID:** `150288519673836569` (`Personal Agentic OS Android APK`)  
**Design System Asset:** `assets/18111508666370798929` (`Atelier Instrument`)

---

## 1. App Description

Personal Agentic OS is a native Android client for a self-hosted personal AI operating system (`http://<YOUR_SERVER_IP>`).

### Core Capabilities
- **Dual Execution Modes:** Switch between fast **Chat** and multi-step **Agent Tools** (`Plan -> Act -> Observe -> Verify` via SSE).
- **11 Free NVIDIA NIM Models:** Sticky `Auto Fastest` latency router, manual pinning, circuit-breaker status, Vision/Tool capability gating, and live `Ping Next` probing.
- **Live Agent Telemetry:** Collapsible model `Thought process`, step-by-step tool logs, grounded web references, and recalled memory chips.
- **Rich Native Rendering + Sandboxed Visualizer:** Native Compose Markdown, tables, callouts, checkboxes, and code blocks paired with an isolated offline `WebView` for LaTeX math and interactive HTML/SVG consoles (`Preview`, `Code`, `Restart`, `Console`, `Fullscreen`).
- **Interactive Quiz Box (Planned Server + UI Extension):** Renders model-emitted ```` ```aos-quiz ```` multiple-choice blocks as tappable cards that attach selected answers directly to your next prompt.
- **Universal File and Image Downloads (Planned Server + UI Extension):** Download generated deliverables (`PDF`, `XLSX`, `DOCX`) and server-created workspace files/images (`CSV`, `PNG`, scripts) straight to Android `Downloads/` with `Open` and `Share` actions.
- **Persistent FTS5 Memory:** Save, search, filter, pin, and delete structured user memories across `profile`, `preference`, `project`, `fact`, and `task_note`.
- **User Security and Extensions Hub:** Multi-user auth (`Argon2id`, `aos_session` cookie + `X-CSRF-Token`, recovery codes), editable Server URL, global prompt customizations, attachable MCP servers, and toggleable plugins/tools.
- **Android Native Features (v1):** Share Target (receive text/images from other apps), Camera & Gallery picker (`<= 165 KB` compression), tactile haptics, Room offline cache, and `network_security_config` for HTTP/HTTPS. *(Biometric app lock is reserved for a future upgrade.)*

### Architecture Rules
- **Layers:** `ui/` (Compose + `@HiltViewModel`) -> `domain/` (UseCases + models + repository interfaces) -> `data/` (Retrofit/OkHttp SSE + Room + Encrypted session store).
- **State Pattern:** Strict MVI (`immutable UiState` via `StateFlow`, `UiEvent`, one-shot `UiEffect` via `Channel(BUFFERED)`).
- **Adaptive Layout:** Modal edge-swipe drawer + bottom sheets on phones; permanent side rail on tablets (`WindowSizeClass`).

---

## 2. Visual System: Atelier Instrument

Built with Uizze `anti-ui-slop`, Impeccable `android.md`, Hallmark `v2.0.0`, and Transitions.dev motion rules.

### Craft Rules
1. **Open-Canvas AI Reading:** Assistant responses sit directly on the canvas with zero outer bubble box.
2. **Tonal Depth Over Wireframes:** Separate layers using surface tone shifts (`#080807` -> `#0F0F0E` -> `#1A1A18` -> `#242421`) instead of heavy 4-sided borders.
3. **Zero AI Clichés:** Zero purple-to-blue gradients, zero emoji icons, zero card-in-card nesting, zero tracked ALL-CAPS eyebrow labels, zero middle-dot meta strings.
4. **48dp Minimum Touch Targets:** Every button, switch, quiz option, and drawer row meets Android accessibility sizing (`sp` text, system Back support, edge-to-edge insets).

### Color Tokens (Dark Default + Light Paper Support)
| Token | Dark Value | Light Value | Role |
| :--- | :--- | :--- | :--- |
| `canvas` | `#0F0F0E` | `#F6F6F3` | Main open reading background |
| `well` | `#080807` | `#ECECE6` | Sunken code, terminal, visualizer stage |
| `surface` | `#1A1A18` | `#FFFFFF` | Sheets, user bubble, composer dock, file strips |
| `surfaceElevated` | `#242421` | `#E5E5DE` | Active pills, pressed states |
| `textPrimary` | `#F4F1EA` | `#14181F` | Primary ink and primary CTA fills (dark mode) |
| `textMuted` | `#9D9A91` | `#5C6573` | Timestamps, secondary metadata |
| `accentSignal` | `#34D399` | `#0D9468` | Connected dot, active model, quiz selection |
| `telemetrySky` | `#38BDF8` | `#0284C7` | Thinking process and tool step status |
| `warningAmber` | `#F59E0B` | `#B45309` | Tier-3 HITL approval and model cooldown |
| `errorCoral` | `#F87171` | `#DC2626` | Floating error banner and deny/delete actions |

### Typography
- **Headlines & Titles:** `Plus Jakarta Sans`
- **Body & Controls:** `Inter`
- **Telemetry & Code:** `JetBrains Mono` (`tabular-nums` for `ms`, `KB`, and logs)

---

## 3. Motion, Loading, and Error Behavior (60+ fps)

All animations run on GPU layers (`translation`, `scale`, `alpha` via `graphicsLayer`) and respect Android `ANIMATOR_DURATION_SCALE` (reduced-motion fallback).

- **Keyboard Sync:** `imePadding()` moves the floating composer dock smoothly with the software keyboard.
- **Loading States:**
  - *History/List Load:* Subtle tonal `alpha` skeleton placeholders.
  - *TTFT Wait:* 3-bar `scaleY` acoustic pulse beside the active model label.
  - *Sandbox Init:* Centered progress ring inside `#080807` well until WebView reports ready.
- **Agent Log Animation:**
  - Active step shows a status pill (`web_search · 1.2s`) with gentle pulse and `transitions-dev` vertical text-swap motion.
  - Completed steps slide cleanly (`translationY` + `alpha`) into a collapsible timeline and auto-collapse once answer text begins.
- **Floating Error Popups:**
  - Dismissible `#241617` banner with a `3dp` left `#F87171` bar showing the exact failure reason (`NIM timeout`, `HTTP 429`, `Network offline`), **Dismiss**, and a warm ivory **Resend** pill.
  - Interrupted or failed messages also keep an inline **Resend** button.

---

## 4. Screen Specifications (9 Screens)

### Screen 1: Server Connect & Auth
- **Stitch Reference:** `2f1ff2eaac964ebeb914c20781b8c580` *(update to Atelier Instrument tokens during build)*
- **Purpose:** Authenticate user and verify server reachability before loading workspace.
- **Layout:**
  - Minimal top header: geometric Kernel mark, `Personal Agentic OS`, theme toggle button.
  - Segmented tab bar: `Sign In`, `Sign Up`, `Reset`.
  - Collapsible `Server URL` field (default configurable via `AOS_DEFAULT_SERVER_URL`) with live `Connected` badge and `Check` button (`GET /health`).
  - Form fields: `Username`, `Password` (visibility toggle), plus `Recovery Code` (`AOS-XXXX-XXXX-XXXX`) in `Reset` mode.
  - Primary `48dp` warm ivory CTA button (`Sign In` / `Create Account` / `Reset Password`).
- **API:** `GET /api/auth/status`, `POST /api/auth/login`, `POST /api/auth/register`, `POST /api/auth/bootstrap`, `POST /api/auth/reset-password`.

---

### Screen 2: Main Agentic Workspace *(Approved Atelier Reference)*
- **Stitch Reference:** `ac7c34bf6b8749d1b4cd7991d2d373d6` *(approved layout; composer input placed on full-width line above toolbar)*
- **Purpose:** Primary Chat & Agent Tools interface.
- **Top Bar (`56dp`):**
  - Left: 2-line drawer toggle.
  - Center: Tappable Model Pill (`Auto Fastest` + `281 ms` + emerald status dot).
  - Right: Memory sheet button (count badge) + Files/Artifacts sheet button.
- **Floating Error Banner (when active):** Coral-accented `#241617` alert with `Dismiss` and `Resend`.
- **Message Stream (`LazyColumn` with stable IDs):**
  - **User Turn:** Right-aligned soft `#1A1A18` pill (with attached image thumbnails or quiz answer tag if sent).
  - **Assistant Turn (Open Canvas `#0F0F0E`, zero outer box):**
    1. *Live Narration / Log Line:* `#38BDF8` sky dot + `"Thought 2.4s · 3 tools used"` (tap to expand full `Thought process`, tool step inputs/outputs, and recalled memory chips).
    2. *Editorial Prose & Blocks:* Native Compose text, tables (horizontal scroll), callouts, task checkboxes, and `#080807` code blocks with `Copy`.
    3. *Sandboxed Visualizer Card:* `#080807` sunken well with header (`Title`, `Preview`/`Code`, `Restart`, `Console (N)`, `Fullscreen` icons).
    4. *Inline File / Image Download Pill:* `#1A1A18` strip showing icon, filename (`summary.csv`), size (`14.2 KB`), and warm ivory circular download button.
    5. *Interactive Quiz Card:* Bold question on open canvas + `48dp` soft tonal option pills (`A`, `B`, `C`, `D`); selected row switches to `#152820` with `#34D399` check mark.
    6. *Footer Row:* Grounded `Sources` chips + `Copy` + `Resend` (on failed/partial turns).
- **Floating Composer Dock (`24dp` radius, `#1A1A18`):**
  - Top attachment strip (when present): Image thumbnails (`<= 165 KB`) and/or `Quiz: B. Already sorted` chip with `X` remove button.
  - Full-width multiline text field (`Ask anything...`) so long prompts never clip.
  - Bottom toolbar row: `Agent` / `Chat` mode pill, Camera icon, Gallery icon, and circular warm ivory `Send` (or `Stop`) button.
- **API:** `POST /api/conversations/{id}/messages/stream`, `POST /api/tasks/stream`, `POST /api/files/upload`.

---

### Screen 3: Navigation Drawer & Upgrade Modules
- **Stitch Reference:** `24e8576f299348809c82d0d2b5e64ae5`
- **Purpose:** Fast conversation switching, search, future Agentic OS modules, and user entry.
- **Behavior:** Opens via top-bar menu icon or left-edge swipe (`gesturesEnabled` only on edge to protect wide tables/code); converts to permanent side rail on tablets.
- **Sections:**
  - Header: Kernel mark, app name, theme toggle.
  - Full-width `48dp` `+ New Chat` pill button.
  - Conversation search input (`GET /api/conversations?q=...`).
  - History list (`48dp+` rows with title, timestamp, and `#34D399` left bar on active chat).
  - Expandable `Modules` upgrade section: `Workspace Files`, `Git Inspector`, `MCP & Plugins`, `Scheduled Tasks` (ready for modular feature plug-in).
  - Pinned footer: Avatar badge, username, `Owner` / `Member` tag, Settings gear button (opens Screen 8 / Screen 9).

---

### Screen 4: Model Router Bottom Sheet
- **Stitch Reference:** `ec49c989a1cb44c1876f55d801f6e91a`
- **Purpose:** Inspect live NIM latency, filter by capabilities, pin models, or trigger live probes.
- **Layout:**
  - Sheet header: Drag handle, `Model Router`, `Ping Next` button (`POST /api/models/probe`), close button.
  - Top highlighted option: `Auto Fastest (Sticky)` with current fastest TTFT (`281 ms`).
  - Scrollable list of 11 free NIM models: Display name, `JetBrains Mono` TTFT (`ms`), capability tags (`Vision`, `Tools`, context window `131K` / `262K`), and circuit status (`Closed` / `Cooldown` / `Open`).
  - Vision warning banner when user has pending images and selects a text-only model.

---

### Screen 5: Persistent Memory Bottom Sheet
- **Stitch Reference:** `65d8066ec65248b6bbdb0bcd9b5e2ec0`
- **Purpose:** Manage long-term user memories backed by SQLite FTS5.
- **Layout:**
  - Header: `Persistent Memory`, item count, close button.
  - FTS5 search field + category filter chips (`All`, `Profile`, `Preference`, `Project`, `Fact`, `Task note`).
  - Quick Add bar: Category selector, `Key`, `Value`, `Pin` switch, `+ Save` button.
  - Flat tonal rows with category tag, monospace key, value, active/inactive pin toggle, and delete action.
- **API:** `GET/POST/PATCH/DELETE /api/memory`.

---

### Screen 6: Files, Deliverables & Tier-3 HITL Approval
- **Stitch Reference:** `e657fec0e1574de4b6e84be831b6e84d`
- **Purpose:** Download server-stored files/images and approve dangerous Tier-3 tools.
- **Files Bottom Sheet:**
  - Segmented filter: `All Files`, `Deliverables` (`/api/artifacts`), `Workspace` (`/api/workspace/files`).
  - File rows: File-type vector icon, filename, size + timestamp in `JetBrains Mono`, plus `Save` (to Android `Downloads/`), `Open`, and `Share` actions.
- **Tier-3 HITL Approval Modal (`1.5dp` `#F59E0B` amber border):**
  - Shield icon + `Approval required: Tier 3 tool`.
  - `#080807` sunken code block showing exact `Tool` (`run_shell` or `workspace_delete`) and `Command` / arguments.
  - Subtitle confirming single-use HMAC token and sandbox boundary.
  - Bottom `48dp` actions: Outlined `#F87171` `Deny` and solid `#34D399` / `#F4F1EA` `Approve & Run`.
- **API:** `GET /api/artifacts`, `GET /api/artifacts/{id}/download`, `POST /api/tasks/{id}/approve`, plus planned `GET /api/workspace/files` and `GET /api/workspace/download`.

---

### Screen 7: Fullscreen Interactive Visualizer
- **Stitch Reference:** `e1d80c54d2484e81a77c4ad5382ce817`
- **Purpose:** Full-bleed isolated sandbox for interactive HTML/SVG algorithms, charts, and tools.
- **Layout:**
  - Top bar: Exit button, title, segmented `Preview` / `Code` switch, `Restart`, `Console (N)`, `Copy`.
  - Center stage: Locked Android `WebView` (`allowFileAccess = false`, `allowContentAccess = false`, navigation blocked, zero JS bridge to app secrets).
  - Bottom collapsible Console Drawer (`#080807`, monospace `[log]` / `[warn]` / `[error]` lines).

---

### Screen 8: User Profile & Security
- **Stitch Reference:** `70245d3ad5e94c27adc7e3428ad9e401`
- **Purpose:** Manage identity, credentials, recovery codes, and active account sessions.
- **Layout:**
  - Top bar: Back button + `User Profile & Security`.
  - Identity block: Circular avatar, username, `Owner` / `Member` tag, active server host (`<YOUR_SERVER_IP>`).
  - Credentials section: `Current password`, `New username (optional)`, `New password (10+ chars)`, `Save Credentials` button.
  - Recovery Code section: Monospace `AOS-XXXX-XXXX-XXXX` box + `Copy` + `Regenerate Recovery Code` button.
  - Account actions: `Switch Account` and `#F87171` `Sign Out`.
- **API:** `GET /api/auth/me`, `POST /api/auth/change-password`, `POST /api/auth/recovery-code/regenerate`, `POST /api/auth/logout`.

---

### Screen 9: Settings & Extensions Hub
- **Stitch Reference:** `2c2ef799e1f34f28ab76d2b03d0f904c`
- **Purpose:** Central configuration hub where server settings, customizations, MCP servers, and plugins attach.
- **Sections:**
  1. **Server & Health:** Editable `Server URL`, live `/health` status (`Healthy · RSS MB`), `Test` button, `Dark / Light` theme switch, `Tactile haptics` switch, `Reduced motion` switch.
  2. **Customizations:** `Global System Prompt` editor, `Default Composer Mode` (`Chat` / `Agent Tools`), `Quiz Interactive Schema` toggle.
  3. **MCP Servers:** List of attached MCP endpoints (`Name`, `URL`, `Transport`, `Status`, active switch) + `+ Attach MCP` sheet (`Name`, `Server URL`, `Headers` / Bearer / API Key).
  4. **Plugins & Tools:** Toggleable tool capabilities (`Web Search`, `Python Sandbox`, `Workspace Git`, `Document Builders`) + `+ Add Plugin` extension slot for future upgrades.

---

## 5. Planned Server Extensions (Before or Alongside APK Build)

1. **Quiz Prompt Schema (`conversations.py`, `agent.py`):**
   - Add system prompt instruction to emit ```` ```aos-quiz ```` JSON blocks (`question`, `multi_select`, `options: [{id, label}]`) whenever offering choices or quizzes.
2. **Workspace File Listing & Download (`routes/tasks.py` or `routes/workspace.py`):**
   - Add `GET /api/workspace/files` and `GET /api/workspace/download?path=...` constrained strictly inside `user_workspace_root(settings, user_id)` with `X-Content-Type-Options: nosniff`.
   - Emit file metadata in agent `artifact_created` / `tool_result` SSE events for newly created workspace files and images.
3. **Extensions / Customizations Persistence (Optional v1.1 Server Endpoint):**
   - Store user prompt customizations and attached MCP/plugin manifests per `user_id` in SQLite (with local DataStore cache on Android).
