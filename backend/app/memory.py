"""Structured persistent memory (indexed SQLite + FTS5 two-tier retrieval + async extraction)."""

import json
import re
import uuid
from typing import Any

import httpx

from .config import Settings
from .db import get_db
from .models_registry import list_ranked_models
from .security import resolve_user_nvidia_api_key, utc_now_iso

VALID_CATEGORIES = ("profile", "preference", "project", "fact", "task_note")

_MEMORY_CUE_RE = re.compile(
    r"\b(remember|bday|birthday|born|my name|call me|i am|i'm|prefer|favorite|favourite|"
    r"always|never|timezone|location|live in|work on|working on|project|stack|save this|note that)\b",
    re.IGNORECASE,
)

_STOPWORDS = {
    "the", "and", "for", "with", "that", "this", "from", "what", "when", "where",
    "which", "who", "how", "why", "are", "was", "were", "have", "has", "had",
    "you", "your", "about", "into", "please", "can", "could", "would", "should",
    "search", "find", "check", "look", "internet", "online", "web", "link", "links",
    "worth", "atleast", "least", "give", "tell", "explain", "show", "need", "want",
}


def normalize_mem_key(raw_key: str) -> str:
    """Normalize a memory key to lowercase snake_case for deterministic O(1) upserts."""
    cleaned = re.sub(r"[^a-z0-9]+", "_", raw_key.strip().lower()).strip("_")
    return cleaned[:64] or "general_note"


def should_extract_memory(user_text: str) -> bool:
    """Return True only when the user text contains durable memory/preference cues."""
    return bool(user_text and _MEMORY_CUE_RE.search(user_text))


async def upsert_memory(
    settings: Settings,
    user_id: str,
    category: str,
    mem_key: str,
    value_text: str,
    tags: str = "",
    pinned: bool = False,
    confidence: float = 1.0,
    source_conversation_id: str | None = None,
) -> dict[str, Any]:
    """Insert or update a structured memory item by (user_id, category, mem_key)."""
    cat = category if category in VALID_CATEGORIES else "fact"
    norm_key = normalize_mem_key(mem_key)
    val = value_text.strip()[:500]
    tag_str = " ".join(re.findall(r"[a-zA-Z0-9_.-]+", tags.lower()))[:200]
    now_iso = utc_now_iso()
    mem_id = str(uuid.uuid4())

    async with get_db(settings.db_path) as conn:
        await conn.execute(
            """
            INSERT INTO memory_items (
                id, user_id, category, mem_key, value_text, tags,
                confidence, pinned, source_conversation_id, created_at, updated_at
            ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            ON CONFLICT(user_id, category, mem_key) DO UPDATE SET
                value_text = excluded.value_text,
                tags = CASE WHEN excluded.tags != '' THEN excluded.tags ELSE memory_items.tags END,
                confidence = excluded.confidence,
                pinned = MAX(memory_items.pinned, excluded.pinned),
                source_conversation_id = COALESCE(excluded.source_conversation_id, memory_items.source_conversation_id),
                updated_at = excluded.updated_at
            """,
            (
                mem_id,
                user_id,
                cat,
                norm_key,
                val,
                tag_str,
                confidence,
                int(pinned),
                source_conversation_id,
                now_iso,
                now_iso,
            ),
        )
        await conn.commit()

        async with conn.execute(
            "SELECT * FROM memory_items WHERE user_id = ? AND category = ? AND mem_key = ?",
            (user_id, cat, norm_key),
        ) as cur:
            row = await cur.fetchone()
    return dict(row) if row else {}


