"""4-Tier Tool Permission Policy Engine and Single-Use HMAC HITL Approvals."""

import hashlib
import hmac
import re
import secrets
import time
import uuid
from dataclasses import dataclass
from typing import Any

from .config import Settings
from .db import get_db
from .security import record_audit_log, utc_now_iso

TIER_ALLOWED = 1
TIER_SANDBOX = 2
TIER_CONFIRM = 3
TIER_BLOCKED = 4

TOOL_DEFAULT_TIERS: dict[str, int] = {
    "workspace_list": TIER_ALLOWED,
    "workspace_read": TIER_ALLOWED,
    "workspace_search": TIER_ALLOWED,
    "workspace_write": TIER_ALLOWED,
    "workspace_edit": TIER_ALLOWED,
    "workspace_git": TIER_ALLOWED,
    "memory_search": TIER_ALLOWED,
    "memory_save": TIER_ALLOWED,
    "document_search": TIER_ALLOWED,
    "web_search": TIER_ALLOWED,
    "web_fetch": TIER_ALLOWED,
    "web_fetch_batch": TIER_ALLOWED,
    "github_analyze": TIER_ALLOWED,
    "generate_pdf": TIER_ALLOWED,
    "generate_xlsx": TIER_ALLOWED,
    "generate_docx": TIER_ALLOWED,
    "render_html_visual": TIER_ALLOWED,
    "build_algorithm_trace": TIER_SANDBOX,
    "render_drawsvg_video": TIER_SANDBOX,
    "run_python": TIER_SANDBOX,
    "context7_resolve_docs": TIER_ALLOWED,
    "tasks_notes_manage": TIER_ALLOWED,
    "workspace_data_inspect": TIER_ALLOWED,
    "workspace_delete": TIER_CONFIRM,
    "run_shell": TIER_CONFIRM,
}

_BLOCKED_PATTERNS = [
    re.compile(r"\b(sudo|su|doas|systemctl|service|apt|apt-get|dpkg|iptables|nft|ufw|reboot|shutdown|poweroff|mkfs|fdisk|parted)\b", re.I),
    re.compile(r"rm\s+-[a-zA-Z]*r[a-zA-Z]*f[a-zA-Z]*\s+(/|~|\$HOME|\*)", re.I),
    re.compile(r"/opt/agentic-os/\.env|/etc/shadow|/etc/passwd|169\.254\.169\.254", re.I),
    re.compile(r":\(\)\s*\{\s*:\|:\s*&\s*\}\s*;:", re.I),
]


@dataclass(slots=True)
class PolicyDecision:
    """Result of evaluating a tool call against the 4-tier policy."""

    tier: int
    allowed_now: bool
    requires_approval: bool
    blocked: bool
    reason: str


def evaluate_tool_policy(
    tool_name: str,
    args: dict[str, Any],
    *,
    mcp_read_only: bool | None = None,
) -> PolicyDecision:
    """Evaluate a proposed tool call and return its enforcement policy."""
    if tool_name.startswith("mcp__"):
        if mcp_read_only is None:
            return PolicyDecision(TIER_BLOCKED, False, False, True, f"Unknown MCP tool '{tool_name}' is blocked.")
        tier = TIER_ALLOWED if mcp_read_only else TIER_CONFIRM
    else:
        tier = TOOL_DEFAULT_TIERS.get(tool_name)
    if tier is None:
        return PolicyDecision(TIER_BLOCKED, False, False, True, f"Unknown tool '{tool_name}' is blocked.")

    serialized = repr(args)
    for pat in _BLOCKED_PATTERNS:
        if pat.search(serialized):
            return PolicyDecision(
                TIER_BLOCKED,
                False,
                False,
                True,
                "Blocked dangerous administrative, destructive, or credential-access pattern.",
            )

    if tier in (TIER_ALLOWED, TIER_SANDBOX):
        return PolicyDecision(tier, True, False, False, "Permitted by policy")

    if tier == TIER_CONFIRM:
        return PolicyDecision(
            tier,
            False,
            True,
            False,
            f"Tool '{tool_name}' requires explicit user confirmation before execution.",
        )

    return PolicyDecision(TIER_BLOCKED, False, False, True, "Blocked by default policy")


def _compute_hmac(secret_key: str, approval_id: str, task_id: str, tool_name: str, args_json: str, nonce: str) -> str:
    msg = f"{approval_id}|{task_id}|{tool_name}|{args_json}|{nonce}".encode("utf-8")
    return hmac.new(secret_key.encode("utf-8"), msg, hashlib.sha256).hexdigest()


async def create_approval_request(
    settings: Settings,
    task_id: str,
    user_id: str,
    tool_call_id: str,
    tool_name: str,
    args_json: str,
    summary: str,
    ttl_seconds: int = 900,
) -> dict[str, Any]:
    """Persist a pending Tier-3 HITL approval request with a single-use HMAC token."""
    approval_id = str(uuid.uuid4())
    nonce = secrets.token_urlsafe(24)
    digest = _compute_hmac(settings.secret_key, approval_id, task_id, tool_name, args_json, nonce)
    expires_at = int(time.time()) + ttl_seconds
    now_iso = utc_now_iso()

    async with get_db(settings.db_path) as conn:
        await conn.execute(
            """
            INSERT INTO approval_requests (
                id, task_id, user_id, tool_call_id, tool_name, args_json,
                summary, hmac_token_hash, decision, expires_at, created_at
            ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, 'pending', ?, ?)
            """,
            (approval_id, task_id, user_id, tool_call_id, tool_name, args_json, summary, digest, expires_at, now_iso),
        )
        await conn.commit()

    await record_audit_log(settings, user_id, "policy.approval_requested", "pending", tool_name, summary[:200])
    return {
        "approval_id": approval_id,
        "task_id": task_id,
        "tool_name": tool_name,
        "summary": summary,
        "approval_token": nonce,
        "expires_at": expires_at,
    }


async def resolve_approval_request(
    settings: Settings,
    approval_id: str,
    user_id: str,
    approval_token: str,
    approve: bool,
) -> dict[str, Any]:
    """Verify single-use HMAC token and record user approval or denial."""
    now_ts = int(time.time())
    async with get_db(settings.db_path) as conn:
        async with conn.execute(
            "SELECT * FROM approval_requests WHERE id = ? AND user_id = ?",
            (approval_id, user_id),
        ) as cur:
            row = await cur.fetchone()
        if not row:
            raise ValueError("Approval request not found")
        if row["decision"] != "pending":
            raise ValueError(f"Approval request already finalized ({row['decision']})")
        if int(row["expires_at"]) < now_ts:
            await conn.execute("UPDATE approval_requests SET decision = 'expired' WHERE id = ?", (approval_id,))
            await conn.commit()
            raise ValueError("Approval request expired")

        expected = _compute_hmac(
            settings.secret_key,
            row["id"],
            row["task_id"],
            row["tool_name"],
            row["args_json"],
            approval_token,
        )
        if not hmac.compare_digest(expected, row["hmac_token_hash"]):
            await record_audit_log(settings, user_id, "policy.approval_verify", "denied_bad_hmac", approval_id)
            raise PermissionError("Invalid approval HMAC token")

        decision = "approved" if approve else "denied"
        await conn.execute(
            "UPDATE approval_requests SET decision = ?, decided_at = ? WHERE id = ?",
            (decision, utc_now_iso(), approval_id),
        )
        await conn.commit()

    await record_audit_log(settings, user_id, "policy.approval_resolved", decision, row["tool_name"], approval_id)
    return dict(row) | {"decision": decision}
