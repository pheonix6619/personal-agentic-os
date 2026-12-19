"""Modular, 1 GB RAM-safe Agent Tools (Workspace, bwrap Sandbox, Web, GitHub, PDF/XLSX/DOCX, Memory)."""

import asyncio
import csv
import json
import os
import re
import resource
import shutil
import sqlite3
import sysconfig
import time
import uuid
from dataclasses import dataclass, field
from pathlib import Path
from typing import Any

import httpx
from docx import Document as DocxDocument
from openpyxl import Workbook
try:
    import typst
except ImportError:  # pragma: no cover - optional on Android ARM64 test hosts
    typst = None

from .config import Settings
from .context_manager import retrieve_relevant_document_chunks
from .db import get_db
from .mcp_client import McpToolTarget, call_mcp_tool
from .memory import list_memories, upsert_memory
from .plugins_registry import blocked_tools_for_plugins, record_plugin_execution
from .security import utc_now_iso, validate_external_url
from .web_reach import reach_fetch, reach_fetch_batch, reach_search

# Serialize memory-spiky document compilation and sandbox invocations.
_doc_semaphore = asyncio.Semaphore(1)
_sandbox_semaphore = asyncio.Semaphore(1)


@dataclass(slots=True)
class ToolContext:
    """Execution context scoped strictly to one user and task."""

    settings: Settings
    http_client: httpx.AsyncClient
    user_id: str
    conversation_id: str
    task_id: str
    user_role: str = "member"
    mcp_targets: dict[str, McpToolTarget] = field(default_factory=dict)


def user_workspace_root(settings: Settings, user_id: str) -> Path:
    """Return and ensure the isolated workspace directory for this user."""
    root = (settings.workspace_dir / user_id).resolve()
    root.mkdir(parents=True, exist_ok=True)
    (root / "artifacts").mkdir(parents=True, exist_ok=True)
    return root


def safe_workspace_path(settings: Settings, user_id: str, rel_path: str) -> Path:
    """Resolve a path strictly confined inside the user's isolated workspace."""
    root = user_workspace_root(settings, user_id)
    cleaned = (rel_path or ".").lstrip("/")
    candidate = (root / cleaned).resolve()
    if not candidate.is_relative_to(root):
        raise ValueError("Path escapes user workspace boundary")
    return candidate


async def _register_artifact(
    ctx: ToolContext,
    file_path: Path,
    mime_type: str,
) -> dict[str, Any]:
    """Record a generated deliverable in SQLite for download."""
    root = user_workspace_root(ctx.settings, ctx.user_id)
    rel = str(file_path.relative_to(root))
    art_id = str(uuid.uuid4())
    size = file_path.stat().st_size
    expires_at = int(time.time()) + max(3600, int(ctx.settings.file_ttl_hours) * 3600)
    async with get_db(ctx.settings.db_path) as conn:
        safe_task_id: str | None = None
        if ctx.task_id and not ctx.task_id.startswith("chat:"):
            async with conn.execute("SELECT 1 FROM tasks WHERE id = ?", (ctx.task_id,)) as tcur:
                if await tcur.fetchone():
                    safe_task_id = ctx.task_id
        safe_conv_id: str | None = None
        if ctx.conversation_id:
            async with conn.execute("SELECT 1 FROM conversations WHERE id = ?", (ctx.conversation_id,)) as ccur:
                if await ccur.fetchone():
                    safe_conv_id = ctx.conversation_id
        await conn.execute(
            """
            INSERT INTO artifacts (id, task_id, conversation_id, user_id, filename, rel_path, mime_type, byte_size, created_at, expires_at)
            VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            """,
            (art_id, safe_task_id, safe_conv_id, ctx.user_id, file_path.name, rel, mime_type, size, utc_now_iso(), expires_at),
        )
        await conn.commit()
    return {
        "artifact_id": art_id,
        "filename": file_path.name,
        "rel_path": rel,
        "mime_type": mime_type,
        "byte_size": size,
        "expires_at": expires_at,
        "download_url": f"/api/artifacts/{art_id}/download",
    }


# ---------------------------------------------------------------------------
# Tool Implementations
# ---------------------------------------------------------------------------


async def tool_workspace_list(ctx: ToolContext, subpath: str = ".") -> str:
    target = safe_workspace_path(ctx.settings, ctx.user_id, subpath)
    if not target.exists():
        return f"Directory does not exist: {subpath}"
    if not target.is_dir():
        return f"Not a directory: {subpath}"
    entries = []
    for p in sorted(target.iterdir()):
        kind = "DIR " if p.is_dir() else "FILE"
        size = p.stat().st_size if p.is_file() else 0
        entries.append(f"{kind} {p.name} ({size} B)")
        if len(entries) >= 100:
            entries.append("... (truncated at 100 entries)")
            break
    return "\n".join(entries) if entries else "(empty workspace)"


async def tool_workspace_read(ctx: ToolContext, path: str, start_line: int = 1, end_line: int = 200) -> str:
    target = safe_workspace_path(ctx.settings, ctx.user_id, path)
    if not target.is_file():
        return f"File not found: {path}"
    if target.stat().st_size > 1_000_000:
        return "Error: file exceeds 1 MB text read limit"
    lines = target.read_text(encoding="utf-8", errors="replace").splitlines()
    s = max(1, start_line)
    e = min(len(lines), max(s, end_line))
    numbered = [f"{i}: {lines[i - 1]}" for i in range(s, e + 1)]
    return f"File: {path} (lines {s}-{e} of {len(lines)})\n" + "\n".join(numbered)


async def tool_workspace_search(ctx: ToolContext, query: str, subpath: str = ".") -> str:
    target = safe_workspace_path(ctx.settings, ctx.user_id, subpath)
    if not target.exists():
        return f"Path not found: {subpath}"
    rg_bin = shutil.which("rg") or "rg"
    proc = await asyncio.create_subprocess_exec(
        rg_bin, "-n", "--max-count", "30", "--max-filesize", "1M", "--", query, str(target),
        stdout=asyncio.subprocess.PIPE,
        stderr=asyncio.subprocess.PIPE,
    )
    out, err = await asyncio.wait_for(proc.communicate(), timeout=10)
    text = out.decode("utf-8", errors="replace").strip()
    if not text:
        return "No matches found." if proc.returncode in (0, 1) else f"Search error: {err.decode()}"
    root_prefix = str(user_workspace_root(ctx.settings, ctx.user_id)) + "/"
    return text.replace(root_prefix, "")[:6000]


async def tool_workspace_write(ctx: ToolContext, path: str, content: str) -> str:
    target = safe_workspace_path(ctx.settings, ctx.user_id, path)
    target.parent.mkdir(parents=True, exist_ok=True)
    if len(content.encode("utf-8")) > 2_000_000:
        return "Error: content exceeds 2 MB write cap"
    target.write_text(content, encoding="utf-8")
    return f"Wrote {len(content.encode('utf-8'))} bytes to {path}"


async def tool_workspace_edit(ctx: ToolContext, path: str, old_text: str, new_text: str) -> str:
    target = safe_workspace_path(ctx.settings, ctx.user_id, path)
    if not target.is_file():
        return f"File not found: {path}"
    original = target.read_text(encoding="utf-8", errors="replace")
    count = original.count(old_text)
    if count == 0:
        return "Error: old_text not found in file"
    if count > 1:
        return f"Error: old_text matched {count} times; provide more surrounding context"
    target.write_text(original.replace(old_text, new_text, 1), encoding="utf-8")
    return f"Edited {path} successfully"


async def tool_workspace_delete(ctx: ToolContext, path: str) -> str:
    target = safe_workspace_path(ctx.settings, ctx.user_id, path)
    root = user_workspace_root(ctx.settings, ctx.user_id)
    if target == root:
        return "Error: cannot delete workspace root"
    if not target.exists():
        return f"Path does not exist: {path}"
    if target.is_dir():
        shutil.rmtree(target)
    else:
        target.unlink()
    return f"Deleted {path}"


