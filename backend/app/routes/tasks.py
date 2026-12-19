"""Agent Task execution, HITL Approval, Workspace Browser, and Artifact Download routes."""

import asyncio
import json
import time
import uuid
from datetime import datetime, timezone
from typing import Any

from fastapi import APIRouter, Depends, HTTPException, Request, Response, status
from fastapi.responses import FileResponse, StreamingResponse
from pydantic import BaseModel, Field

from ..agent import _record_step, _save_task_checkpoint, run_agent_task
from ..config import Settings, get_settings
from ..db import get_db
from ..gateway import (
    UserNimQuotaExceeded,
    cancel_and_wait_turn,
    clear_active_turn,
    quota_exceeded_response,
    register_active_turn,
    release_user_nim_turn,
    reserve_user_nim_turn,
    stream_with_background_completion,
)
from ..mcp_client import collect_user_mcp_tools
from ..policy import TIER_CONFIRM, resolve_approval_request
from ..routes.extensions import load_user_extensions
from ..security import AuthenticatedUser, get_current_user, limiter, utc_now_iso
from ..tools import ToolContext, execute_tool, user_workspace_root

router = APIRouter(tags=["agent"])


class StartTaskBody(BaseModel):
    """Start an autonomous agentic task within a conversation."""

    conversation_id: str
    goal: str = Field(min_length=1, max_length=16000)
    max_steps: int = Field(default=10, ge=1, le=20)
    selected_model: str | None = Field(default=None, max_length=120)
    persona_id: str | None = Field(default=None, max_length=64)
    personality_name: str | None = Field(default=None, max_length=80)
    personality_instructions: str | None = Field(default=None, max_length=4000)
    custom_instructions: str | None = Field(default=None, max_length=4000)
    enable_tools: bool = True
    enable_thinking: bool = True


class ApprovalDecisionBody(BaseModel):
    """Approve or deny a pending Tier-3 tool execution."""

    approval_id: str
    approval_token: str
    approve: bool


def _format_sse(event_name: str, data_obj: Any) -> str:
    return f"event: {event_name}\ndata: {json.dumps(data_obj)}\n\n"


async def _stream_agent_generator(
    settings: Settings,
    request: Request,
    task_id: str,
    user_id: str,
    conv_id: str,
    persona_id: str | None = None,
    personality_name: str | None = None,
    personality_instructions: str | None = None,
    custom_instructions: str | None = None,
    enable_tools: bool = True,
    enable_thinking: bool = True,
) -> StreamingResponse:
    http_client = request.app.state.http_client

    def _build_upstream(cancel_event: asyncio.Event):
        async def _should_abort() -> bool:
            return cancel_event.is_set()

        return run_agent_task(
            settings=settings,
            http_client=http_client,
            task_id=task_id,
            user_id=user_id,
            conversation_id=conv_id,
            is_disconnected_cb=_should_abort,
            persona_id=persona_id,
            personality_name=personality_name,
            personality_instructions=personality_instructions,
            custom_instructions=custom_instructions,
            enable_tools=enable_tools,
            enable_thinking=enable_thinking,
        )

    return stream_with_background_completion(
        request,
        user_id=user_id,
        cancel_keys=[conv_id, task_id],
        upstream_factory=_build_upstream,
        heartbeat_s=settings.sse_heartbeat_interval_s,
        initial_event=("task_started", {"task_id": task_id, "conversation_id": conv_id}),
        on_cleanup=lambda: release_user_nim_turn(user_id),
        error_event_code="AGENT_STREAM_ERROR",
    )


@router.post("/api/tasks/{task_id}/cancel")
async def cancel_agent_task(
    task_id: str,
    user: AuthenticatedUser = Depends(get_current_user),
    settings: Settings = Depends(get_settings),
) -> dict:
    """Explicitly cancel a running background agent task owned by the caller."""
    async with get_db(settings.db_path) as conn:
        async with conn.execute("SELECT id, conversation_id FROM tasks WHERE id = ? AND user_id = ?", (task_id, user.user_id)) as cur:
            row = await cur.fetchone()
    if not row:
        raise HTTPException(status_code=status.HTTP_404_NOT_FOUND, detail="Task not found")
    cancelled = await cancel_and_wait_turn(user.user_id, task_id)
    if not cancelled:
        cancelled = await cancel_and_wait_turn(user.user_id, row["conversation_id"])
    return {"ok": True, "cancelled": cancelled}


