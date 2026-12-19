"""Markdown persona loader, frontmatter stripper, slider updater, and per-user store."""

from __future__ import annotations

from functools import lru_cache
import re
from dataclasses import dataclass, field
from pathlib import Path
from typing import Any

from .config import Settings
from .db import get_db
from .security import utc_now_iso

PERSONAS_DIR = Path(__file__).resolve().parent / "personas_data"

DEFAULT_AUTO_DRIFT_SLIDERS = (
    "verbosity",
    "warmth",
    "formality",
    "humour",
    "emoji_use",
    "question_freq",
    "clarify_first",
    "directness",
)
DEFAULT_APPROVAL_SLIDERS = (
    "skepticism",
    "disagreement_willingness",
    "empathy",
    "assertiveness",
    "creativity",
)
PROTECTED_CORE_KEYS = frozenset({"identity", "roots", "honesty_rule", "non_human_boundary"})

_FRONTMATTER_RE = re.compile(r"\A---\s*\r?\n(.*?)\r?\n---\s*(?:\r?\n|$)", re.DOTALL)
_SLIDER_KV_RE = re.compile(r"\b([a-z][a-z0-9_]*)=([01](?:\.\d{1,2})?)\b")
_ROLE_LINE_RE = re.compile(r"^-\s*Role:\s*(.+)$", re.MULTILINE)
_HEX_ACCENT_RE = re.compile(r"^#[0-9a-fA-F]{6}$")


@dataclass
class ParsedPersona:
    """Structured view of a parsed Markdown persona file."""

    persona_id: str
    name: str
    is_built_in: bool
    ui_accent: str
    temperature_hint: float
    description: str
    protected_core: list[str]
    evolution: dict[str, Any]
    sliders: dict[str, float]
    body_markdown: str
    compiled_prompt: str
    raw_markdown: str = field(default="")


def clamp_temperature_hint(val: Any, default: float = 0.45) -> float:
    """Clamp per-persona sampling temperature safely into [0.20, 0.70]."""
    try:
        parsed = float(val)
    except (TypeError, ValueError):
        return default
    return round(max(0.20, min(0.70, parsed)), 2)


def _parse_yaml_scalar(raw: str) -> Any:
    val = raw.strip()
    if (val.startswith('"') and val.endswith('"')) or (val.startswith("'") and val.endswith("'")):
        return val[1:-1]
    if val.startswith("[") and val.endswith("]"):
        inner = val[1:-1].strip()
        if not inner:
            return []
        return [item.strip().strip('"').strip("'") for item in inner.split(",") if item.strip()]
    low = val.lower()
    if low == "true":
        return True
    if low == "false":
        return False
    try:
        return int(val) if "." not in val else float(val)
    except ValueError:
        return val


def parse_frontmatter_and_body(raw_markdown: str) -> tuple[dict[str, Any], str]:
    """Strip YAML-like frontmatter so zero metadata tokens leak to NIM."""
    raw = (raw_markdown or "").lstrip("\ufeff")
    match = _FRONTMATTER_RE.match(raw)
    if not match:
        return {}, raw.strip()

    fm_lines = match.group(1).splitlines()
    body = raw[match.end() :].strip()
    meta: dict[str, Any] = {}
    current_nested: dict[str, Any] | None = None

    for line in fm_lines:
        stripped = line.strip()
        if not stripped or stripped.startswith("#"):
            continue
        indent = len(line) - len(line.lstrip(" "))
        if ":" not in stripped:
            continue
        key, val_raw = stripped.split(":", 1)
        key = key.strip()
        val_str = val_raw.strip()
        if indent == 0:
            if not val_str:
                nested: dict[str, Any] = {}
                meta[key] = nested
                current_nested = nested
            else:
                meta[key] = _parse_yaml_scalar(val_str)
                current_nested = None
        elif current_nested is not None:
            current_nested[key] = _parse_yaml_scalar(val_str)

    return meta, body


def extract_sliders(body_markdown: str) -> dict[str, float]:
    """Parse trait slider floats (`key=0.75`) from Section 2 of the persona body."""
    sliders: dict[str, float] = {}
    for line in body_markdown.splitlines():
        if "=" not in line:
            continue
        for k, v in _SLIDER_KV_RE.findall(line):
            sliders[k] = round(max(0.0, min(1.0, float(v))), 2)
    return sliders