def _build_weighted_fts_expr(query_text: str) -> str | None:
    """
    Build an FTS5 match expression combining exact 2-word phrases and prefix unigrams
    so relevant personal memory phrases rank strongly via weighted BM25.
    """
    tokens = [
        t
        for t in re.findall(r"[a-zA-Z0-9]+", (query_text or "").lower())
        if len(t) >= 2 and t not in _STOPWORDS
    ]
    if not tokens:
        return None

    clauses: list[str] = []
    # Add adjacent 2-word exact phrases first for sharp phrase matching
    for i in range(min(6, len(tokens) - 1)):
        clauses.append(f'"{tokens[i]} {tokens[i + 1]}"')
    # Add prefix terms for single keywords (>= 3 chars)
    seen_terms: set[str] = set()
    for t in tokens:
        if len(t) >= 3 and t not in seen_terms:
            seen_terms.add(t)
            clauses.append(f'"{t}"*')
            if len(seen_terms) >= 8:
                break
    if not clauses:
        clauses = [f'"{t}"*' for t in tokens[:4]]
    return " OR ".join(clauses)


async def list_memories(
    settings: Settings,
    user_id: str,
    category: str | None = None,
    query: str | None = None,
    limit: int = 100,
) -> list[dict[str, Any]]:
    """List or weighted-BM25 FTS5-search structured personal memories for a user."""
    async with get_db(settings.db_path) as conn:
        if query and query.strip():
            fts_expr = _build_weighted_fts_expr(query)
            if fts_expr:
                cat_clause = "AND m.category = ?" if category in VALID_CATEGORIES else ""
                params: list[Any] = [user_id, fts_expr]
                if cat_clause:
                    params.append(category)
                params.append(limit)
                async with conn.execute(
                    f"""
                    SELECT m.*, bm25(memory_fts, 3.0, 2.0, 1.5) AS bm25_score
                    FROM memory_fts f
                    JOIN memory_items m ON m.id = f.memory_id
                    WHERE m.user_id = ? AND memory_fts MATCH ? {cat_clause}
                    ORDER BY bm25_score ASC, m.pinned DESC, m.updated_at DESC
                    LIMIT ?
                    """,
                    tuple(params),
                ) as cur:
                    return [dict(r) for r in await cur.fetchall()]

        if category in VALID_CATEGORIES:
            async with conn.execute(
                """
                SELECT * FROM memory_items
                WHERE user_id = ? AND category = ?
                ORDER BY pinned DESC, updated_at DESC
                LIMIT ?
                """,
                (user_id, category, limit),
            ) as cur:
                return [dict(r) for r in await cur.fetchall()]

        async with conn.execute(
            """
            SELECT * FROM memory_items
            WHERE user_id = ?
            ORDER BY pinned DESC, updated_at DESC
            LIMIT ?
            """,
            (user_id, limit),
        ) as cur:
            return [dict(r) for r in await cur.fetchall()]


_CORE_PROFILE_TRIGGER_RE = re.compile(
    r"\b(me|my|mine|myself|i'm|i am|remember|recall|forgot|birthday|bday|dob|born|age|name|prefer|preference|profile|personal|about me|who am i)\b",
    re.IGNORECASE,
)


def _needs_core_profile(query_text: str) -> bool:
    """Only inject pinned/profile defaults when the prompt has personal or preference intent."""
    return bool(_CORE_PROFILE_TRIGGER_RE.search(query_text or ""))