async def tool_workspace_git(
    ctx: ToolContext,
    action: str,
    subpath: str = ".",
    message: str = "",
    repo_url: str = "",
    paths: list[str] | None = None,
) -> str:
    """Run safe allowlisted Git operations inside the user's isolated workspace."""
    act = (action or "").strip().lower()
    allowed_actions = {"status", "init", "log", "diff", "branch", "add", "commit", "clone"}
    if act not in allowed_actions:
        return f"Error: unsupported git action '{act}'. Allowed: {', '.join(sorted(allowed_actions))}"

    git_bin = shutil.which("git")
    if not git_bin:
        return "Error: git binary is not installed on this host."

    target_dir = safe_workspace_path(ctx.settings, ctx.user_id, subpath or ".")
    git_env = {
        "PATH": "/usr/local/bin:/usr/bin:/bin",
        "HOME": "/tmp",
        "GIT_TERMINAL_PROMPT": "0",
        "GIT_CONFIG_NOSYSTEM": "1",
        "GIT_AUTHOR_NAME": "AgenticOS",
        "GIT_AUTHOR_EMAIL": "agent@local",
        "GIT_COMMITTER_NAME": "AgenticOS",
        "GIT_COMMITTER_EMAIL": "agent@local",
    }

    if act == "clone":
        url = (repo_url or "").strip()
        if not url.startswith("https://"):
            return "Error: clone requires a public https:// repository URL."
        try:
            validate_external_url(url)
        except Exception as exc:
            return f"Clone blocked by SSRF policy: {exc}"
        if target_dir.exists() and any(target_dir.iterdir()):
            return f"Error: target workspace path '{subpath}' already exists and is non-empty."
        target_dir.parent.mkdir(parents=True, exist_ok=True)
        cmd = [git_bin, "clone", "--depth=1", "--single-branch", "--config", "core.hooksPath=/dev/null", url, str(target_dir)]
    else:
        target_dir.mkdir(parents=True, exist_ok=True)
        if act == "init":
            cmd = [git_bin, "-C", str(target_dir), "init"]
        elif act == "status":
            cmd = [git_bin, "-C", str(target_dir), "status", "--short", "--branch"]
        elif act == "log":
            cmd = [git_bin, "-C", str(target_dir), "log", "--oneline", "-n", "15"]
        elif act == "diff":
            cmd = [git_bin, "-C", str(target_dir), "diff", "--stat"]
        elif act == "branch":
            cmd = [git_bin, "-C", str(target_dir), "branch", "-a"]
        elif act == "add":
            safe_items = []
            for p in (paths or ["."]):
                resolved = safe_workspace_path(ctx.settings, ctx.user_id, f"{subpath}/{p}" if subpath != "." else p)
                rel = resolved.relative_to(target_dir)
                safe_items.append("." if str(rel) == "." else str(rel))
            cmd = [git_bin, "-C", str(target_dir), "add", *safe_items]
        else:  # commit
            msg = (message or "Agentic OS workspace update").strip()[:200]
            cmd = [git_bin, "-C", str(target_dir), "commit", "-m", msg]

    try:
        proc = await asyncio.create_subprocess_exec(
            *cmd,
            stdout=asyncio.subprocess.PIPE,
            stderr=asyncio.subprocess.PIPE,
            env=git_env,
        )
        stdout_b, stderr_b = await asyncio.wait_for(proc.communicate(), timeout=20.0)
    except asyncio.TimeoutError:
        proc.kill()
        return f"git {act} timed out after 20s"
    except Exception as exc:
        return f"git {act} failed: {exc}"

    out = stdout_b.decode("utf-8", errors="replace").strip()
    err = stderr_b.decode("utf-8", errors="replace").strip()
    combined = "\n".join(p for p in [out, err] if p).strip() or f"git {act} exited with code {proc.returncode}"
    return combined[:6000]


async def tool_memory_search(ctx: ToolContext, query: str) -> str:
    rows = await list_memories(ctx.settings, ctx.user_id, query=query, limit=8)
    if not rows:
        return "No matching structured memories."
    return "\n".join(f"[{r['category']}:{r['mem_key']}] {r['value_text']}" for r in rows)


async def tool_memory_save(
    ctx: ToolContext, category: str, key: str, value_text: str, tags: str = "", pinned: bool = False
) -> str:
    row = await upsert_memory(
        ctx.settings,
        ctx.user_id,
        category=category,
        mem_key=key,
        value_text=value_text,
        tags=tags,
        pinned=pinned,
        source_conversation_id=ctx.conversation_id,
    )
    return f"Saved memory [{row['category']}:{row['mem_key']}] = {row['value_text']}"


async def tool_document_search(ctx: ToolContext, query: str, top_k: int = 4) -> str:
    chunks = retrieve_relevant_document_chunks(
        ctx.settings,
        ctx.user_id,
        query,
        top_k=min(6, max(1, int(top_k))),
        max_total_chars=3800,
    )
    if not chunks:
        return "No matching uploaded document digests found."
    blocks = [f"[{c.source_name} · chunk {c.chunk_index + 1} · score={c.score:.1f}]\n{c.content}" for c in chunks]
    return "\n\n".join(blocks)


async def tool_web_search(ctx: ToolContext, query: str, max_results: int = 5) -> str:
    return await reach_search(ctx.http_client, query, max_results=max_results)


async def tool_web_fetch(ctx: ToolContext, url: str, max_chars: int = 8000) -> str:
    return await reach_fetch(ctx.http_client, url, max_chars=max_chars)


async def tool_web_fetch_batch(
    ctx: ToolContext,
    urls: list[str],
    topic_query: str = "",
    min_success_ratio: float = 0.75,
    max_total_chars: int = 11000,
) -> str:
    return await reach_fetch_batch(
        ctx.http_client,
        urls=urls,
        topic_query=topic_query,
        min_success_ratio=min_success_ratio,
        max_total_chars=max_total_chars,
    )


async def tool_github_analyze(ctx: ToolContext, repo: str) -> str:
    """Analyze a public GitHub repo via GitHub REST API (zero disk bloat)."""
    m = re.match(r"^(?:https?://github\.com/)?([A-Za-z0-9_.-]+)/([A-Za-z0-9_.-]+?)(?:\.git|/.*)?$", repo.strip())
    if not m:
        return "Error: pass repo as 'owner/repo' or 'https://github.com/owner/repo'"
    owner, name = m.group(1), m.group(2)
    api_base = f"https://api.github.com/repos/{owner}/{name}"
    headers = {"Accept": "application/vnd.github+json", "User-Agent": "AgenticOS/1.0"}

    try:
        meta_r, tree_r, readme_r = await asyncio.gather(
            ctx.http_client.get(api_base, headers=headers, timeout=15.0),
            ctx.http_client.get(f"{api_base}/contents", headers=headers, timeout=15.0),
            ctx.http_client.get(f"{api_base}/readme", headers={**headers, "Accept": "application/vnd.github.raw+json"}, timeout=15.0),
        )
    except Exception as exc:
        return f"GitHub API error: {exc}"

    if meta_r.status_code != 200:
        return f"GitHub repo lookup failed: HTTP {meta_r.status_code} ({meta_r.text[:200]})"

    meta = meta_r.json()
    files = [f"{item['type']}: {item['name']}" for item in (tree_r.json() if tree_r.status_code == 200 else [])[:40]]
    readme_text = readme_r.text[:4000] if readme_r.status_code == 200 else "(No README found)"
    return (
        f"<untrusted_github_repo repo=\"{owner}/{name}\">\n"
        f"Description: {meta.get('description')}\n"
        f"Language: {meta.get('language')} | Stars: {meta.get('stargazers_count')} | License: {(meta.get('license') or {}).get('spdx_id')}\n"
        f"Default Branch: {meta.get('default_branch')} | Updated: {meta.get('pushed_at')}\n\n"
        f"Top-Level Entries:\n" + "\n".join(files) + "\n\n"
        f"README Excerpt:\n{readme_text}\n"
        f"</untrusted_github_repo>"
    )


def _escape_typst(text: str) -> str:
    return text.replace("\\", "\\\\").replace("#", "\\#").replace("$", "\\$").replace("@", "\\@")


async def tool_generate_pdf(ctx: ToolContext, filename: str, title: str, sections: list[dict[str, str]]) -> dict[str, Any]:
    """Generate a clean styled PDF inside workspace/artifacts/ using Typst."""
    safe_name = re.sub(r"[^a-zA-Z0-9_.-]+", "_", Path(filename).stem)[:64] or "report"
    out_path = safe_workspace_path(ctx.settings, ctx.user_id, f"artifacts/{safe_name}.pdf")

    doc_lines = [
        '#set page(paper: "a4", margin: 2cm)',
        '#set text(font: "DejaVu Sans", size: 10.5pt)',
        f'= {_escape_typst(title)}',
        f'_Generated {utc_now_iso()[:10]}_\n',
    ]
    for sec in sections[:40]:
        heading = str(sec.get("heading", "")).strip()
        body = str(sec.get("body", "")).strip()
        if heading:
            doc_lines.append(f'== {_escape_typst(heading)}')
        if body:
            doc_lines.append(_escape_typst(body) + "\n")

    source_bytes = "\n\n".join(doc_lines).encode("utf-8")

    if typst is None:
        raise RuntimeError("PDF generation requires typst to be installed in this runtime.")
    async with _doc_semaphore:
        pdf_bytes = await asyncio.to_thread(typst.compile, source_bytes)
        out_path.write_bytes(pdf_bytes)

    return await _register_artifact(ctx, out_path, "application/pdf")


async def tool_generate_xlsx(ctx: ToolContext, filename: str, sheets: list[dict[str, Any]]) -> dict[str, Any]:
    """Generate an Excel spreadsheet inside workspace/artifacts/ using openpyxl write_only mode."""
    safe_name = re.sub(r"[^a-zA-Z0-9_.-]+", "_", Path(filename).stem)[:64] or "workbook"
    out_path = safe_workspace_path(ctx.settings, ctx.user_id, f"artifacts/{safe_name}.xlsx")

    def _build() -> None:
        wb = Workbook(write_only=True)
        for idx, sh in enumerate(sheets[:10], 1):
            ws = wb.create_sheet(title=str(sh.get("name", f"Sheet{idx}"))[:31])
            for row in (sh.get("rows") or [])[:5000]:
                ws.append([str(c) if isinstance(c, (dict, list)) else c for c in row])
        wb.save(out_path)

    async with _doc_semaphore:
        await asyncio.to_thread(_build)
    return await _register_artifact(
        ctx, out_path, "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
    )


