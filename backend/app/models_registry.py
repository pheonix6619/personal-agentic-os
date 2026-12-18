"""Model Capability Registry, Circuit Breaker State, and RPM-Safe Latency Ranking."""

import json
import time
import uuid
from dataclasses import dataclass
from datetime import datetime, timezone
from pathlib import Path
from typing import Any

import httpx

from .config import Settings
from .db import get_db

# Verified live Free Endpoint models from build.nvidia.com (2026-12-11 live probe).
# Dead/EOL 410/404 slugs and deprecating models (<7d) are excluded to save probe time and RPM.
DEFAULT_MODELS: list[dict[str, Any]] = [
    {
        "model_id": "nvidia/nemotron-3.5-bolt-e4b",
        "provider_id": "nvidia_nim",
        "display_name": "Nemotron 3.5 Bolt E4B (Fast Text)",
        "supports_vision": 0,
        "supports_tool_calling": 1,
        "supports_structured_json": 1,
        "supports_streaming": 1,
        "context_window_tokens": 131072,
        "max_images_per_prompt": 0,
        "max_inline_image_kb": 0,
        "tier_priority": 50,
        "status": "unverified",
    },
    {
        "model_id": "poolside/laguna-xs-2.1",
        "provider_id": "nvidia_nim",
        "display_name": "Laguna XS 2.1 (Fast Agentic Coding)",
        "supports_vision": 0,
        "supports_tool_calling": 1,
        "supports_structured_json": 1,
        "supports_streaming": 1,
        "context_window_tokens": 131072,
        "max_images_per_prompt": 0,
        "max_inline_image_kb": 0,
        "tier_priority": 4,
        "status": "active",
    },
    {
        "model_id": "nvidia/nemotron-3.5-lightning-30b-a3b",
        "provider_id": "nvidia_nim",
        "display_name": "Nemotron 3.5 Lightning 30B (Fast Text)",
        "supports_vision": 0,
        "supports_tool_calling": 1,
        "supports_structured_json": 1,
        "supports_streaming": 1,
        "context_window_tokens": 131072,
        "max_images_per_prompt": 0,
        "max_inline_image_kb": 0,
        "tier_priority": 6,
        "status": "active",
    },
    {
        "model_id": "nvidia/ising-calibration-1.5-31b",
        "provider_id": "nvidia_nim",
        "display_name": "Ising Calibration 31B (Chat Only)",
        "supports_vision": 0,
        "supports_tool_calling": 0,
        "supports_structured_json": 1,
        "supports_streaming": 1,
        "context_window_tokens": 131072,
        "max_images_per_prompt": 0,
        "max_inline_image_kb": 0,
        "tier_priority": 14,
        "status": "active",
    },
    {
        "model_id": "nvidia/riva-translate-4b-instruct-v2",
        "provider_id": "nvidia_nim",
        "display_name": "Riva Translate 4B Instruct (Chat & Translate)",
        "supports_vision": 0,
        "supports_tool_calling": 0,
        "supports_structured_json": 0,
        "supports_streaming": 1,
        "context_window_tokens": 32768,
        "max_images_per_prompt": 0,
        "max_inline_image_kb": 0,
        "tier_priority": 24,
        "status": "active",
    },
    {
        "model_id": "z-ai/glm-5.3-flash",
        "provider_id": "nvidia_nim",
        "display_name": "GLM 5.3 Flash (Fast Chat)",
        "supports_vision": 0,
        "supports_tool_calling": 1,
        "supports_structured_json": 1,
        "supports_streaming": 1,
        "context_window_tokens": 131072,
        "max_images_per_prompt": 0,
        "max_inline_image_kb": 0,
        "tier_priority": 26,
        "status": "unverified",
    },
    {
        "model_id": "mistralai/mistral-large-4-1t-a52b",
        "provider_id": "nvidia_nim",
        "display_name": "Mistral Large 4 1T (Multimodal)",
        "supports_vision": 1,
        "supports_tool_calling": 1,
        "supports_structured_json": 1,
        "supports_streaming": 1,
        "context_window_tokens": 262144,
        "max_images_per_prompt": 5,
        "max_inline_image_kb": 175,
        "tier_priority": 29,
        "status": "unverified",
    },
    {
        "model_id": "minimaxai/minimax-m3.1-flash",
        "provider_id": "nvidia_nim",
        "display_name": "MiniMax M3.1 Flash (Fast Multimodal)",
        "supports_vision": 1,
        "supports_tool_calling": 1,
        "supports_structured_json": 1,
        "supports_streaming": 1,
        "context_window_tokens": 131072,
        "max_images_per_prompt": 5,
        "max_inline_image_kb": 175,
        "tier_priority": 12,
        "status": "unverified",
    },
    {
        "model_id": "thinkingmachines/inkling-2-small",
        "provider_id": "nvidia_nim",
        "display_name": "Inkling 2 Small (Multimodal)",
        "supports_vision": 1,
        "supports_tool_calling": 1,
        "supports_structured_json": 1,
        "supports_streaming": 1,
        "context_window_tokens": 131072,
        "max_images_per_prompt": 5,
        "max_inline_image_kb": 175,
        "tier_priority": 15,
        "status": "active",
    },
    {
        "model_id": "nvidia/nemotron-3-nano-omni-30b-a3b-reasoning",
        "provider_id": "nvidia_nim",
        "display_name": "Nemotron 3 Nano Omni 30B (Multimodal)",
        "supports_vision": 1,
        "supports_tool_calling": 1,
        "supports_structured_json": 1,
        "supports_streaming": 1,
        "context_window_tokens": 131072,
        "max_images_per_prompt": 5,
        "max_inline_image_kb": 175,
        "tier_priority": 18,
        "status": "active",
    },
    {
        "model_id": "nvidia/nemotron-3.5-super-vl-120b-a12b",
        "provider_id": "nvidia_nim",
        "display_name": "Nemotron 3.5 Super VL 120B (Flagship Vision)",
        "supports_vision": 1,
        "supports_tool_calling": 1,
        "supports_structured_json": 1,
        "supports_streaming": 1,
        "context_window_tokens": 262144,
        "max_images_per_prompt": 8,
        "max_inline_image_kb": 175,
        "tier_priority": 20,
        "status": "active",
    },
    {
        "model_id": "nvidia/nemotron-3-ultra-550b-a55b",
        "provider_id": "nvidia_nim",
        "display_name": "Nemotron 3 Ultra 550B (Deep Text Reasoning)",
        "supports_vision": 0,
        "supports_tool_calling": 1,
        "supports_structured_json": 1,
        "supports_streaming": 1,
        "context_window_tokens": 262144,
        "max_images_per_prompt": 0,
        "max_inline_image_kb": 0,
        "tier_priority": 22,
        "status": "active",
    },
    {
        "model_id": "stepfun-ai/step-5-preview",
        "provider_id": "nvidia_nim",
        "display_name": "Step 5 Preview (Multimodal 1M)",
        "supports_vision": 1,
        "supports_tool_calling": 1,
        "supports_structured_json": 1,
        "supports_streaming": 1,
        "context_window_tokens": 262144,
        "max_images_per_prompt": 5,
        "max_inline_image_kb": 175,
        "tier_priority": 25,
        "status": "unverified",
    },
    {
        "model_id": "moonshotai/kimi-k3.1-pro",
        "provider_id": "nvidia_nim",
        "display_name": "Kimi K3.1 Pro (Agentic & Vision 1M)",
        "supports_vision": 1,
        "supports_tool_calling": 1,
        "supports_structured_json": 1,
        "supports_streaming": 1,
        "context_window_tokens": 262144,
        "max_images_per_prompt": 6,
        "max_inline_image_kb": 175,
        "tier_priority": 28,
        "status": "unverified",
    },
    {
        "model_id": "thinkingmachines/inkling-2-mini",
        "provider_id": "nvidia_nim",
        "display_name": "Inkling 2 Mini (Multimodal)",
        "supports_vision": 1,
        "supports_tool_calling": 1,
        "supports_structured_json": 1,
        "supports_streaming": 1,
        "context_window_tokens": 131072,
        "max_images_per_prompt": 5,
        "max_inline_image_kb": 175,
        "tier_priority": 10,
        "status": "active",
    },
]


