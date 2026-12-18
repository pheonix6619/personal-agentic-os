"""Persona catalog, custom Markdown override, evolution resolution, and rollback endpoints."""

from __future__ import annotations

from fastapi import APIRouter, Depends, HTTPException, status
from pydantic import BaseModel, Field

from ..config import Settings, get_settings
from ..persona_evolution import list_evolution_logs, resolve_pending_evolution, rollback_evolution
from ..personas import (
    ParsedPersona,
    build_markdown_from_fields,
    delete_user_persona_override,
    list_user_personas,
    upsert_user_persona,
)
from ..security import AuthenticatedUser, get_current_user

router = APIRouter(prefix="/api/personas", tags=["personas"])


class UpsertPersonaBody(BaseModel):
    """Save or update a Markdown persona override or custom persona."""

    name: str | None = Field(default=None, min_length=1, max_length=80)
    instructions: str | None = Field(default=None, max_length=6000)
    raw_markdown: str | None = Field(default=None, max_length=10000)
    ui_accent: str = Field(default="#14B8A6", max_length=16)
    temperature_hint: float = Field(default=0.45, ge=0.20, le=0.70)


class ResolveEvolutionBody(BaseModel):
    """Approve or reject a pending major slider shift."""

    log_id: str = Field(min_length=1, max_length=80)
    approve: bool


class RollbackEvolutionBody(BaseModel):
    """Undo a specific or latest auto-applied slider drift."""

    log_id: str | None = Field(default=None, max_length=80)


def _serialize_persona(p: ParsedPersona, pending_count: int = 0) -> dict:
    return {
        "id": p.persona_id,
        "name": p.name,
        "is_built_in": p.is_built_in,
        "ui_accent": p.ui_accent,
        "temperature_hint": p.temperature_hint,
        "description": p.description,
        "sliders": p.sliders,
        "compiled_instructions": p.compiled_prompt,
        "raw_markdown": p.raw_markdown,
        "pending_evolutions": pending_count,
    }


@router.get("")
async def get_personas(
    user: AuthenticatedUser = Depends(get_current_user),
    settings: Settings = Depends(get_settings),
) -> dict:
    """List shipped + user-customized `.md` personas and evolution history for the user."""
    personas = await list_user_personas(settings, user.user_id)
    logs = await list_evolution_logs(settings, user.user_id, limit=60)
    pending_counts: dict[str, int] = {}
    for entry in logs:
        if entry["status"] == "pending":
            pid = entry["persona_id"]
            pending_counts[pid] = pending_counts.get(pid, 0) + 1
    return {
        "personas": [_serialize_persona(p, pending_counts.get(p.persona_id, 0)) for p in personas],
        "evolution_log": logs,
    }


@router.put("/{persona_id}")
async def put_persona(
    persona_id: str,
    body: UpsertPersonaBody,
    user: AuthenticatedUser = Depends(get_current_user),
    settings: Settings = Depends(get_settings),
) -> dict:
    """Create or update a user's Markdown persona (or customize a built-in copy)."""
    if body.raw_markdown and body.raw_markdown.strip():
        raw_md = body.raw_markdown.strip()
    elif body.instructions and body.instructions.strip():
        raw_md = build_markdown_from_fields(
            persona_id=persona_id,
            name=body.name or persona_id,
            instructions=body.instructions,
            ui_accent=body.ui_accent,
            temperature_hint=body.temperature_hint,
        )
    else:
        raise HTTPException(
            status_code=status.HTTP_400_BAD_REQUEST,
            detail="Provide raw_markdown or instructions",
        )
    saved = await upsert_user_persona(settings, user.user_id, persona_id, raw_md)
    return {"persona": _serialize_persona(saved)}


@router.delete("/{persona_id}")
async def remove_persona_override(
    persona_id: str,
    user: AuthenticatedUser = Depends(get_current_user),
    settings: Settings = Depends(get_settings),
) -> dict:
    """Delete a custom persona or reset a built-in override to baseline."""
    removed = await delete_user_persona_override(settings, user.user_id, persona_id)
    if not removed:
        raise HTTPException(status_code=status.HTTP_404_NOT_FOUND, detail="Persona override not found")
    return {"deleted": True, "persona_id": persona_id.strip().lower()}


@router.post("/{persona_id}/evolve/resolve")
async def resolve_persona_evolution(
    persona_id: str,
    body: ResolveEvolutionBody,
    user: AuthenticatedUser = Depends(get_current_user),
    settings: Settings = Depends(get_settings),
) -> dict:
    """Approve or reject a pending major slider proposal."""
    resolved = await resolve_pending_evolution(
        settings=settings,
        user_id=user.user_id,
        persona_id=persona_id,
        log_id=body.log_id,
        approve=body.approve,
    )
    if not resolved:
        raise HTTPException(status_code=status.HTTP_404_NOT_FOUND, detail="Pending evolution entry not found")
    return {"entry": resolved}


@router.post("/{persona_id}/rollback")
async def rollback_persona_evolution(
    persona_id: str,
    body: RollbackEvolutionBody | None = None,
    user: AuthenticatedUser = Depends(get_current_user),
    settings: Settings = Depends(get_settings),
) -> dict:
    """One-tap rollback of the latest (or specified) auto-applied drift."""
    reverted = await rollback_evolution(
        settings=settings,
        user_id=user.user_id,
        persona_id=persona_id,
        log_id=body.log_id if body else None,
    )
    if not reverted:
        raise HTTPException(status_code=status.HTTP_404_NOT_FOUND, detail="No applied evolution entry to revert")
    return {"entry": reverted}
