"""Self-evolving persona engine: bounded auto-drift, approval queue, and 1-tap rollback."""

from __future__ import annotations

import re
import uuid
from dataclasses import dataclass
from typing import Any

from .config import Settings
from .db import get_db
from .personas import (
    PROTECTED_CORE_KEYS,
    get_user_persona,
    load_builtin_personas,
    update_slider_in_markdown,
    upsert_user_persona,
)
from .security import utc_now_iso


@dataclass(frozen=True)
class EvolutionCue:
    """Deterministic post-turn trait adjustment signal inferred from user feedback."""

    slider_key: str
    delta: float
    reason: str


_CUE_RULES: list[tuple[re.Pattern[str], list[EvolutionCue]]] = [
    (
        re.compile(r"\b(too long|shorter|keep it brief|too wordy|tl;?dr|concise please|less text)\b", re.I),
        [EvolutionCue("verbosity", -0.05, "User asked for shorter replies")],
    ),
    (
        re.compile(r"\b(too short|more detail|elaborate|explain deeper|go deeper)\b", re.I),
        [EvolutionCue("verbosity", +0.05, "User asked for deeper detail")],
    ),
    (
        re.compile(r"\b(be funnier|more humor|more humour|joke more|lighten up)\b", re.I),
        [EvolutionCue("humour", +0.05, "User encouraged more humor")],
    ),
    (
        re.compile(r"\b(be serious|stop joking|no jokes|less joking|drop the jokes)\b", re.I),
        [EvolutionCue("humour", -0.05, "User asked for less humor")],
    ),
    (
        re.compile(r"\b(more formal|more professional|keep it formal)\b", re.I),
        [EvolutionCue("formality", +0.05, "User preferred more formality")],
    ),
    (
        re.compile(r"\b(more casual|talk casual|relax the tone|chill tone)\b", re.I),
        [EvolutionCue("formality", -0.05, "User preferred casual tone")],
    ),
    (
        re.compile(r"\b(more direct|get to the point|straight to the point|skip fluff)\b", re.I),
        [EvolutionCue("directness", +0.05, "User asked for directness")],
    ),
    (
        re.compile(r"\b(use emojis|more emojis|add emojis)\b", re.I),
        [EvolutionCue("emoji_use", +0.05, "User encouraged emojis")],
    ),
    (
        re.compile(r"\b(no emojis|stop emojis|less emojis|remove emojis)\b", re.I),
        [EvolutionCue("emoji_use", -0.05, "User requested fewer emojis")],
    ),
    (
        re.compile(r"\b(ask first|ask clarifying|ask before answering)\b", re.I),
        [EvolutionCue("clarify_first", +0.05, "User preferred clarifying questions first")],
    ),
    (
        re.compile(r"\b(push back|challenge me|be more critical|be skeptical|disagree with me)\b", re.I),
        [
            EvolutionCue("skepticism", +0.05, "User asked for stronger pushback"),
            EvolutionCue("disagreement_willingness", +0.05, "User invited stronger disagreement"),
        ],
    ),
    (
        re.compile(r"\b(be warmer|more empathy|gentler|kinder tone)\b", re.I),
        [
            EvolutionCue("warmth", +0.05, "User preferred warmer tone"),
            EvolutionCue("empathy", +0.05, "User preferred higher empathy"),
        ],
    ),
]


def detect_evolution_cues(user_text: str) -> list[EvolutionCue]:
    """Detect explicit style/feedback cues from a user message."""
    text = (user_text or "").strip()
    if not text:
        return []
    found: list[EvolutionCue] = []
    seen_keys: set[str] = set()
    for regex, cues in _CUE_RULES:
        if regex.search(text):
            for cue in cues:
                if cue.slider_key not in seen_keys and cue.slider_key not in PROTECTED_CORE_KEYS:
                    found.append(cue)
                    seen_keys.add(cue.slider_key)
    return found