@dataclass(slots=True)
class ModelEntry:
    """In-memory view of a registered model row."""

    model_id: str
    provider_id: str
    display_name: str
    supports_vision: bool
    supports_tool_calling: bool
    supports_structured_json: bool
    context_window_tokens: int
    max_images_per_prompt: int
    max_inline_image_kb: int
    tier_priority: int
    status: str
    circuit_state: str
    consecutive_failures: int
    cooldown_until: int
    ewma_ttft_ms: float | None
    ewma_total_ms: float | None
    last_probe_at: int
    last_success_at: int
    last_http_status: int | None
    last_error_code: str | None


def _row_to_entry(row: Any) -> ModelEntry:
    return ModelEntry(
        model_id=row["model_id"],
        provider_id=row["provider_id"],
        display_name=row["display_name"],
        supports_vision=bool(row["supports_vision"]),
        supports_tool_calling=bool(row["supports_tool_calling"]),
        supports_structured_json=bool(row["supports_structured_json"]),
        context_window_tokens=int(row["context_window_tokens"]),
        max_images_per_prompt=int(row["max_images_per_prompt"]),
        max_inline_image_kb=int(row["max_inline_image_kb"]),
        tier_priority=int(row["tier_priority"]),
        status=row["status"],
        circuit_state=row["circuit_state"],
        consecutive_failures=int(row["consecutive_failures"]),
        cooldown_until=int(row["cooldown_until"]),
        ewma_ttft_ms=float(row["ewma_ttft_ms"]) if row["ewma_ttft_ms"] is not None else None,
        ewma_total_ms=float(row["ewma_total_ms"]) if row["ewma_total_ms"] is not None else None,
        last_probe_at=int(row["last_probe_at"]),
        last_success_at=int(row["last_success_at"]),
        last_http_status=int(row["last_http_status"]) if row["last_http_status"] is not None else None,
        last_error_code=row["last_error_code"],
    )