async def retrieve_relevant_memories(
    settings: Settings,
    user_id: str,
    query_text: str,
    core_limit: int = 8,
    recall_limit: int = 5,
) -> list[dict[str, Any]]:
    """
    Token-lean personal memory retrieval:
      1. Exact-phrase + weighted BM25 FTS5 match (key=3.0, value=2.0, tags=1.5) for all queries.
      2. Pinned + profile/preference items ONLY when query intent is personal/self-referential
         so unrelated technical/web prompts carry zero unnecessary memory tokens.
    """
    selected: list[dict[str, Any]] = []
    seen_ids: set[str] = set()
    include_core = _needs_core_profile(query_text)

    async with get_db(settings.db_path) as conn:
        fts_expr = _build_weighted_fts_expr(query_text)
        if fts_expr:
            async with conn.execute(
                """
                SELECT m.*, bm25(memory_fts, 3.0, 2.0, 1.5) AS bm25_score
                FROM memory_fts f
                JOIN memory_items m ON m.id = f.memory_id
                WHERE m.user_id = ? AND memory_fts MATCH ?
                ORDER BY bm25_score ASC, m.confidence DESC, m.updated_at DESC, m.access_count DESC
                LIMIT ?
                """,
                (user_id, fts_expr, recall_limit),
            ) as cur:
                for r in await cur.fetchall():
                    d = dict(r)
                    if d["id"] not in seen_ids:
                        selected.append(d)
                        seen_ids.add(d["id"])

        if include_core and core_limit > 0:
            async with conn.execute(
                """
                SELECT * FROM memory_items
                WHERE user_id = ? AND (pinned = 1 OR category IN ('profile', 'preference'))
                ORDER BY pinned DESC, confidence DESC, updated_at DESC
                LIMIT ?
                """,
                (user_id, core_limit),
            ) as cur:
                for r in await cur.fetchall():
                    d = dict(r)
                    if d["id"] not in seen_ids:
                        selected.append(d)
                        seen_ids.add(d["id"])
                        if len(selected) >= core_limit + recall_limit:
                            break

        if seen_ids:
            now_iso = utc_now_iso()
            placeholders = ",".join("?" for _ in seen_ids)
            await conn.execute(
                f"""
                UPDATE memory_items
                SET access_count = access_count + 1, last_accessed_at = ?
                WHERE id IN ({placeholders})
                """,
                (now_iso, *seen_ids),
            )
            await conn.commit()

    return selected


def _escape_memory_text(raw: str) -> str:
    """Prevent XML tag breakout (`</user_memory_context>`) from untrusted memory values."""
    return (
        str(raw)
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\r", " ")
        .replace("\n", " ")
    )


def format_memory_system_prompt(items: list[dict[str, Any]]) -> str | None:
    """Format retrieved memories inside non-binding `<user_memory_context>` tags with recency & confidence."""
    if not items:
        return None
    lines = [
        "<user_memory_context>",
        "Recalled background context for this user (prefer explicit statements in the current turn if anything changed):",
    ]
    for item in items:
        conf = float(item.get("confidence", 1.0))
        updated = str(item.get("updated_at") or "")[:10] or "unknown"
        cat = _escape_memory_text(item.get("category", "fact"))
        key = _escape_memory_text(item.get("mem_key", "note"))
        val = _escape_memory_text(item.get("value_text", ""))
        lines.append(
            f"- [{cat}:{key} | confidence={conf:.2f} | updated={updated}] {val}"
        )
    lines.append("</user_memory_context>")
    return "\n".join(lines)


def _is_vague_memory_value(val: str) -> bool:
    """Reject vague pronouns or conversational fillers so junk like 'u know' is never persisted."""
    low = val.strip().lower()
    if len(low) < 4:
        return True
    vague_phrases = (
        "u know", "you know", "idk", "dont know", "don't know", "not sure",
        "maybe", "that", "this", "it", "something", "nothing", "??",
    )
    cleaned = re.sub(r"^(?:user(?:'s)?\s+(?:birthday|bday|name|preference)\s+is\s+)", "", low).strip(" .?!,;:")
    if not cleaned or cleaned in vague_phrases or any(p in cleaned for p in ("u know", "you know", "??")):
        return True
    return False


def _fallback_regex_extract(user_text: str) -> list[dict[str, Any]]:
    """Deterministic fallback extractor for concrete cues only (requires date/digit for birthdays)."""
    extracted: list[dict[str, Any]] = []
    month_or_digit = r"(?:jan|feb|mar|apr|may|jun|jul|aug|sep|oct|nov|dec|\d{1,4})"
    bday = re.search(
        rf"(?:bday|birthday)\s*(?:is|:)?\s*([^.!?\n]*?{month_or_digit}[^.!?\n]{{0,24}})",
        user_text,
        re.IGNORECASE,
    )
    if bday:
        val = bday.group(1).strip(" .,:;!?")
        if not _is_vague_memory_value(val):
            extracted.append(
                {
                    "category": "profile",
                    "key": "birthday",
                    "value_text": f"User's birthday is {val}",
                    "tags": "birthday bday personal",
                    "pinned": True,
                }
            )
    name = re.search(r"(?:my name is|call me)\s+([A-Za-z][A-Za-z0-9 _.-]{1,28})", user_text, re.IGNORECASE)
    if name:
        val = name.group(1).strip(" .,:;!?")
        if not _is_vague_memory_value(val):
            extracted.append(
                {
                    "category": "profile",
                    "key": "preferred_name",
                    "value_text": f"User prefers to be called {val}",
                    "tags": "name identity",
                    "pinned": True,
                }
            )
    return extracted


