"""Model registry, latency ranking, and health probe endpoints."""

from typing import Any

from fastapi import APIRouter, Depends, Request

from ..config import Settings, get_settings
from ..gateway import (
    UserNimQuotaExceeded,
    get_user_nim_quota_status,
    quota_exceeded_response,
    release_user_nim_turn,
    reserve_user_nim_turn,
)
from ..models_registry import (
    list_ranked_models,
    load_verified_catalog_report,
    probe_all_working_models,
    probe_next_stale_model,
    recent_rpm_count,
)
from ..security import AuthenticatedUser, get_current_user, limiter, resolve_user_nvidia_api_key

router = APIRouter(prefix="/api/models", tags=["models"])


@router.get("")
@router.get("/health")
async def get_models_health(
    user: AuthenticatedUser = Depends(get_current_user),
    settings: Settings = Depends(get_settings),
) -> dict:
    """Return models ordered fastest / lowest-latency healthy first, scoped to the calling user."""
    models = await list_ranked_models(settings, user_id=user.user_id)
    rpm = await recent_rpm_count(settings, user_id=user.user_id)
    return {
        "routing_mode": "auto_fastest_pinned",
        "rpm_last_60s": rpm,
        "quota": get_user_nim_quota_status(user.user_id, settings),
        "models": [
            {
                "rank": idx + 1,
                "model_id": m.model_id,
                "provider_id": m.provider_id,
                "display_name": m.display_name,
                "supports_vision": m.supports_vision,
                "supports_tool_calling": m.supports_tool_calling,
                "supports_structured_json": m.supports_structured_json,
                "context_window_tokens": m.context_window_tokens,
                "max_images_per_prompt": m.max_images_per_prompt,
                "status": m.status,
                "circuit_state": m.circuit_state,
                "ewma_ttft_ms": round(m.ewma_ttft_ms, 1) if m.ewma_ttft_ms is not None else None,
                "ewma_total_ms": round(m.ewma_total_ms, 1) if m.ewma_total_ms is not None else None,
                "last_probe_at": m.last_probe_at,
                "last_success_at": m.last_success_at,
                "last_error_code": m.last_error_code,
            }
            for idx, m in enumerate(models)
        ],
    }


@router.post("/probe")
@limiter.limit("20/minute")
async def trigger_single_probe(
    request: Request,
    user: AuthenticatedUser = Depends(get_current_user),
    settings: Settings = Depends(get_settings),
) -> Any:
    """Run a single RPM-safe 1-token latency probe on the stalest model using the caller's own API key."""
    try:
        reserve_user_nim_turn(user.user_id, settings, reserve_active=False)
    except UserNimQuotaExceeded as exc:
        return quota_exceeded_response(exc)
    client = request.app.state.http_client
    api_key, _ = await resolve_user_nvidia_api_key(settings, user.user_id)
    result = await probe_next_stale_model(settings, client, api_key=api_key, user_id=user.user_id)
    if not result:
        return {
            "model_id": "",
            "display_name": "",
            "status": "skipped",
            "latency_ms": None,
            "message": "No API key configured or no models available",
            "probe": {"skipped": "no_api_key_or_no_models"},
        }
    return {
        "model_id": result.get("model_id", ""),
        "display_name": result.get("display_name", ""),
        "status": str(result.get("status", "ok")),
        "latency_ms": result.get("latency_ms"),
        "message": result.get("detail") or result.get("skipped") or "",
        "probe": result,
    }


@router.post("/probe-all")
@limiter.limit("3/minute")
async def trigger_full_probe_sweep(
    request: Request,
    user: AuthenticatedUser = Depends(get_current_user),
    settings: Settings = Depends(get_settings),
) -> Any:
    """Ping all verified free-tier candidate models strictly using the caller's API key."""
    try:
        reserve_user_nim_turn(user.user_id, settings, reserve_active=True)
    except UserNimQuotaExceeded as exc:
        return quota_exceeded_response(exc)
    try:
        client = request.app.state.http_client
        api_key, _ = await resolve_user_nvidia_api_key(settings, user.user_id)
        report = await probe_all_working_models(settings, client, api_key=api_key, user_id=user.user_id)
        ranked = await list_ranked_models(settings, user_id=user.user_id)
        return {
            "report": report,
            "models_count": len(ranked),
        }
    finally:
        release_user_nim_turn(user.user_id)


@router.get("/quota")
async def get_models_quota(
    user: AuthenticatedUser = Depends(get_current_user),
    settings: Settings = Depends(get_settings),
) -> dict:
    """Return current user's rolling 60-second NVIDIA NIM quota & cooldown telemetry."""
    return get_user_nim_quota_status(user.user_id, settings)


@router.get("/catalog-report")
async def get_catalog_report(
    user: AuthenticatedUser = Depends(get_current_user),
    settings: Settings = Depends(get_settings),
) -> dict:
    """Return persisted verified free-tier vs excluded/non-free NIM catalog classification for caller."""
    return load_verified_catalog_report(settings, user_id=user.user_id)
