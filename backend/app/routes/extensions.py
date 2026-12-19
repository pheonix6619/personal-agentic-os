"""User Customizations, MCP Server Manifests, Plugin Registry & Personal Tasks/Notes Routes."""

import json
import time
import uuid
from typing import Any, Literal

import httpx
from fastapi import APIRouter, Depends, HTTPException, Request, status
from pydantic import BaseModel, Field

from ..config import Settings, get_settings
from ..db import get_db
from ..mcp_client import discover_mcp_tools, invalidate_mcp_cache, validate_stdio_command
from ..plugins_registry import (
    BUILTIN_PLUGIN_MAP,
    default_plugin_entries,
    fetch_plugin_telemetry,
    merge_user_plugins,
)
from ..security import (
    AuthenticatedUser,
    encrypt_api_key,
    get_current_user,
    mask_api_key,
    record_audit_log,
    utc_now_iso,
    validate_external_url,
)

router = APIRouter(prefix="/api/extensions", tags=["extensions"])

DEFAULT_PLUGINS: list[dict[str, Any]] = default_plugin_entries()


class McpServerEntry(BaseModel):
    """External HTTP/SSE or owner-only stdio MCP server attachment entry."""

    id: str = Field(min_length=1, max_length=64)
    name: str = Field(min_length=1, max_length=100)
    url: str = Field(min_length=1, max_length=500)
    transport: Literal["http", "sse", "stdio"] = "http"
    enabled: bool = True
    read_only: bool = False
    auth_header_name: str = Field(default="Authorization", max_length=64)
    auth_token: str = Field(default="", max_length=512)


class PluginToggleEntry(BaseModel):
    """Built-in or declarative community plugin toggle/config."""

    id: str = Field(min_length=1, max_length=64)
    name: str = Field(min_length=1, max_length=120)
    enabled: bool = True
    description: str = Field(default="", max_length=400)
    author: str = Field(default="", max_length=120)
    repository: str = Field(default="", max_length=300)
    license: str = Field(default="", max_length=64)
    version: str = Field(default="1.0.0", max_length=32)
    category: str = Field(default="productivity", max_length=48)
    required_permissions: list[str] = Field(default_factory=list, max_length=16)
    dependencies: list[str] = Field(default_factory=list, max_length=16)
    resource_requirements: str = Field(default="", max_length=120)
    supported_modes: list[Literal["chat", "agent"]] = Field(default_factory=lambda: ["chat", "agent"])
    execution_scope: Literal["server", "android", "mcp"] = "server"
    requires_confirmation: bool = False
    config: dict[str, Any] = Field(default_factory=dict)


class ExtensionsBody(BaseModel):
    """Update user customizations, MCP servers, and plugins."""

    system_prompt: str = Field(default="", max_length=4000)
    default_mode: Literal["chat", "agent"] = "agent"
    quiz_enabled: bool = True
    mcp_servers: list[McpServerEntry] = Field(default_factory=list, max_length=25)
    plugins: list[PluginToggleEntry] = Field(default_factory=list, max_length=50)


class InstallPluginBody(BaseModel):
    """Declarative metadata manifest for installing a community/MCP plugin (no raw code)."""

    id: str = Field(min_length=2, max_length=64, pattern=r"^[a-zA-Z0-9_.-]+$")
    name: str = Field(min_length=1, max_length=120)
    description: str = Field(default="", max_length=400)
    author: str = Field(default="Community", max_length=120)
    repository: str = Field(default="", max_length=300)
    license: str = Field(default="MIT", max_length=64)
    version: str = Field(default="1.0.0", max_length=32)
    category: str = Field(default="productivity", max_length=48)
    required_permissions: list[str] = Field(default_factory=list, max_length=16)
    dependencies: list[str] = Field(default_factory=list, max_length=16)
    resource_requirements: str = Field(default="Low", max_length=120)
    supported_modes: list[Literal["chat", "agent"]] = Field(default_factory=lambda: ["chat", "agent"])
    execution_scope: Literal["server", "android", "mcp"] = "mcp"
    requires_confirmation: bool = True
    mcp_url: str = Field(default="", max_length=500)
    mcp_transport: Literal["http", "sse"] = "http"
    mcp_read_only: bool = False


class TaskNoteCreateBody(BaseModel):
    """Create a user task, note, or calendar event."""

    kind: Literal["task", "note", "event"] = "task"
    title: str = Field(min_length=1, max_length=200)
    body: str = Field(default="", max_length=2000)
    due_at: str = Field(default="", max_length=64)