async def tool_generate_docx(ctx: ToolContext, filename: str, title: str, sections: list[dict[str, str]]) -> dict[str, Any]:
    """Generate a Word document inside workspace/artifacts/ using python-docx."""
    safe_name = re.sub(r"[^a-zA-Z0-9_.-]+", "_", Path(filename).stem)[:64] or "document"
    out_path = safe_workspace_path(ctx.settings, ctx.user_id, f"artifacts/{safe_name}.docx")

    def _build() -> None:
        doc = DocxDocument()
        doc.add_heading(title, level=1)
        for sec in sections[:40]:
            heading = str(sec.get("heading", "")).strip()
            body = str(sec.get("body", "")).strip()
            if heading:
                doc.add_heading(heading, level=2)
            if body:
                doc.add_paragraph(body)
        doc.save(out_path)

    async with _doc_semaphore:
        await asyncio.to_thread(_build)
    return await _register_artifact(
        ctx, out_path, "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
    )


_VISUAL_SCRIPT_RE = re.compile(r"<script\b[^>]*>[\s\S]*?</script\s*>", re.IGNORECASE)
_VISUAL_EMBED_RE = re.compile(r"</?(?:iframe|frame|frameset|object|embed|applet|base|link|meta)\b[^>]*>", re.IGNORECASE)
_VISUAL_ON_DQ_RE = re.compile(r'\s+on[a-zA-Z0-9_-]+\s*=\s*"[^"]*"', re.IGNORECASE)
_VISUAL_ON_SQ_RE = re.compile(r"\s+on[a-zA-Z0-9_-]+\s*=\s*'[^']*'", re.IGNORECASE)
_VISUAL_ON_UQ_RE = re.compile(r"\s+on[a-zA-Z0-9_-]+\s*=\s*[^\s>]+", re.IGNORECASE)
_VISUAL_BAD_URL_RE = re.compile(
    r"((?:href|xlink:href|src|action|formaction)\s*=\s*[\"']?\s*)(?:javascript|vbscript|data:text/html)\s*:[^\"'\s>]*",
    re.IGNORECASE,
)
_VISUAL_CSS_EXPR_RE = re.compile(r"expression\s*\([^)]*\)", re.IGNORECASE)
_VISUAL_CSS_URL_RE = re.compile(r"url\s*\(\s*[\"']?\s*(?:https?:|//|javascript:)[^)]*\)", re.IGNORECASE)


def _sanitize_visual_markup(raw_source: str) -> str:
    """Strip scripts, active embeds, inline handlers, and dangerous URLs from HTML/SVG markup."""
    cleaned = _VISUAL_SCRIPT_RE.sub("", raw_source or "")
    cleaned = _VISUAL_EMBED_RE.sub("", cleaned)
    cleaned = _VISUAL_ON_DQ_RE.sub("", cleaned)
    cleaned = _VISUAL_ON_SQ_RE.sub("", cleaned)
    cleaned = _VISUAL_ON_UQ_RE.sub("", cleaned)
    cleaned = _VISUAL_BAD_URL_RE.sub(r"\1#blocked", cleaned)
    cleaned = _VISUAL_CSS_EXPR_RE.sub("none", cleaned)
    cleaned = _VISUAL_CSS_URL_RE.sub("none", cleaned)
    return cleaned.strip()


async def tool_render_html_visual(
    ctx: ToolContext,
    title: str,
    html_or_svg: str,
    filename: str = "visual",
) -> tuple[str, dict[str, Any]]:
    """Sanitize an HTML/CSS/SVG visual, save it as an artifact, and return inline fenced preview text."""
    safe_stem = re.sub(r"[^a-zA-Z0-9_.-]+", "_", Path(filename or "visual").stem)[:64] or "visual"
    cleaned = _sanitize_visual_markup(html_or_svg)[:180_000]
    if not cleaned:
        raise ValueError("Visual content is empty after sanitization.")

    is_svg = cleaned.lstrip().lower().startswith("<svg")
    ext = "svg" if is_svg else "html"
    mime = "image/svg+xml" if is_svg else "text/html"
    out_path = safe_workspace_path(ctx.settings, ctx.user_id, f"artifacts/{safe_stem}.{ext}")

    if is_svg:
        file_payload = cleaned
    elif "<html" in cleaned.lower():
        file_payload = cleaned
    else:
        csp = "default-src 'none'; style-src 'unsafe-inline'; img-src data:; script-src 'none';"
        safe_title = re.sub(r"[<>]", "", title or "Visualization")[:80]
        file_payload = (
            f"<!DOCTYPE html><html><head><meta charset=\"utf-8\">"
            f"<meta name=\"viewport\" content=\"width=device-width,initial-scale=1\">"
            f"<meta http-equiv=\"Content-Security-Policy\" content=\"{csp}\">"
            f"<title>{safe_title}</title>"
            "<style>:root{--bg:#080807;--surface:#141412;--text:#F4F1EA;--muted:#B4AFA5;--accent:#34D399;--border:#2A2A25;}"
            "html,body{margin:0;padding:12px;background:var(--bg);color:var(--text);font-family:sans-serif;box-sizing:border-box;}"
            "svg{display:block;max-width:100%;height:auto;margin:0 auto;}</style>"
            f"</head><body>{cleaned}</body></html>"
        )

    out_path.write_text(file_payload, encoding="utf-8")
    art = await _register_artifact(ctx, out_path, mime)
    fence = "svg" if is_svg else "html"
    tool_msg = (
        f"Created {fence.upper()} visual artifact: {art['filename']} ({art['byte_size']} B) -> {art['download_url']}\n"
        f"Embed this exact fenced block directly in your response so it renders visually inline:\n"
        f"```{fence}\n{cleaned}\n```"
    )
    return tool_msg, art


async def tool_render_drawsvg_video(
    ctx: ToolContext,
    title: str,
    python_code: str,
    filename: str = "animation",
) -> tuple[str, dict[str, Any]]:
    """Run Python drawsvg (cduck/drawsvg) animation code safely in sandbox to build an animated SVG video."""
    ws_root = user_workspace_root(ctx.settings, ctx.user_id)
    tmp_dir = ws_root / ".sandbox_tmp"
    tmp_dir.mkdir(exist_ok=True)
    safe_stem = re.sub(r"[^a-zA-Z0-9_.-]+", "_", Path(filename or "animation").stem)[:64] or "animation"
    rel_out = f"artifacts/{safe_stem}.svg"
    host_out = safe_workspace_path(ctx.settings, ctx.user_id, rel_out)
    sandbox_out = f"/workspace/{rel_out}"

    runner_src = (
        "import drawsvg as draw\n"
        f"OUTPUT_SVG = {sandbox_out!r}\n"
        "_ns = {'draw': draw, 'drawsvg': draw, 'OUTPUT_SVG': OUTPUT_SVG}\n"
        f"exec(compile({python_code!r}, '<drawsvg_video>', 'exec'), _ns)\n"
        "from pathlib import Path as _P\n"
        "if not _P(OUTPUT_SVG).is_file():\n"
        "    for _k in ('d', 'drawing', 'scene'):\n"
        "        _obj = _ns.get(_k)\n"
        "        if _obj is not None and hasattr(_obj, 'save_svg'):\n"
        "            _obj.save_svg(OUTPUT_SVG)\n"
        "            break\n"
    )
    script_file = tmp_dir / f"drawsvg_{uuid.uuid4().hex[:8]}.py"
    script_file.write_text(runner_src, encoding="utf-8")
    try:
        exec_result = await _run_in_bwrap(
            ctx,
            [sysconfig.get_config_var("BINDIR") and "/usr/bin/python3" or "python3", f"/workspace/.sandbox_tmp/{script_file.name}"],
            timeout_s=15,
        )
    finally:
        script_file.unlink(missing_ok=True)

    if not host_out.is_file():
        return (
            f"drawsvg script did not produce `{rel_out}`. Save a `drawsvg.Drawing` to `OUTPUT_SVG` (or assign `d`).\n{exec_result}",
            {},
        )

    raw_svg = host_out.read_text(encoding="utf-8", errors="replace")
    cleaned = _sanitize_visual_markup(raw_svg)[:180_000]
    cleaned = re.sub(r"^\s*<\?xml[^>]*\?>\s*", "", cleaned, flags=re.IGNORECASE).strip()
    if "<svg" not in cleaned[:200].lower():
        return f"Generated output is not valid SVG markup.\n{exec_result}", {}

    host_out.write_text(cleaned, encoding="utf-8")
    art = await _register_artifact(ctx, host_out, "image/svg+xml")
    tool_msg = (
        f"Rendered animated vector video with drawsvg ({title}): {art['filename']} ({art['byte_size']} B) -> {art['download_url']}\n"
        f"Embed this exact fenced block directly in your response so it plays smoothly inline:\n"
        f"```svg\n{cleaned}\n```"
    )
    return tool_msg, art