async def seed_default_models(settings: Settings) -> None:
    """Sync active free models into model_registry and prune stale/retired slugs."""
    active_ids = [m["model_id"] for m in DEFAULT_MODELS]
    placeholders = ",".join("?" for _ in active_ids)
    async with get_db(settings.db_path) as conn:
        await conn.execute(
            f"DELETE FROM model_registry WHERE model_id NOT IN ({placeholders})",
            tuple(active_ids),
        )
        for m in DEFAULT_MODELS:
            await conn.execute(
                """
                INSERT INTO model_registry (
                    model_id, provider_id, display_name, supports_vision,
                    supports_tool_calling, supports_structured_json, supports_streaming,
                    context_window_tokens, max_images_per_prompt, max_inline_image_kb,
                    tier_priority, status
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                ON CONFLICT(model_id) DO UPDATE SET
                    display_name = excluded.display_name,
                    supports_vision = excluded.supports_vision,
                    supports_tool_calling = excluded.supports_tool_calling,
                    supports_structured_json = excluded.supports_structured_json,
                    context_window_tokens = excluded.context_window_tokens,
                    max_images_per_prompt = excluded.max_images_per_prompt,
                    max_inline_image_kb = excluded.max_inline_image_kb,
                    tier_priority = excluded.tier_priority,
                    status = excluded.status
                """,
                (
                    m["model_id"],
                    m["provider_id"],
                    m["display_name"],
                    m["supports_vision"],
                    m["supports_tool_calling"],
                    m["supports_structured_json"],
                    m["supports_streaming"],
                    m["context_window_tokens"],
                    m["max_images_per_prompt"],
                    m["max_inline_image_kb"],
                    m["tier_priority"],
                    m["status"],
                ),
            )
        await conn.commit()


async def list_ranked_models(
    settings: Settings,
    include_disabled: bool = False,
    user_id: str | None = None,
) -> list[ModelEntry]:
    """
    Return models sorted with the fastest / lowest-latency healthy model at the top.
    When `user_id` is supplied, circuit breakers, failures, and probe latencies are isolated per user.
    """
    now_ts = int(time.time())
    async with get_db(settings.db_path) as conn:
        if user_id:
            status_clause = "" if include_disabled else "WHERE COALESCE(um.status, m.status) IN ('active', 'unverified')"
            async with conn.execute(
                f"""
                SELECT
                    m.model_id, m.provider_id, m.display_name, m.supports_vision,
                    m.supports_tool_calling, m.supports_structured_json, m.supports_streaming,
                    m.context_window_tokens, m.max_images_per_prompt, m.max_inline_image_kb,
                    m.tier_priority,
                    COALESCE(um.status, m.status) AS status,
                    COALESCE(um.circuit_state, 'CLOSED') AS circuit_state,
                    COALESCE(um.consecutive_failures, 0) AS consecutive_failures,
                    COALESCE(um.cooldown_until, 0) AS cooldown_until,
                    COALESCE(um.ewma_ttft_ms, m.ewma_ttft_ms) AS ewma_ttft_ms,
                    COALESCE(um.ewma_total_ms, m.ewma_total_ms) AS ewma_total_ms,
                    COALESCE(um.last_probe_at, 0) AS last_probe_at,
                    COALESCE(um.last_success_at, 0) AS last_success_at,
                    um.last_http_status AS last_http_status,
                    um.last_error_code AS last_error_code
                FROM model_registry m
                LEFT JOIN user_model_metrics um
                    ON um.model_id = m.model_id AND um.user_id = ?
                {status_clause}
                ORDER BY
                    CASE WHEN COALESCE(um.status, m.status) = 'active' THEN 0 ELSE 1 END ASC,
                    CASE
                        WHEN COALESCE(um.circuit_state, 'CLOSED') = 'CLOSED' THEN 0
                        WHEN COALESCE(um.circuit_state, 'CLOSED') = 'HALF_OPEN' THEN 1
                        WHEN COALESCE(um.circuit_state, 'CLOSED') = 'OPEN' AND COALESCE(um.cooldown_until, 0) <= ? THEN 1
                        ELSE 2
                    END ASC,
                    COALESCE(um.ewma_ttft_ms, m.ewma_ttft_ms, 999999.0) ASC,
                    m.tier_priority ASC
                """,
                (user_id, now_ts),
            ) as cur:
                rows = await cur.fetchall()
        else:
            where = "" if include_disabled else "WHERE status IN ('active', 'unverified')"
            async with conn.execute(
                f"""
                SELECT * FROM model_registry
                {where}
                ORDER BY
                    CASE WHEN status = 'active' THEN 0 ELSE 1 END ASC,
                    CASE
                        WHEN circuit_state = 'CLOSED' THEN 0
                        WHEN circuit_state = 'HALF_OPEN' THEN 1
                        WHEN circuit_state = 'OPEN' AND cooldown_until <= ? THEN 1
                        ELSE 2
                    END ASC,
                    COALESCE(ewma_ttft_ms, 999999.0) ASC,
                    tier_priority ASC
                """,
                (now_ts,),
            ) as cur:
                rows = await cur.fetchall()
    return [_row_to_entry(r) for r in rows]