def update_slider_in_markdown(raw_markdown: str, slider_key: str, new_value: float) -> str:
    """Update or insert a numeric slider value cleanly inside Section 2 without disturbing core prose."""
    clamped = round(max(0.0, min(1.0, float(new_value))), 2)
    formatted = f"{slider_key}={clamped:.2f}"
    pattern = re.compile(rf"\b{re.escape(slider_key)}=[01](?:\.\d{{1,2}})?\b")
    if pattern.search(raw_markdown):
        return pattern.sub(formatted, raw_markdown, count=1)

    lines = raw_markdown.splitlines()
    for idx, line in enumerate(lines):
        if line.strip().startswith("- Turn Pacing:") or line.strip().startswith("- Communication:"):
            lines[idx] = f"{line.rstrip()} | {formatted}"
            return "\n".join(lines) + ("\n" if raw_markdown.endswith("\n") else "")
    return raw_markdown.rstrip() + f"\n- Communication: {formatted}\n"


def compile_persona_prompt(body_or_raw_markdown: str, max_chars: int = 3000) -> str:
    """Return metadata-free persona instructions capped cleanly within `max_chars`."""
    _, body = parse_frontmatter_and_body(body_or_raw_markdown)
    text = body.strip()
    if len(text) <= max_chars:
        return text
    return text[: max_chars - 1].rstrip() + "…"


def parse_persona_markdown(
    raw_markdown: str,
    fallback_id: str,
    is_built_in: bool = False,
) -> ParsedPersona:
    """Parse complete persona Markdown into validated structure and stripped prompt."""
    meta, body = parse_frontmatter_and_body(raw_markdown)
    persona_id = str(meta.get("id") or fallback_id).strip().lower()
    name = str(meta.get("name") or persona_id.replace("_", " ").title()).strip()
    accent_raw = str(meta.get("ui_accent") or "#14B8A6").strip()
    ui_accent = accent_raw if _HEX_ACCENT_RE.match(accent_raw) else "#14B8A6"
    temp = clamp_temperature_hint(meta.get("temperature_hint"), default=0.45)

    evo_raw = meta.get("evolution") if isinstance(meta.get("evolution"), dict) else {}
    evolution = {
        "enabled": bool(evo_raw.get("enabled", True)),
        "auto_drift_sliders": list(evo_raw.get("auto_drift_sliders") or DEFAULT_AUTO_DRIFT_SLIDERS),
        "max_step_delta": float(evo_raw.get("max_step_delta", 0.05)),
        "max_total_auto_drift": float(evo_raw.get("max_total_auto_drift", 0.15)),
        "approval_required_sliders": list(evo_raw.get("approval_required_sliders") or DEFAULT_APPROVAL_SLIDERS),
    }

    role_match = _ROLE_LINE_RE.search(body)
    description = role_match.group(1).strip() if role_match else f"{name} adaptive persona"
    if len(description) > 160:
        description = description[:157].rstrip() + "..."

    compiled = compile_persona_prompt(body, max_chars=3000)
    return ParsedPersona(
        persona_id=persona_id,
        name=name,
        is_built_in=is_built_in,
        ui_accent=ui_accent,
        temperature_hint=temp,
        description=description,
        protected_core=list(meta.get("protected_core") or sorted(PROTECTED_CORE_KEYS)),
        evolution=evolution,
        sliders=extract_sliders(body),
        body_markdown=body,
        compiled_prompt=compiled,
        raw_markdown=raw_markdown,
    )


def build_markdown_from_fields(
    persona_id: str,
    name: str,
    instructions: str,
    ui_accent: str = "#14B8A6",
    temperature_hint: float = 0.45,
) -> str:
    """Wrap plain custom instructions into a valid frontmatter `.md` persona document if needed."""
    clean_instr = (instructions or "").strip()
    if _FRONTMATTER_RE.match(clean_instr):
        return clean_instr
    safe_accent = ui_accent if _HEX_ACCENT_RE.match(ui_accent) else "#14B8A6"
    safe_temp = clamp_temperature_hint(temperature_hint)
    safe_name = name.replace('"', "'").strip() or "Custom Persona"
    return (
        "---\n"
        f"id: {persona_id}\n"
        f"name: \"{safe_name}\"\n"
        f"ui_accent: \"{safe_accent}\"\n"
        f"temperature_hint: {safe_temp:.2f}\n"
        "protected_core: [identity, honesty_rule, non_human_boundary]\n"
        "evolution:\n"
        "  enabled: true\n"
        "  auto_drift_sliders: [verbosity, warmth, formality, humour, emoji_use, question_freq, clarify_first, directness]\n"
        "  max_step_delta: 0.05\n"
        "  max_total_auto_drift: 0.15\n"
        "  approval_required_sliders: [skepticism, disagreement_willingness, empathy, assertiveness, creativity]\n"
        "---\n\n"
        f"# Persona: {safe_name}\n"
        "## 1. Identity & Roots\n"
        f"- Role: {clean_instr}\n"
        "- Roots: Stay Personal Agentic OS on the user's device; consciously remain an AI and stay honest.\n\n"
        "## 2. Trait Sliders (0.0=off · 0.3=low · 0.5=balanced · 0.7=high · 0.9+=dominant)\n"
        "- Communication: warmth=0.60 | formality=0.50 | directness=0.70 | verbosity=0.35 | humour=0.40 | emoji_use=0.20 | question_freq=0.35\n"
        "- Social & Emotional: empathy=0.65 | skepticism=0.60 | assertiveness=0.60 | disagreement_willingness=0.60 | creativity=0.55\n"
        "- Turn Pacing: turn_restraint=0.80 | clarify_first=0.70 | monologue_limit=0.80\n"
    )


