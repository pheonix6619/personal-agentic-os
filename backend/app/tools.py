"""Modular, 1 GB RAM-safe Agent Tools (Workspace, bwrap Sandbox, Web, GitHub, PDF/XLSX/DOCX, Memory)."""

import asyncio
import json
import os
import re
import resource
import shutil
import subprocess
import sysconfig
import time
import uuid
from dataclasses import dataclass
from pathlib import Path
from typing import Any
from urllib.parse import urljoin

import httpx
from ddgs import DDGS
from docx import Document as DocxDocument
from openpyxl import Workbook
from selectolax.lexbor import LexborHTMLParser
import typst

from .config import Settings
from .db import get_db
from .memory import list_memories, upsert_memory
from .security import utc_now_iso, validate_external_url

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
        await conn.execute(
            """
            INSERT INTO artifacts (id, task_id, conversation_id, user_id, filename, rel_path, mime_type, byte_size, created_at, expires_at)
            VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            """,
            (art_id, ctx.task_id or None, ctx.conversation_id or None, ctx.user_id, file_path.name, rel, mime_type, size, utc_now_iso(), expires_at),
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


async def tool_web_search(ctx: ToolContext, query: str, max_results: int = 5) -> str:
    def _search() -> list[dict[str, Any]]:
        return list(DDGS().text(query, max_results=min(8, max(1, max_results))))

    try:
        results = await asyncio.to_thread(_search)
    except Exception as exc:
        return f"Web search error: {exc}"
    if not results:
        return "No search results returned."
    lines = ["<untrusted_web_search_results>"]
    for idx, r in enumerate(results, 1):
        title = str(r.get("title", ""))[:140]
        href = str(r.get("href", ""))
        body = str(r.get("body", ""))[:260]
        lines.append(f"{idx}. {title}\n   URL: {href}\n   Snippet: {body}")
    lines.append("</untrusted_web_search_results>")
    return "\n".join(lines)


async def tool_web_fetch(ctx: ToolContext, url: str, max_chars: int = 8000) -> str:
    current_url = url.strip()
    try:
        for _ in range(4):
            validate_external_url(current_url)
            resp = await ctx.http_client.get(
                current_url,
                headers={"User-Agent": "AgenticOS-Research/1.0"},
                follow_redirects=False,
                timeout=15.0,
            )
            if resp.status_code in (301, 302, 303, 307, 308) and resp.headers.get("location"):
                current_url = urljoin(current_url, resp.headers["location"])
                continue
            break
        else:
            return "Error: too many redirects"
    except Exception as exc:
        return f"Fetch blocked or failed: {exc}"

    if resp.status_code != 200:
        return f"HTTP {resp.status_code} fetching {current_url}"

    ctype = (resp.headers.get("content-type") or "").lower()
    raw_bytes = resp.content[:1_500_000]
    text_body = raw_bytes.decode("utf-8", errors="replace")

    if "html" in ctype or "<html" in text_body[:400].lower():
        tree = LexborHTMLParser(text_body)
        for tag in tree.css("script,style,noscript,svg"):
            tag.decompose()
        extracted = tree.body.text(separator="\n", strip=True) if tree.body else tree.text(separator="\n", strip=True)
    else:
        extracted = text_body

    clipped = extracted[: min(12000, max(500, max_chars))]
    return f"<untrusted_web_content url=\"{current_url}\">\n{clipped}\n</untrusted_web_content>"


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
        "--proc", "/proc",
        "--dev", "/dev",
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
            "name": "web_search",
            "description": "Search the web using DuckDuckGo for current facts and references.",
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
            "description": "Fetch and extract readable text from a public HTTP/HTTPS web page.",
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
]


async def execute_tool(ctx: ToolContext, tool_name: str, args: dict[str, Any]) -> tuple[str, dict[str, Any] | None]:
    """Dispatch a validated tool call and return (output_text, optional_artifact_dict)."""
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
    if tool_name == "web_search":
        return await tool_web_search(ctx, args["query"], int(args.get("max_results", 5))), None
    if tool_name == "web_fetch":
        return await tool_web_fetch(ctx, args["url"], int(args.get("max_chars", 8000))), None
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
    if tool_name == "run_python":
        return await tool_run_python(ctx, args["code"], int(args.get("timeout_s", 15))), None
    if tool_name == "run_shell":
        return await tool_run_shell(ctx, args["command"], int(args.get("timeout_s", 15))), None
    return f"Unknown tool: {tool_name}", None