async def extract_and_store_memories_async(
    settings: Settings,
    client: httpx.AsyncClient,
    user_id: str,
    conversation_id: str,
    user_text: str,
    recent_context: str = "",
) -> list[dict[str, Any]]:
    """
    Run structured memory extraction asynchronously after a turn completes.
    Uses recent conversation turns so pronouns ('that is my real birthday') resolve to concrete values,
    and rejects vague phrases or fillers.
    """
    if not should_extract_memory(user_text):
        return []

    saved: list[dict[str, Any]] = []
    parsed_items: list[dict[str, Any]] = []

    api_key, _ = await resolve_user_nvidia_api_key(settings, user_id)
    if api_key:
        ranked = await list_ranked_models(settings, user_id=user_id)
        extractor_model = next(
            (m.model_id for m in ranked if m.status == "active" and m.circuit_state == "CLOSED" and not m.supports_vision),
            None,
        ) or next((m.model_id for m in ranked if m.status == "active" and m.circuit_state == "CLOSED"), None)

        if extractor_model:
            ctx_section = f"\nRecent context:\n{recent_context[:800]}\n" if recent_context else ""
            prompt = (
                "Extract ONLY unambiguous, concrete personal facts, preferences, or project attributes "
                "into strict JSON: {\"memories\": [{\"category\": \"profile|preference|project|fact|task_note\", "
                "\"key\": \"short_snake_case\", \"value_text\": \"concise concrete statement\", "
                "\"tags\": \"space separated keywords\", \"pinned\": true}]}. "
                "Resolve pronouns like 'that' from Recent context if clear. NEVER save vague fillers, questions, or unknowns (like 'u know'). "
                "If no concrete durable fact is stated, return {\"memories\": []}. Output JSON only."
                f"{ctx_section}\nLatest message: {user_text[:1200]}"
            )
            try:
                from .gateway import acquire_nim_rate_slot

                await acquire_nim_rate_slot(settings, user_id=user_id)
                resp = await client.post(
                    f"{settings.nvidia_base_url.rstrip('/')}/chat/completions",
                    headers={
                        "Authorization": f"Bearer {api_key}",
                        "Content-Type": "application/json",
                    },
                    json={
                        "model": extractor_model,
                        "messages": [{"role": "user", "content": prompt}],
                        "max_tokens": 256,
                        "temperature": 0.0,
                        "stream": False,
                    },
                    timeout=12.0,
                )
                if resp.status_code == 200:
                    raw = resp.json()["choices"][0]["message"].get("content") or ""
                    match = re.search(r"\{[\s\S]*\}", raw)
                    if match:
                        obj = json.loads(match.group(0))
                        if isinstance(obj.get("memories"), list):
                            parsed_items = obj["memories"]
            except Exception:
                parsed_items = []

    if not parsed_items:
        parsed_items = _fallback_regex_extract(f"{recent_context}\n{user_text}" if recent_context else user_text)

    for item in parsed_items[:4]:
        if not isinstance(item, dict) or not item.get("value_text"):
            continue
        val_text = str(item["value_text"]).strip()
        if _is_vague_memory_value(val_text):
            continue
        row = await upsert_memory(
            settings=settings,
            user_id=user_id,
            category=str(item.get("category", "fact")),
            mem_key=str(item.get("key") or item.get("mem_key") or "note"),
            value_text=val_text,
            tags=str(item.get("tags", "")),
            pinned=bool(item.get("pinned", item.get("category") in ("profile", "preference"))),
            source_conversation_id=conversation_id,
        )
        if row:
            saved.append(row)

    return saved