@router.post("/api/tasks/stream")
@limiter.limit("20/minute")
async def start_task_stream(
    body: StartTaskBody,
    request: Request,
    user: AuthenticatedUser = Depends(get_current_user),
    settings: Settings = Depends(get_settings),
) -> Response:
    """Create a durable agent task, persist user goal message, and stream execution via SSE."""
    try:
        reserve_user_nim_turn(user.user_id, settings)
    except UserNimQuotaExceeded as exc:
        return quota_exceeded_response(exc)

    pre_cancel_event = asyncio.Event()
    current_task = asyncio.current_task()
    if current_task is not None:
        register_active_turn(user.user_id, [body.conversation_id], pre_cancel_event, current_task)
    handoff_to_stream = False
    try:
        async with get_db(settings.db_path) as conn:
            async with conn.execute(
                "SELECT * FROM conversations WHERE id = ? AND user_id = ?",
                (body.conversation_id, user.user_id),
            ) as cur:
                conv = await cur.fetchone()
            if not conv:
                raise HTTPException(status_code=status.HTTP_404_NOT_FOUND, detail="Conversation not found")

            task_id = str(uuid.uuid4())
            user_msg_id = str(uuid.uuid4())
            now_iso = utc_now_iso()
            pinned = body.selected_model if (body.selected_model and body.selected_model != "auto") else None

            await conn.execute(
                """
                INSERT INTO messages (id, conversation_id, role, content_text, status, created_at, updated_at)
                VALUES (?, ?, 'user', ?, 'completed', ?, ?)
                """,
                (user_msg_id, body.conversation_id, body.goal.strip(), now_iso, now_iso),
            )
            new_title = conv["title"]
            if conv["title"] == "New Conversation":
                new_title = body.goal.strip().splitlines()[0][:64]
            await conn.execute(
                "UPDATE conversations SET title = ?, updated_at = ? WHERE id = ?",
                (new_title, now_iso, body.conversation_id),
            )
            await conn.execute(
                """
                INSERT INTO tasks (
                    id, conversation_id, user_id, goal_text, pinned_model_id, status,
                    step_count, max_steps, created_at, updated_at
                ) VALUES (?, ?, ?, ?, ?, 'running', 0, ?, ?, ?)
                """,
                (task_id, body.conversation_id, user.user_id, body.goal.strip(), pinned, body.max_steps, now_iso, now_iso),
            )
            await conn.commit()

        if pre_cancel_event.is_set():
            raise HTTPException(status_code=status.HTTP_409_CONFLICT, detail="Task cancelled by user")

        resp = await _stream_agent_generator(
            settings,
            request,
            task_id,
            user.user_id,
            body.conversation_id,
            persona_id=body.persona_id,
            personality_name=body.personality_name,
            personality_instructions=body.personality_instructions,
            custom_instructions=body.custom_instructions,
            enable_tools=body.enable_tools,
            enable_thinking=body.enable_thinking,
        )
        handoff_to_stream = True
        return resp
    finally:
        if not handoff_to_stream:
            clear_active_turn(user.user_id, [body.conversation_id], pre_cancel_event)
            release_user_nim_turn(user.user_id)


@router.post("/api/tasks/{task_id}/approve")
@limiter.limit("20/minute")
async def approve_and_resume_task(
    task_id: str,
    body: ApprovalDecisionBody,
    request: Request,
    user: AuthenticatedUser = Depends(get_current_user),
    settings: Settings = Depends(get_settings),
) -> Response:
    """Verify HMAC HITL approval decision, execute/deny pending tool, and resume task SSE stream."""
    try:
        reserve_user_nim_turn(user.user_id, settings, check_cooldown=False)
    except UserNimQuotaExceeded as exc:
        return quota_exceeded_response(exc)

    try:
        resolved = await resolve_approval_request(
            settings=settings,
            approval_id=body.approval_id,
            user_id=user.user_id,
            approval_token=body.approval_token,
            approve=body.approve,
        )
    except PermissionError as exc:
        release_user_nim_turn(user.user_id)
        raise HTTPException(status_code=status.HTTP_403_FORBIDDEN, detail=str(exc)) from exc
    except ValueError as exc:
        release_user_nim_turn(user.user_id)
        raise HTTPException(status_code=status.HTTP_400_BAD_REQUEST, detail=str(exc)) from exc

    async with get_db(settings.db_path) as conn:
        async with conn.execute("SELECT * FROM tasks WHERE id = ? AND user_id = ?", (task_id, user.user_id)) as cur:
            task_row = await cur.fetchone()
    if not task_row:
        release_user_nim_turn(user.user_id)
        raise HTTPException(status_code=status.HTTP_404_NOT_FOUND, detail="Task not found")

    agent_messages: list[dict[str, Any]] = json.loads(task_row["messages_snapshot_json"] or "[]")
    step_no = int(task_row["step_count"]) + 1
    args = json.loads(resolved["args_json"])

    if resolved["decision"] == "approved":
        user_ext = await load_user_extensions(settings, user.user_id, include_secrets=True)
        _, mcp_targets = await collect_user_mcp_tools(
            settings=settings,
            http_client=request.app.state.http_client,
            user_id=user.user_id,
            user_role=user.role,
            mcp_servers=user_ext.get("mcp_servers"),
            mode="agent",
        )
        ctx = ToolContext(
            settings=settings,
            http_client=request.app.state.http_client,
            user_id=user.user_id,
            conversation_id=task_row["conversation_id"],
            task_id=task_id,
            user_role=user.role,
            mcp_targets=mcp_targets,
        )
        try:
            out_text, _ = await execute_tool(ctx, resolved["tool_name"], args)
            tool_status = "completed"
        except Exception as exc:
            out_text = f"Approved tool execution error: {exc}"
            tool_status = "error"
    else:
        out_text = "User explicitly DENIED execution of this tool. Do not attempt it again; proceed safely or explain."
        tool_status = "denied"

    await _record_step(
        settings,
        task_id,
        step_no,
        "observe",
        resolved["tool_name"],
        args,
        out_text,
        TIER_CONFIRM,
        status=tool_status,
    )
    agent_messages.append({"role": "tool", "tool_call_id": resolved["tool_call_id"], "content": out_text[:8000]})
    await _save_task_checkpoint(settings, task_id, "running", step_no, agent_messages)

    return await _stream_agent_generator(settings, request, task_id, user.user_id, task_row["conversation_id"])