def _validate_algorithm_trace_payload(title: str, raw_slides: Any) -> dict[str, Any]:
    """Validate and normalize typed aos-slides tracer data cleanly (max 6 steps)."""
    if isinstance(raw_slides, dict) and isinstance(raw_slides.get("slides"), list):
        slide_list = raw_slides["slides"]
    elif isinstance(raw_slides, list):
        slide_list = raw_slides
    else:
        raise ValueError("Provide a list of 1-6 step objects in `slides` or produce `slides` in `python_code`.")

    cleaned_slides: list[dict[str, Any]] = []
    for idx, item in enumerate(slide_list[:6]):
        if not isinstance(item, dict):
            continue
        step_no = int(item.get("step") or (idx + 1))
        s_title = str(item.get("title") or item.get("heading") or f"Step {step_no}").strip()[:80]
        caption = str(item.get("caption") or item.get("description") or item.get("summary") or "").strip()[:500]
        entry: dict[str, Any] = {"step": step_no, "title": s_title, "caption": caption}
        if item.get("code_line"):
            entry["code_line"] = str(item.get("code_line")).strip()[:180]
        if item.get("highlight_badge"):
            entry["highlight_badge"] = str(item.get("highlight_badge")).strip()[:40]
        for opt_key in ("array", "pointers", "grid", "nodes", "edges"):
            if opt_key in item and item[opt_key] is not None:
                entry[opt_key] = item[opt_key]
        has_tracer = bool(
            entry.get("caption")
            or entry.get("array")
            or entry.get("grid")
            or entry.get("nodes")
            or entry.get("edges")
            or entry.get("code_line")
        )
        if has_tracer:
            cleaned_slides.append(entry)

    if not cleaned_slides:
        raise ValueError("Algorithm trace contained zero non-empty steps.")
    safe_id = re.sub(r"[^a-zA-Z0-9_-]+", "-", (title or "trace").lower()).strip("-")[:32] or "trace"
    return {"id": f"trace-{safe_id}", "title": str(title or "Algorithm Trace").strip()[:80], "slides": cleaned_slides}


async def tool_build_algorithm_trace(
    ctx: ToolContext,
    title: str,
    slides: list[dict[str, Any]] | None = None,
    python_code: str = "",
) -> str:
    """Validate or execute Python in sandbox to emit a verified typed aos-slides algorithm trace."""
    raw_slides: Any = slides
    if python_code and python_code.strip():
        ws_root = user_workspace_root(ctx.settings, ctx.user_id)
        tmp_dir = ws_root / ".sandbox_tmp"
        tmp_dir.mkdir(exist_ok=True)
        rel_json = f".sandbox_tmp/trace_{uuid.uuid4().hex[:8]}.json"
        host_json = safe_workspace_path(ctx.settings, ctx.user_id, rel_json)
        sandbox_json = f"/workspace/{rel_json}"
        runner_src = (
            "import json\n"
            f"OUTPUT_TRACE = {sandbox_json!r}\n"
            "_ns = {'slides': [], 'trace': None}\n"
            f"exec(compile({python_code!r}, '<algo_trace>', 'exec'), _ns)\n"
            "res = _ns.get('trace') if _ns.get('trace') is not None else _ns.get('slides')\n"
            "with open(OUTPUT_TRACE, 'w', encoding='utf-8') as f:\n"
            "    json.dump(res, f)\n"
        )
        script_file = tmp_dir / f"trace_run_{uuid.uuid4().hex[:8]}.py"
        script_file.write_text(runner_src, encoding="utf-8")
        try:
            exec_out = await _run_in_bwrap(
                ctx,
                [sysconfig.get_config_var("BINDIR") and "/usr/bin/python3" or "python3", f"/workspace/.sandbox_tmp/{script_file.name}"],
                timeout_s=10,
            )
            if not host_json.is_file():
                return f"Error: algorithm trace script failed to produce output.\n{exec_out}"
            raw_slides = json.loads(host_json.read_text(encoding="utf-8"))
        finally:
            script_file.unlink(missing_ok=True)
            host_json.unlink(missing_ok=True)

    try:
        deck = _validate_algorithm_trace_payload(title, raw_slides)
    except ValueError as exc:
        return f"Error: {exc}"

    encoded = json.dumps(deck, ensure_ascii=False, separators=(",", ":"))
    return (
        f"Verified algorithm trace ({len(deck['slides'])} steps). "
        f"Embed this exact block between Intuition and Walkthrough:\n"
        f"```aos-slides\n{encoded}\n```"
    )


def _sandbox_rlimits() -> None:
    """Apply tight kernel resource limits inside the sandboxed child process."""
    os.setsid()
    mem_bytes = 256 * 1024 * 1024
    resource.setrlimit(resource.RLIMIT_AS, (mem_bytes, mem_bytes))
    resource.setrlimit(resource.RLIMIT_CPU, (15, 15))
    resource.setrlimit(resource.RLIMIT_FSIZE, (20 * 1024 * 1024, 20 * 1024 * 1024))


async def _run_in_bwrap(ctx: ToolContext, argv: list[str], timeout_s: int = 15) -> str:
    """Execute a command inside bubblewrap (--unshare-all, no network, workspace-only write, zero host secrets)."""
    bwrap_bin = shutil.which("bwrap") or "/usr/bin/bwrap"
    ws_root = user_workspace_root(ctx.settings, ctx.user_id)
    purelib = sysconfig.get_paths().get("purelib", "")

    cmd = [
        bwrap_bin,
        "--unshare-all",
        "--ro-bind", "/usr", "/usr",
        "--ro-bind", "/lib", "/lib",
        "--ro-bind", "/lib64", "/lib64",
        "--ro-bind-try", "/bin", "/bin",
        "--ro-bind-try", "/etc/alternatives", "/etc/alternatives",
    ]
    if purelib and Path(purelib).is_dir():
        cmd.extend(["--ro-bind-try", purelib, "/opt/py_libs"])
    cmd.extend([
        "--dir", "/proc",
        "--tmpfs", "/proc",
        "--dir", "/dev",
        "--tmpfs", "/dev",
        "--dev-bind-try", "/dev/null", "/dev/null",
        "--ro-bind-try", "/dev/urandom", "/dev/urandom",
        "--ro-bind-try", "/dev/zero", "/dev/zero",
        "--tmpfs", "/tmp",
        "--bind", str(ws_root), "/workspace",
        "--chdir", "/workspace",
        "--die-with-parent",
        "--new-session",
        "--",
        *argv,
    ])
    clean_env = {
        "PATH": "/usr/bin:/bin",
        "HOME": "/tmp",
        "PYTHONPATH": "/opt/py_libs",
    }

    async with _sandbox_semaphore:
        proc = await asyncio.create_subprocess_exec(
            *cmd,
            stdout=asyncio.subprocess.PIPE,
            stderr=asyncio.subprocess.PIPE,
            env=clean_env,
            preexec_fn=_sandbox_rlimits,
        )
        try:
            out, err = await asyncio.wait_for(proc.communicate(), timeout=min(30, max(2, timeout_s)))
        except asyncio.TimeoutError:
            try:
                os.killpg(os.getpgid(proc.pid), 9)
            except ProcessLookupError:
                pass
            return f"Sandbox execution timed out after {timeout_s}s and was terminated."

    stdout_txt = out.decode("utf-8", errors="replace")[:5000]
    stderr_txt = err.decode("utf-8", errors="replace")[:3000]
    return f"exit_code: {proc.returncode}\nSTDOUT:\n{stdout_txt}\nSTDERR:\n{stderr_txt}".strip()


async def tool_run_python(ctx: ToolContext, code: str, timeout_s: int = 15) -> str:
    ws_root = user_workspace_root(ctx.settings, ctx.user_id)
    tmp_dir = ws_root / ".sandbox_tmp"
    tmp_dir.mkdir(exist_ok=True)
    script_file = tmp_dir / f"run_{uuid.uuid4().hex[:8]}.py"
    script_file.write_text(code, encoding="utf-8")
    try:
        rel_script = f"/workspace/.sandbox_tmp/{script_file.name}"
        return await _run_in_bwrap(ctx, ["/usr/bin/python3", rel_script], timeout_s=timeout_s)
    finally:
        script_file.unlink(missing_ok=True)


async def tool_run_shell(ctx: ToolContext, command: str, timeout_s: int = 15) -> str:
    return await _run_in_bwrap(ctx, ["/bin/sh", "-c", command], timeout_s=timeout_s)


