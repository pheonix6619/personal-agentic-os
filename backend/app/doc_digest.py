"""Compact persistent Markdown digest generator for uploaded/generated PDFs and images."""

import io
import re
from pathlib import Path
from typing import Any

from .config import Settings
from .memory import upsert_memory
from .security import utc_now_iso

MAX_DIGEST_BODY_CHARS = 5000
MAX_PDF_EXTRACT_CHARS = 14000


def sanitize_digest_slug(raw_name: str, max_len: int = 36) -> str:
    """Return a filesystem-safe lowercase slug derived from filename/title."""
    stem = Path(raw_name or "document").stem
    cleaned = re.sub(r"[^a-zA-Z0-9]+", "_", stem.lower()).strip("_")
    return cleaned[:max_len] or "document"


def user_digests_dir(settings: Settings, user_id: str) -> Path:
    """Ensure and return persistent Markdown digests directory inside the user's workspace."""
    root = (settings.workspace_dir / user_id / "digests").resolve()
    root.mkdir(parents=True, exist_ok=True)
    return root


def find_existing_digest_for_attachment(
    settings: Settings,
    user_id: str,
    attachment_id: str,
) -> Path | None:
    """Locate an existing persistent digest file matching an attachment ID prefix."""
    short_id = re.sub(r"[^a-zA-Z0-9]", "", attachment_id)[:8]
    if not short_id:
        return None
    digests_dir = (settings.workspace_dir / user_id / "digests").resolve()
    if not digests_dir.is_dir():
        return None
    for candidate in digests_dir.glob(f"*_{short_id}.md"):
        if candidate.is_file():
            return candidate
    return None


def extract_pdf_text_blocks(
    pdf_source: bytes | Path,
    max_chars: int = MAX_PDF_EXTRACT_CHARS,
) -> tuple[int, str]:
    """Extract clean readable page-by-page text from a PDF without blooming RAM."""
    try:
        from pypdf import PdfReader
    except ImportError as exc:
        return 0, f"[pypdf unavailable: {exc}]"

    try:
        reader = (
            PdfReader(io.BytesIO(pdf_source))
            if isinstance(pdf_source, (bytes, bytearray))
            else PdfReader(str(pdf_source))
        )
        if getattr(reader, "is_encrypted", False):
            try:
                reader.decrypt("")
            except Exception:
                return len(reader.pages), "[Encrypted PDF — password required for text extraction]"

        page_count = len(reader.pages)
        chunks: list[str] = []
        used = 0
        for idx, page in enumerate(reader.pages, start=1):
            raw_txt = (page.extract_text() or "").strip()
            normalized = re.sub(r"[ \t]+", " ", raw_txt)
            normalized = re.sub(r"\n{3,}", "\n\n", normalized).strip()
            if not normalized:
                continue
            section = f"## Page {idx}\n{normalized}"
            remaining = max_chars - used
            if remaining <= 40:
                chunks.append(f"... [Truncated at {page_count} total pages]")
                break
            if len(section) > remaining:
                section = section[: remaining - 32].rstrip() + "\n... [Truncated]"
                chunks.append(section)
                break
            chunks.append(section)
            used += len(section) + 2

        if not chunks:
            return page_count, "[No selectable text found in PDF — scanned or vector-only pages]"
        return page_count, "\n\n".join(chunks)
    except Exception as exc:
        return 0, f"[PDF read error: {str(exc)[:180]}]"


def _strip_think_tags(text: str) -> str:
    return re.sub(r"<think>[\s\S]*?</think>", "", text or "", flags=re.IGNORECASE).strip()


