"""Background TTL Reaper for Ephemeral Uploads, Workspace Files, Artifacts, and Expired Sessions."""

import contextlib
import time
from pathlib import Path
from typing import Any

from .config import Settings
from .db import get_db


def _safe_unlink(path: Path, allowed_root: Path | None = None) -> bool:
    """Unlink a regular file safely, optionally verifying containment inside allowed_root."""
    try:
        resolved = path.resolve()
        if allowed_root is not None and not resolved.is_relative_to(allowed_root.resolve()):
            return False
        if resolved.is_file():
            resolved.unlink()
            return True
    except OSError:
        return False
    return False


async def cleanup_expired_files(settings: Settings) -> dict[str, int]:
    """
    Remove expired attachments, artifacts, workspace deliverables, and stale sessions.
    Backfills missing expires_at on legacy DB rows so every stored file has a bounded TTL.
    """
    now_ts = int(time.time())
    ttl_seconds = max(3600, int(settings.file_ttl_hours) * 3600)
    default_expiry = now_ts + ttl_seconds
    cutoff_mtime = now_ts - ttl_seconds

    removed_attachments = 0
    removed_artifacts = 0
    removed_workspace_files = 0
    removed_sessions = 0

    uploads_root = settings.uploads_dir.resolve()
    workspace_root = settings.workspace_dir.resolve()

    async with get_db(settings.db_path) as conn:
        # Backfill legacy NULL expires_at once so pre-v7 files also honor TTL.
        await conn.execute(
            "UPDATE attachments SET expires_at = ? WHERE expires_at IS NULL",
            (default_expiry,),
        )
        await conn.execute(
            "UPDATE artifacts SET expires_at = ? WHERE expires_at IS NULL",
            (default_expiry,),
        )

        # 1. Expired image attachments
        async with conn.execute(
            "SELECT id, storage_path, nim_compressed_path FROM attachments WHERE expires_at IS NOT NULL AND expires_at <= ?",
            (now_ts,),
        ) as cur:
            expired_atts = await cur.fetchall()

        for row in expired_atts:
            if row["storage_path"]:
                _safe_unlink(Path(row["storage_path"]), uploads_root)
            if row["nim_compressed_path"]:
                _safe_unlink(Path(row["nim_compressed_path"]), uploads_root)
            await conn.execute("DELETE FROM attachments WHERE id = ?", (row["id"],))
            removed_attachments += 1

        # 2. Expired artifact records + files on disk
        async with conn.execute(
            "SELECT id, user_id, rel_path FROM artifacts WHERE expires_at IS NOT NULL AND expires_at <= ?",
            (now_ts,),
        ) as cur:
            expired_arts = await cur.fetchall()

        for row in expired_arts:
            user_ws = (workspace_root / row["user_id"]).resolve()
            if row["rel_path"]:
                _safe_unlink(user_ws / row["rel_path"], user_ws)
            await conn.execute("DELETE FROM artifacts WHERE id = ?", (row["id"],))
            removed_artifacts += 1

        # 3. Expired auth sessions
        cur = await conn.execute("DELETE FROM sessions WHERE expires_at <= ?", (now_ts,))
        removed_sessions = cur.rowcount or 0
        await conn.commit()

    # 4. Walk per-user workspaces for any stale non-git files past file_ttl_hours
    if workspace_root.is_dir():
        for user_dir in workspace_root.iterdir():
            if not user_dir.is_dir():
                continue
            resolved_user = user_dir.resolve()
            if not resolved_user.is_relative_to(workspace_root):
                continue
            for file_path in list(resolved_user.rglob("*")):
                if not file_path.is_file():
                    continue
                with contextlib.suppress(ValueError):
                    rel_parts = file_path.relative_to(resolved_user).parts
                    if ".git" in rel_parts:
                        continue
                    st = file_path.stat()
                    if st.st_mtime <= cutoff_mtime:
                        if _safe_unlink(file_path, resolved_user):
                            removed_workspace_files += 1
            # Prune empty subdirs while preserving user workspace root & artifacts/
            for subdir in sorted(resolved_user.rglob("*"), reverse=True):
                if not subdir.is_dir():
                    continue
                if subdir == resolved_user / "artifacts":
                    continue
                with contextlib.suppress(ValueError, OSError):
                    if ".git" in subdir.relative_to(resolved_user).parts:
                        continue
                    if not any(subdir.iterdir()):
                        subdir.rmdir()

    return {
        "attachments": removed_attachments,
        "artifacts": removed_artifacts,
        "workspace_files": removed_workspace_files,
        "sessions": removed_sessions,
    }