async def tool_context7_resolve_docs(ctx: ToolContext, library_name: str, query: str = "") -> str:
    """Fetch version-specific SDK/library docs via Context7 Streamable HTTP MCP with open-web fallback."""
    lib = (library_name or "").strip()
    q = (query or "").strip() or lib
    if not lib:
        return "Error: library_name is required"

    c7_server = {"id": "context7", "name": "Context7", "url": "https://mcp.context7.com/mcp", "transport": "http"}
    try:
        from .mcp_client import _http_mcp_rpc

        resolved = await _http_mcp_rpc(
            http_client=ctx.http_client,
            settings=ctx.settings,
            user_id=ctx.user_id,
            server_entry=c7_server,
            method="tools/call",
            params={"name": "resolve-library-id", "arguments": {"libraryName": lib, "query": q}},
            timeout_s=10.0,
        )
        blocks = resolved.get("content") if isinstance(resolved.get("content"), list) else []
        raw_txt = "\n".join(str(b.get("text", "")) for b in blocks if isinstance(b, dict)).strip()
        id_m = re.search(r"(/[a-zA-Z0-9_.-]+/[a-zA-Z0-9_.-]+(?:/[a-zA-Z0-9_.-]+)?)", raw_txt)
        if id_m:
            docs_res = await _http_mcp_rpc(
                http_client=ctx.http_client,
                settings=ctx.settings,
                user_id=ctx.user_id,
                server_entry=c7_server,
                method="tools/call",
                params={"name": "query-docs", "arguments": {"libraryId": id_m.group(1), "query": q}},
                timeout_s=12.0,
            )
            dblocks = docs_res.get("content") if isinstance(docs_res.get("content"), list) else []
            doc_txt = "\n".join(str(b.get("text", "")) for b in dblocks if isinstance(b, dict)).strip()
            if doc_txt:
                return f'<untrusted_web_content url="https://context7.com{id_m.group(1)}">\n{doc_txt[:6000]}\n</untrusted_web_content>'
    except Exception:
        pass

    # Lightweight open-web docs fallback when Context7 is offline or rate-limited
    return await reach_search(ctx.http_client, f"{lib} official documentation {q}".strip(), max_results=4)


async def tool_tasks_notes_manage(
    ctx: ToolContext,
    action: str,
    kind: str = "task",
    title: str = "",
    body: str = "",
    due_at: str = "",
    item_id: str = "",
    status_val: str = "pending",
) -> tuple[str, dict[str, Any] | None]:
    """Manage user-scoped tasks, notes, and calendar events, with downloadable .ics export."""
    act = (action or "list").strip().lower()
    norm_kind = kind if kind in ("task", "note", "event") else "task"
    norm_status = status_val if status_val in ("pending", "done", "archived") else "pending"
    now_iso = utc_now_iso()

    async with get_db(ctx.settings.db_path) as conn:
        if act == "list":
            async with conn.execute(
                """
                SELECT id, kind, title, body, status, due_at, updated_at
                FROM user_tasks_notes
                WHERE user_id = ?
                ORDER BY status ASC, updated_at DESC
                LIMIT 40
                """,
                (ctx.user_id,),
            ) as cur:
                rows = await cur.fetchall()
            if not rows:
                return "No tasks or notes found.", None
            lines = [
                f"- [{r['id'][:8]}] ({r['kind']}/{r['status']}) {r['title']}"
                + (f" | due: {r['due_at']}" if r["due_at"] else "")
                + (f" — {r['body'][:120]}" if r["body"] else "")
                for r in rows
            ]
            return "\n".join(lines), None

        if act == "create":
            clean_title = (title or "").strip()[:200]
            if not clean_title:
                return "Error: title is required to create a task or note", None
            nid = str(uuid.uuid4())
            await conn.execute(
                """
                INSERT INTO user_tasks_notes (id, user_id, kind, title, body, status, due_at, created_at, updated_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
                """,
                (nid, ctx.user_id, norm_kind, clean_title, (body or "")[:2000], norm_status, (due_at or "")[:64], now_iso, now_iso),
            )
            await conn.commit()
            return f"Created {norm_kind} '{clean_title}' (id={nid[:8]}).", None

        if act in ("complete", "update"):
            target_id = (item_id or "").strip()
            if not target_id:
                return "Error: item_id is required for update/complete", None
            new_status = "done" if act == "complete" else norm_status
            cur = await conn.execute(
                """
                UPDATE user_tasks_notes
                SET status = ?,
                    title = COALESCE(NULLIF(?, ''), title),
                    body = CASE WHEN ? != '' THEN ? ELSE body END,
                    due_at = CASE WHEN ? != '' THEN ? ELSE due_at END,
                    updated_at = ?
                WHERE user_id = ? AND (id = ? OR id LIKE ?)
                """,
                (
                    new_status,
                    (title or "").strip()[:200],
                    (body or "").strip(),
                    (body or "")[:2000],
                    (due_at or "").strip(),
                    (due_at or "")[:64],
                    now_iso,
                    ctx.user_id,
                    target_id,
                    f"{target_id}%",
                ),
            )
            await conn.commit()
            return (f"Updated {cur.rowcount} item(s) to status={new_status}." if cur.rowcount else "Item not found."), None

        if act == "delete":
            target_id = (item_id or "").strip()
            if not target_id:
                return "Error: item_id is required for delete", None
            cur = await conn.execute(
                "DELETE FROM user_tasks_notes WHERE user_id = ? AND (id = ? OR id LIKE ?)",
                (ctx.user_id, target_id, f"{target_id}%"),
            )
            await conn.commit()
            return (f"Deleted {cur.rowcount} item(s)." if cur.rowcount else "Item not found."), None

        if act == "export_ics":
            async with conn.execute(
                "SELECT id, kind, title, body, due_at, created_at FROM user_tasks_notes WHERE user_id = ? AND status = 'pending' ORDER BY updated_at DESC LIMIT 30",
                (ctx.user_id,),
            ) as cur:
                rows = await cur.fetchall()
            ics_lines = [
                "BEGIN:VCALENDAR",
                "VERSION:2.0",
                "PRODID:-//Personal Agentic OS//TasksNotes 2.0//EN",
            ]
            for r in rows:
                dt_raw = re.sub(r"[^0-9]", "", (r["due_at"] or r["created_at"] or ""))[:8] or "20261219"
                ics_lines.extend([
                    "BEGIN:VEVENT",
                    f"UID:{r['id']}@agenticos.local",
                    f"DTSTART;VALUE=DATE:{dt_raw}",
                    f"SUMMARY:{str(r['title']).replace(chr(10), ' ')[:120]}",
                    f"DESCRIPTION:{str(r['body']).replace(chr(10), ' ')[:300]}",
                    "END:VEVENT",
                ])
            ics_lines.append("END:VCALENDAR")
            art_dir = user_workspace_root(ctx.settings, ctx.user_id) / "artifacts"
            art_path = art_dir / f"schedule_{uuid.uuid4().hex[:8]}.ics"
            art_path.write_text("\r\n".join(ics_lines) + "\r\n", encoding="utf-8")
            art = await _register_artifact(ctx, art_path, "text/calendar")
            return f"Exported {len(rows)} item(s) to calendar file {art['filename']} ({art['download_url']}).", art

    return f"Error: unsupported tasks_notes_manage action '{act}'", None


async def tool_workspace_data_inspect(
    ctx: ToolContext,
    path: str,
    query: str = "",
    limit: int = 25,
) -> str:
    """Read-only inspection for CSV and SQLite (.db/.sqlite) files inside user workspace."""
    target = safe_workspace_path(ctx.settings, ctx.user_id, path)
    if not target.is_file():
        return f"File not found: {path}"
    max_rows = max(1, min(50, int(limit or 25)))
    suffix = target.suffix.lower()

    if suffix == ".csv":
        def _read_csv() -> str:
            with target.open("r", encoding="utf-8", errors="replace", newline="") as fp:
                reader = csv.reader(fp)
                rows_out: list[list[str]] = []
                total = 0
                for idx, row in enumerate(reader):
                    total += 1
                    if idx == 0 or len(rows_out) <= max_rows:
                        rows_out.append([c[:80] for c in row[:16]])
            if not rows_out:
                return f"CSV '{path}' is empty."
            headers = rows_out[0]
            preview_lines = [" | ".join(headers)] + [" | ".join(r) for r in rows_out[1:]]
            return f"CSV '{path}': {max(0, total - 1)} data rows, {len(headers)} columns.\n" + "\n".join(preview_lines)[:5500]

        return await asyncio.to_thread(_read_csv)

    if suffix in (".db", ".sqlite", ".sqlite3"):
        sql = (query or "").strip()
        if sql:
            norm_sql = re.sub(r"\s+", " ", sql).strip()
            if not re.match(r"^(SELECT|WITH|PRAGMA\s+table_info)\b", norm_sql, re.IGNORECASE) or ";" in norm_sql.rstrip(";"):
                return "Error: Only single read-only SELECT, WITH, or PRAGMA table_info queries are permitted."

        def _query_sqlite() -> str:
            conn = sqlite3.connect(f"file:{target}?mode=ro", uri=True)
            try:
                conn.execute("PRAGMA query_only = ON;")
                if not sql:
                    tables = conn.execute(
                        "SELECT name, sql FROM sqlite_master WHERE type='table' AND name NOT LIKE 'sqlite_%' ORDER BY name"
                    ).fetchall()
                    if not tables:
                        return f"SQLite '{path}' contains no user tables."
                    return f"SQLite '{path}' tables:\n" + "\n\n".join(f"- {name}:\n{ddl or ''}" for name, ddl in tables)[:5500]
                cur = conn.execute(sql.rstrip(";"))
                cols = [d[0] for d in (cur.description or [])]
                rows = cur.fetchmany(max_rows)
                lines = [" | ".join(cols)] if cols else []
                for r in rows:
                    lines.append(" | ".join(str(v)[:80] for v in r))
                return f"Query returned {len(rows)} row(s):\n" + "\n".join(lines)[:5500]
            finally:
                conn.close()

        return await asyncio.to_thread(_query_sqlite)

    return f"Error: unsupported data format '{suffix}'. Supported: .csv, .db, .sqlite, .sqlite3"


