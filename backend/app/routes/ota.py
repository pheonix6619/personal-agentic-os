"""In-App Over-the-Air (OTA) Android APK Release Manifest, Upload, and Download Routes."""

import hashlib
import json
from pathlib import Path
from typing import Any

from fastapi import APIRouter, Depends, File, Form, HTTPException, UploadFile, status
from fastapi.responses import FileResponse

from ..config import Settings, get_settings
from ..security import AuthenticatedUser, get_current_user, record_audit_log, utc_now_iso

router = APIRouter(prefix="/api/app", tags=["ota"])

_MAX_APK_BYTES = 80 * 1024 * 1024


def _releases_dir(settings: Settings) -> Path:
    root = (settings.data_dir / "releases").resolve()
    root.mkdir(parents=True, exist_ok=True)
    return root


def _read_manifest(settings: Settings) -> dict[str, Any] | None:
    root = _releases_dir(settings)
    manifest_path = root / "manifest.json"
    if not manifest_path.is_file():
        return None
    try:
        data = json.loads(manifest_path.read_text(encoding="utf-8"))
        filename = Path(str(data.get("filename", ""))).name
        if not filename:
            return None
        apk_path = (root / filename).resolve()
        if not apk_path.is_relative_to(root) or not apk_path.is_file():
            return None
        data["apk_path"] = str(apk_path)
        return data
    except Exception:
        return None


@router.get("/latest")
async def get_latest_app_release(settings: Settings = Depends(get_settings)) -> dict:
    """Return latest published Android release metadata for OTA update checks."""
    manifest = _read_manifest(settings)
    if not manifest:
        return {"available": False}
    return {
        "available": True,
        "version_code": int(manifest["version_code"]),
        "version_name": str(manifest["version_name"]),
        "sha256": str(manifest["sha256"]),
        "byte_size": int(manifest["byte_size"]),
        "release_notes": str(manifest.get("release_notes") or ""),
        "published_at": str(manifest.get("published_at") or ""),
        "download_url": "/api/app/download",
    }


@router.get("/download")
async def download_latest_app_release(settings: Settings = Depends(get_settings)) -> FileResponse:
    """Download the currently active OTA APK package."""
    manifest = _read_manifest(settings)
    if not manifest:
        raise HTTPException(status_code=status.HTTP_404_NOT_FOUND, detail="No OTA release published yet")
    apk_path = Path(manifest["apk_path"])
    return FileResponse(
        path=apk_path,
        media_type="application/vnd.android.package-archive",
        filename=apk_path.name,
        headers={
            "X-Content-Type-Options": "nosniff",
            "ETag": f"\"{manifest['sha256']}\"",
            "Cache-Control": "no-cache",
        },
    )


@router.post("/release", status_code=status.HTTP_201_CREATED)
async def publish_app_release(
    file: UploadFile = File(...),
    version_code: int = Form(..., ge=1),
    version_name: str = Form(..., min_length=1, max_length=40),
    release_notes: str = Form(default="", max_length=2000),
    user: AuthenticatedUser = Depends(get_current_user),
    settings: Settings = Depends(get_settings),
) -> dict:
    """Publish an Android release APK for in-app OTA updates (owner role strictly required)."""
    if user.role != "owner":
        await record_audit_log(settings, user.user_id, "ota.publish", "denied_non_owner")
        raise HTTPException(status_code=status.HTTP_403_FORBIDDEN, detail="Only server owner can publish OTA releases")

    safe_ver = "".join(ch if ch.isalnum() or ch in "._-" else "_" for ch in version_name.strip())
    filename = f"PersonalAgenticOS-v{safe_ver}-vc{version_code}.apk"
    root = _releases_dir(settings)
    apk_dest = (root / filename).resolve()
    if not apk_dest.is_relative_to(root):
        raise HTTPException(status_code=status.HTTP_400_BAD_REQUEST, detail="Invalid release version name")

    # Stream uploaded APK in 1 MB chunks to avoid buffering 80 MB into 1 GB VPS RAM.
    tmp_apk = root / f"{filename}.tmp"
    hasher = hashlib.sha256()
    total_bytes = 0
    header_magic = b""
    try:
        with tmp_apk.open("wb") as out_fp:
            while True:
                chunk = await file.read(1024 * 1024)
                if not chunk:
                    break
                if len(header_magic) < 4:
                    header_magic += chunk[: 4 - len(header_magic)]
                total_bytes += len(chunk)
                if total_bytes > _MAX_APK_BYTES:
                    raise HTTPException(status_code=status.HTTP_413_CONTENT_TOO_LARGE, detail="APK exceeds 80 MB limit")
                hasher.update(chunk)
                out_fp.write(chunk)
        if total_bytes < 100 or not header_magic.startswith(b"PK\x03\x04"):
            raise HTTPException(status_code=status.HTTP_400_BAD_REQUEST, detail="Uploaded file is not a valid APK archive")
        tmp_apk.replace(apk_dest)
    except Exception:
        tmp_apk.unlink(missing_ok=True)
        raise

    sha256 = hasher.hexdigest()
    published_at = utc_now_iso()

    manifest = {
        "version_code": int(version_code),
        "version_name": version_name.strip(),
        "filename": filename,
        "sha256": sha256,
        "byte_size": total_bytes,
        "release_notes": release_notes.strip(),
        "published_at": published_at,
        "published_by": user.user_id,
    }
    tmp_manifest = root / "manifest.json.tmp"
    tmp_manifest.write_text(json.dumps(manifest, indent=2), encoding="utf-8")
    tmp_manifest.replace(root / "manifest.json")

    await record_audit_log(settings, user.user_id, "ota.publish", "success", resource=filename, detail=f"sha256={sha256[:12]}")
    return {
        "ok": True,
        "available": True,
        "version_code": manifest["version_code"],
        "version_name": manifest["version_name"],
        "sha256": sha256,
        "byte_size": total_bytes,
        "release_notes": manifest["release_notes"],
        "published_at": published_at,
        "download_url": "/api/app/download",
    }
