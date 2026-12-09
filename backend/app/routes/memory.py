"""Structured persistent memory management API routes."""

from fastapi import APIRouter, Depends, HTTPException, Query, status
from pydantic import BaseModel, Field

from ..config import Settings, get_settings
from ..db import get_db
from ..memory import VALID_CATEGORIES, list_memories, upsert_memory
from ..security import AuthenticatedUser, get_current_user, utc_now_iso

router = APIRouter(prefix="/api/memory", tags=["memory"])


class UpsertMemoryBody(BaseModel):
    """Create or update a structured memory entry."""

    category: str = Field(default="fact")
    key: str = Field(min_length=1, max_length=64)
    value_text: str = Field(min_length=1, max_length=500)
    tags: str = Field(default="", max_length=200)
    pinned: bool = Field(default=False)


class PatchMemoryBody(BaseModel):
    """Update value, tags, or pin status of an existing memory entry."""

    value_text: str | None = Field(default=None, min_length=1, max_length=500)
    tags: str | None = Field(default=None, max_length=200)
    pinned: bool | None = None


@router.get("")
async def get_memories(
    category: str | None = Query(default=None),
    q: str | None = Query(default=None, max_length=120),
    user: AuthenticatedUser = Depends(get_current_user),
    settings: Settings = Depends(get_settings),
) -> dict:
    """List or search structured persistent memories for the current user."""
    items = await list_memories(settings, user.user_id, category=category, query=q)
    return {"categories": list(VALID_CATEGORIES), "memories": items}


@router.post("", status_code=status.HTTP_201_CREATED)
async def create_or_update_memory(
    body: UpsertMemoryBody,
    user: AuthenticatedUser = Depends(get_current_user),
    settings: Settings = Depends(get_settings),
) -> dict:
    """Create or upsert a structured persistent memory keyed by (category, key)."""
    if body.category not in VALID_CATEGORIES:
        raise HTTPException(
            status_code=status.HTTP_400_BAD_REQUEST,
            detail=f"category must be one of {VALID_CATEGORIES}",
        )
    row = await upsert_memory(
        settings=settings,
        user_id=user.user_id,
        category=body.category,
        mem_key=body.key,
        value_text=body.value_text,
        tags=body.tags,
        pinned=body.pinned,
    )
    return {"memory": row}


@router.patch("/{memory_id}")
async def patch_memory(
    memory_id: str,
    body: PatchMemoryBody,
    user: AuthenticatedUser = Depends(get_current_user),
    settings: Settings = Depends(get_settings),
) -> dict:
    """Update an existing structured memory item."""
    async with get_db(settings.db_path) as conn:
        async with conn.execute(
            "SELECT * FROM memory_items WHERE id = ? AND user_id = ?",
            (memory_id, user.user_id),
        ) as cur:
            row = await cur.fetchone()
        if not row:
            raise HTTPException(status_code=status.HTTP_404_NOT_FOUND, detail="Memory not found")

        new_val = body.value_text.strip() if body.value_text is not None else row["value_text"]
        new_tags = body.tags.strip() if body.tags is not None else row["tags"]
        new_pinned = int(body.pinned) if body.pinned is not None else row["pinned"]
        await conn.execute(
            """
            UPDATE memory_items
            SET value_text = ?, tags = ?, pinned = ?, updated_at = ?
            WHERE id = ? AND user_id = ?
            """,
            (new_val, new_tags, new_pinned, utc_now_iso(), memory_id, user.user_id),
        )
        await conn.commit()
        async with conn.execute("SELECT * FROM memory_items WHERE id = ?", (memory_id,)) as cur:
            updated = await cur.fetchone()
    return {"memory": dict(updated)}


@router.delete("/{memory_id}")
async def delete_memory(
    memory_id: str,
    user: AuthenticatedUser = Depends(get_current_user),
    settings: Settings = Depends(get_settings),
) -> dict:
    """Delete a structured persistent memory item."""
    async with get_db(settings.db_path) as conn:
        cur = await conn.execute(
            "DELETE FROM memory_items WHERE id = ? AND user_id = ?",
            (memory_id, user.user_id),
        )
        await conn.commit()
    if cur.rowcount == 0:
        raise HTTPException(status_code=status.HTTP_404_NOT_FOUND, detail="Memory not found")
    return {"ok": True}
