"""Background TTL Reaper for Ephemeral Uploads, Workspace Files, Artifacts, and Expired Sessions."""

import contextlib
import time
from pathlib import Path
from typing import Any

from .config import Settings
from .db import get_db
from .doc_digest import (
    distill_image_to_markdown,
    distill_pdf_to_markdown,
    find_existing_digest_for_attachment,
    sanitize_digest_slug,
)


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


async def _collect_pre_delete_att_context(conn: Any, row: Any) -> tuple[str, str]:
    """Read linked user prompt and assistant analysis before starting DB write deletions."""
    conv_id = row["conversation_id"]
    msg_id = row["message_id"]
    if not msg_id or not conv_id:
        return "", ""
    async with conn.execute(
        "SELECT content_text, created_at FROM messages WHERE id = ? AND conversation_id = ?",
        (msg_id, conv_id),
    ) as mcur:
        umsg = await mcur.fetchone()
    if not umsg:
        return "", ""
    prompt_txt = umsg["content_text"] or ""
    async with conn.execute(
        """
        SELECT content_text FROM messages
        WHERE conversation_id = ? AND role = 'assistant' AND created_at >= ?
        ORDER BY created_at ASC LIMIT 1
        """,
        (conv_id, umsg["created_at"]),
    ) as acur:
        amsg = await acur.fetchone()
    return prompt_txt, (amsg["content_text"] or "" if amsg else "")


async def _ensure_attachment_digest_before_delete(
    settings: Settings,
    row: dict[str, Any],
    prompt_txt: str,
    asst_txt: str,
) -> bool:
    """Convert any still-undigested PDF or image attachment into a persistent .md digest before purging."""
    user_id = row["user_id"]
    att_id = row["id"]
    if find_existing_digest_for_attachment(settings, user_id, att_id) is not None:
        return False

    mime = (row["mime_type"] or "").lower()
    raw_path = Path(row["storage_path"]) if row["storage_path"] else None
    conv_id = row["conversation_id"]

    if mime == "application/pdf" and raw_path and raw_path.is_file():
        await distill_pdf_to_markdown(
            settings=settings,
            user_id=user_id,
            pdf_source=raw_path,
            filename=row["filename"] or raw_path.name,
            ref_id=att_id,
            source_tag="pre_expiry_archive",
            source_conversation_id=conv_id,
        )
        return True

    await distill_image_to_markdown(
        settings=settings,
        user_id=user_id,
        attachment_id=att_id,
        filename=row["filename"] or "image.jpg",
        width=int(row["width"] or 0),
        height=int(row["height"] or 0),
        prompt_text=prompt_txt,
        model_understanding=asst_txt,
        source_conversation_id=conv_id,
    )
    return True