async def distill_pdf_to_markdown(
    settings: Settings,
    user_id: str,
    pdf_source: bytes | Path,
    filename: str,
    ref_id: str = "",
    source_tag: str = "upload",
    source_conversation_id: str | None = None,
) -> dict[str, Any]:
    """Convert a PDF into a compact persistent .md digest and save a concise memory fact."""
    digests_dir = user_digests_dir(settings, user_id)
    slug = sanitize_digest_slug(filename)
    short_ref = re.sub(r"[^a-zA-Z0-9]", "", ref_id)[:8]
    digest_name = f"pdf_{slug}_{short_ref}.md" if short_ref else f"pdf_{slug}.md"
    digest_path = digests_dir / digest_name

    page_count, extracted = extract_pdf_text_blocks(pdf_source, max_chars=MAX_DIGEST_BODY_CHARS)
    safe_filename = Path(filename or "document.pdf").name[:120]
    md_doc = (
        f"# PDF Digest: {safe_filename}\n\n"
        f"- **Source**: {source_tag}\n"
        f"- **Pages**: {page_count}\n"
        f"- **Captured**: {utc_now_iso()}\n\n"
        f"{extracted.strip()[:MAX_DIGEST_BODY_CHARS]}\n"
    )
    digest_path.write_text(md_doc, encoding="utf-8")

    # Save concise searchable summary into persistent user memory.
    flat_preview = re.sub(r"\s+", " ", re.sub(r"^##\s*Page\s*\d+\s*", "", extracted, flags=re.MULTILINE)).strip()
    mem_val = f"PDF '{safe_filename}' ({page_count}p, digest: digests/{digest_name}): {flat_preview[:360]}"
    mem_key = f"pdf_{slug}_{short_ref}" if short_ref else f"pdf_{slug}"
    await upsert_memory(
        settings=settings,
        user_id=user_id,
        category="fact",
        mem_key=mem_key,
        value_text=mem_val,
        tags=f"pdf digest {slug}",
        confidence=0.95,
        source_conversation_id=source_conversation_id,
    )
    return {
        "digest_path": str(digest_path),
        "digest_rel_path": f"digests/{digest_name}",
        "page_count": page_count,
        "preview": extracted[:1500],
        "byte_size": digest_path.stat().st_size,
    }


async def distill_image_to_markdown(
    settings: Settings,
    user_id: str,
    attachment_id: str,
    filename: str,
    width: int = 0,
    height: int = 0,
    prompt_text: str = "",
    model_understanding: str = "",
    source_conversation_id: str | None = None,
) -> dict[str, Any]:
    """Persist structured VLM visual understanding into a compact .md digest + memory entry."""
    digests_dir = user_digests_dir(settings, user_id)
    slug = sanitize_digest_slug(filename or "image")
    short_id = re.sub(r"[^a-zA-Z0-9]", "", attachment_id)[:8] or "img"
    digest_name = f"img_{slug}_{short_id}.md"
    digest_path = digests_dir / digest_name

    clean_prompt = re.sub(r"\s+", " ", (prompt_text or "").strip())[:600]
    clean_body = _strip_think_tags(model_understanding)
    if len(clean_body) > MAX_DIGEST_BODY_CHARS:
        clean_body = clean_body[: MAX_DIGEST_BODY_CHARS - 20].rstrip() + "\n\n... [Truncated]"
    if not clean_body:
        clean_body = "_Visual binary archived; no detailed assistant analysis recorded before expiry._"

    safe_filename = Path(filename or "image.jpg").name[:120]
    dims = f"{width}x{height}" if width > 0 and height > 0 else "unknown"
    md_doc = (
        f"# Image Understanding Digest: {safe_filename}\n\n"
        f"- **Attachment ID**: `{attachment_id}`\n"
        f"- **Dimensions**: {dims}\n"
        f"- **Captured**: {utc_now_iso()}\n"
        f"- **User Query**: {clean_prompt or '(no prompt text)'}\n\n"
        f"## Visual Analysis & Extracted Details\n\n"
        f"{clean_body}\n"
    )
    digest_path.write_text(md_doc, encoding="utf-8")

    summary_src = re.sub(r"[#`*]+", " ", clean_body)
    summary_flat = re.sub(r"\s+", " ", summary_src).strip()
    mem_val = f"Image '{safe_filename}' ({dims}, digest: digests/{digest_name}): {summary_flat[:340]}"
    await upsert_memory(
        settings=settings,
        user_id=user_id,
        category="fact",
        mem_key=f"img_{slug}_{short_id}",
        value_text=mem_val,
        tags=f"image digest visual {slug}",
        confidence=0.92,
        source_conversation_id=source_conversation_id,
    )
    return {
        "digest_path": str(digest_path),
        "digest_rel_path": f"digests/{digest_name}",
        "byte_size": digest_path.stat().st_size,
    }