async def apply_post_turn_evolution(
    settings: Settings,
    user_id: str,
    persona_id: str,
    user_text: str,
) -> list[dict[str, Any]]:
    """
    Evaluate feedback cues for an active persona after a turn:
    - Protected core rules are never modified.
    - Minor drifts within auto_drift_sliders and cumulative bound (<= 0.15) apply automatically & log.
    - Approval-required sliders or drifts > max_total_auto_drift queue as `pending` for user approval.
    """
    norm_id = (persona_id or "").strip().lower()
    if not norm_id:
        return []
    persona = await get_user_persona(settings, user_id, norm_id)
    if not persona or not persona.evolution.get("enabled", True):
        return []

    cues = detect_evolution_cues(user_text)
    if not cues:
        return []

    builtins = load_builtin_personas()
    baseline = builtins.get(norm_id)
    baseline_sliders = baseline.sliders if baseline else persona.sliders

    auto_set = set(persona.evolution.get("auto_drift_sliders") or [])
    approval_set = set(persona.evolution.get("approval_required_sliders") or [])
    max_step = float(persona.evolution.get("max_step_delta", 0.05))
    max_total_drift = float(persona.evolution.get("max_total_auto_drift", 0.15))

    updated_md = persona.raw_markdown
    events: list[dict[str, Any]] = []
    now_iso = utc_now_iso()
    md_dirty = False

    async with get_db(settings.db_path) as conn:
        for cue in cues:
            old_val = round(float(persona.sliders.get(cue.slider_key, 0.50)), 2)
            step = max(-max_step, min(max_step, cue.delta))
            new_val = round(max(0.0, min(1.0, old_val + step)), 2)
            if abs(new_val - old_val) < 0.005:
                continue

            base_val = float(baseline_sliders.get(cue.slider_key, old_val))
            total_drift = abs(new_val - base_val)
            needs_approval = (
                cue.slider_key in approval_set
                or cue.slider_key not in auto_set
                or total_drift > (max_total_drift + 1e-6)
            )
            row_status = "pending" if needs_approval else "applied"
            log_id = str(uuid.uuid4())

            await conn.execute(
                """
                INSERT INTO persona_evolution_log (
                    id, user_id, persona_id, slider_key, old_val, new_val, reason, status, created_at
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
                """,
                (log_id, user_id, norm_id, cue.slider_key, old_val, new_val, cue.reason, row_status, now_iso),
            )
            events.append(
                {
                    "id": log_id,
                    "persona_id": norm_id,
                    "slider_key": cue.slider_key,
                    "old_val": old_val,
                    "new_val": new_val,
                    "reason": cue.reason,
                    "status": row_status,
                    "created_at": now_iso,
                }
            )
            if row_status == "applied":
                updated_md = update_slider_in_markdown(updated_md, cue.slider_key, new_val)
                persona.sliders[cue.slider_key] = new_val
                md_dirty = True

        await conn.commit()

    if md_dirty:
        await upsert_user_persona(
            settings=settings,
            user_id=user_id,
            persona_id=norm_id,
            raw_markdown=updated_md,
            is_built_in=persona.is_built_in,
        )

    return events


async def list_evolution_logs(
    settings: Settings,
    user_id: str,
    persona_id: str | None = None,
    limit: int = 40,
) -> list[dict[str, Any]]:
    """List recent evolution events (auto-applied drifts, pending proposals, and reverted entries)."""
    async with get_db(settings.db_path) as conn:
        if persona_id:
            cur = await conn.execute(
                """
                SELECT * FROM persona_evolution_log
                WHERE user_id = ? AND persona_id = ?
                ORDER BY created_at DESC LIMIT ?
                """,
                (user_id, persona_id.strip().lower(), limit),
            )
        else:
            cur = await conn.execute(
                """
                SELECT * FROM persona_evolution_log
                WHERE user_id = ?
                ORDER BY created_at DESC LIMIT ?
                """,
                (user_id, limit),
            )
        rows = await cur.fetchall()
    return [dict(r) for r in rows]


async def resolve_pending_evolution(
    settings: Settings,
    user_id: str,
    persona_id: str,
    log_id: str,
    approve: bool,
) -> dict[str, Any] | None:
    """Approve or reject a pending major slider proposal."""
    norm_id = (persona_id or "").strip().lower()
    async with get_db(settings.db_path) as conn:
        cur = await conn.execute(
            "SELECT * FROM persona_evolution_log WHERE id = ? AND user_id = ? AND persona_id = ?",
            (log_id, user_id, norm_id),
        )
        row = await cur.fetchone()
        if not row or row["status"] != "pending":
            return None

        new_status = "applied" if approve else "rejected"
        await conn.execute(
            "UPDATE persona_evolution_log SET status = ? WHERE id = ?",
            (new_status, log_id),
        )
        await conn.commit()

    updated = dict(row)
    updated["status"] = new_status
    if approve:
        persona = await get_user_persona(settings, user_id, norm_id)
        if persona:
            next_md = update_slider_in_markdown(persona.raw_markdown, row["slider_key"], float(row["new_val"]))
            await upsert_user_persona(settings, user_id, norm_id, next_md, is_built_in=persona.is_built_in)
    return updated


async def rollback_evolution(
    settings: Settings,
    user_id: str,
    persona_id: str,
    log_id: str | None = None,
) -> dict[str, Any] | None:
    """Revert the latest (or specific) applied drift back to `old_val` and mark `reverted`."""
    norm_id = (persona_id or "").strip().lower()
    async with get_db(settings.db_path) as conn:
        if log_id:
            cur = await conn.execute(
                "SELECT * FROM persona_evolution_log WHERE id = ? AND user_id = ? AND persona_id = ? AND status = 'applied'",
                (log_id, user_id, norm_id),
            )
        else:
            cur = await conn.execute(
                """
                SELECT * FROM persona_evolution_log
                WHERE user_id = ? AND persona_id = ? AND status = 'applied'
                ORDER BY created_at DESC LIMIT 1
                """,
                (user_id, norm_id),
            )
        row = await cur.fetchone()
        if not row:
            return None

        await conn.execute(
            "UPDATE persona_evolution_log SET status = 'reverted' WHERE id = ?",
            (row["id"],),
        )
        await conn.commit()

    persona = await get_user_persona(settings, user_id, norm_id)
    if persona:
        reverted_md = update_slider_in_markdown(persona.raw_markdown, row["slider_key"], float(row["old_val"]))
        await upsert_user_persona(settings, user_id, norm_id, reverted_md, is_built_in=persona.is_built_in)

    result = dict(row)
    result["status"] = "reverted"
    return result