def _sanitize_mcp_for_client(srv: dict[str, Any]) -> dict[str, Any]:
    """Strip encrypted credentials while exposing safe connection metadata."""
    has_auth = bool(srv.get("auth_token_enc"))
    return {
        "id": str(srv.get("id") or ""),
        "name": str(srv.get("name") or ""),
        "url": str(srv.get("url") or ""),
        "transport": str(srv.get("transport") or "http"),
        "enabled": bool(srv.get("enabled", True)),
        "read_only": bool(srv.get("read_only", False)),
        "auth_header_name": str(srv.get("auth_header_name") or "Authorization"),
        "has_auth": has_auth,
        "auth_hint": str(srv.get("auth_hint") or ""),
    }


def _validate_and_encrypt_mcp_servers(
    settings: Settings,
    user: AuthenticatedUser,
    entries: list[McpServerEntry],
    existing_mcps: list[dict[str, Any]],
) -> list[dict[str, Any]]:
    existing_by_id = {str(m.get("id")): m for m in existing_mcps if isinstance(m, dict) and m.get("id")}
    stored: list[dict[str, Any]] = []
    for entry in entries:
        url_val = entry.url.strip()
        if entry.transport == "stdio":
            if user.role != "owner":
                raise HTTPException(
                    status_code=status.HTTP_403_FORBIDDEN,
                    detail="stdio MCP servers are restricted strictly to the server owner.",
                )
            try:
                validate_stdio_command(url_val)
            except ValueError as exc:
                raise HTTPException(status_code=status.HTTP_400_BAD_REQUEST, detail=str(exc)) from exc
        else:
            try:
                validate_external_url(url_val)
            except ValueError as exc:
                raise HTTPException(
                    status_code=status.HTTP_400_BAD_REQUEST,
                    detail=f"Invalid MCP URL '{entry.name}': {exc}",
                ) from exc

        prev = existing_by_id.get(entry.id, {})
        raw_token = entry.auth_token.strip()
        if raw_token:
            token_enc = encrypt_api_key(raw_token, user.user_id, settings)
            token_hint = mask_api_key(raw_token)
        else:
            token_enc = str(prev.get("auth_token_enc") or "")
            token_hint = str(prev.get("auth_hint") or "")

        stored.append(
            {
                "id": entry.id,
                "name": entry.name.strip(),
                "url": url_val,
                "transport": entry.transport,
                "enabled": entry.enabled,
                "read_only": entry.read_only,
                "auth_header_name": (entry.auth_header_name or "Authorization").strip()[:64],
                "auth_token_enc": token_enc,
                "auth_hint": token_hint,
            }
        )
    return stored


async def load_user_extensions(
    settings: Settings,
    user_id: str,
    *,
    include_secrets: bool = False,
) -> dict[str, Any]:
    """Load persisted extensions for a user merged with rich plugin catalog & telemetry."""
    async with get_db(settings.db_path) as conn:
        async with conn.execute("SELECT * FROM user_extensions WHERE user_id = ?", (user_id,)) as cur:
            row = await cur.fetchone()

    telemetry = await fetch_plugin_telemetry(settings, user_id)

    if not row:
        return {
            "system_prompt": "",
            "default_mode": "agent",
            "quiz_enabled": True,
            "mcp_servers": [],
            "plugins": merge_user_plugins([], telemetry),
            "updated_at": None,
        }

    try:
        mcps_raw = json.loads(row["mcp_servers_json"] or "[]")
    except json.JSONDecodeError:
        mcps_raw = []
    try:
        plugins_raw = json.loads(row["plugins_json"] or "[]")
    except json.JSONDecodeError:
        plugins_raw = []

    mcps = mcps_raw if include_secrets else [_sanitize_mcp_for_client(m) for m in mcps_raw if isinstance(m, dict)]
    return {
        "system_prompt": row["system_prompt"] or "",
        "default_mode": row["default_mode"] or "agent",
        "quiz_enabled": bool(row["quiz_enabled"]),
        "mcp_servers": mcps,
        "plugins": merge_user_plugins(plugins_raw, telemetry),
        "updated_at": row["updated_at"],
    }