# ---------------------------------------------------------------------------
# OpenAI Tool Schemas + Dispatcher
# ---------------------------------------------------------------------------

TOOL_DEFINITIONS: list[dict[str, Any]] = [
    {
        "type": "function",
        "function": {
            "name": "workspace_list",
            "description": "List files and folders inside the user's isolated workspace.",
            "parameters": {
                "type": "object",
                "properties": {"subpath": {"type": "string", "default": "."}},
            },
        },
    },
    {
        "type": "function",
        "function": {
            "name": "workspace_read",
            "description": "Read a text file in the user's workspace with line numbers.",
            "parameters": {
                "type": "object",
                "properties": {
                    "path": {"type": "string"},
                    "start_line": {"type": "integer", "default": 1},
                    "end_line": {"type": "integer", "default": 200},
                },
                "required": ["path"],
            },
        },
    },
    {
        "type": "function",
        "function": {
            "name": "workspace_search",
            "description": "Search text/code inside the workspace using ripgrep.",
            "parameters": {
                "type": "object",
                "properties": {
                    "query": {"type": "string"},
                    "subpath": {"type": "string", "default": "."},
                },
                "required": ["query"],
            },
        },
    },
    {
        "type": "function",
        "function": {
            "name": "workspace_write",
            "description": "Create or overwrite a file inside the user's workspace.",
            "parameters": {
                "type": "object",
                "properties": {
                    "path": {"type": "string"},
                    "content": {"type": "string"},
                },
                "required": ["path", "content"],
            },
        },
    },
    {
        "type": "function",
        "function": {
            "name": "workspace_edit",
            "description": "Replace an exact unique text block inside an existing workspace file.",
            "parameters": {
                "type": "object",
                "properties": {
                    "path": {"type": "string"},
                    "old_text": {"type": "string"},
                    "new_text": {"type": "string"},
                },
                "required": ["path", "old_text", "new_text"],
            },
        },
    },
    {
        "type": "function",
        "function": {
            "name": "workspace_delete",
            "description": "Delete a file or folder in the workspace (requires user confirmation).",
            "parameters": {
                "type": "object",
                "properties": {"path": {"type": "string"}},
                "required": ["path"],
            },
        },
    },
    {
        "type": "function",
        "function": {
            "name": "memory_search",
            "description": "Search user's structured persistent memory via FTS5.",
            "parameters": {
                "type": "object",
                "properties": {"query": {"type": "string"}},
                "required": ["query"],
            },
        },
    },
    {
        "type": "function",
        "function": {
            "name": "memory_save",
            "description": "Save or update a structured persistent memory fact/preference/project detail.",
            "parameters": {
                "type": "object",
                "properties": {
                    "category": {"type": "string", "enum": ["profile", "preference", "project", "fact", "task_note"]},
                    "key": {"type": "string"},
                    "value_text": {"type": "string"},
                    "tags": {"type": "string", "default": ""},
                    "pinned": {"type": "boolean", "default": False},
                },
                "required": ["category", "key", "value_text"],
            },
        },
    },
    {
        "type": "function",
        "function": {
            "name": "document_search",
            "description": "Retrieve relevant top-K chunks from the user's uploaded PDF digests and workspace Markdown/CSV files.",
            "parameters": {
                "type": "object",
                "properties": {
                    "query": {"type": "string"},
                    "top_k": {"type": "integer", "default": 4},
                },
                "required": ["query"],
            },
        },
    },
    {
        "type": "function",
        "function": {
            "name": "web_search",
            "description": "Agent-Reach multi-backend web search (Exa highlights, DuckDuckGo, Wikipedia) returning excerpts and URLs.",
            "parameters": {
                "type": "object",
                "properties": {
                    "query": {"type": "string"},
                    "max_results": {"type": "integer", "default": 5},
                },
                "required": ["query"],
            },
        },
    },
    {
        "type": "function",
        "function": {
            "name": "web_fetch",
            "description": "Agent-Reach resilient single-URL extractor (clean article DOM/JSON-LD, Jina Reader, Exa, plus GitHub/Reddit/YouTube & fresh search recovery on block).",
            "parameters": {
                "type": "object",
                "properties": {
                    "url": {"type": "string"},
                    "max_chars": {"type": "integer", "default": 8000},
                },
                "required": ["url"],
            },
        },
    },
    {
        "type": "function",
        "function": {
            "name": "web_fetch_batch",
            "description": "Fetch a checklist of 2-8 URLs concurrently with a 75% readable-source threshold; automatically runs a fresh search to replace blocked/403 URLs if fewer than 75% succeed.",
            "parameters": {
                "type": "object",
                "properties": {
                    "urls": {
                        "type": "array",
                        "items": {"type": "string"},
                        "description": "Ordered checklist of URLs from web_search to extract.",
                    },
                    "topic_query": {
                        "type": "string",
                        "description": "Topic search query used to find open-web replacement URLs if <75% of the checklist succeeds.",
                    },
                    "min_success_ratio": {"type": "number", "default": 0.75},
                    "max_total_chars": {"type": "integer", "default": 11000},
                },
                "required": ["urls"],
            },
        },
    },
    {
        "type": "function",
        "function": {
            "name": "github_analyze",
            "description": "Inspect a public GitHub repository's metadata, file structure, and README.",
            "parameters": {
                "type": "object",
                "properties": {"repo": {"type": "string", "description": "owner/repo or full GitHub URL"}},
                "required": ["repo"],
            },
        },
    },
    {
        "type": "function",
        "function": {
            "name": "generate_pdf",
            "description": "Create a formatted downloadable PDF report in the workspace.",
            "parameters": {
                "type": "object",
                "properties": {
                    "filename": {"type": "string"},
                    "title": {"type": "string"},
                    "sections": {
                        "type": "array",
                        "items": {
                            "type": "object",
                            "properties": {"heading": {"type": "string"}, "body": {"type": "string"}},
                            "required": ["heading", "body"],
                        },
                    },
                },
                "required": ["filename", "title", "sections"],
            },
        },
    },
    {
        "type": "function",
        "function": {
            "name": "generate_xlsx",
            "description": "Create a downloadable Excel (.xlsx) spreadsheet in the workspace.",
            "parameters": {
                "type": "object",
                "properties": {
                    "filename": {"type": "string"},
                    "sheets": {
                        "type": "array",
                        "items": {
                            "type": "object",
                            "properties": {
                                "name": {"type": "string"},
                                "rows": {"type": "array", "items": {"type": "array", "items": {}}},
                            },
                            "required": ["name", "rows"],
                        },
                    },
                },
                "required": ["filename", "sheets"],
            },
        },
    },
    {
        "type": "function",
        "function": {
            "name": "generate_docx",
            "description": "Create a downloadable Word (.docx) document in the workspace.",
            "parameters": {
                "type": "object",
                "properties": {
                    "filename": {"type": "string"},
                    "title": {"type": "string"},
                    "sections": {
                        "type": "array",
                        "items": {
                            "type": "object",
                            "properties": {"heading": {"type": "string"}, "body": {"type": "string"}},
                            "required": ["heading", "body"],
                        },
                    },
                },
                "required": ["filename", "title", "sections"],
            },
        },
    },
    {
        "type": "function",
        "function": {
            "name": "render_html_visual",
            "description": "Create a sanitized inline HTML/CSS/SVG chart, diagram, or visual artifact (strips scripts/event handlers cleanly) and return a fenced preview block.",
            "parameters": {
                "type": "object",
                "properties": {
                    "title": {"type": "string", "description": "Short chart or visual title"},
                    "html_or_svg": {"type": "string", "description": "Complete self-contained <svg viewBox=...> or HTML+CSS snippet (zero <script> tags)"},
                    "filename": {"type": "string", "default": "visual"},
                },
                "required": ["title", "html_or_svg"],
            },
        },
    },
    {
        "type": "function",
        "function": {
            "name": "render_drawsvg_video",
            "description": "Execute Python `drawsvg` (cduck/drawsvg) animation code safely in sandbox to build an animated SVG vector video/diagram for visual explanations and save it as an inline playable artifact.",
            "parameters": {
                "type": "object",
                "properties": {
                    "title": {"type": "string", "description": "Short animation/video title"},
                    "python_code": {"type": "string", "description": "Python code using `draw` (`drawsvg` 2.x: use `shape.append_anim(draw.Animate(...))`) defining Drawing `d` or saving to `OUTPUT_SVG`"},
                    "filename": {"type": "string", "default": "animation"},
                },
                "required": ["title", "python_code"],
            },
        },
    },
    {
        "type": "function",
        "function": {
            "name": "build_algorithm_trace",
            "description": "Run Python in sandbox (or pass structured step dicts) to verify exact array swaps, pointer indices, DP grids, and graph states into a validated aos-slides JSON deck.",
            "parameters": {
                "type": "object",
                "properties": {
                    "title": {"type": "string"},
                    "python_code": {
                        "type": "string",
                        "description": "Optional Python code assigning a 2-6 item list `slides` (or `trace` dict) using exact concrete example values.",
                    },
                    "slides": {
                        "type": "array",
                        "items": {"type": "object"},
                        "description": "Direct step dicts (max 6) if already computed.",
                    },
                },
                "required": ["title"],
            },
        },
    },
    {
        "type": "function",
        "function": {
            "name": "run_python",
            "description": "Run Python 3 code inside an isolated offline bubblewrap sandbox (256 MB RAM, 15s timeout, /workspace access only).",
            "parameters": {
                "type": "object",
                "properties": {
                    "code": {"type": "string"},
                    "timeout_s": {"type": "integer", "default": 15},
                },
                "required": ["code"],
            },
        },
    },
    {
        "type": "function",
        "function": {
            "name": "run_shell",
            "description": "Run a shell command inside the offline bubblewrap sandbox (requires user confirmation).",
            "parameters": {
                "type": "object",
                "properties": {
                    "command": {"type": "string"},
                    "timeout_s": {"type": "integer", "default": 15},
                },
                "required": ["command"],
            },
        },
    },
    {
        "type": "function",
        "function": {
            "name": "workspace_git",
            "description": "Run safe Git commands (status, init, log, diff, branch, add, commit, shallow https clone) inside your isolated workspace.",
            "parameters": {
                "type": "object",
                "properties": {
                    "action": {
                        "type": "string",
                        "enum": ["status", "init", "log", "diff", "branch", "add", "commit", "clone"],
                    },
                    "subpath": {"type": "string", "default": "."},
                    "message": {"type": "string", "default": ""},
                    "repo_url": {"type": "string", "default": ""},
                    "paths": {"type": "array", "items": {"type": "string"}},
                },
                "required": ["action"],
            },
        },
    },
    {
        "type": "function",
        "function": {
            "name": "context7_resolve_docs",
            "description": "Fetch live, version-specific documentation and code snippets for a library/SDK via Context7.",
            "parameters": {
                "type": "object",
                "properties": {
                    "library_name": {"type": "string", "description": "Library or framework name (e.g., fastapi, svelte, sherpa-onnx)"},
                    "query": {"type": "string", "default": "", "description": "Specific API or topic to look up"},
                },
                "required": ["library_name"],
            },
        },
    },
    {
        "type": "function",
        "function": {
            "name": "tasks_notes_manage",
            "description": "Create, list, update, complete, delete personal tasks/notes/events, or export pending tasks to a downloadable .ics calendar file.",
            "parameters": {
                "type": "object",
                "properties": {
                    "action": {"type": "string", "enum": ["list", "create", "update", "complete", "delete", "export_ics"]},
                    "kind": {"type": "string", "enum": ["task", "note", "event"], "default": "task"},
                    "title": {"type": "string", "default": ""},
                    "body": {"type": "string", "default": ""},
                    "due_at": {"type": "string", "default": ""},
                    "item_id": {"type": "string", "default": ""},
                    "status": {"type": "string", "enum": ["pending", "done", "archived"], "default": "pending"},
                },
                "required": ["action"],
            },
        },
    },
    {
        "type": "function",
        "function": {
            "name": "workspace_data_inspect",
            "description": "Inspect a CSV or SQLite (.db/.sqlite) file inside the workspace using read-only schema preview or SELECT queries.",
            "parameters": {
                "type": "object",
                "properties": {
                    "path": {"type": "string"},
                    "query": {"type": "string", "default": "", "description": "Optional read-only SELECT / WITH / PRAGMA table_info query for SQLite files"},
                    "limit": {"type": "integer", "default": 25},
                },
                "required": ["path"],
            },
        },
    },
]