async def get_model(settings: Settings, model_id: str, user_id: str | None = None) -> ModelEntry | None:
    """Fetch a single model entry by ID, scoped to user metrics when `user_id` is given."""
    async with get_db(settings.db_path) as conn:
        if user_id:
            async with conn.execute(
                """
                SELECT
                    m.model_id, m.provider_id, m.display_name, m.supports_vision,
                    m.supports_tool_calling, m.supports_structured_json, m.supports_streaming,
                    m.context_window_tokens, m.max_images_per_prompt, m.max_inline_image_kb,
                    m.tier_priority,
                    COALESCE(um.status, m.status) AS status,
                    COALESCE(um.circuit_state, 'CLOSED') AS circuit_state,
                    COALESCE(um.consecutive_failures, 0) AS consecutive_failures,
                    COALESCE(um.cooldown_until, 0) AS cooldown_until,
                    COALESCE(um.ewma_ttft_ms, m.ewma_ttft_ms) AS ewma_ttft_ms,
                    COALESCE(um.ewma_total_ms, m.ewma_total_ms) AS ewma_total_ms,
                    COALESCE(um.last_probe_at, 0) AS last_probe_at,
                    COALESCE(um.last_success_at, 0) AS last_success_at,
                    um.last_http_status AS last_http_status,
                    um.last_error_code AS last_error_code
                FROM model_registry m
                LEFT JOIN user_model_metrics um
                    ON um.model_id = m.model_id AND um.user_id = ?
                WHERE m.model_id = ?
                """,
                (user_id, model_id),
            ) as cur:
                row = await cur.fetchone()
        else:
            async with conn.execute("SELECT * FROM model_registry WHERE model_id = ?", (model_id,)) as cur:
                row = await cur.fetchone()
    return _row_to_entry(row) if row else None


async def diagnose_model_unavailability(
    settings: Settings,
    requested_model: str,
    needs_vision: bool = False,
    needs_tools: bool = False,
    user_id: str | None = None,
) -> tuple[ModelEntry | None, dict[str, Any] | None]:
    """
    Strictly validate an explicitly requested model without silently falling back.
    Returns (ModelEntry, None) when eligible, or (None, diagnostic_dict) explaining why
    and offering top healthy compatible alternatives so the user can choose.
    """
    now_ts = int(time.time())
    explicit = await get_model(settings, requested_model, user_id=user_id)
    reason_code: str | None = None
    reason_msg: str | None = None

    if not explicit:
        reason_code = "MODEL_NOT_FOUND"
        reason_msg = f"Model '{requested_model}' is not in the active registry."
    elif explicit.status in ("disabled", "deprecated"):
        reason_code = "MODEL_DISABLED"
        reason_msg = f"'{explicit.display_name}' is currently {explicit.status}."
    elif needs_vision and not explicit.supports_vision:
        reason_code = "MODEL_MISSING_VISION"
        reason_msg = f"'{explicit.display_name}' does not support image attachments."
    elif needs_tools and not explicit.supports_tool_calling:
        reason_code = "MODEL_MISSING_TOOLS"
        reason_msg = f"'{explicit.display_name}' does not support Agent tool calling."
    elif explicit.circuit_state == "OPEN" and explicit.cooldown_until > now_ts:
        wait_s = max(1, explicit.cooldown_until - now_ts)
        reason_code = "MODEL_CIRCUIT_OPEN"
        reason_msg = f"'{explicit.display_name}' is temporarily cooling down after upstream failures ({wait_s}s remaining)."

    if reason_code is None and explicit is not None:
        return explicit, None

    ranked = await list_ranked_models(settings, user_id=user_id)
    alternatives = [
        {
            "model_id": m.model_id,
            "display_name": m.display_name,
            "provider_id": m.provider_id,
            "ewma_ttft_ms": m.ewma_ttft_ms,
        }
        for m in ranked
        if m.status == "active"
        and (not needs_vision or m.supports_vision)
        and (not needs_tools or m.supports_tool_calling)
        and (m.circuit_state != "OPEN" or m.cooldown_until <= now_ts)
    ][:4]
    return None, {
        "requested_model": requested_model,
        "code": reason_code,
        "message": reason_msg,
        "alternatives": alternatives,
    }


async def select_model_for_request(
    settings: Settings,
    requested_model: str,
    pinned_model_id: str | None,
    needs_vision: bool,
    needs_tools: bool = False,
    user_id: str | None = None,
) -> ModelEntry | None:
    """
    Select a capability-compatible model:
    - Explicit model_id (not 'auto'): strictly validates availability and returns it (no silent fallback).
    - 'auto' mode: honors pinned_model_id if already pinned and compatible (no mid-run swap);
      otherwise picks the fastest healthy model at the top of the ranked list.
    """
    now_ts = int(time.time())

    if requested_model and requested_model != "auto":
        explicit, _ = await diagnose_model_unavailability(
            settings=settings,
            requested_model=requested_model,
            needs_vision=needs_vision,
            needs_tools=needs_tools,
            user_id=user_id,
        )
        return explicit

    if pinned_model_id:
        pinned = await get_model(settings, pinned_model_id, user_id=user_id)
        if (
            pinned
            and pinned.status == "active"
            and (not needs_vision or pinned.supports_vision)
            and (not needs_tools or pinned.supports_tool_calling)
            and (pinned.circuit_state != "OPEN" or pinned.cooldown_until <= now_ts)
        ):
            return pinned

    ranked = await list_ranked_models(settings, user_id=user_id)
    for m in ranked:
        if m.status != "active":
            continue
        if needs_vision and not m.supports_vision:
            continue
        if needs_tools and not m.supports_tool_calling:
            continue
        if m.circuit_state == "OPEN" and m.cooldown_until > now_ts:
            continue
        return m
    return None


