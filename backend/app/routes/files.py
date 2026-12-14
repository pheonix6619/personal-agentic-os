"""Image and PDF upload, Pillow compression, persistent .md digest generation, and authenticated file serving."""

import hashlib
import time
import uuid
from pathlib import Path

from fastapi import APIRouter, Depends, File, HTTPException, Request, UploadFile, status
from fastapi.responses import FileResponse

from ..config import Settings, get_settings
from ..db import get_db
from ..doc_digest import distill_pdf_to_markdown
from ..media import validate_and_prepare_image
from ..security import AuthenticatedUser, get_current_user, limiter, utc_now_iso

router = APIRouter(prefix="/api/files", tags=["files"])


def _is_pdf_upload(filename: str, content_type: str | None, raw: bytes) -> bool:
    ctype = (content_type or "").lower()
    ext = Path(filename or "").suffix.lower()
    return raw.lstrip()[:5] == b"%PDF-" or (ext == ".pdf" and "pdf" in (ctype or "application/pdf"))


@router.post("/upload", status_code=status.HTTP_201_CREATED)
@limiter.limit("20/minute")
async def upload_file(
    request: Request,
    file: UploadFile = File(...),
    user: AuthenticatedUser = Depends(get_current_user),
    settings: Settings = Depends(get_settings),
) -> dict:
    """Validate an uploaded image or PDF, generate persistent .md digest for PDFs, and store ephemeral raw media."""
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
    safe_name = Path(file.filename or "upload.bin").name[:120]
    now_iso = utc_now_iso()
    expires_at = int(time.time()) + max(3600, int(settings.file_ttl_hours) * 3600)

    if _is_pdf_upload(safe_name, file.content_type, raw):
        if raw.lstrip()[:5] != b"%PDF-":
            raise HTTPException(status_code=status.HTTP_422_UNPROCESSABLE_CONTENT, detail="Invalid PDF header")
        if not safe_name.lower().endswith(".pdf"):
            safe_name = f"{Path(safe_name).stem[:110]}.pdf"
        raw_dest = user_upload_dir / f"{att_id}.pdf"
        raw_dest.write_bytes(raw)
        sha256 = hashlib.sha256(raw).hexdigest()
        digest_info = await distill_pdf_to_markdown(
            settings=settings,
            user_id=user.user_id,
            pdf_source=raw_dest,
            filename=safe_name,
            ref_id=att_id,
            source_tag="chat_upload",
        )
        mime_type = "application/pdf"
        raw_bytes = len(raw)
        nim_bytes = digest_info["byte_size"]
        width = digest_info["page_count"]
        height = 0
        storage_path = str(raw_dest)
        digest_or_nim_path = digest_info["digest_path"]
        extra_meta = {
            "digest_rel_path": digest_info["digest_rel_path"],
            "page_count": digest_info["page_count"],
        }
    else:
        if safe_name.endswith(".bin"):
            safe_name = "upload.jpg"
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
        mime_type = processed.mime_type
        raw_bytes = processed.raw_bytes
        nim_bytes = processed.nim_bytes
        width = processed.width
        height = processed.height
        sha256 = processed.sha256
        storage_path = str(processed.raw_path)
        digest_or_nim_path = str(processed.nim_path)
        extra_meta = {}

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
                mime_type,
                raw_bytes,
                width,
                height,
                storage_path,
                digest_or_nim_path,
                sha256,
                now_iso,
                expires_at,
            ),
        )
        await conn.commit()

    return {
        "id": att_id,
        "filename": safe_name,
        "mime_type": mime_type,
        "raw_bytes": raw_bytes,
        "nim_bytes": nim_bytes,
        "width": width,
        "height": height,
        "expires_at": expires_at,
        "url": f"/api/files/{att_id}",
        **extra_meta,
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