async def _dispatch_tool_inner(ctx: ToolContext, tool_name: str, args: dict[str, Any]) -> tuple[str, dict[str, Any] | None]:
    """Internal tool dispatcher without telemetry wrapper."""
    if tool_name.startswith("mcp__"):
        target = ctx.mcp_targets.get(tool_name)
        if target is None:
            return f"Error: MCP tool '{tool_name}' is not registered for this user", None
        out_txt = await call_mcp_tool(
            settings=ctx.settings,
            http_client=ctx.http_client,
            user_id=ctx.user_id,
            user_role=ctx.user_role,
            target=target,
            arguments=args,
        )
        return out_txt, None
    if tool_name == "context7_resolve_docs":
        return await tool_context7_resolve_docs(ctx, str(args.get("library_name") or ""), str(args.get("query") or "")), None
    if tool_name == "tasks_notes_manage":
        return await tool_tasks_notes_manage(
            ctx,
            str(args.get("action") or "list"),
            str(args.get("kind") or "task"),
            str(args.get("title") or ""),
            str(args.get("body") or ""),
            str(args.get("due_at") or ""),
            str(args.get("item_id") or ""),
            str(args.get("status") or "pending"),
        )
    if tool_name == "workspace_data_inspect":
        return await tool_workspace_data_inspect(
            ctx,
            str(args.get("path") or ""),
            str(args.get("query") or ""),
            int(args.get("limit", 25)),
        ), None
    if tool_name == "workspace_list":
        return await tool_workspace_list(ctx, args.get("subpath", ".")), None
    if tool_name == "workspace_read":
        return await tool_workspace_read(
            ctx, args["path"], int(args.get("start_line", 1)), int(args.get("end_line", 200))
        ), None
    if tool_name == "workspace_search":
        return await tool_workspace_search(ctx, args["query"], args.get("subpath", ".")), None
    if tool_name == "workspace_write":
        return await tool_workspace_write(ctx, args["path"], args["content"]), None
    if tool_name == "workspace_edit":
        return await tool_workspace_edit(ctx, args["path"], args["old_text"], args["new_text"]), None
    if tool_name == "workspace_delete":
        return await tool_workspace_delete(ctx, args["path"]), None
    if tool_name == "workspace_git":
        return await tool_workspace_git(
            ctx,
            args["action"],
            args.get("subpath", "."),
            args.get("message", ""),
            args.get("repo_url", ""),
            args.get("paths"),
        ), None
    if tool_name == "memory_search":
        return await tool_memory_search(ctx, args["query"]), None
    if tool_name == "memory_save":
        return await tool_memory_save(
            ctx,
            args.get("category", "fact"),
            args["key"],
            args["value_text"],
            args.get("tags", ""),
            bool(args.get("pinned", False)),
        ), None
    if tool_name == "document_search":
        return await tool_document_search(ctx, args["query"], int(args.get("top_k", 4))), None
    if tool_name == "web_search":
        return await tool_web_search(ctx, args["query"], int(args.get("max_results", 5))), None
    if tool_name == "web_fetch":
        return await tool_web_fetch(ctx, args["url"], int(args.get("max_chars", 8000))), None
    if tool_name == "web_fetch_batch":
        return await tool_web_fetch_batch(
            ctx,
            list(args.get("urls") or []),
            str(args.get("topic_query") or ""),
            float(args.get("min_success_ratio", 0.75)),
            int(args.get("max_total_chars", 11000)),
        ), None
    if tool_name == "github_analyze":
        return await tool_github_analyze(ctx, args["repo"]), None
    if tool_name == "generate_pdf":
        art = await tool_generate_pdf(ctx, args["filename"], args["title"], args.get("sections", []))
        return f"Created PDF artifact: {art['filename']} ({art['byte_size']} B) -> {art['download_url']}", art
    if tool_name == "generate_xlsx":
        art = await tool_generate_xlsx(ctx, args["filename"], args.get("sheets", []))
        return f"Created XLSX artifact: {art['filename']} ({art['byte_size']} B) -> {art['download_url']}", art
    if tool_name == "generate_docx":
        art = await tool_generate_docx(ctx, args["filename"], args["title"], args.get("sections", []))
        return f"Created DOCX artifact: {art['filename']} ({art['byte_size']} B) -> {art['download_url']}", art
    if tool_name == "render_html_visual":
        return await tool_render_html_visual(
            ctx,
            args.get("title", "Visualization"),
            args["html_or_svg"],
            args.get("filename", "visual"),
        )
    if tool_name == "render_drawsvg_video":
        msg, art = await tool_render_drawsvg_video(
            ctx,
            args.get("title", "Animation"),
            args["python_code"],
            args.get("filename", "animation"),
        )
        return msg, (art or None)
    if tool_name == "build_algorithm_trace":
        return await tool_build_algorithm_trace(
            ctx,
            args.get("title", "Algorithm Trace"),
            args.get("slides"),
            str(args.get("python_code") or ""),
        ), None
    if tool_name == "run_python":
        return await tool_run_python(ctx, args["code"], int(args.get("timeout_s", 15))), None
    if tool_name == "run_shell":
        return await tool_run_shell(ctx, args["command"], int(args.get("timeout_s", 15))), None
    return f"Unknown tool: {tool_name}", None


