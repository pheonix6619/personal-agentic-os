"""NVIDIA NIM Multimodal Streaming Gateway with Sticky Auto-Routing and Error Guards."""

import asyncio
import json
import random
import time
import uuid
import weakref
from dataclasses import dataclass
from pathlib import Path
from typing import Any, AsyncIterator

import httpx
from httpx_sse import aconnect_sse

from .config import Settings
from .context_manager import estimate_tokens
from .db import get_db
from .media import encode_nim_data_uri
from .models_registry import (
    ModelEntry,
    diagnose_model_unavailability,
    record_model_failure,
    record_model_success,
    select_model_for_request,
)
from .policy import evaluate_tool_policy
from .security import resolve_user_nvidia_api_key, utc_now_iso
from .tools import (
    ToolContext,
    clean_tool_output_preview,
    dedupe_references,
    execute_tool,
    extract_tool_references,
    get_tool_definitions_for_mode,
    is_tool_error_output,
    repair_tool_json,
)


_nim_rate_locks: weakref.WeakKeyDictionary[asyncio.AbstractEventLoop, asyncio.Lock] = weakref.WeakKeyDictionary()
_last_nim_request_ts: float = 0.0


async def acquire_nim_rate_slot(settings: Settings) -> None:
    """Enforce minimum spacing (1.5s-2.0s default) between outbound NVIDIA NIM requests."""
    global _last_nim_request_ts
    min_interval = max(0.0, float(getattr(settings, "nim_min_request_interval_s", 1.65)))
    if settings.environment.strip().lower() == "test" or min_interval <= 0:
        return

    loop = asyncio.get_running_loop()
    lock = _nim_rate_locks.get(loop)
    if lock is None:
        lock = asyncio.Lock()
        _nim_rate_locks[loop] = lock

    async with lock:
        now = time.monotonic()
        elapsed = now - _last_nim_request_ts
        if _last_nim_request_ts > 0.0 and elapsed < min_interval:
            await asyncio.sleep(min_interval - elapsed)
        _last_nim_request_ts = time.monotonic()


@dataclass(slots=True)
class GatewayError(Exception):
    """Structured non-crash error surfaced cleanly over SSE/HTTP."""

    code: str
    message: str
    retryable: bool
    http_status: int = 502
    retry_after_seconds: int | None = None


def _parse_retry_after(headers: httpx.Headers) -> int | None:
    raw = headers.get("Retry-After")
    if not raw:
        return None
    try:
        return max(1, int(raw))
    except ValueError:
        return None


