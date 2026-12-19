"""Modular Plugin Registry: rich metadata, permission/mode gating, and execution telemetry."""

from __future__ import annotations

from dataclasses import asdict, dataclass
from typing import Any

from .config import Settings
from .db import get_db
from .security import utc_now_iso


@dataclass(frozen=True, slots=True)
class PluginMetadata:
    """Declarative specification for a built-in, local-device, or community plugin."""

    id: str
    name: str
    description: str
    author: str
    repository: str
    license: str
    version: str
    category: str
    required_permissions: tuple[str, ...]
    dependencies: tuple[str, ...]
    resource_requirements: str
    supported_modes: tuple[str, ...]
    execution_scope: str  # "server" | "android" | "mcp"
    tools: tuple[str, ...]
    default_enabled: bool = True
    requires_confirmation: bool = False
    is_builtin: bool = True


BUILTIN_PLUGIN_CATALOG: tuple[PluginMetadata, ...] = (
    PluginMetadata(
        id="web_search",
        name="Web Search & Reach",
        description="Multi-backend web search (Exa MCP + DuckDuckGo + Wikipedia) and SSRF-safe article extraction.",
        author="Personal Agentic OS / nickclyde",
        repository="https://github.com/nickclyde/duckduckgo-mcp-server",
        license="MIT",
        version="2.0.0",
        category="information_retrieval",
        required_permissions=("network:outbound_https",),
        dependencies=("httpx", "ddgs", "selectolax", "defusedxml"),
        resource_requirements="Low (~5 MB RAM)",
        supported_modes=("chat", "agent"),
        execution_scope="server",
        tools=("web_search", "web_fetch", "web_fetch_batch"),
    ),
    PluginMetadata(
        id="context7_docs",
        name="Context7 Library Docs",
        description="Fetch up-to-date, version-specific SDK and framework documentation via Context7 MCP / web fallback.",
        author="Upstash",
        repository="https://github.com/upstash/context7",
        license="MIT",
        version="2.0.0",
        category="development",
        required_permissions=("network:outbound_https",),
        dependencies=("httpx",),
        resource_requirements="Ultra-low (<2 MB RAM)",
        supported_modes=("chat", "agent"),
        execution_scope="server",
        tools=("context7_resolve_docs",),
    ),
    PluginMetadata(
        id="tasks_notes",
        name="Tasks, Notes & Calendar (.ics)",
        description="Personal SQLite task/note manager with due dates and downloadable .ics calendar event export.",
        author="Personal Agentic OS",
        repository="https://github.com/modelcontextprotocol/servers",
        license="MIT",
        version="2.0.0",
        category="productivity",
        required_permissions=("storage:user_db", "workspace:artifacts"),
        dependencies=("aiosqlite",),
        resource_requirements="Ultra-low (<1 MB RAM)",
        supported_modes=("chat", "agent"),
        execution_scope="server",
        tools=("tasks_notes_manage",),
    ),
    PluginMetadata(
        id="sqlite_csv_analyzer",
        name="SQLite & CSV Data Inspector",
        description="Read-only schema and SELECT/summary inspection for CSV and SQLite files inside user workspace.",
        author="Personal Agentic OS / MCP Reference",
        repository="https://github.com/modelcontextprotocol/servers",
        license="Apache-2.0",
        version="2.0.0",
        category="ai_utilities",
        required_permissions=("workspace:read_only",),
        dependencies=("sqlite3", "csv"),
        resource_requirements="Low (~4 MB RAM)",
        supported_modes=("chat", "agent"),
        execution_scope="server",
        tools=("workspace_data_inspect",),
    ),
    PluginMetadata(
        id="workspace_git",
        name="Workspace Git & Repo Analysis",
        description="Safe allowlisted Git operations inside user workspace plus public GitHub repository analysis.",
        author="Personal Agentic OS",
        repository="https://github.com/modelcontextprotocol/servers",
        license="Apache-2.0",
        version="2.0.0",
        category="development",
        required_permissions=("workspace:read_write", "network:github_read"),
        dependencies=("git", "ripgrep", "httpx"),
        resource_requirements="Low (~8 MB RAM)",
        supported_modes=("chat", "agent"),
        execution_scope="server",
        tools=("workspace_git", "github_analyze", "workspace_search"),
    ),
    PluginMetadata(
        id="python_sandbox",
        name="Python & Trace Sandbox",
        description="Offline bubblewrap-isolated Python 3 execution (256 MB RAM cap, zero network) and algorithm tracer.",
        author="Personal Agentic OS",
        repository="https://github.com/containers/bubblewrap",
        license="MIT",
        version="2.0.0",
        category="development",
        required_permissions=("sandbox:bubblewrap_offline",),
        dependencies=("bubblewrap", "python3", "drawsvg"),
        resource_requirements="Bounded (<=256 MB sandbox)",
        supported_modes=("chat", "agent"),
        execution_scope="server",
        tools=("run_python", "build_algorithm_trace", "render_drawsvg_video"),
    ),
    PluginMetadata(
        id="doc_builders",
        name="Document Builders (PDF/XLSX/DOCX)",
        description="Generate downloadable PDF, Excel (.xlsx), Word (.docx), and sanitized HTML/SVG visuals.",
        author="Personal Agentic OS",
        repository="https://github.com/typst/typst",
        license="Apache-2.0",
        version="2.0.0",
        category="productivity",
        required_permissions=("workspace:artifacts",),
        dependencies=("typst", "openpyxl", "python-docx"),
        resource_requirements="Moderate (~25 MB peak)",
        supported_modes=("chat", "agent"),
        execution_scope="server",
        tools=("generate_pdf", "generate_xlsx", "generate_docx", "render_html_visual"),
    ),
    PluginMetadata(
        id="memory_vault",
        name="Persistent Memory & Document Search",
        description="SQLite FTS5 long-term memory recall/save and chunked PDF/image digest search.",
        author="Personal Agentic OS",
        repository="https://github.com/modelcontextprotocol/servers",
        license="MIT",
        version="2.0.0",
        category="ai_utilities",
        required_permissions=("storage:user_memory", "workspace:digests_read"),
        dependencies=("aiosqlite", "pypdf"),
        resource_requirements="Ultra-low (<2 MB RAM)",
        supported_modes=("chat", "agent"),
        execution_scope="server",
        tools=("memory_search", "memory_save", "document_search"),
    ),
    PluginMetadata(
        id="android_device_info",
        name="Android Device Info (Local)",
        description="On-device read-only battery, storage, network state, and OS telemetry without cloud calls.",
        author="Personal Agentic OS",
        repository="https://developer.android.com",
        license="MIT",
        version="2.0.0",
        category="android_device",
        required_permissions=("android:access_network_state",),
        dependencies=("Android SDK",),
        resource_requirements="On-device (<1 MB RAM)",
        supported_modes=("chat", "agent"),
        execution_scope="android",
        tools=(),
    ),
    PluginMetadata(
        id="android_app_launcher",
        name="Android App & Settings Launcher (Local)",
        description="Open installed apps, URLs, or system settings via explicit Android Intents after confirmation.",
        author="Personal Agentic OS",
        repository="https://developer.android.com",
        license="MIT",
        version="2.0.0",
        category="android_device",
        required_permissions=("android:intent_confirm",),
        dependencies=("Android SDK",),
        resource_requirements="On-device (<1 MB RAM)",
        supported_modes=("agent",),
        execution_scope="android",
        tools=(),
        requires_confirmation=True,
    ),
    PluginMetadata(
        id="android_clipboard_share",
        name="Android Clipboard & Share Sheet (Local)",
        description="Copy snippets to system clipboard or launch Android Share Sheet via FileProvider.",
        author="Personal Agentic OS",
        repository="https://developer.android.com",
        license="MIT",
        version="2.0.0",
        category="android_device",
        required_permissions=("android:clipboard_write",),
        dependencies=("Android SDK",),
        resource_requirements="On-device (<1 MB RAM)",
        supported_modes=("chat", "agent"),
        execution_scope="android",
        tools=(),
    ),
    PluginMetadata(
        id="android_notifications",
        name="Android Local Reminders (Local)",
        description="Schedule local notification reminders on device (requires POST_NOTIFICATIONS on Android 13+).",
        author="Personal Agentic OS",
        repository="https://developer.android.com",
        license="MIT",
        version="2.0.0",
        category="android_device",
        required_permissions=("android:post_notifications",),
        dependencies=("Android SDK",),
        resource_requirements="On-device (<1 MB RAM)",
        supported_modes=("agent",),
        execution_scope="android",
        tools=(),
        requires_confirmation=True,
    ),
)