async def _persist_user_extensions(
    settings: Settings,
    user_id: str,
    *,
    system_prompt: str,
    default_mode: str,
    quiz_enabled: bool,
    mcp_payload: list[dict[str, Any]],
    plugins_payload: list[dict[str, Any]],
) -> str:
    now_iso = utc_now_iso()
    async with get_db(settings.db_path) as conn:
        await conn.execute(
            """
            INSERT INTO user_extensions (
                user_id, system_prompt, default_mode, quiz_enabled,
                mcp_servers_json, plugins_json, updated_at
            ) VALUES (?, ?, ?, ?, ?, ?, ?)
            ON CONFLICT(user_id) DO UPDATE SET
                system_prompt = excluded.system_prompt,
                default_mode = excluded.default_mode,
                quiz_enabled = excluded.quiz_enabled,
                mcp_servers_json = excluded.mcp_servers_json,
                plugins_json = excluded.plugins_json,
                updated_at = excluded.updated_at
            """,
            (
                user_id,
                system_prompt,
                default_mode,
                1 if quiz_enabled else 0,
                json.dumps(mcp_payload),
                json.dumps(plugins_payload),
                now_iso,
            ),
        )
        await conn.commit()
    return now_iso


@router.get("")
async def get_extensions(
    user: AuthenticatedUser = Depends(get_current_user),
    settings: Settings = Depends(get_settings),
) -> dict:
    """Fetch user customizations, MCP server attachments, and plugin registry entries."""
    data = await load_user_extensions(settings, user.user_id, include_secrets=False)
    data["can_edit_global_prompt"] = user.role == "owner"
    data["can_use_stdio_mcp"] = user.role == "owner"
    if user.role != "owner":
        data["system_prompt"] = ""
    return data


@router.get("/catalog")
async def get_plugin_catalog(
    user: AuthenticatedUser = Depends(get_current_user),
    settings: Settings = Depends(get_settings),
) -> dict:
    """Return full plugin catalog metadata, categories, permissions, and live execution stats."""
    data = await load_user_extensions(settings, user.user_id, include_secrets=False)
    plugins = data["plugins"]
    categories = sorted({str(p.get("category") or "other") for p in plugins})
    return {
        "plugins": plugins,
        "categories": categories,
        "mcp_servers": data["mcp_servers"],
        "can_use_stdio_mcp": user.role == "owner",
    }


@router.put("")
async def update_extensions(
    body: ExtensionsBody,
    user: AuthenticatedUser = Depends(get_current_user),
    settings: Settings = Depends(get_settings),
) -> dict:
    """Persist user customizations, validated MCP servers, and plugin states."""
    requested_global = body.system_prompt.strip()
    if requested_global and user.role != "owner":
        await record_audit_log(
            settings,
            user.user_id,
            "extensions.global_prompt.update",
            "denied_non_owner",
            detail=f"len={len(requested_global)}",
        )
        raise HTTPException(
            status_code=status.HTTP_403_FORBIDDEN,
            detail="Global system prompt is internally audited and restricted to server owner.",
        )

    existing = await load_user_extensions(settings, user.user_id, include_secrets=True)
    effective_global = requested_global if user.role == "owner" else existing.get("system_prompt", "")
    if user.role == "owner" and requested_global != existing.get("system_prompt", ""):
        await record_audit_log(
            settings,
            user.user_id,
            "extensions.global_prompt.update",
            "audited",
            detail=f"len={len(effective_global)}",
        )

    mcp_payload = _validate_and_encrypt_mcp_servers(settings, user, body.mcp_servers, existing.get("mcp_servers") or [])
    plugins_raw = [p.model_dump() for p in body.plugins]
    merged_plugins = merge_user_plugins(plugins_raw)
    plugins_payload = [
        {
            "id": p["id"],
            "name": p["name"],
            "enabled": p["enabled"],
            "config": p.get("config") or {},
            **(
                {
                    "description": p.get("description", ""),
                    "author": p.get("author", "Community"),
                    "repository": p.get("repository", ""),
                    "license": p.get("license", "Custom"),
                    "version": p.get("version", "1.0.0"),
                    "category": p.get("category", "productivity"),
                    "required_permissions": p.get("required_permissions", []),
                    "dependencies": p.get("dependencies", []),
                    "resource_requirements": p.get("resource_requirements", "Low"),
                    "supported_modes": p.get("supported_modes", ["chat", "agent"]),
                    "execution_scope": p.get("execution_scope", "mcp"),
                    "requires_confirmation": bool(p.get("requires_confirmation", True)),
                }
                if p["id"] not in BUILTIN_PLUGIN_MAP
                else {}
            ),
        }
        for p in merged_plugins
    ]

    now_iso = await _persist_user_extensions(
        settings,
        user.user_id,
        system_prompt=effective_global,
        default_mode=body.default_mode,
        quiz_enabled=body.quiz_enabled,
        mcp_payload=mcp_payload,
        plugins_payload=plugins_payload,
    )
    invalidate_mcp_cache(user.user_id)
    telemetry = await fetch_plugin_telemetry(settings, user.user_id)

    return {
        "system_prompt": effective_global if user.role == "owner" else "",
        "default_mode": body.default_mode,
        "quiz_enabled": body.quiz_enabled,
        "mcp_servers": [_sanitize_mcp_for_client(m) for m in mcp_payload],
        "plugins": merge_user_plugins(plugins_payload, telemetry),
        "can_edit_global_prompt": user.role == "owner",
        "can_use_stdio_mcp": user.role == "owner",
        "updated_at": now_iso,
    }


