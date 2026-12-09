"""Image upload, Pillow compression, and authenticated file serving routes."""

import time
import uuid
from pathlib import Path

from fastapi import APIRouter, Depends, File, HTTPException, Request, UploadFile, status
from fastapi.responses import FileResponse

from ..config import Settings, get_settings
from ..db import get_db
from ..media import validate_and_prepare_image
from ..security import AuthenticatedUser, get_current_user, limiter, utc_now_iso

router = APIRouter(prefix="/api/files", tags=["files"])


@router.post("/upload", status_code=status.HTTP_201_CREATED)
@limiter.limit("20/minute")
async def upload_image(
    request: Request,
    file: UploadFile = File(...),
    user: AuthenticatedUser = Depends(get_current_user),
    settings: Settings = Depends(get_settings),
) -> dict:
    """Validate, strip EXIF, compress an uploaded image for NIM, and persist metadata."""
    raw = await file.read(settings.max_upload_bytes + 1)
    if len(raw) > settings.max_upload_bytes:
        raise HTTPException(
            status_code=status.HTTP_413_CONTENT_TOO_LARGE,
            detail=f"Upload exceeds {settings.max_upload_bytes // (1024 * 1024)} MB limit",
        )
    if not raw:
        raise HTTPException(status_code=status.HTTP_400_BAD_REQUEST, detail="Empty upload")

    att_id = str(uuid.uuid4())
    user_upload_dir = (settings.uploads_dir / user.user_id).resolve()
    user_upload_dir.mkdir(parents=True, exist_ok=True)
    raw_dest = user_upload_dir / f"{att_id}.orig"
    nim_dest = user_upload_dir / f"{att_id}.nim.jpg"

    try:
        processed = await validate_and_prepare_image(
            raw_bytes=raw,
            raw_dest=raw_dest,
            nim_dest=nim_dest,
            target_nim_kb=settings.target_nim_image_kb,
        )
    except ValueError as exc:
        raise HTTPException(status_code=status.HTTP_422_UNPROCESSABLE_CONTENT, detail=str(exc)) from exc
    except Exception as exc:
        raise HTTPException(status_code=status.HTTP_400_BAD_REQUEST, detail=f"Invalid image: {exc}") from exc

    safe_name = Path(file.filename or "upload.jpg").name[:120]
    now_iso = utc_now_iso()
    expires_at = int(time.time()) + max(3600, int(settings.file_ttl_hours) * 3600)

    async with get_db(settings.db_path) as conn:
        await conn.execute(
            """
            INSERT INTO attachments (
                id, user_id, filename, mime_type, byte_size, width, height,
                storage_path, nim_compressed_path, sha256, created_at, expires_at
            ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            """,
            (
                att_id,
                user.user_id,
                safe_name,
                processed.mime_type,
                processed.raw_bytes,
                processed.width,
                processed.height,
                str(processed.raw_path),
                str(processed.nim_path),
                processed.sha256,
                now_iso,
                expires_at,
            ),
        )
        await conn.commit()

    return {
        "id": att_id,
        "filename": safe_name,
        "mime_type": processed.mime_type,
        "raw_bytes": processed.raw_bytes,
        "nim_bytes": processed.nim_bytes,
        "width": processed.width,
        "height": processed.height,
        "expires_at": expires_at,
        "url": f"/api/files/{att_id}",
    }


@router.get("/{attachment_id}")
async def get_uploaded_file(
    attachment_id: str,
    user: AuthenticatedUser = Depends(get_current_user),
    settings: Settings = Depends(get_settings),
) -> FileResponse:
    """Serve an uploaded image owned by the authenticated user."""
    async with get_db(settings.db_path) as conn:
        async with conn.execute(
            "SELECT * FROM attachments WHERE id = ? AND user_id = ?",
            (attachment_id, user.user_id),
        ) as cur:
            row = await cur.fetchone()

    if not row:
        raise HTTPException(status_code=status.HTTP_404_NOT_FOUND, detail="Attachment not found")

    if row["expires_at"] is not None and int(row["expires_at"]) <= int(time.time()):
        raise HTTPException(status_code=status.HTTP_410_GONE, detail="Uploaded file expired and was purged")

    file_path = Path(row["storage_path"])
    if not file_path.is_file():
        raise HTTPException(status_code=status.HTTP_404_NOT_FOUND, detail="File missing on disk")

    return FileResponse(
        path=file_path,
        media_type=row["mime_type"],
        headers={"X-Content-Type-Options": "nosniff", "Cache-Control": "private, max-age=86400"},
    )