BUILTIN_PLUGIN_MAP: dict[str, PluginMetadata] = {p.id: p for p in BUILTIN_PLUGIN_CATALOG}

TOOL_TO_PLUGIN_ID: dict[str, str] = {
    tool_name: plugin.id
    for plugin in BUILTIN_PLUGIN_CATALOG
    for tool_name in plugin.tools
}


def default_plugin_entries() -> list[dict[str, Any]]:
    """Return default plugin toggle+metadata records for fresh user accounts."""
    return [
        {
            **asdict(p),
            "enabled": p.default_enabled,
            "config": {},
        }
        for p in BUILTIN_PLUGIN_CATALOG
    ]


def merge_user_plugins(
    saved_plugins: list[dict[str, Any]] | None,
    telemetry_by_plugin: dict[str, dict[str, Any]] | None = None,
) -> list[dict[str, Any]]:
    """Merge persisted user plugin toggles/configs with built-in catalog metadata and custom entries."""
    saved_by_id: dict[str, dict[str, Any]] = {}
    for entry in saved_plugins or []:
        if isinstance(entry, dict) and entry.get("id"):
            saved_by_id[str(entry["id"])] = entry

    telemetry = telemetry_by_plugin or {}
    merged: list[dict[str, Any]] = []

    for meta in BUILTIN_PLUGIN_CATALOG:
        saved = saved_by_id.get(meta.id, {})
        stats = telemetry.get(meta.id, {})
        merged.append(
            {
                **asdict(meta),
                "enabled": bool(saved.get("enabled", meta.default_enabled)),
                "config": dict(saved.get("config") or {}) if isinstance(saved.get("config"), dict) else {},
                "last_status": stats.get("last_status", "idle"),
                "last_latency_ms": stats.get("last_latency_ms"),
                "error_count": int(stats.get("error_count", 0)),
                "total_runs": int(stats.get("total_runs", 0)),
                "last_executed_at": stats.get("last_executed_at"),
            }
        )

    # Preserve custom declarative plugins installed by the user (metadata + config only; never raw code).
    for pid, saved in saved_by_id.items():
        if pid in BUILTIN_PLUGIN_MAP:
            continue
        stats = telemetry.get(pid, {})
        merged.append(
            {
                "id": pid,
                "name": str(saved.get("name") or pid),
                "description": str(saved.get("description") or "Custom declarative plugin"),
                "author": str(saved.get("author") or "Community"),
                "repository": str(saved.get("repository") or ""),
                "license": str(saved.get("license") or "Custom"),
                "version": str(saved.get("version") or "1.0.0"),
                "category": str(saved.get("category") or "productivity"),
                "required_permissions": list(saved.get("required_permissions") or []),
                "dependencies": list(saved.get("dependencies") or []),
                "resource_requirements": str(saved.get("resource_requirements") or "Unknown"),
                "supported_modes": list(saved.get("supported_modes") or ["chat", "agent"]),
                "execution_scope": str(saved.get("execution_scope") or "mcp"),
                "tools": list(saved.get("tools") or []),
                "default_enabled": True,
                "requires_confirmation": bool(saved.get("requires_confirmation", True)),
                "is_builtin": False,
                "enabled": bool(saved.get("enabled", True)),
                "config": dict(saved.get("config") or {}) if isinstance(saved.get("config"), dict) else {},
                "last_status": stats.get("last_status", "idle"),
                "last_latency_ms": stats.get("last_latency_ms"),
                "error_count": int(stats.get("error_count", 0)),
                "total_runs": int(stats.get("total_runs", 0)),
                "last_executed_at": stats.get("last_executed_at"),
            }
        )

    return merged


