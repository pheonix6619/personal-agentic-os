"""Fast local liveness & memory health endpoint."""

from pathlib import Path

from fastapi import APIRouter, Depends, Response, status

from ..config import Settings, get_settings
from ..db import get_db

router = APIRouter(tags=["health"])


def read_process_rss_mb() -> float | None:
    """Read current process VmRSS from /proc/self/status when running on Linux."""
    status_file = Path("/proc/self/status")
    if not status_file.is_file():
        return None
    for line in status_file.read_text(encoding="utf-8", errors="ignore").splitlines():
        if line.startswith("VmRSS:"):
            parts = line.split()
            if len(parts) >= 2 and parts[1].isdigit():
                return round(int(parts[1]) / 1024.0, 2)
    return None


@router.get("/health")
async def health(response: Response, settings: Settings = Depends(get_settings)) -> dict:
    """Return local runtime, SQLite, RSS memory, and model-circuit summary."""
    try:
        async with get_db(settings.db_path) as conn:
            async with conn.execute("SELECT 1") as cur:
                await cur.fetchone()
            async with conn.execute(
                """
                SELECT
                    SUM(CASE WHEN status = 'active' AND circuit_state = 'CLOSED' THEN 1 ELSE 0 END) AS closed_cnt,
                    SUM(CASE WHEN circuit_state = 'OPEN' THEN 1 ELSE 0 END) AS open_cnt
                FROM model_registry
                """
            ) as cur:
                counts = await cur.fetchone()
    except Exception as exc:
        response.status_code = status.HTTP_503_SERVICE_UNAVAILABLE
        return {"status": "unhealthy", "detail": str(exc)}

    closed_cnt = int(counts["closed_cnt"] or 0) if counts else 0
    open_cnt = int(counts["open_cnt"] or 0) if counts else 0
    rss_mb = read_process_rss_mb()
    return {
        "status": "ok" if closed_cnt > 0 else "degraded",
        "sqlite": "ok",
        "rss_mb": rss_mb,
        "models_closed": closed_cnt,
        "models_open": open_cnt,
        "nvidia_key_configured": bool(settings.nvidia_api_key),
        "require_user_api_key": settings.require_user_api_key,
        "file_ttl_hours": settings.file_ttl_hours,
    }