@router.post("/plugins/install", status_code=status.HTTP_201_CREATED)
async def install_declarative_plugin(
    body: InstallPluginBody,
    user: AuthenticatedUser = Depends(get_current_user),
    settings: Settings = Depends(get_settings),
) -> dict:
    """Install a declarative plugin manifest (metadata + optional MCP URL; arbitrary code disabled)."""
    if body.repository.strip():
        try:
            validate_external_url(body.repository.strip())
        except ValueError as exc:
            raise HTTPException(status_code=status.HTTP_400_BAD_REQUEST, detail=f"Invalid repository URL: {exc}") from exc

    existing = await load_user_extensions(settings, user.user_id, include_secrets=True)
    mcps = list(existing.get("mcp_servers") or [])
    if body.mcp_url.strip():
        try:
            validate_external_url(body.mcp_url.strip())
        except ValueError as exc:
            raise HTTPException(status_code=status.HTTP_400_BAD_REQUEST, detail=f"Invalid MCP URL: {exc}") from exc
        mcp_id = f"plg_{body.id}"[:64]
        mcps = [m for m in mcps if m.get("id") != mcp_id] + [
            {
                "id": mcp_id,
                "name": body.name.strip(),
                "url": body.mcp_url.strip(),
                "transport": body.mcp_transport,
                "enabled": True,
                "read_only": body.mcp_read_only,
                "auth_header_name": "Authorization",
                "auth_token_enc": "",
                "auth_hint": "",
            }
        ]

    plugins = [p for p in (existing.get("plugins") or []) if p.get("id") != body.id]
    plugins.append(
        {
            "id": body.id,
            "name": body.name.strip(),
            "description": body.description.strip(),
            "author": body.author.strip(),
            "repository": body.repository.strip(),
            "license": body.license.strip(),
            "version": body.version.strip(),
            "category": body.category.strip(),
            "required_permissions": body.required_permissions,
            "dependencies": body.dependencies,
            "resource_requirements": body.resource_requirements.strip(),
            "supported_modes": body.supported_modes,
            "execution_scope": body.execution_scope,
            "requires_confirmation": body.requires_confirmation,
            "enabled": True,
            "config": {},
        }
    )

    await _persist_user_extensions(
        settings,
        user.user_id,
        system_prompt=existing.get("system_prompt") or "",
        default_mode=existing.get("default_mode") or "agent",
        quiz_enabled=bool(existing.get("quiz_enabled", True)),
        mcp_payload=mcps,
        plugins_payload=plugins,
    )
    invalidate_mcp_cache(user.user_id)
    await record_audit_log(settings, user.user_id, "extensions.plugin.install", "success", resource=body.id)
    updated = await load_user_extensions(settings, user.user_id, include_secrets=False)
    return {"ok": True, "plugin_id": body.id, "plugins": updated["plugins"], "mcp_servers": updated["mcp_servers"]}


@router.delete("/plugins/{plugin_id}")
async def uninstall_plugin(
    plugin_id: str,
    user: AuthenticatedUser = Depends(get_current_user),
    settings: Settings = Depends(get_settings),
) -> dict:
    """Remove a user-installed plugin (built-in plugins can be disabled but not deleted)."""
    if plugin_id in BUILTIN_PLUGIN_MAP:
        raise HTTPException(
            status_code=status.HTTP_400_BAD_REQUEST,
            detail="Built-in plugins cannot be uninstalled; disable them instead.",
        )
    existing = await load_user_extensions(settings, user.user_id, include_secrets=True)
    plugins = [p for p in (existing.get("plugins") or []) if p.get("id") != plugin_id]
    mcps = [m for m in (existing.get("mcp_servers") or []) if m.get("id") != f"plg_{plugin_id}"]
    await _persist_user_extensions(
        settings,
        user.user_id,
        system_prompt=existing.get("system_prompt") or "",
        default_mode=existing.get("default_mode") or "agent",
        quiz_enabled=bool(existing.get("quiz_enabled", True)),
        mcp_payload=mcps,
        plugins_payload=plugins,
    )
    invalidate_mcp_cache(user.user_id)
    await record_audit_log(settings, user.user_id, "extensions.plugin.uninstall", "success", resource=plugin_id)
    return {"ok": True, "removed_id": plugin_id}