def blocked_tools_for_plugins(
    plugins: list[dict[str, Any]] | None,
    mode: str,
) -> set[str]:
    """Compute tool names blocked by disabled plugins or unsupported execution mode."""
    disabled_ids = {
        str(p.get("id"))
        for p in (plugins or [])
        if isinstance(p, dict) and p.get("enabled") is False
    }
    blocked: set[str] = set()
    for pid in disabled_ids:
        meta = BUILTIN_PLUGIN_MAP.get(pid)
        if meta:
            blocked.update(meta.tools)

    for meta in BUILTIN_PLUGIN_CATALOG:
        if mode not in meta.supported_modes:
            blocked.update(meta.tools)
    return blocked


async def record_plugin_execution(
    settings: Settings,
    user_id: str,
    tool_name: str,
    status: str,
    latency_ms: int,
    error_message: str = "",
) -> None:
    """Persist lightweight execution status & latency metrics for plugin observability."""
    if not user_id:
        return
    plugin_id = TOOL_TO_PLUGIN_ID.get(tool_name)
    if not plugin_id:
        if tool_name.startswith("mcp__"):
            parts = tool_name.split("__", 2)
            plugin_id = f"mcp:{parts[1]}" if len(parts) >= 2 else "mcp"
        else:
            plugin_id = tool_name

    norm_status = status if status in ("ok", "error", "timeout", "blocked") else ("ok" if status == "completed" else "error")
    async with get_db(settings.db_path) as conn:
        await conn.execute(
            """
            INSERT INTO plugin_execution_logs (user_id, plugin_id, tool_name, status, latency_ms, error_message, executed_at)
            VALUES (?, ?, ?, ?, ?, ?, ?)
            """,
            (user_id, plugin_id, tool_name, norm_status, max(0, int(latency_ms)), (error_message or "")[:240], utc_now_iso()),
        )
        await conn.commit()