async def record_model_success(
    settings: Settings,
    model_id: str,
    ttft_ms: int,
    total_ms: int,
    probe_type: str = "inference",
    has_images: bool = False,
    payload_kb: int = 0,
    request_id: str | None = None,
    user_id: str | None = None,
) -> None:
    """Update EWMA latency, close circuit breaker, and write telemetry row (isolated per user when `user_id` is given)."""
    now_ts = int(time.time())
    req_id = request_id or str(uuid.uuid4())
    alpha = 0.35

    async with get_db(settings.db_path) as conn:
        async with conn.execute(
            "SELECT ewma_ttft_ms, ewma_total_ms, provider_id FROM model_registry WHERE model_id = ?",
            (model_id,),
        ) as cur:
            base_row = await cur.fetchone()
        if not base_row:
            return

        if user_id:
            async with conn.execute(
                "SELECT ewma_ttft_ms, ewma_total_ms, last_probe_at FROM user_model_metrics WHERE user_id = ? AND model_id = ?",
                (user_id, model_id),
            ) as cur:
                um_row = await cur.fetchone()
            prev_ttft = um_row["ewma_ttft_ms"] if um_row else None
            prev_total = um_row["ewma_total_ms"] if um_row else None
            new_ttft = float(ttft_ms) if prev_ttft is None else (alpha * ttft_ms + (1 - alpha) * float(prev_ttft))
            new_total = float(total_ms) if prev_total is None else (alpha * total_ms + (1 - alpha) * float(prev_total))
            next_probe_at = now_ts if probe_type == "probe" else (int(um_row["last_probe_at"]) if um_row else 0)

            await conn.execute(
                """
                INSERT INTO user_model_metrics (
                    user_id, model_id, status, circuit_state, consecutive_failures, cooldown_until,
                    ewma_ttft_ms, ewma_total_ms, last_probe_at, last_success_at, last_http_status, last_error_code
                ) VALUES (?, ?, 'active', 'CLOSED', 0, 0, ?, ?, ?, ?, 200, NULL)
                ON CONFLICT(user_id, model_id) DO UPDATE SET
                    status = 'active',
                    circuit_state = 'CLOSED',
                    consecutive_failures = 0,
                    cooldown_until = 0,
                    ewma_ttft_ms = excluded.ewma_ttft_ms,
                    ewma_total_ms = excluded.ewma_total_ms,
                    last_success_at = excluded.last_success_at,
                    last_probe_at = CASE WHEN ? = 'probe' THEN excluded.last_probe_at ELSE user_model_metrics.last_probe_at END,
                    last_http_status = 200,
                    last_error_code = NULL
                """,
                (user_id, model_id, new_ttft, new_total, next_probe_at, now_ts, probe_type),
            )
        else:
            prev_ttft = base_row["ewma_ttft_ms"]
            prev_total = base_row["ewma_total_ms"]
            new_ttft = float(ttft_ms) if prev_ttft is None else (alpha * ttft_ms + (1 - alpha) * float(prev_ttft))
            new_total = float(total_ms) if prev_total is None else (alpha * total_ms + (1 - alpha) * float(prev_total))

            await conn.execute(
                """
                UPDATE model_registry
                SET status = 'active',
                    circuit_state = 'CLOSED',
                    consecutive_failures = 0,
                    cooldown_until = 0,
                    ewma_ttft_ms = ?,
                    ewma_total_ms = ?,
                    last_success_at = ?,
                    last_probe_at = CASE WHEN ? = 'probe' THEN ? ELSE last_probe_at END,
                    last_http_status = 200,
                    last_error_code = NULL
                WHERE model_id = ?
                """,
                (new_ttft, new_total, now_ts, probe_type, now_ts, model_id),
            )

        await conn.execute(
            """
            INSERT INTO provider_health_logs (
                request_id, provider_id, model_id, probe_type, has_images, payload_kb,
                ttft_ms, total_duration_ms, http_status, outcome, created_at, user_id
            ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, 200, 'success', ?, ?)
            """,
            (req_id, base_row["provider_id"], model_id, probe_type, int(has_images), payload_kb, ttft_ms, total_ms, now_ts, user_id),
        )
        await conn.commit()


