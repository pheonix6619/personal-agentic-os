"""User Workspace File Listing and Safe Download Routes."""

import asyncio
import mimetypes
import time
from datetime import datetime, timezone
from urllib.parse import quote

from fastapi import APIRouter, Depends, HTTPException, Query, status
from fastapi.responses import FileResponse

from ..config import Settings, get_settings
from ..security import AuthenticatedUser, get_current_user
from ..tools import safe_workspace_path, user_workspace_root

router = APIRouter(prefix="/api/workspace", tags=["workspace"])

_IMAGE_EXTS = {".png", ".jpg", ".jpeg", ".webp", ".gif", ".svg"}


def _collect_workspace_files_sync(settings: Settings, user_id: str) -> list[dict]:
    root = user_workspace_root(settings, user_id)
    now_ts = int(time.time())
    ttl_seconds = max(3600, int(settings.file_ttl_hours) * 3600)
    items: list[dict] = []
    for path in root.rglob("*"):
        if not path.is_file():
            continue
        rel_parts = path.relative_to(root).parts
        if ".git" in rel_parts:
            continue
        rel = "/".join(rel_parts)
        is_persistent_digest = bool(rel_parts and rel_parts[0] == "digests")
        st = path.stat()
        exp_ts = int(st.st_mtime) + ttl_seconds
        if not is_persistent_digest and exp_ts <= now_ts:
            continue
        mime, _ = mimetypes.guess_type(path.name)
        items.append(
            {
                "path": rel,
                "filename": path.name,
                "byte_size": st.st_size,
                "mime_type": mime or "application/octet-stream",
                "is_image": path.suffix.lower() in _IMAGE_EXTS,
                "modified_at": datetime.fromtimestamp(st.st_mtime, tz=timezone.utc).isoformat(),
                "expires_at": "persistent" if is_persistent_digest else datetime.fromtimestamp(exp_ts, tz=timezone.utc).isoformat(),
                "download_url": f"/api/workspace/download?path={quote(rel, safe='/')}",
            }
        )
    items.sort(key=lambda item: item["modified_at"], reverse=True)
    return items[:200]


@router.get("/files")
async def list_workspace_files(
    user: AuthenticatedUser = Depends(get_current_user),
    settings: Settings = Depends(get_settings),
) -> dict:
    """List user-owned workspace files (including script/code outputs and images) within TTL."""
    items = await asyncio.to_thread(_collect_workspace_files_sync, settings, user.user_id)
    return {"files": items, "file_ttl_hours": settings.file_ttl_hours}


@router.get("/download")
async def download_workspace_file(
    path: str = Query(min_length=1, max_length=500),
    user: AuthenticatedUser = Depends(get_current_user),
    settings: Settings = Depends(get_settings),
) -> FileResponse:
    """Download any regular file safely confined within the authenticated user's workspace."""
    try:
        target = safe_workspace_path(settings, user.user_id, path)
    except ValueError as exc:
        raise HTTPException(status_code=status.HTTP_403_FORBIDDEN, detail=str(exc)) from exc

    rel_parts = target.relative_to(user_workspace_root(settings, user.user_id)).parts
    if ".git" in rel_parts:
        raise HTTPException(status_code=status.HTTP_403_FORBIDDEN, detail="Access to .git internals denied")
    if not target.is_file():
        raise HTTPException(status_code=status.HTTP_404_NOT_FOUND, detail="Workspace file not found")

    is_persistent_digest = bool(rel_parts and rel_parts[0] == "digests")
    ttl_seconds = max(3600, int(settings.file_ttl_hours) * 3600)
    if not is_persistent_digest and int(target.stat().st_mtime) + ttl_seconds <= int(time.time()):
        raise HTTPException(status_code=status.HTTP_410_GONE, detail="Workspace file expired")

    mime, _ = mimetypes.guess_type(target.name)
    return FileResponse(
        path=target,
        media_type=mime or "application/octet-stream",
        filename=target.name,
        headers={"X-Content-Type-Options": "nosniff"},
    )