async def fetch_plugin_telemetry(settings: Settings, user_id: str) -> dict[str, dict[str, Any]]:
    """Aggregate per-plugin run counts, errors, and last execution status for a user."""
    async with get_db(settings.db_path) as conn:
        async with conn.execute(
            """
            SELECT plugin_id,
                   COUNT(*) AS total_runs,
                   SUM(CASE WHEN status IN ('error', 'timeout', 'blocked') THEN 1 ELSE 0 END) AS error_count,
                   MAX(id) AS last_id
            FROM plugin_execution_logs
            WHERE user_id = ?
            GROUP BY plugin_id
            """,
            (user_id,),
        ) as cur:
            agg_rows = await cur.fetchall()

        last_ids = [int(r["last_id"]) for r in agg_rows if r["last_id"] is not None]
        latest_by_plugin: dict[str, Any] = {}
        if last_ids:
            placeholders = ",".join("?" for _ in last_ids)
            async with conn.execute(
                f"SELECT plugin_id, status, latency_ms, executed_at FROM plugin_execution_logs WHERE id IN ({placeholders})",
                last_ids,
            ) as lcur:
                for lr in await lcur.fetchall():
                    latest_by_plugin[lr["plugin_id"]] = lr

    out: dict[str, dict[str, Any]] = {}
    for row in agg_rows:
        pid = row["plugin_id"]
        lat = latest_by_plugin.get(pid)
        out[pid] = {
            "total_runs": int(row["total_runs"] or 0),
            "error_count": int(row["error_count"] or 0),
            "last_status": lat["status"] if lat else "idle",
            "last_latency_ms": int(lat["latency_ms"]) if lat else None,
            "last_executed_at": lat["executed_at"] if lat else None,
        }
    return out