@router.get("/api/tasks/{task_id}")
async def get_task_detail(
    task_id: str,
    user: AuthenticatedUser = Depends(get_current_user),
    settings: Settings = Depends(get_settings),
) -> dict:
    """Inspect a task, its recorded steps, and any pending approvals."""
    async with get_db(settings.db_path) as conn:
        async with conn.execute("SELECT * FROM tasks WHERE id = ? AND user_id = ?", (task_id, user.user_id)) as cur:
            task_row = await cur.fetchone()
        if not task_row:
            raise HTTPException(status_code=status.HTTP_404_NOT_FOUND, detail="Task not found")

        async with conn.execute("SELECT * FROM task_steps WHERE task_id = ? ORDER BY step_no ASC", (task_id,)) as cur:
            steps = [dict(r) for r in await cur.fetchall()]
        async with conn.execute("SELECT * FROM artifacts WHERE task_id = ? ORDER BY created_at ASC", (task_id,)) as cur:
            arts = [dict(r) for r in await cur.fetchall()]
    return {"task": dict(task_row), "steps": steps, "artifacts": arts}


@router.get("/api/artifacts")
async def list_artifacts(
    user: AuthenticatedUser = Depends(get_current_user),
    settings: Settings = Depends(get_settings),
) -> dict:
    """List non-expired downloadable artifacts generated inside the user's workspace."""
    now_ts = int(time.time())
    async with get_db(settings.db_path) as conn:
        async with conn.execute(
            """
            SELECT * FROM artifacts
            WHERE user_id = ? AND (expires_at IS NULL OR expires_at > ?)
            ORDER BY created_at DESC LIMIT 50
            """,
            (user.user_id, now_ts),
        ) as cur:
            rows = []
            for r in await cur.fetchall():
                item = dict(r)
                item["download_url"] = f"/api/artifacts/{r['id']}/download"
                if item.get("expires_at"):
                    item["expires_at_iso"] = datetime.fromtimestamp(int(item["expires_at"]), tz=timezone.utc).isoformat()
                rows.append(item)
    return {"artifacts": rows, "file_ttl_hours": settings.file_ttl_hours}


@router.get("/api/artifacts/{artifact_id}/download")
async def download_artifact(
    artifact_id: str,
    user: AuthenticatedUser = Depends(get_current_user),
    settings: Settings = Depends(get_settings),
) -> FileResponse:
    """Download a generated artifact securely within the user's workspace boundary."""
    async with get_db(settings.db_path) as conn:
        async with conn.execute(
            "SELECT * FROM artifacts WHERE id = ? AND user_id = ?",
            (artifact_id, user.user_id),
        ) as cur:
            row = await cur.fetchone()
    if not row:
        raise HTTPException(status_code=status.HTTP_404_NOT_FOUND, detail="Artifact not found")
    if row["expires_at"] is not None and int(row["expires_at"]) <= int(time.time()):
        raise HTTPException(status_code=status.HTTP_410_GONE, detail="Artifact expired and was purged")

    root = user_workspace_root(settings, user.user_id)
    file_path = (root / row["rel_path"]).resolve()
    if not file_path.is_relative_to(root) or not file_path.is_file():
        raise HTTPException(status_code=status.HTTP_404_NOT_FOUND, detail="Artifact missing on disk")

    return FileResponse(
        path=file_path,
        media_type=row["mime_type"],
        filename=row["filename"],
        headers={"X-Content-Type-Options": "nosniff"},
    )