async def record_model_failure(
    settings: Settings,
    model_id: str,
    http_status: int | None,
    error_code: str,
    outcome: str,
    probe_type: str = "inference",
    retry_after_s: int | None = None,
    request_id: str | None = None,
    user_id: str | None = None,
) -> None:
    """
    Update circuit breaker state (per-user when `user_id` is passed) respecting error classification:
    - Client errors (400/413/422) do NOT trip upstream circuit breakers.
    - 404/410 marks model deprecated and opens circuit for 900s.
    - 429 opens short 30s (or Retry-After) cooldown after 2+ hits.
    - 5xx/timeouts open 60s cooldown after 5 consecutive failures.
    """
    now_ts = int(time.time())
    req_id = request_id or str(uuid.uuid4())

    async with get_db(settings.db_path) as conn:
        async with conn.execute(
            "SELECT provider_id, consecutive_failures, circuit_state, status FROM model_registry WHERE model_id = ?",
            (model_id,),
        ) as cur:
            base_row = await cur.fetchone()
        if not base_row:
            return

        if user_id:
            async with conn.execute(
                "SELECT consecutive_failures, circuit_state, status, cooldown_until, last_probe_at FROM user_model_metrics WHERE user_id = ? AND model_id = ?",
                (user_id, model_id),
            ) as cur:
                um_row = await cur.fetchone()
            failures = int(um_row["consecutive_failures"]) if um_row else 0
            new_state = um_row["circuit_state"] if um_row else "CLOSED"
            new_status = um_row["status"] if um_row else base_row["status"]
            prev_cooldown = int(um_row["cooldown_until"]) if um_row else 0
            prev_probe = int(um_row["last_probe_at"]) if um_row else 0
        else:
            failures = int(base_row["consecutive_failures"])
            new_state = base_row["circuit_state"]
            new_status = base_row["status"]
            prev_cooldown = 0
            prev_probe = 0

        cooldown = 0
        if error_code == "NOT_FREE_TIER":
            new_status = "disabled"
            new_state = "OPEN"
            cooldown = now_ts + 3600
            failures += 1
        elif error_code in ("HTTP_400_DEGRADED", "DEGRADED_FUNCTION"):
            new_status = "unverified"
            new_state = "OPEN"
            cooldown = now_ts + 300
            failures += 1
        elif http_status in (400, 413, 422):
            pass
        elif http_status in (404, 410):
            new_status = "deprecated"
            new_state = "OPEN"
            cooldown = now_ts + 900
            failures += 1
        elif http_status == 429:
            failures += 1
            if failures >= 2 or retry_after_s:
                new_state = "OPEN"
                cooldown = now_ts + min(300, max(15, retry_after_s or 30))
        elif http_status in (401, 403):
            failures += 1
            new_state = "OPEN"
            cooldown = now_ts + 300
        else:
            failures += 1
            if failures >= 5 or new_state == "HALF_OPEN":
                new_state = "OPEN"
                cooldown = now_ts + 60

        if user_id:
            next_cooldown = cooldown if cooldown > 0 else prev_cooldown
            next_probe = now_ts if probe_type == "probe" else prev_probe
            await conn.execute(
                """
                INSERT INTO user_model_metrics (
                    user_id, model_id, status, circuit_state, consecutive_failures,
                    cooldown_until, last_probe_at, last_http_status, last_error_code
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
                ON CONFLICT(user_id, model_id) DO UPDATE SET
                    status = excluded.status,
                    circuit_state = excluded.circuit_state,
                    consecutive_failures = excluded.consecutive_failures,
                    cooldown_until = CASE WHEN ? > 0 THEN ? ELSE user_model_metrics.cooldown_until END,
                    last_probe_at = CASE WHEN ? = 'probe' THEN ? ELSE user_model_metrics.last_probe_at END,
                    last_http_status = excluded.last_http_status,
                    last_error_code = excluded.last_error_code
                """,
                (
                    user_id, model_id, new_status, new_state, failures,
                    next_cooldown, next_probe, http_status, error_code,
                    cooldown, cooldown, probe_type, now_ts,
                ),
            )
        else:
            await conn.execute(
                """
                UPDATE model_registry
                SET status = ?,
                    circuit_state = ?,
                    consecutive_failures = ?,
                    cooldown_until = CASE WHEN ? > 0 THEN ? ELSE cooldown_until END,
                    last_probe_at = CASE WHEN ? = 'probe' THEN ? ELSE last_probe_at END,
                    last_http_status = ?,
                    last_error_code = ?
                WHERE model_id = ?
                """,
                (new_status, new_state, failures, cooldown, cooldown, probe_type, now_ts, http_status, error_code, model_id),
            )

        await conn.execute(
            """
            INSERT INTO provider_health_logs (
                request_id, provider_id, model_id, probe_type,
                http_status, outcome, created_at, user_id
            ) VALUES (?, ?, ?, ?, ?, ?, ?, ?)
            """,
            (req_id, base_row["provider_id"], model_id, probe_type, http_status, outcome, now_ts, user_id),
        )
        await conn.commit()