async def _ensure_pdf_digest_for_path(
    settings: Settings,
    user_id: str,
    pdf_path: Path,
    source_tag: str,
    conv_id: str | None = None,
) -> bool:
    """Convert an expiring workspace/artifact PDF into digests/pdf_<slug>.md if not already converted."""
    if not pdf_path.is_file() or pdf_path.suffix.lower() != ".pdf":
        return False
    slug = sanitize_digest_slug(pdf_path.name)
    digests_dir = (settings.workspace_dir / user_id / "digests").resolve()
    if digests_dir.is_dir() and any(digests_dir.glob(f"pdf_{slug}*.md")):
        return False
    await distill_pdf_to_markdown(
        settings=settings,
        user_id=user_id,
        pdf_source=pdf_path,
        filename=pdf_path.name,
        source_tag=source_tag,
        source_conversation_id=conv_id,
    )
    return True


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
    digests_generated = 0

    uploads_root = settings.uploads_dir.resolve()
    workspace_root = settings.workspace_dir.resolve()

    # Phase A: backfill legacy TTLs and read expired targets (commit cleanly so memory upserts never lock).
    att_jobs: list[tuple[dict[str, Any], str, str]] = []
    art_jobs: list[dict[str, Any]] = []
    async with get_db(settings.db_path) as conn:
        await conn.execute(
            "UPDATE attachments SET expires_at = ? WHERE expires_at IS NULL",
            (default_expiry,),
        )
        await conn.execute(
            "UPDATE artifacts SET expires_at = ? WHERE expires_at IS NULL",
            (default_expiry,),
        )
        await conn.commit()

        async with conn.execute(
            """
            SELECT id, user_id, conversation_id, message_id, filename, mime_type,
                   width, height, storage_path, nim_compressed_path
            FROM attachments
            WHERE expires_at IS NOT NULL AND expires_at <= ?
            """,
            (now_ts,),
        ) as cur:
            for r in await cur.fetchall():
                d = dict(r)
                p_txt, a_txt = await _collect_pre_delete_att_context(conn, d)
                att_jobs.append((d, p_txt, a_txt))

        async with conn.execute(
            "SELECT id, user_id, conversation_id, rel_path FROM artifacts WHERE expires_at IS NOT NULL AND expires_at <= ?",
            (now_ts,),
        ) as cur:
            art_jobs = [dict(r) for r in await cur.fetchall()]

    # Phase B: convert undigested expiring attachments & PDF artifacts to persistent .md BEFORE unlinking.
    for row, p_txt, a_txt in att_jobs:
        with contextlib.suppress(Exception):
            if await _ensure_attachment_digest_before_delete(settings, row, p_txt, a_txt):
                digests_generated += 1
    for row in art_jobs:
        if row.get("rel_path"):
            user_ws = (workspace_root / row["user_id"]).resolve()
            with contextlib.suppress(Exception):
                if await _ensure_pdf_digest_for_path(
                    settings,
                    row["user_id"],
                    user_ws / row["rel_path"],
                    source_tag="pre_expiry_artifact",
                    conv_id=row.get("conversation_id"),
                ):
                    digests_generated += 1

    # Phase C: unlink expired files and remove DB rows cleanly.
    async with get_db(settings.db_path) as conn:
        for row, _, _ in att_jobs:
            if row["storage_path"]:
                _safe_unlink(Path(row["storage_path"]), uploads_root)
            if row["nim_compressed_path"]:
                _safe_unlink(Path(row["nim_compressed_path"]), uploads_root)
            await conn.execute("DELETE FROM attachments WHERE id = ?", (row["id"],))
            removed_attachments += 1

        for row in art_jobs:
            user_ws = (workspace_root / row["user_id"]).resolve()
            if row["rel_path"]:
                _safe_unlink(user_ws / row["rel_path"], user_ws)
            await conn.execute("DELETE FROM artifacts WHERE id = ?", (row["id"],))
            removed_artifacts += 1

        cur = await conn.execute("DELETE FROM sessions WHERE expires_at <= ?", (now_ts,))
        removed_sessions = cur.rowcount or 0
        await conn.commit()

    # 4. Walk per-user workspaces for any stale non-git/non-digest files past file_ttl_hours
    if workspace_root.is_dir():
        for user_dir in workspace_root.iterdir():
            if not user_dir.is_dir():
                continue
            resolved_user = user_dir.resolve()
            if not resolved_user.is_relative_to(workspace_root):
                continue
            user_id = resolved_user.name
            for file_path in list(resolved_user.rglob("*")):
                if not file_path.is_file():
                    continue
                with contextlib.suppress(ValueError):
                    rel_parts = file_path.relative_to(resolved_user).parts
                    if ".git" in rel_parts or (rel_parts and rel_parts[0] == "digests"):
                        continue
                    st = file_path.stat()
                    if st.st_mtime <= cutoff_mtime:
                        with contextlib.suppress(Exception):
                            if await _ensure_pdf_digest_for_path(
                                settings,
                                user_id,
                                file_path,
                                source_tag="pre_expiry_workspace",
                            ):
                                digests_generated += 1
                        if _safe_unlink(file_path, resolved_user):
                            removed_workspace_files += 1
            # Prune empty subdirs while preserving user workspace root, artifacts/, and digests/
            for subdir in sorted(resolved_user.rglob("*"), reverse=True):
                if not subdir.is_dir():
                    continue
                if subdir in (resolved_user / "artifacts", resolved_user / "digests"):
                    continue
                with contextlib.suppress(ValueError, OSError):
                    rel_sub_parts = subdir.relative_to(resolved_user).parts
                    if ".git" in rel_sub_parts or (rel_sub_parts and rel_sub_parts[0] == "digests"):
                        continue
                    if not any(subdir.iterdir()):
                        subdir.rmdir()

    return {
        "attachments": removed_attachments,
        "artifacts": removed_artifacts,
        "workspace_files": removed_workspace_files,
        "sessions": removed_sessions,
        "digests_generated": digests_generated,
    }