@router.post("/mcp/{server_id}/discover")
async def discover_mcp_server_tools(
    server_id: str,
    request: Request,
    user: AuthenticatedUser = Depends(get_current_user),
    settings: Settings = Depends(get_settings),
) -> dict:
    """Probe an attached MCP server via `tools/list` and return discovered tool metadata."""
    existing = await load_user_extensions(settings, user.user_id, include_secrets=True)
    target = next((m for m in (existing.get("mcp_servers") or []) if m.get("id") == server_id), None)
    if not target:
        raise HTTPException(status_code=status.HTTP_404_NOT_FOUND, detail="MCP server not found")

    http_client: httpx.AsyncClient = request.app.state.http_client
    t0 = time.monotonic()
    try:
        tools = await discover_mcp_tools(
            settings=settings,
            http_client=http_client,
            user_id=user.user_id,
            user_role=user.role,
            server_entry=target,
            force_refresh=True,
        )
    except PermissionError as exc:
        raise HTTPException(status_code=status.HTTP_403_FORBIDDEN, detail=str(exc)) from exc
    except Exception as exc:
        raise HTTPException(status_code=status.HTTP_502_BAD_GATEWAY, detail=f"MCP discovery failed: {exc}") from exc

    latency_ms = max(1, int((time.monotonic() - t0) * 1000))
    return {
        "ok": True,
        "server_id": server_id,
        "latency_ms": latency_ms,
        "tools_count": len(tools),
        "tools": tools,
    }


@router.get("/tasks-notes")
async def list_user_tasks_notes(
    user: AuthenticatedUser = Depends(get_current_user),
    settings: Settings = Depends(get_settings),
) -> dict:
    """List personal tasks, notes, and events for the authenticated user."""
    async with get_db(settings.db_path) as conn:
        async with conn.execute(
            "SELECT id, kind, title, body, status, due_at, created_at, updated_at FROM user_tasks_notes WHERE user_id = ? ORDER BY status ASC, updated_at DESC LIMIT 100",
            (user.user_id,),
        ) as cur:
            items = [dict(r) for r in await cur.fetchall()]
    return {"items": items}


@router.post("/tasks-notes", status_code=status.HTTP_201_CREATED)
async def create_user_task_note(
    body: TaskNoteCreateBody,
    user: AuthenticatedUser = Depends(get_current_user),
    settings: Settings = Depends(get_settings),
) -> dict:
    """Create a user-scoped task, note, or calendar event."""
    item_id = str(uuid.uuid4())
    now_iso = utc_now_iso()
    async with get_db(settings.db_path) as conn:
        await conn.execute(
            """
            INSERT INTO user_tasks_notes (id, user_id, kind, title, body, status, due_at, created_at, updated_at)
            VALUES (?, ?, ?, ?, ?, 'pending', ?, ?, ?)
            """,
            (item_id, user.user_id, body.kind, body.title.strip(), body.body.strip(), body.due_at.strip(), now_iso, now_iso),
        )
        await conn.commit()
    return {
        "item": {
            "id": item_id,
            "kind": body.kind,
            "title": body.title.strip(),
            "body": body.body.strip(),
            "status": "pending",
            "due_at": body.due_at.strip(),
            "created_at": now_iso,
            "updated_at": now_iso,
        }
    }


@router.delete("/tasks-notes/{item_id}")
async def delete_user_task_note(
    item_id: str,
    user: AuthenticatedUser = Depends(get_current_user),
    settings: Settings = Depends(get_settings),
) -> dict:
    """Delete a user-owned task, note, or event."""
    async with get_db(settings.db_path) as conn:
        cur = await conn.execute(
            "DELETE FROM user_tasks_notes WHERE id = ? AND user_id = ?",
            (item_id, user.user_id),
        )
        await conn.commit()
    if cur.rowcount == 0:
        raise HTTPException(status_code=status.HTTP_404_NOT_FOUND, detail="Item not found")
    return {"ok": True}