async def recent_rpm_count(settings: Settings, user_id: str | None = None) -> int:
    """Count outbound requests dispatched in the trailing 60 seconds (scoped to user_id when given)."""
    cutoff = int(time.time()) - 60
    async with get_db(settings.db_path) as conn:
        if user_id:
            cur = await conn.execute(
                "SELECT COUNT(*) AS cnt FROM provider_health_logs WHERE created_at >= ? AND user_id = ?",
                (cutoff, user_id),
            )
        else:
            cur = await conn.execute(
                "SELECT COUNT(*) AS cnt FROM provider_health_logs WHERE created_at >= ?",
                (cutoff,),
            )
        row = await cur.fetchone()
    return int(row["cnt"]) if row else 0


async def probe_next_stale_model(
    settings: Settings,
    client: httpx.AsyncClient,
    api_key: str | None = None,
    user_id: str | None = None,
) -> dict[str, Any] | None:
    """
    Perform a single staggered, 1-token minimal latency probe using ONLY the user's API key
    (never a server key), updating only that user's metrics when `user_id` is supplied.
    """
    effective_key = (api_key or "").strip()
    if not effective_key:
        return None
    if await recent_rpm_count(settings, user_id=user_id) >= settings.latency_probe_pause_rpm:
        return {"skipped": "high_live_rpm"}

    now_ts = int(time.time())
    async with get_db(settings.db_path) as conn:
        if user_id:
            async with conn.execute(
                """
                SELECT m.model_id, m.display_name
                FROM model_registry m
                LEFT JOIN user_model_metrics um
                    ON um.model_id = m.model_id AND um.user_id = ?
                WHERE COALESCE(um.status, m.status) IN ('active', 'unverified')
                  AND (COALESCE(um.circuit_state, 'CLOSED') != 'OPEN' OR COALESCE(um.cooldown_until, 0) <= ?)
                ORDER BY COALESCE(um.last_probe_at, 0) ASC, m.tier_priority ASC
                LIMIT 1
                """,
                (user_id, now_ts),
            ) as cur:
                row = await cur.fetchone()
        else:
            async with conn.execute(
                """
                SELECT model_id, display_name FROM model_registry
                WHERE status IN ('active', 'unverified')
                  AND (circuit_state != 'OPEN' OR cooldown_until <= ?)
                ORDER BY last_probe_at ASC, tier_priority ASC
                LIMIT 1
                """,
                (now_ts,),
            ) as cur:
                row = await cur.fetchone()

    if not row:
        return None

    model_id = row["model_id"]
    display_name = row["display_name"]
    t0 = time.monotonic()
    url = f"{settings.nvidia_base_url.rstrip('/')}/chat/completions"
    headers = {
        "Authorization": f"Bearer {effective_key}",
        "Content-Type": "application/json",
    }
    payload = {
        "model": model_id,
        "messages": [{"role": "user", "content": "ping"}],
        "max_tokens": 1,
        "temperature": 0.0,
        "stream": False,
    }
    try:
        from .gateway import acquire_nim_rate_slot

        await acquire_nim_rate_slot(settings, user_id=user_id)
        resp = await client.post(url, headers=headers, json=payload, timeout=15.0)
        elapsed_ms = max(1, int((time.monotonic() - t0) * 1000))
        if resp.status_code == 200:
            await record_model_success(
                settings,
                model_id=model_id,
                ttft_ms=elapsed_ms,
                total_ms=elapsed_ms,
                probe_type="probe",
                user_id=user_id,
            )
            return {"model_id": model_id, "display_name": display_name, "status": "ok", "latency_ms": elapsed_ms}

        retry_after = None
        if resp.status_code == 429 and resp.headers.get("Retry-After"):
            try:
                retry_after = int(resp.headers["Retry-After"])
            except ValueError:
                retry_after = None
        resp_snippet = resp.text[:300]
        is_degraded = resp.status_code == 400 and (
            "degraded" in resp_snippet.lower() or "cannot be invoked" in resp_snippet.lower()
        )
        is_paid_only = resp.status_code in (402, 403) or "credit" in resp_snippet.lower() or "free tier" in resp_snippet.lower()
        err_code = "NOT_FREE_TIER" if is_paid_only else ("HTTP_400_DEGRADED" if is_degraded else f"HTTP_{resp.status_code}")
        await record_model_failure(
            settings,
            model_id=model_id,
            http_status=resp.status_code,
            error_code=err_code,
            outcome="probe_degraded" if is_degraded else ("probe_paid_only" if is_paid_only else "probe_http_error"),
            probe_type="probe",
            retry_after_s=retry_after,
            user_id=user_id,
        )
        return {
            "model_id": model_id,
            "display_name": display_name,
            "status": "not_free_tier" if is_paid_only else ("degraded" if is_degraded else f"http_{resp.status_code}"),
            "latency_ms": elapsed_ms,
        }
    except httpx.HTTPError as exc:
        await record_model_failure(
            settings,
            model_id=model_id,
            http_status=None,
            error_code=type(exc).__name__,
            outcome="probe_network_error",
            probe_type="probe",
            user_id=user_id,
        )
        return {"model_id": model_id, "display_name": display_name, "status": "network_error", "latency_ms": None, "detail": str(exc)}


_STATIC_CATALOG_PATH = Path(__file__).resolve().parent / "verified_nim_models.json"


