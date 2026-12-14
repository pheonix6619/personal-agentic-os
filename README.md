# Personal Agentic OS (Kernel)

**Personal Agentic OS** is your self-hosted personal AI operating system. It combines a native **Android (Kotlin + Jetpack Compose)** app, a lightweight **FastAPI + SQLite FTS5** backend server, and a **Svelte 5 PWA** web console powered by your own free NVIDIA NIM API key.

- **Current Version:** `v1.3.4` (`versionCode = 8`)
- **Main Author:** Naga Chaithanya kanchanapally (`chaithanyakanchanapally2.0@gmail.com`)
- **Engineering Partner / Co-Author:** Antigravity (`agy`)

---

## Table of Contents

1. [How the System Works](#1-how-the-system-works)
2. [Self-Hosted Server Setup (Step-by-Step)](#2-self-hosted-server-setup-step-by-step)
3. [Android App User Manual](#3-android-app-user-manual)
4. [Security, Privacy & Isolation](#4-security-privacy--isolation)
5. [Building & Testing from Source](#5-building--testing-from-source)
6. [Repository Structure & Docs](#6-repository-structure--docs)
7. [Credits & License](#7-credits--license)

---

## 1. How the System Works

```
Android App (Kotlin + Jetpack Compose + Material 3 + Hilt + Room)
   ├── Launch & Resume Auto-OTA Updater (/api/app/latest -> SHA-256 verify -> PackageInstaller)
   ├── Offline-First Auth & Profile (180-day session, Keystore credential save + Autofill, CSRF, hidden recovery toggle)
   ├── Chat & Agent Workspace (Streaming SSE, Camera/Gallery images + PDF attach, ASD-STE100 prompts)
   ├── Rich Renderers (Markdown, Tables, KaTeX Math, Animated SVG/HTML Sandbox, Quizzes, Forms, Slides)
   ├── Local Personality Studio (5-layer prompt composer persisted locally on device)
   └── Model Router (Verified free-tier list, Sweep All, Ping Next, least-ping ranking, strict pinning)
          │
          ▼ HTTP / HTTPS + Cookie Session + CSRF
FastAPI Single-Worker Server (Uvicorn + uvloop, ~92 MB RAM)
   ├── Multi-User Isolation (Argon2id passwords, HKDF/AES-GCM per-user NIM keys, isolated workspaces)
   ├── Agent Harness (Plan -> Act -> Observe -> Verify, bubblewrap sandbox, Tier-3 HITL approvals)
   ├── Built-in Tools (workspace CRUD/Git, Python sandbox, web search/fetch, GitHub REST, PDF/XLSX/DOCX, render_html_visual, render_drawsvg_video via cduck/drawsvg)
   └── Persistent Knowledge & Cleanup (Image/PDF -> compact .md digests + memory before 48h purge, OTA host)
          │
          ▼
SQLite WAL + FTS5 (Full-text chat & memory search)
```

---

## 2. Self-Hosted Server Setup (Step-by-Step)

You run the backend on **your own Linux server or Ubuntu 24.04 VPS** (`1 OCPU` / `1 GB RAM` is enough). No third party gets access to your host.

### Option A: One-Command Ubuntu 24.04 Setup (Recommended)

1. SSH into your Ubuntu 24.04 server and clone this repository.
2. Run the automated bootstrap script:
   ```bash
   sudo bash deploy/setup_ubuntu.sh
   ```
   What this script sets up safely:
   - Installs `python3`, `python3-venv`, `bubblewrap`, `ripgrep`, `git`, `sqlite3`, `caddy`, and `openssl`.
   - Creates a locked-down system account (`agenticos`) and installs everything into `/opt/agentic-os/`.
   - Generates a random 64-character `SECRET_KEY` inside `/opt/agentic-os/.env` (from [backend/.env.example](backend/.env.example)).
   - Configures **Caddy** ([deploy/Caddyfile](deploy/Caddyfile)) and **systemd** ([deploy/agentic-os.service](deploy/agentic-os.service)) with a `480 MB` memory cap and unbuffered SSE streaming.
3. Verify the server is healthy:
   ```bash
   curl -s http://127.0.0.1/health
   ```
   You should see `{"status":"ok","sqlite":"ok",...}`.

### Option B: Enable HTTPS with Your Own Domain (Optional)

If you have a domain pointing to your server IP:
1. Edit `/etc/caddy/Caddyfile` and replace `:80` with `your-domain.example`.
2. In `/opt/agentic-os/.env`, set `COOKIE_SECURE=true`.
3. Restart services:
   ```bash
   sudo systemctl restart agentic-os caddy
   ```

---

## 3. Android App User Manual

### Step 1: Install & Connect to Your Server
1. Download the signed release APK (`PersonalAgenticOS-vX.Y.Z-release-pheonix_agy.apk`) from **GitHub Releases** or install via OTA.
2. Open **Personal Agentic OS** and expand **Server URL** on the Sign-In screen.
3. Enter your server address (`http://<YOUR_SERVER_IP>` or `https://<YOUR_DOMAIN>`), then tap **Check** to confirm `Connected`.

### Step 2: Create Your Account & Save Recovery Code
- The **first user** who registers on a fresh server becomes the **Owner** (`role = owner`). Additional users register as **Members** (`role = member`) with completely isolated chats, files, workspaces, and API keys.
- Save the one-time **Recovery Code (`AOS-XXXX-XXXX-XXXX`)** shown after Sign Up. You can rotate it anytime in **Profile & Security**.

### Step 3: Add Your Free NVIDIA NIM API Key
1. After signing in, the **7-Step Onboarding Tutorial** opens (you can revisit it anytime from **Settings -> Appearance & Motion -> Guide** or the drawer **Tutorial** shortcut).
2. Open [https://build.nvidia.com/explore/discover](https://build.nvidia.com/explore/discover), sign in, generate a free API key (`nvapi-...`), and paste it into:
   - Onboarding Tutorial Step 7, **Settings -> NVIDIA NIM API Key**, or **Profile -> NVIDIA NIM API Key**.
3. The server validates the key, stores an AES-GCM encrypted copy scoped strictly to your user ID, and shows only a masked preview (`nvapi-••••abcd`).

### Step 4: Choosing Models (Model Router)
Tap the **model pill** in the top center bar to open the **Model Router**:
- **Auto Fastest:** Automatically picks the active free-tier model with the lowest measured latency.
- **Manual Pinning:** Tap any model to lock the conversation to that exact model. The app never silently replaces a pinned model without asking you first.
- **Sweep All / Ping Next:** Tap **Sweep All** to benchmark working free-tier endpoints and re-rank them **lowest ping first** (`ms`). Tap **Show unverified / offline** at the bottom to inspect degraded or unavailable endpoints.
- **Capability Gating:** If a selected model does not support **Vision** or **Tools**, Camera/Gallery or Agent mode automatically dims and stays safe in **Chat** mode.

### Step 5: Chat vs. Agent Mode & Camera / Gallery Attachments
- **Chat (Default):** Direct streaming answers with collapsible `Thought process`, response timer (`<model>  time : <duration>  [Copy]`), markdown tables (with a **Fullscreen** button), LaTeX (`$...$`, `$$...$$`, `\(...\)`, `\[...\]`), interactive SVG/HTML charts, quizzes (`aos-quiz` with unified submission), fill-in-the-blank (`aos-blank`), and forms (`aos-form`).
- **Agent:** Toggle the composer mode pill to **Agent** for multi-step autonomous execution using workspace tools, Python bubblewrap sandbox, web search/fetch, GitHub inspection, downloadable PDF/XLSX/DOCX reports, and `render_html_visual` HTML/CSS/SVG diagrams. High-risk actions (`run_shell`, `workspace_delete`) pause and ask for single-use confirmation.
- **Images:** Tap the **Camera** icon to snap a photo or **Gallery** to attach up to 4 images (`<= 165 KB` auto-compressed for NIM vision endpoints).

### Step 6: Personalities, Prompts & Settings Accordions
Open **Settings** from the bottom of the navigation drawer. Five collapsible accordions keep controls organized:
1. **NVIDIA NIM API Key:** Save, mask-check, or remove your personal key (`https://build.nvidia.com/explore/discover`).
2. **Appearance & Motion:** Light/Dark/System theme, accent preset, Material You dynamic color, haptics, reduced motion, and onboarding **Guide**.
3. **Persona & Style:** Switch built-in presets (*Friendly, Professional, Concise, Teacher, Technical, Creative, Critical, Custom*), create/duplicate/import/export custom personalities, inspect the 5-layer prompt preview, and configure ASD-STE100 + screen-aware style preferences directly on your phone.
4. **Agent Tools & Extensions:** Toggle plugins (`web_search`, `python_sandbox`, `workspace_git`, `doc_builders`), attach MCP servers, set default mode/quiz schema. *(Global system prompt edits are audited and restricted strictly to the server `owner` role.)*
5. **Server, OTA & Diagnostics:** Edit Server URL, test `/health`, check/install OTA updates, or export `AgenticOS_Diagnostics.json` to inspect chats and app configuration.

### Step 7: Ephemeral Files, Memory & OTA Updates
- **Persistent Memory Vault:** Save/search/pin long-term notes via SQLite FTS5 (`Memory` icon in top bar).
- **Files & Artifacts Vault:** Download generated PDF/XLSX/DOCX/SVG/HTML deliverables or workspace files to Android `Downloads/` (`Folder` icon). Uploaded and generated files automatically expire after **48 hours**.
- **Automatic OTA Updates:** Opening or returning to the app checks `/api/app/latest`, displays release notes + SHA-256 digest when a newer build exists, verifies the downloaded APK digest, and launches Android's installer.

---

## 4. Security, Privacy & Isolation

- **No Shared Secrets in Git:** `.env`, `android/keystore.properties`, `android/local.properties`, `*.jks`, SQLite databases, and private server IPs are strictly excluded and never tracked.
- **Per-User Data Isolation:** Every API call, uploaded image, workspace directory, memory item, and encrypted `nvapi-...` key is scoped by `user_id` + Argon2id session + CSRF verification.
- **Sandboxed Execution:** Server code/shell runs inside offline `bubblewrap` (`--unshare-net`, `256 MB` RAM limit); Android WebView strips `<script>`, `<iframe>`, inline `on*=` handlers, `javascript:` URLs, and enforces CSP `script-src 'none'`.

---

## 5. Building & Testing from Source

### Backend Automated Suite (`pytest`)
```bash
cd backend
python3 -m venv .venv && source .venv/bin/activate
pip install -r requirements.txt
pytest -v tests/test_core.py
```

### Android Unit Tests & Release APK
1. Create git-ignored `android/keystore.properties` (`storeFile`, `storePassword`, `keyAlias`, `keyPassword`) for release signing.
2. Optionally set your default server URL in git-ignored `android/local.properties`:
   ```properties
   AOS_DEFAULT_SERVER_URL=http://YOUR_SERVER_IP
   ```
   *(If omitted, the app safely defaults to `http://127.0.0.1:8000` and can be changed inside the app.)*
3. Run tests and build:
   ```bash
   cd android
   ./gradlew :app:testDebugUnitTest
   ./gradlew :app:assembleRelease
   ```

---

## 6. Repository Structure & Docs

- [`android/`](android/) — Native Kotlin + Jetpack Compose app (`com.agenticos.app`)
- [`backend/`](backend/) — FastAPI + SQLite WAL/FTS5 + Agent tools (`app/`, `tests/`, `scripts/`, `.env.example`)
- [`deploy/`](deploy/) — Ubuntu 24.04 server setup (`setup_ubuntu.sh`, `Caddyfile`, `agentic-os.service`)
- [`frontend/`](frontend/) — Svelte 5 + Vite PWA web interface
- [`docs/ARCHITECTURE_AND_API.md`](docs/ARCHITECTURE_AND_API.md) — API endpoints and database schema
- [`docs/DEPLOYMENT_AND_OPS.md`](docs/DEPLOYMENT_AND_OPS.md) — Operations, backups, troubleshooting, and keepalive timer
- [`docs/ANDROID_APP_DESIGN_SPEC.md`](docs/ANDROID_APP_DESIGN_SPEC.md) — Atelier design tokens and screen specifications
- [`docs/PHASE1_INFRA_AUDIT.md`](docs/PHASE1_INFRA_AUDIT.md) — Host hardening and rollback plan

---

## 7. Credits & License

- **Main Author:** Naga Chaithanya kanchanapally (`chaithanyakanchanapally2.0@gmail.com`)
- **Partner / Co-Author:** Antigravity (`agy`)

Licensed under the [MIT License](LICENSE).
