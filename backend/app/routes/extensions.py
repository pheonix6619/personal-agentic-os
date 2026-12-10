"""User Customizations, MCP Server Manifests, and Plugin Toggles."""

import json
from typing import Any, Literal

from fastapi import APIRouter, Depends, HTTPException, status
from pydantic import BaseModel, Field

from ..config import Settings, get_settings
from ..db import get_db
from ..security import AuthenticatedUser, get_current_user, record_audit_log, utc_now_iso

router = APIRouter(prefix="/api/extensions", tags=["extensions"])

DEFAULT_PLUGINS: list[dict[str, Any]] = [
    {"id": "web_search", "name": "Web Search (DDGS)", "enabled": True},
    {"id": "python_sandbox", "name": "Python Sandbox (Bubblewrap)", "enabled": True},
    {"id": "workspace_git", "name": "Workspace Git", "enabled": True},
    {"id": "doc_builders", "name": "Document Builders (PDF, XLSX, DOCX)", "enabled": True},
]


class McpServerEntry(BaseModel):
    """External or local MCP server attachment entry."""

    id: str = Field(min_length=1, max_length=64)
    name: str = Field(min_length=1, max_length=100)
    url: str = Field(min_length=1, max_length=500)
    transport: Literal["http", "sse", "stdio"] = "http"
    enabled: bool = True


class PluginToggleEntry(BaseModel):
    """Built-in or future extension plugin toggle."""

    id: str = Field(min_length=1, max_length=64)
    name: str = Field(min_length=1, max_length=120)
    enabled: bool = True


class ExtensionsBody(BaseModel):
    """Update user customizations, MCP servers, and plugins."""

    system_prompt: str = Field(default="", max_length=4000)
    default_mode: Literal["chat", "agent"] = "agent"
    quiz_enabled: bool = True
    mcp_servers: list[McpServerEntry] = Field(default_factory=list, max_length=25)
    plugins: list[PluginToggleEntry] = Field(default_factory=list, max_length=50)


async def load_user_extensions(settings: Settings, user_id: str) -> dict[str, Any]:
    """Load persisted extensions for a user, returning clean defaults if none exist."""
    async with get_db(settings.db_path) as conn:
        async with conn.execute("SELECT * FROM user_extensions WHERE user_id = ?", (user_id,)) as cur:
            row = await cur.fetchone()

    if not row:
        return {
            "system_prompt": "",
            "default_mode": "agent",
            "quiz_enabled": True,
            "mcp_servers": [],
            "plugins": [dict(p) for p in DEFAULT_PLUGINS],
            "updated_at": None,
        }

    try:
        mcps = json.loads(row["mcp_servers_json"] or "[]")
    except json.JSONDecodeError:
        mcps = []
    try:
        plugins = json.loads(row["plugins_json"] or "[]")
    except json.JSONDecodeError:
        plugins = [dict(p) for p in DEFAULT_PLUGINS]

    return {
        "system_prompt": row["system_prompt"] or "",
        "default_mode": row["default_mode"] or "agent",
        "quiz_enabled": bool(row["quiz_enabled"]),
        "mcp_servers": mcps,
        "plugins": plugins if plugins else [dict(p) for p in DEFAULT_PLUGINS],
        "updated_at": row["updated_at"],
    }


@router.get("")
async def get_extensions(
    user: AuthenticatedUser = Depends(get_current_user),
    settings: Settings = Depends(get_settings),
) -> dict:
    """Fetch user customizations, MCP server attachments, and plugin toggles (with audit flag)."""
    data = await load_user_extensions(settings, user.user_id)
    data["can_edit_global_prompt"] = user.role == "owner"
    if user.role != "owner":
        # Non-owners cannot view or alter internal audited global prompt overrides.
        data["system_prompt"] = ""
    return data


@router.put("")
async def update_extensions(
    body: ExtensionsBody,
    user: AuthenticatedUser = Depends(get_current_user),
    settings: Settings = Depends(get_settings),
) -> dict:
    """Persist user customizations, MCP server attachments, and plugin toggles (auditing global prompt edits)."""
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

    existing = await load_user_extensions(settings, user.user_id)
    effective_global = requested_global if user.role == "owner" else existing.get("system_prompt", "")
    if user.role == "owner" and requested_global != existing.get("system_prompt", ""):
        await record_audit_log(
            settings,
            user.user_id,
            "extensions.global_prompt.update",
            "audited",
            detail=f"len={len(effective_global)}",
        )

    now_iso = utc_now_iso()
    plugins_payload = [p.model_dump() for p in body.plugins] or [dict(p) for p in DEFAULT_PLUGINS]
    mcp_payload = [m.model_dump() for m in body.mcp_servers]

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
                user.user_id,
                effective_global,
                body.default_mode,
                1 if body.quiz_enabled else 0,
                json.dumps(mcp_payload),
                json.dumps(plugins_payload),
                now_iso,
            ),
        )
        await conn.commit()

    return {
        "system_prompt": effective_global if user.role == "owner" else "",
        "default_mode": body.default_mode,
        "quiz_enabled": body.quiz_enabled,
        "mcp_servers": mcp_payload,
        "plugins": plugins_payload,
        "can_edit_global_prompt": user.role == "owner",
        "updated_at": now_iso,
    }