def _runtime_catalog_path(settings: Settings, user_id: str | None = None) -> Path:
    if user_id:
        safe_uid = "".join(ch for ch in user_id if ch.isalnum() or ch in ("-", "_")) or "user"
        return (settings.data_dir / f"verified_nim_models_{safe_uid}.json").resolve()
    return (settings.data_dir / "verified_nim_models.json").resolve()


def load_verified_catalog_report(settings: Settings, user_id: str | None = None) -> dict[str, Any]:
    """Load latest verified free-tier vs non-free/excluded NIM model report (per-user if present)."""
    candidates = [_runtime_catalog_path(settings, user_id=user_id)]
    if user_id:
        candidates.append(_runtime_catalog_path(settings, user_id=None))
    candidates.append(_STATIC_CATALOG_PATH)
    for candidate in candidates:
        if candidate.is_file():
            try:
                return json.loads(candidate.read_text(encoding="utf-8"))
            except Exception:
                continue
    return {"working_free_models": [], "excluded_non_free_or_error_models": []}


async def probe_all_working_models(
    settings: Settings,
    client: httpx.AsyncClient,
    api_key: str | None = None,
    user_id: str | None = None,
) -> dict[str, Any]:
    """
    Sequentially ping all active models strictly using the user's API key (zero server fallback),
    updating per-user latencies and verified report without affecting other users.
    """
    effective_key = (api_key or "").strip()
    if not effective_key:
        return {"skipped": "no_api_key", **load_verified_catalog_report(settings, user_id=user_id)}

    ranked = await list_ranked_models(settings, include_disabled=True, user_id=user_id)
    candidates = [m for m in ranked if m.status in ("active", "unverified")]
    working_entries: list[dict[str, Any]] = []
    excluded_map: dict[str, dict[str, Any]] = {
        item["model_id"]: dict(item)
        for item in load_verified_catalog_report(settings, user_id=user_id).get("excluded_non_free_or_error_models", [])
        if isinstance(item, dict) and item.get("model_id")
    }

    url = f"{settings.nvidia_base_url.rstrip('/')}/chat/completions"
    headers = {"Authorization": f"Bearer {effective_key}", "Content-Type": "application/json"}

    for _idx, m in enumerate(candidates):
        from .gateway import acquire_nim_rate_slot

        await acquire_nim_rate_slot(settings, user_id=user_id)
        t0 = time.monotonic()
        try:
            resp = await client.post(
                url,
                headers=headers,
                json={
                    "model": m.model_id,
                    "messages": [{"role": "user", "content": "ping"}],
                    "max_tokens": 1,
                    "temperature": 0.0,
                    "stream": False,
                },
                timeout=12.0,
            )
            elapsed_ms = max(1, int((time.monotonic() - t0) * 1000))
            if resp.status_code == 200:
                await record_model_success(settings, m.model_id, ttft_ms=elapsed_ms, total_ms=elapsed_ms, probe_type="probe", user_id=user_id)
                excluded_map.pop(m.model_id, None)
                working_entries.append(
                    {
                        "model_id": m.model_id,
                        "display_name": m.display_name,
                        "status": "active",
                        "http_status": 200,
                        "latency_ms": elapsed_ms,
                        "note": "Verified working free-tier endpoint",
                    }
                )
            else:
                snippet = resp.text[:240]
                is_paid = resp.status_code in (402, 403) or "free tier" in snippet.lower() or "credit" in snippet.lower()
                is_degraded = resp.status_code == 400 and ("degraded" in snippet.lower() or "cannot be invoked" in snippet.lower())
                err_code = "NOT_FREE_TIER" if is_paid else ("HTTP_400_DEGRADED" if is_degraded else f"HTTP_{resp.status_code}")
                await record_model_failure(settings, m.model_id, resp.status_code, err_code, "probe_sweep_error", probe_type="probe", user_id=user_id)
                excluded_map[m.model_id] = {
                    "model_id": m.model_id,
                    "http_status": resp.status_code,
                    "classification": "not_free_tier" if is_paid else ("degraded" if is_degraded else f"http_{resp.status_code}"),
                    "reason": f"Explicitly rejected or non-free tier (HTTP {resp.status_code}): {snippet}",
                }
        except httpx.HTTPError as exc:
            await record_model_failure(settings, m.model_id, None, type(exc).__name__, "probe_sweep_network", probe_type="probe", user_id=user_id)
            excluded_map[m.model_id] = {
                "model_id": m.model_id,
                "http_status": None,
                "classification": "timeout_or_network",
                "reason": f"Probe network failure: {type(exc).__name__}",
            }

    working_entries.sort(key=lambda item: item["latency_ms"] if item["latency_ms"] is not None else 999999)
    report = {
        "generated_at": datetime.now(timezone.utc).isoformat(),
        "source": "live_probe_sweep",
        "working_free_models": working_entries,
        "excluded_non_free_or_error_models": list(excluded_map.values()),
    }
    runtime_path = _runtime_catalog_path(settings, user_id=user_id)
    runtime_path.parent.mkdir(parents=True, exist_ok=True)
    tmp_path = runtime_path.with_suffix(".tmp")
    tmp_path.write_text(json.dumps(report, indent=2), encoding="utf-8")
    tmp_path.replace(runtime_path)
    return report