def _build_outbound_messages(
    history_rows: list[dict[str, Any]],
    attachments_by_msg: dict[str, list[dict[str, Any]]],
    max_images_per_prompt: int,
) -> tuple[list[dict[str, Any]], int, bool]:
    """
    Build OpenAI-compatible multimodal payload enforcing NIM constraints:
    - Image blocks allowed strictly on role='user'
    - Preserves latest user turn images first; omits older turn images past max_images_per_prompt
    """
    outbound: list[dict[str, Any]] = []
    remaining_image_slots = max(0, max_images_per_prompt)
    payload_kb = 0
    has_images = False

    # Walk backwards to allocate image slots to newest turns first, omitting stale full PDF/image digests on older turns.
    built_reversed: list[dict[str, Any]] = []
    for rev_idx, row in enumerate(reversed(history_rows)):
        role = row["role"]
        text = row["content_text"] or ""
        msg_atts = attachments_by_msg.get(row["id"], [])
        is_latest_user_turn = rev_idx == 0

        if role == "user" and msg_atts:
            parts: list[dict[str, Any]] = []
            if text:
                parts.append({"type": "text", "text": text})
            omitted = 0
            for att in msg_atts:
                mime = (att.get("mime_type") or "").lower()
                att_name = att.get("filename") or "attachment"
                nim_file = att.get("nim_compressed_path")
                if mime == "application/pdf":
                    if is_latest_user_turn and nim_file and Path(nim_file).is_file():
                        digest_txt = Path(nim_file).read_text(encoding="utf-8", errors="replace")[:3500]
                        if digest_txt:
                            parts.append({"type": "text", "text": f"[Attached PDF Digest: {att_name}]\n{digest_txt}"})
                        else:
                            parts.append({"type": "text", "text": f"[Attached PDF: {att_name} (text unavailable)]"})
                    else:
                        parts.append(
                            {
                                "type": "text",
                                "text": f"[Earlier PDF attachment: {att_name} (use document_search if specific details are needed)]",
                            }
                        )
                elif remaining_image_slots > 0 and nim_file and Path(nim_file).is_file():
                    data_uri = encode_nim_data_uri(Path(nim_file))
                    payload_kb += max(1, len(data_uri) // 1024)
                    parts.append({"type": "image_url", "image_url": {"url": data_uri}})
                    remaining_image_slots -= 1
                    has_images = True
                else:
                    digest_file = att.get("digest_path")
                    if is_latest_user_turn and digest_file and Path(digest_file).is_file():
                        digest_txt = Path(digest_file).read_text(encoding="utf-8", errors="replace")[:2600]
                        parts.append(
                            {
                                "type": "text",
                                "text": f"[Saved Image Digest ({att_name})]:\n{digest_txt}",
                            }
                        )
                    else:
                        omitted += 1
            if omitted > 0:
                parts.append(
                    {
                        "type": "text",
                        "text": f"[{omitted} earlier image(s) omitted to keep context compact]",
                    }
                )
            built_reversed.append({"role": "user", "content": parts})
        else:
            built_reversed.append({"role": role, "content": text})

    outbound.extend(reversed(built_reversed))
    return outbound, payload_kb, has_images


class _ThinkTagSplitter:
    """Incremental parser separating inline <think>...</think> blocks from visible tokens."""

    def __init__(self) -> None:
        self.in_think = False
        self.buf = ""

    def feed(self, chunk: str) -> tuple[str, str]:
        self.buf += chunk
        think_out: list[str] = []
        vis_out: list[str] = []
        while self.buf:
            if not self.in_think:
                idx = self.buf.find("<think>")
                if idx != -1:
                    if idx > 0:
                        vis_out.append(self.buf[:idx])
                    self.buf = self.buf[idx + 7 :]
                    self.in_think = True
                    continue
                # Hold up to 6 trailing chars if they could start "<think>"
                hold = 0
                for k in range(min(6, len(self.buf)), 0, -1):
                    if "<think>".startswith(self.buf[-k:]):
                        hold = k
                        break
                if hold:
                    vis_out.append(self.buf[:-hold])
                    self.buf = self.buf[-hold:]
                else:
                    vis_out.append(self.buf)
                    self.buf = ""
                break
            else:
                idx = self.buf.find("</think>")
                if idx != -1:
                    if idx > 0:
                        think_out.append(self.buf[:idx])
                    self.buf = self.buf[idx + 8 :]
                    self.in_think = False
                    continue
                hold = 0
                for k in range(min(7, len(self.buf)), 0, -1):
                    if "</think>".startswith(self.buf[-k:]):
                        hold = k
                        break
                if hold:
                    think_out.append(self.buf[:-hold])
                    self.buf = self.buf[-hold:]
                else:
                    think_out.append(self.buf)
                    self.buf = ""
                break
        return "".join(think_out), "".join(vis_out)

    def flush(self) -> tuple[str, str]:
        rem = self.buf
        self.buf = ""
        if not rem:
            return "", ""
        return (rem, "") if self.in_think else ("", rem)


async def _flush_partial_message(
    settings: Settings,
    message_id: str,
    text: str,
    status: str,
    model_id: str,
    error_code: str | None = None,
    error_detail: str | None = None,
    usage: dict[str, Any] | None = None,
    thinking_text: str | None = None,
    references: list[dict[str, Any]] | None = None,
    tool_runs: list[dict[str, Any]] | None = None,
) -> None:
    """Persist partial or final assistant output atomically to SQLite."""
    async with get_db(settings.db_path) as conn:
        await conn.execute(
            """
            UPDATE messages
            SET content_text = ?,
                status = ?,
                model_id = ?,
                error_code = ?,
                error_detail = ?,
                token_usage_json = ?,
                thinking_text = COALESCE(?, thinking_text),
                references_json = COALESCE(?, references_json),
                tool_runs_json = COALESCE(?, tool_runs_json),
                updated_at = ?
            WHERE id = ?
            """,
            (
                text,
                status,
                model_id,
                error_code,
                error_detail,
                json.dumps(usage) if usage else None,
                thinking_text,
                json.dumps(references) if references is not None else None,
                json.dumps(tool_runs) if tool_runs is not None else None,
                utc_now_iso(),
                message_id,
            ),
        )
        await conn.commit()


async def stream_nim_chat(
    settings: Settings,
    client: httpx.AsyncClient,
    conversation_id: str,
    requested_model: str,
    pinned_model_id: str | None,
    assistant_message_id: str,
    history_rows: list[dict[str, Any]],
    attachments_by_msg: dict[str, list[dict[str, Any]]],
    system_memory_prompt: str | None = None,
    initial_references: list[dict[str, Any]] | None = None,
    is_disconnected_cb: Any = None,
    request_started_at: float | None = None,
    input_prep_ms: int | None = None,
    user_id: str | None = None,
    temperature: float | None = None,
    enable_tools: bool = False,
    user_plugins: list[dict[str, Any]] | None = None,
    context_stats: dict[str, Any] | None = None,
) -> AsyncIterator[dict[str, Any]]:
    """
    Execute a resilient streaming request to NVIDIA NIM:
    - Honors exact manual model selection without silent fallback.
    - Picks fastest healthy model in 'auto' mode and PINS it (no mid-run swap).
    - Emits SSE events: meta, token, ping, error, done (with measured timings).
    - Saves partial tokens on stream drops or client cancellation.
    """
    t_req = request_started_at if request_started_at is not None else time.monotonic()
    t_input_start = time.monotonic()
    needs_vision = any(bool(v) for v in attachments_by_msg.values())

    api_key, key_source = await resolve_user_nvidia_api_key(settings, user_id)
    if not api_key:
        err = GatewayError(
            code="MISSING_NVIDIA_API_KEY",
            message="Add your NVIDIA NIM API key in Profile -> API Key (or onboarding setup) to run requests.",
            retryable=False,
            http_status=400,
        )
        await _flush_partial_message(
            settings, assistant_message_id, "", "failed", "none", err.code, err.message
        )
        yield {"event": "error", "data": {"code": err.code, "message": err.message, "retryable": False}}
        return

    model: ModelEntry | None = None
    diag: dict[str, Any] | None = None
    if requested_model and requested_model != "auto":
        model, diag = await diagnose_model_unavailability(
            settings=settings,
            requested_model=requested_model,
            needs_vision=needs_vision,
            needs_tools=False,
            user_id=user_id,
        )
    else:
        model = await select_model_for_request(
            settings=settings,
            requested_model="auto",
            pinned_model_id=pinned_model_id,
            needs_vision=needs_vision,
            needs_tools=False,
            user_id=user_id,
        )

    if not model:
        code = (diag or {}).get("code") or "NO_ELIGIBLE_MODEL_AVAILABLE"
        msg = (diag or {}).get("message") or (
            "No healthy compatible NVIDIA NIM model is currently available. Your conversation is preserved."
        )
        err = GatewayError(
            code=code,
            message=msg,
            retryable=True,
            http_status=503,
        )
        await _flush_partial_message(
            settings,
            assistant_message_id,
            "",
            "failed",
            requested_model if (requested_model and requested_model != "auto") else (pinned_model_id or "none"),
            err.code,
            err.message,
        )
        yield {
            "event": "error",
            "data": {
                "code": err.code,
                "message": err.message,
                "retryable": True,
                "requested_model": requested_model,
                "alternatives": (diag or {}).get("alternatives", []),
            },
        }
        return

    # Pin selected model on the conversation so follow-up steps in auto mode stay consistent.
    if requested_model == "auto" and pinned_model_id != model.model_id:
        async with get_db(settings.db_path) as conn:
            await conn.execute(
                "UPDATE conversations SET pinned_model_id = ?, updated_at = ? WHERE id = ?",
                (model.model_id, utc_now_iso(), conversation_id),
            )
            await conn.commit()

    yield {
        "event": "meta",
        "data": {
            "model_id": model.model_id,
            "display_name": model.display_name,
            "provider_id": model.provider_id,
            "message_id": assistant_message_id,
            "ewma_ttft_ms": model.ewma_ttft_ms,
        },
    }

    outbound_messages, payload_kb, has_images = _build_outbound_messages(
        history_rows=history_rows,
        attachments_by_msg=attachments_by_msg,
        max_images_per_prompt=model.max_images_per_prompt if needs_vision else 0,
    )
    if system_memory_prompt:
        outbound_messages.insert(0, {"role": "system", "content": system_memory_prompt})
    measured_input_ms = max(1, (input_prep_ms or 0) + int((time.monotonic() - t_input_start) * 1000))

    url = f"{settings.nvidia_base_url.rstrip('/')}/chat/completions"
    headers = {
        "Authorization": f"Bearer {api_key}",
        "Content-Type": "application/json",
        "Accept": "text/event-stream",
    }
    safe_temp = 0.4 if temperature is None else round(max(0.20, min(0.70, float(temperature))), 2)
    chat_tools = get_tool_definitions_for_mode("chat", user_plugins) if (enable_tools and model.supports_tool_calling) else []
    body: dict[str, Any] = {
        "model": model.model_id,
        "messages": outbound_messages,
        "stream": True,
        "temperature": safe_temp,
        "max_tokens": 8192,
    }
    if chat_tools:
        body["tools"] = chat_tools
        body["tool_choice"] = "auto"

    timeout = httpx.Timeout(
        connect=settings.nim_connect_timeout_s,
        read=settings.nim_stream_idle_timeout_s,
        write=30.0,
        pool=10.0,
    )

    req_id = str(uuid.uuid4())
    accumulated: list[str] = []
    thinking_acc: list[str] = []
    think_splitter = _ThinkTagSplitter()
    refs_list = list(initial_references or [])
    tool_runs_acc: list[dict[str, Any]] = []
    extra_tool_output_chars = 0
    usage_data: dict[str, Any] | None = None
    last_flush = time.monotonic()
    chunk_count = 0
    max_attempts = 5  # Failover across AutoFast models or transient 5xx/network retries.
    max_tool_rounds = max(1, int(settings.chat_max_tool_rounds))
    tool_ctx = (
        ToolContext(
            settings=settings,
            http_client=client,
            user_id=user_id,
            conversation_id=conversation_id,
            task_id=f"chat:{assistant_message_id}",
        )
        if user_id
        else None
    )

    for tool_round in range(max_tool_rounds + 1):
        round_tool_calls: dict[int, dict[str, Any]] = {}
        round_completed = False

        for attempt in range(max_attempts):
            t_start = time.monotonic()
            ttft_ms: int | None = None
            round_tool_calls.clear()
            try:
                await acquire_nim_rate_slot(settings)
                async with aconnect_sse(client, "POST", url, headers=headers, json=body, timeout=timeout) as event_source:
                    resp = event_source.response
                    if resp.status_code != 200:
                        raw_err = (await resp.aread()).decode("utf-8", errors="replace")[:500]
                        if key_source == "user" and resp.status_code in (401, 403):
                            msg = (
                                f"Your personal NVIDIA NIM API key was rejected (HTTP {resp.status_code}). "
                                "Update or replace your key in Profile -> NVIDIA NIM API Key."
                            )
                            await _flush_partial_message(
                                settings,
                                assistant_message_id,
                                "".join(accumulated),
                                "failed",
                                model.model_id,
                                "INVALID_USER_API_KEY",
                                msg,
                                tool_runs=tool_runs_acc or None,
                            )
                            yield {
                                "event": "error",
                                "data": {
                                    "code": "INVALID_USER_API_KEY",
                                    "message": msg,
                                    "retryable": False,
                                },
                            }
                            return
                        is_degraded = resp.status_code == 400 and (
                            "degraded" in raw_err.lower() or "cannot be invoked" in raw_err.lower()
                        )
                        err_code = "HTTP_400_DEGRADED" if is_degraded else f"HTTP_{resp.status_code}"
                        retry_after = _parse_retry_after(resp.headers)
                        await record_model_failure(
                            settings,
                            model_id=model.model_id,
                            http_status=resp.status_code,
                            error_code=err_code,
                            outcome="degraded_function" if is_degraded else f"http_{resp.status_code}",
                            retry_after_s=retry_after,
                            request_id=req_id,
                            user_id=user_id,
                        )
                        if (
                            requested_model == "auto"
                            and not accumulated
                            and attempt < max_attempts - 1
                            and (is_degraded or resp.status_code in (404, 410, 429, 500, 502, 503, 504))
                        ):
                            next_model = await select_model_for_request(
                                settings=settings,
                                requested_model="auto",
                                pinned_model_id=None,
                                needs_vision=needs_vision,
                                needs_tools=False,
                                user_id=user_id,
                            )
                            if next_model and next_model.model_id != model.model_id:
                                model = next_model
                                body["model"] = model.model_id
                                if not (enable_tools and model.supports_tool_calling):
                                    body.pop("tools", None)
                                    body.pop("tool_choice", None)
                                async with get_db(settings.db_path) as conn:
                                    await conn.execute(
                                        "UPDATE conversations SET pinned_model_id = ?, updated_at = ? WHERE id = ?",
                                        (model.model_id, utc_now_iso(), conversation_id),
                                    )
                                    await conn.commit()
                                yield {
                                    "event": "meta",
                                    "data": {
                                        "model_id": model.model_id,
                                        "display_name": model.display_name,
                                        "provider_id": model.provider_id,
                                        "message_id": assistant_message_id,
                                        "ewma_ttft_ms": model.ewma_ttft_ms,
                                    },
                                }
                                continue

                        if resp.status_code in (500, 502, 503, 504) and attempt < max_attempts - 1:
                            sleep_s = random.uniform(0.5, min(20.0, 1.5 * (2**attempt)))
                            await asyncio.sleep(sleep_s)
                            continue
                        if resp.status_code == 429 and retry_after and retry_after <= 15 and attempt < max_attempts - 1:
                            await asyncio.sleep(retry_after + random.uniform(0.1, 0.5))
                            continue

                        retryable = resp.status_code in (429, 500, 502, 503, 504) or is_degraded
                        if resp.status_code == 503 and "content safety screening" in raw_err.lower():
                            msg = (
                                "NVIDIA NIM image safety screening is temporarily unavailable (HTTP 503). "
                                "Your conversation and photo are saved — retry shortly or send text-only."
                            )
                        elif is_degraded:
                            msg = f"'{model.display_name}' is currently degraded on NVIDIA NIM ({raw_err})."
                        else:
                            msg = f"NVIDIA NIM returned HTTP {resp.status_code}: {raw_err}"
                        await _flush_partial_message(
                            settings,
                            assistant_message_id,
                            "".join(accumulated),
                            "failed",
                            model.model_id,
                            err_code,
                            msg,
                            tool_runs=tool_runs_acc or None,
                        )
                        alternatives_list = []
                        if requested_model and requested_model != "auto":
                            _, diag_fail = await diagnose_model_unavailability(settings, requested_model, needs_vision, False)
                            alternatives_list = (diag_fail or {}).get("alternatives", [])
                        yield {
                            "event": "error",
                            "data": {
                                "code": "MODEL_CIRCUIT_OPEN" if (is_degraded and requested_model != "auto") else err_code,
                                "message": msg,
                                "retryable": retryable,
                                "retry_after_seconds": retry_after,
                                "requested_model": requested_model if (is_degraded and requested_model != "auto") else None,
                                "alternatives": alternatives_list,
                            },
                        }
                        return

                    async for sse in event_source.aiter_sse():
                        if is_disconnected_cb and await is_disconnected_cb():
                            raise asyncio.CancelledError("Client disconnected")

                        if sse.data == "[DONE]":
                            break
                        if not sse.data:
                            continue

                        try:
                            parsed = json.loads(sse.data)
                        except json.JSONDecodeError:
                            continue

                        if parsed.get("usage"):
                            usage_data = parsed["usage"]

                        choices = parsed.get("choices") or []
                        if not choices:
                            continue
                        delta = choices[0].get("delta") or {}

                        # Accumulate any streamed tool_calls
                        for tc_delta in (delta.get("tool_calls") or []):
                            tc_idx = int(tc_delta.get("index", 0))
                            entry = round_tool_calls.setdefault(
                                tc_idx,
                                {"id": "", "type": "function", "function": {"name": "", "arguments": ""}},
                            )
                            if tc_delta.get("id"):
                                entry["id"] = str(tc_delta["id"])
                            fn_d = tc_delta.get("function") or {}
                            if fn_d.get("name"):
                                entry["function"]["name"] += str(fn_d["name"])
                            if fn_d.get("arguments"):
                                entry["function"]["arguments"] += str(fn_d["arguments"])

                        reasoning_piece = delta.get("reasoning_content")
                        if reasoning_piece:
                            if ttft_ms is None:
                                ttft_ms = max(1, int((time.monotonic() - t_start) * 1000))
                            thinking_acc.append(reasoning_piece)
                            yield {"event": "thinking", "data": {"text": reasoning_piece}}

                        content_piece = delta.get("content")
                        if content_piece:
                            t_part, v_part = think_splitter.feed(content_piece)
                            if t_part:
                                if ttft_ms is None:
                                    ttft_ms = max(1, int((time.monotonic() - t_start) * 1000))
                                thinking_acc.append(t_part)
                                yield {"event": "thinking", "data": {"text": t_part}}
                            if v_part and not round_tool_calls:
                                if ttft_ms is None:
                                    ttft_ms = max(1, int((time.monotonic() - t_start) * 1000))
                                accumulated.append(v_part)
                                chunk_count += 1
                                yield {"event": "token", "data": {"text": v_part}}

                                now_m = time.monotonic()
                                if chunk_count % 32 == 0 or (now_m - last_flush) >= 0.5:
                                    await _flush_partial_message(
                                        settings,
                                        assistant_message_id,
                                        "".join(accumulated),
                                        "streaming",
                                        model.model_id,
                                        thinking_text="".join(thinking_acc),
                                        references=refs_list,
                                        tool_runs=tool_runs_acc or None,
                                    )
                                    last_flush = now_m

                round_completed = True
                break

            except asyncio.CancelledError:
                partial_text = "".join(accumulated)
                status_val = "partial_interrupted" if partial_text else "cancelled"
                await asyncio.shield(
                    _flush_partial_message(
                        settings,
                        assistant_message_id,
                        partial_text,
                        status_val,
                        model.model_id,
                        "CLIENT_CANCELLED",
                        "Generation cancelled by client disconnect or stop button.",
                        thinking_text="".join(thinking_acc),
                        references=refs_list,
                        tool_runs=tool_runs_acc or None,
                    )
                )
                raise
            except httpx.HTTPError as exc:
                await record_model_failure(
                    settings,
                    model_id=model.model_id,
                    http_status=None,
                    error_code=type(exc).__name__,
                    outcome="network_error",
                    request_id=req_id,
                    user_id=user_id,
                )
                if not accumulated and attempt < max_attempts - 1:
                    sleep_s = random.uniform(0.5, min(20.0, 1.5 * (2**attempt)))
                    await asyncio.sleep(sleep_s)
                    continue

                partial_text = "".join(accumulated)
                status_val = "partial_interrupted" if partial_text else "failed"
                msg = f"Upstream stream interrupted ({type(exc).__name__}): {exc}"
                await _flush_partial_message(
                    settings,
                    assistant_message_id,
                    partial_text,
                    status_val,
                    model.model_id,
                    type(exc).__name__,
                    msg,
                    thinking_text="".join(thinking_acc),
                    references=refs_list,
                    tool_runs=tool_runs_acc or None,
                )
                yield {
                    "event": "error",
                    "data": {
                        "code": type(exc).__name__,
                        "message": msg,
                        "retryable": True,
                        "partial_saved": bool(partial_text),
                    },
                }
                return

        if not round_completed:
            return

        # If model emitted optional tool call(s) in Chat Agent mode and rounds remain, execute directly & loop back!
        if round_tool_calls and tool_ctx is not None and tool_round < max_tool_rounds:
            think_splitter.flush()
            ordered_calls = [round_tool_calls[k] for k in sorted(round_tool_calls.keys())]
            for idx_tc, tc in enumerate(ordered_calls):
                if not tc["id"]:
                    tc["id"] = f"chat_call_{tool_round}_{idx_tc}"
            outbound_messages.append({"role": "assistant", "content": None, "tool_calls": ordered_calls})

            allowed_names = {t["function"]["name"] for t in chat_tools}
            for tc in ordered_calls:
                tc_id = tc["id"]
                t_name = tc["function"]["name"]
                raw_args = tc["function"]["arguments"]
                try:
                    t_args = repair_tool_json(raw_args)
                except ValueError as exc:
                    t_out = f"Error: {exc}"
                    t_status = "error"
                    t_ms = 1
                else:
                    decision = evaluate_tool_policy(t_name, t_args)
                    if t_name not in allowed_names or decision.blocked or decision.requires_approval:
                        t_out = f"POLICY BLOCKED: Tool '{t_name}' is restricted to Agentic Mode."
                        t_status = "blocked"
                        t_ms = 1
                        yield {
                            "event": "tool_result",
                            "data": {"step_no": len(tool_runs_acc) + 1, "tool_name": t_name, "status": t_status, "output_preview": t_out},
                        }
                    else:
                        step_idx = len(tool_runs_acc) + 1
                        yield {"event": "tool_start", "data": {"step_no": step_idx, "tool_name": t_name, "args": t_args, "tier": decision.tier}}
                        t_tool = time.monotonic()
                        try:
                            t_out, artifact = await execute_tool(tool_ctx, t_name, t_args)
                            t_status = "error" if is_tool_error_output(t_out) else "completed"
                        except Exception as exc:
                            t_out = f"Tool error ({type(exc).__name__}): {exc}"
                            artifact = None
                            t_status = "error"
                        t_ms = max(1, int((time.monotonic() - t_tool) * 1000))
                        entry = {
                            "step_no": step_idx,
                            "tool_name": t_name,
                            "status": t_status,
                            "duration_ms": t_ms,
                            "output_preview": clean_tool_output_preview(t_out),
                        }
                        tool_runs_acc.append(entry)
                        yield {"event": "tool_result", "data": entry}
                        if artifact:
                            yield {"event": "artifact_created", "data": artifact}
                        new_refs = extract_tool_references(t_name, t_args, t_out)
                        if new_refs:
                            refs_list = dedupe_references([*refs_list, *new_refs])
                            yield {"event": "references", "data": {"items": refs_list}}

                extra_tool_output_chars += len(t_out)
                outbound_messages.append({"role": "tool", "tool_call_id": tc_id, "content": t_out[:8000]})

            if tool_round + 1 == max_tool_rounds:
                body.pop("tools", None)
                body.pop("tool_choice", None)
            continue

        # Flush any buffered trailing fragment from <think> splitter.
        rem_t, rem_v = think_splitter.flush()
        if rem_t:
            thinking_acc.append(rem_t)
            yield {"event": "thinking", "data": {"text": rem_t}}
        if rem_v:
            accumulated.append(rem_v)
            yield {"event": "token", "data": {"text": rem_v}}

        t_post_start = time.monotonic()
        inference_ms = max(1, int((t_post_start - t_start) * 1000))
        final_text = "".join(accumulated)
        final_thinking = "".join(thinking_acc)
        await _flush_partial_message(
            settings,
            assistant_message_id,
            final_text,
            "completed",
            model.model_id,
            usage=usage_data,
            thinking_text=final_thinking,
            references=refs_list,
            tool_runs=tool_runs_acc or None,
        )
        await record_model_success(
            settings,
            model_id=model.model_id,
            ttft_ms=ttft_ms or inference_ms,
            total_ms=inference_ms,
            has_images=has_images,
            payload_kb=payload_kb,
            request_id=req_id,
            user_id=user_id,
        )
        output_ms = max(1, int((time.monotonic() - t_post_start) * 1000))
        total_ms = max(1, int((time.monotonic() - t_req) * 1000))
        final_ctx_stats = dict(context_stats or {})
        if extra_tool_output_chars > 0:
            extra_toks = estimate_tokens("x" * extra_tool_output_chars)
            final_ctx_stats["tool_result_tokens"] = int(final_ctx_stats.get("tool_result_tokens", 0)) + extra_toks
            final_ctx_stats["total_input_tokens"] = int(final_ctx_stats.get("total_input_tokens", 0)) + extra_toks

        done_payload: dict[str, Any] = {
            "message_id": assistant_message_id,
            "model_id": model.model_id,
            "usage": usage_data,
            "duration_ms": total_ms,
            "timing": {
                "input_ms": measured_input_ms,
                "inference_ms": inference_ms,
                "output_ms": output_ms,
                "total_ms": total_ms,
                "ttft_ms": ttft_ms,
            },
        }
        if settings.expose_debug_context_stats and final_ctx_stats:
            done_payload["context_stats"] = final_ctx_stats
        yield {"event": "done", "data": done_payload}
        return