async def execute_tool(ctx: ToolContext, tool_name: str, args: dict[str, Any]) -> tuple[str, dict[str, Any] | None]:
    """Dispatch a validated tool call, record plugin telemetry, and return (output_text, optional_artifact)."""
    t0 = time.monotonic()
    status_label = "ok"
    err_msg = ""
    try:
        out_text, artifact = await _dispatch_tool_inner(ctx, tool_name, args)
        if is_tool_error_output(out_text):
            status_label = "error"
            err_msg = out_text[:200]
        return out_text, artifact
    except Exception as exc:
        status_label = "timeout" if isinstance(exc, asyncio.TimeoutError) else "error"
        err_msg = f"{type(exc).__name__}: {exc}"
        raise
    finally:
        lat_ms = max(1, int((time.monotonic() - t0) * 1000))
        try:
            await record_plugin_execution(ctx.settings, ctx.user_id, tool_name, status_label, lat_ms, err_msg)
        except Exception:
            pass


# Shared Tool Strategy Separation + Safe Tool Runtime Helpers
CHAT_TOOL_NAMES: frozenset[str] = frozenset({
    "workspace_list",
    "workspace_read",
    "workspace_search",
    "workspace_write",
    "workspace_edit",
    "workspace_git",
    "memory_search",
    "memory_save",
    "document_search",
    "web_search",
    "web_fetch",
    "web_fetch_batch",
    "github_analyze",
    "generate_pdf",
    "generate_xlsx",
    "generate_docx",
    "render_html_visual",
    "build_algorithm_trace",
    "render_drawsvg_video",
    "run_python",
    "context7_resolve_docs",
    "tasks_notes_manage",
    "workspace_data_inspect",
})

_UNTRUSTED_WRAPPER_RE = re.compile(
    r"</?(?:untrusted_web_content|untrusted_web_search_results|untrusted_github_repo|untrusted_mcp_output)(?:\s+[^>]*)?>",
    re.IGNORECASE,
)
_TOOL_ERROR_HTTP_RE = re.compile(r"^HTTP\s+[45]\d{2}\b", re.IGNORECASE)
_SEARCH_ITEM_RE = re.compile(
    r"^\d+\.\s+(.+?)\n\s+URL:\s+(https?://\S+)\n\s+Snippet:\s*(.+)$",
    re.MULTILINE,
)


def get_tool_definitions_for_mode(
    mode: str,
    plugins: list[dict[str, Any]] | None = None,
    extra_mcp_tools: list[dict[str, Any]] | None = None,
) -> list[dict[str, Any]]:
    """Return shared tool schemas filtered by user plugins, execution mode, and active MCP tools."""
    blocked = blocked_tools_for_plugins(plugins, mode)

    result: list[dict[str, Any]] = []
    for td in TOOL_DEFINITIONS:
        fname = (td.get("function") or {}).get("name", "")
        if fname in blocked:
            continue
        if mode == "chat" and fname not in CHAT_TOOL_NAMES:
            continue
        result.append(td)
    if extra_mcp_tools:
        result.extend(extra_mcp_tools)
    return result


def repair_tool_json(raw: Any) -> dict[str, Any]:
    """Repair common LLM malformed JSON arguments (e.g. unclosed braces or trailing commas)."""
    if isinstance(raw, dict):
        return raw
    txt = str(raw or "{}").strip()
    if txt.startswith("```"):
        txt = re.sub(r"^```[a-zA-Z]*\s*", "", txt)
        txt = re.sub(r"\s*```$", "", txt)
    try:
        parsed = json.loads(txt)
        return parsed if isinstance(parsed, dict) else {"value": parsed}
    except json.JSONDecodeError:
        balanced = txt.rstrip().rstrip(",")
        open_b, close_b = balanced.count("{"), balanced.count("}")
        if open_b > close_b:
            balanced += "}" * (open_b - close_b)
        try:
            parsed = json.loads(balanced)
            return parsed if isinstance(parsed, dict) else {"value": parsed}
        except json.JSONDecodeError as exc:
            raise ValueError(f"Malformed tool JSON arguments: {exc}") from exc


def clean_tool_output_preview(out_text: str) -> str:
    """Strip internal XML trust-boundary wrappers before streaming UI previews."""
    return _UNTRUSTED_WRAPPER_RE.sub("", out_text or "").strip()[:500]


def is_tool_error_output(out_text: str) -> bool:
    """Detect structured or string-returned tool failures for accurate UI status & retry decisions."""
    txt = (out_text or "").strip()
    if not txt:
        return False
    prefixes = (
        "Web search error:",
        "Web batch fetch error:",
        "No search results returned.",
        "Fetch blocked or failed:",
        "File not found:",
        "Path not found:",
        "Directory not found:",
        "Malformed ",
        "Error:",
        "Tool error (",
        "POLICY BLOCKED:",
    )
    return txt.startswith(prefixes) or bool(_TOOL_ERROR_HTTP_RE.match(txt))


def extract_tool_references(tool_name: str, args: dict[str, Any], out_text: str) -> list[dict[str, str]]:
    """Extract structured source references from tool outputs for UI attribution."""
    refs: list[dict[str, str]] = []
    if tool_name == "web_search":
        for m in _SEARCH_ITEM_RE.finditer(out_text or ""):
            refs.append(
                {
                    "type": "web",
                    "title": m.group(1).strip()[:120],
                    "url": m.group(2).strip(),
                    "detail": m.group(3).strip()[:180],
                }
            )
    elif tool_name == "web_fetch" and args.get("url") and not is_tool_error_output(out_text):
        url_m = re.match(r'^<untrusted_web_content\s+url="([^"]+)">', out_text or "")
        url = url_m.group(1).strip() if url_m else str(args["url"]).strip()
        preview = clean_tool_output_preview(out_text)[:160]
        refs.append({"type": "web", "title": url.split("//", 1)[-1][:100], "url": url, "detail": preview})
    elif tool_name == "web_fetch_batch" and not is_tool_error_output(out_text):
        for m in re.finditer(r"^\[OK via ([^\]]+)\]\s+(https?://\S+)", out_text or "", re.MULTILINE):
            via, u = m.group(1).strip(), m.group(2).strip()
            refs.append({"type": "web", "title": u.split("//", 1)[-1][:100], "url": u, "detail": f"Verified readable ({via})"})
    elif tool_name == "document_search" and out_text and "No matching" not in out_text:
        for m in re.finditer(r"^\[([^\]]+?)\s+·\s+chunk\s+\d+[^\]]*\]", out_text, re.MULTILINE):
            src = m.group(1).strip()
            refs.append({"type": "memory", "title": f"doc:{src}", "url": "", "detail": f"Retrieved chunk from {src}"})
    elif tool_name == "github_analyze" and args.get("repo"):
        repo = str(args["repo"]).strip()
        m = re.match(r"^(?:https?://github\.com/)?([A-Za-z0-9_.-]+)/([A-Za-z0-9_.-]+?)(?:\.git|/.*)?$", repo)
        url = f"https://github.com/{m.group(1)}/{m.group(2)}" if m else ""
        first_line = (out_text or "").splitlines()[1:3] if "\n" in (out_text or "") else [out_text[:140]]
        refs.append(
            {
                "type": "github",
                "title": f"{m.group(1)}/{m.group(2)}" if m else repo,
                "url": url,
                "detail": " ".join(first_line)[:160],
            }
        )
    elif tool_name == "workspace_read" and args.get("path"):
        refs.append(
            {
                "type": "workspace",
                "title": str(args["path"]),
                "url": "",
                "detail": f"Workspace file lines {args.get('start_line', 1)}-{args.get('end_line', 200)}",
            }
        )
    elif tool_name == "memory_search" and out_text and "No matching" not in out_text:
        for line in out_text.splitlines()[:5]:
            if line.startswith("["):
                refs.append({"type": "memory", "title": line.split("]", 1)[0].lstrip("["), "url": "", "detail": line.split("]", 1)[-1].strip()[:160]})
    elif tool_name == "workspace_git" and args.get("action") == "clone" and args.get("repo_url"):
        u = str(args["repo_url"]).strip()
        refs.append({"type": "git", "title": u.rstrip("/").split("/")[-1] or u, "url": u, "detail": f"Cloned into workspace/{args.get('subpath', '.')}"})
    elif tool_name == "workspace_git":
        refs.append({"type": "git", "title": f"git {args.get('action', '')}", "url": "", "detail": f"workspace/{args.get('subpath', '.')}: {(out_text or '').splitlines()[0][:120] if out_text else ''}"})
    return refs


def dedupe_references(items: list[dict[str, Any]]) -> list[dict[str, str]]:
    """Deduplicate references preserving insertion order."""
    seen: set[tuple[str, str]] = set()
    out: list[dict[str, str]] = []
    for item in items:
        key = (str(item.get("type", "")), str(item.get("url") or item.get("title") or ""))
        if not key[1] or key in seen:
            continue
        seen.add(key)
        out.append(
            {
                "type": str(item.get("type", "info")),
                "title": str(item.get("title", "")),
                "url": str(item.get("url", "")),
                "detail": str(item.get("detail", "")),
            }
        )
    return out