@lru_cache(maxsize=1)
def _load_builtin_personas_cached() -> dict[str, ParsedPersona]:
    """Read and cache all shipped `.md` personas from `backend/app/personas_data/`."""
    builtins: dict[str, ParsedPersona] = {}
    if not PERSONAS_DIR.is_dir():
        return builtins
    for path in sorted(PERSONAS_DIR.glob("*.md")):
        raw = path.read_text(encoding="utf-8")
        parsed = parse_persona_markdown(raw, fallback_id=path.stem, is_built_in=True)
        builtins[parsed.persona_id] = parsed
    return builtins


def load_builtin_personas() -> dict[str, ParsedPersona]:
    """Return built-in `.md` personas (shallow copy of cached immutable parses)."""
    return dict(_load_builtin_personas_cached())


async def get_user_persona(
    settings: Settings,
    user_id: str,
    persona_id: str,
) -> ParsedPersona | None:
    """Fetch user's customized `.md` persona override or fall back to built-in `.md`."""
    norm_id = (persona_id or "").strip().lower()
    if not norm_id:
        return None
    builtins = load_builtin_personas()
    is_builtin = norm_id in builtins

    async with get_db(settings.db_path) as conn:
        async with conn.execute(
            "SELECT raw_markdown, is_built_in FROM user_personas WHERE user_id = ? AND persona_id = ?",
            (user_id, norm_id),
        ) as cur:
            row = await cur.fetchone()
    if row:
        return parse_persona_markdown(
            row["raw_markdown"],
            fallback_id=norm_id,
            is_built_in=bool(row["is_built_in"] or is_builtin),
        )
    return builtins.get(norm_id)


async def list_user_personas(settings: Settings, user_id: str) -> list[ParsedPersona]:
    """Return all built-in personas merged with user overrides and user-created `.md` personas."""
    merged = load_builtin_personas()
    async with get_db(settings.db_path) as conn:
        async with conn.execute(
            "SELECT persona_id, is_built_in, raw_markdown FROM user_personas WHERE user_id = ? ORDER BY updated_at DESC",
            (user_id,),
        ) as cur:
            rows = await cur.fetchall()

    for row in rows:
        pid = row["persona_id"]
        merged[pid] = parse_persona_markdown(
            row["raw_markdown"],
            fallback_id=pid,
            is_built_in=bool(row["is_built_in"] or pid in merged),
        )
    return list(merged.values())


async def upsert_user_persona(
    settings: Settings,
    user_id: str,
    persona_id: str,
    raw_markdown: str,
    is_built_in: bool | None = None,
) -> ParsedPersona:
    """Validate and save user's `.md` persona definition or evolved override."""
    norm_id = re.sub(r"[^a-z0-9_-]+", "_", (persona_id or "custom").strip().lower()).strip("_") or "custom"
    builtins = load_builtin_personas()
    built_in_flag = is_built_in if is_built_in is not None else (norm_id in builtins)
    parsed = parse_persona_markdown(raw_markdown, fallback_id=norm_id, is_built_in=built_in_flag)
    now_iso = utc_now_iso()

    async with get_db(settings.db_path) as conn:
        await conn.execute(
            """
            INSERT INTO user_personas (user_id, persona_id, name, is_built_in, raw_markdown, updated_at)
            VALUES (?, ?, ?, ?, ?, ?)
            ON CONFLICT(user_id, persona_id) DO UPDATE SET
                name = excluded.name,
                raw_markdown = excluded.raw_markdown,
                updated_at = excluded.updated_at
            """,
            (user_id, norm_id, parsed.name, int(built_in_flag), parsed.raw_markdown, now_iso),
        )
        await conn.commit()
    return parsed


async def delete_user_persona_override(settings: Settings, user_id: str, persona_id: str) -> bool:
    """Delete a custom persona or reset a built-in override back to baseline."""
    norm_id = (persona_id or "").strip().lower()
    async with get_db(settings.db_path) as conn:
        cur = await conn.execute(
            "DELETE FROM user_personas WHERE user_id = ? AND persona_id = ?",
            (user_id, norm_id),
        )
        await conn.commit()
        return cur.rowcount > 0
