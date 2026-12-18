"""Agent-Reach Skill: Resilient multi-backend web search, high-success fetch, and 75% batch recovery."""

from __future__ import annotations

import asyncio
import html
import json
import math
import re
import time
import xml.etree.ElementTree as ET
from dataclasses import dataclass, field
from typing import Any
from urllib.parse import parse_qs, urljoin, urlparse

import httpx
from ddgs import DDGS
from selectolax.lexbor import LexborHTMLParser

from .security import validate_external_url

_EXA_MCP_URL = "https://mcp.exa.ai/mcp"
_JINA_READER_PREFIX = "https://r.jina.ai/"
_WIKI_OPENSEARCH_URL = "https://en.wikipedia.org/w/api.php"

_BROWSER_HEADERS = {
    "User-Agent": (
        "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 "
        "(KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
    ),
    "Accept": "text/html,application/xhtml+xml,application/xml;q=0.9,text/plain;q=0.8,*/*;q=0.7",
    "Accept-Language": "en-US,en;q=0.9",
}

_PROVIDER_COOLDOWNS: dict[str, tuple[float, str]] = {}
_EXA_HEADER_RE = re.compile(r"^(Title|URL|Published|Author):\s*(.*)$")
_EXA_LIMIT_RE = re.compile(
    r"\b429\b|rate[ _-]?limit|too many requests|\bquota\b|"
    r"(?:usage|request|daily|monthly|free)[ _-]+limit|"
    r"(?:credit|credits|balance).{0,40}(?:exhaust|deplet|insufficient|exceed|reach)",
    re.IGNORECASE,
)
_ANTIBOT_MARKERS = (
    "just a moment...",
    "attention required! | cloudflare",
    "## performing security verification",
    "/cdn-cgi/challenge-platform/",
    "requiring captcha",
    "the request could not be satisfied",
    "verify you are human",
    "prove your humanity",
    "enable javascript and cookies to continue",
    "target url returned error",
)
_LOGIN_WALL_RE = re.compile(
    r"\b(?:sign\s*in|log\s*in|login\s*/\s*signup|register\s+now|subscribe\s+to\s+read|"
    r"create\s+(?:a\s+)?free\s+account|continue\s+reading)\b",
    re.IGNORECASE,
)
_BREAKOUT_TAG_RE = re.compile(
    r"</?(?:untrusted_web_content|untrusted_web_search_results|untrusted_github_repo)(?:\s+[^>]*)?>",
    re.IGNORECASE,
)
_NOISE_CSS = (
    "script,style,noscript,svg,iframe,nav,header,footer,aside,form,dialog,"
    "[role='navigation'],[role='banner'],[role='complementary'],[aria-modal='true'],"
    ".cookie,.cookies,.cookie-banner,.newsletter,.subscribe,.signin,.login,.paywall,.ad,.ads"
)
_GITHUB_BLOB_RE = re.compile(r"^https?://github\.com/([^/]+)/([^/]+)/blob/([^/]+)/(.+)$")
_SLUG_STOPWORDS = frozenset({"html", "htm", "amp", "news", "business", "article", "articles", "story", "index", "www"})


@dataclass(slots=True)
class SearchHit:
    title: str
    url: str
    snippet: str
    source: str = ""


@dataclass(slots=True)
class FetchOutcome:
    requested_url: str
    resolved_url: str
    ok: bool
    via: str = ""
    text: str = ""
    error: str = ""
    blocked_security: bool = False
    replaced_from: str = ""
    attempts: list[str] = field(default_factory=list)


def _sanitize_untrusted_text(raw: str) -> str:
    """Neutralize XML wrapper tags inside external web outputs."""
    return _BREAKOUT_TAG_RE.sub(
        lambda m: m.group(0).replace("<", "&lt;").replace(">", "&gt;"),
        raw or "",
    )


def _in_cooldown(provider: str) -> bool:
    entry = _PROVIDER_COOLDOWNS.get(provider)
    if not entry:
        return False
    until_ts, _ = entry
    if time.monotonic() >= until_ts:
        _PROVIDER_COOLDOWNS.pop(provider, None)
        return False
    return True


def _trip_cooldown(provider: str, seconds: float, reason: str) -> None:
    _PROVIDER_COOLDOWNS[provider] = (time.monotonic() + seconds, reason)


def reset_provider_cooldowns() -> None:
    """Clear cooldowns (for isolated tests and diagnostics)."""
    _PROVIDER_COOLDOWNS.clear()


def _is_antibot_or_blocked_text(text: str) -> bool:
    sample = (text or "")[:4000].casefold()
    if any(marker in sample for marker in _ANTIBOT_MARKERS):
        return True
    return "cloudflare" in sample and "ray id" in sample


def _looks_like_chrome_or_login_stub(text: str) -> bool:
    """Reject tiny login-wall / nav-menu shells that lack genuine article prose."""
    cleaned = re.sub(r"\s+", " ", (text or "")).strip()
    if not cleaned:
        return True
    if _is_antibot_or_blocked_text(cleaned):
        return True
    if len(cleaned) < 220 and _LOGIN_WALL_RE.search(cleaned):
        sentences = [s for s in re.split(r"[.!?]\s+", cleaned) if len(s.strip()) >= 25]
        if len(sentences) < 2:
            return True
    lines = [ln.strip() for ln in (text or "").splitlines() if ln.strip()]
    if lines and len(cleaned) < 180:
        short_nav_lines = sum(1 for ln in lines if len(ln.split()) <= 3)
        if short_nav_lines >= max(2, len(lines) - 1) and not any(len(ln) >= 60 for ln in lines):
            return True
    return False


def _extract_jsonld_article(tree: LexborHTMLParser) -> tuple[str, str]:
    """Pull headline and articleBody from JSON-LD metadata before script removal."""
    headline = ""
    best_body = ""
    for node in tree.css("script[type='application/ld+json']"):
        raw = (node.text() or "").strip()
        if not raw:
            continue
        try:
            data = json.loads(raw)
        except Exception:
            continue
        stack = list(data) if isinstance(data, list) else [data]
        while stack:
            item = stack.pop(0)
            if not isinstance(item, dict):
                continue
            if "@graph" in item and isinstance(item["@graph"], list):
                stack.extend(item["@graph"])
            body = str(item.get("articleBody") or "").strip()
            hl = str(item.get("headline") or item.get("name") or "").strip()
            if hl and not headline:
                headline = html.unescape(hl)
            if len(body) > len(best_body):
                best_body = html.unescape(body)
    return headline, best_body


def extract_clean_html(html_text: str) -> str:
    """Extract clean article prose from raw HTML while discarding nav/login chrome."""
    tree = LexborHTMLParser(html_text or "")
    title_node = tree.css_first("title")
    page_title = re.sub(r"\s+", " ", title_node.text(strip=True)) if title_node else ""
    meta_desc_node = tree.css_first("meta[name='description'], meta[property='og:description']")
    meta_desc = (meta_desc_node.attributes.get("content") or "").strip() if meta_desc_node else ""

    ld_headline, ld_body = _extract_jsonld_article(tree)

    for tag in tree.css(_NOISE_CSS):
        tag.decompose()

    candidates: list[str] = []
    for selector in ("article", "main", "[role='main']"):
        for node in tree.css(selector)[:4]:
            txt = node.text(separator="\n", strip=True)
            if len(txt) >= 120:
                candidates.append(txt)

    if not candidates:
        p_chunks = [p.text(separator=" ", strip=True) for p in tree.css("p")]
        dense_p = "\n".join(c for c in p_chunks if len(c) >= 40)
        if len(dense_p) >= 150:
            candidates.append(dense_p)

    dom_text = max(candidates, key=len) if candidates else (
        tree.body.text(separator="\n", strip=True) if tree.body else tree.text(separator="\n", strip=True)
    )

    if ld_body and (len(ld_body) >= max(220, len(dom_text) // 2) or (len(ld_body) >= 80 and len(dom_text) < 120)):
        chosen = f"{ld_headline}\n\n{ld_body}" if ld_headline else ld_body
    else:
        chosen = dom_text

    lines: list[str] = []
    seen_prev = ""
    for ln in chosen.splitlines():
        s = re.sub(r"\s+", " ", ln).strip()
        if not s or s == seen_prev:
            continue
        lines.append(s)
        seen_prev = s
    body_clean = "\n".join(lines).strip()

    header_bits = [b for b in [page_title or ld_headline, meta_desc] if b and b not in body_clean[:300]]
    if header_bits and len(body_clean) < 1200:
        return "\n".join([*header_bits, "", body_clean]).strip()
    if page_title and page_title not in body_clean[:200]:
        return f"{page_title}\n\n{body_clean}".strip()
    return body_clean


def _parse_exa_blocks(text: str) -> list[SearchHit]:
    hits: list[SearchHit] = []
    for block in re.split(r"\n(?=Title: )", "\n" + (text or "").strip()):
        block = block.strip()
        if not block.startswith("Title:"):
            continue
        fields: dict[str, str] = {}
        body_lines: list[str] = []
        lines = block.splitlines()
        i = 0
        while i < len(lines):
            m = _EXA_HEADER_RE.match(lines[i])
            if not m:
                break
            fields[m.group(1).lower()] = m.group(2).strip()
            i += 1
        for line in lines[i:]:
            stripped = line.strip()
            if stripped in ("Highlights:", "Text:", "Highlight Scores:"):
                continue
            if stripped:
                body_lines.append(stripped)
        url = fields.get("url", "").strip()
        title = fields.get("title", "").strip() or url
        snippet = re.sub(r"\s+", " ", " ".join(body_lines)).strip()
        if url:
            hits.append(SearchHit(title=title[:140], url=url, snippet=snippet[:420], source="exa"))
    return hits


async def _call_exa_mcp(
    http_client: httpx.AsyncClient,
    tool_name: str,
    arguments: dict[str, Any],
    timeout_s: float = 12.0,
) -> tuple[str | None, str | None]:
    """Call Exa's free hosted JSON-RPC MCP endpoint. Returns (text, error)."""
    if _in_cooldown("exa"):
        return None, "Exa temporarily in cooldown"
    payload = {
        "jsonrpc": "2.0",
        "id": 1,
        "method": "tools/call",
        "params": {"name": tool_name, "arguments": arguments},
    }
    try:
        resp = await http_client.post(
            _EXA_MCP_URL,
            json=payload,
            headers={"Content-Type": "application/json", "Accept": "application/json, text/event-stream"},
            timeout=timeout_s,
        )
    except Exception as exc:
        _trip_cooldown("exa", 30.0, str(exc))
        return None, f"Exa network error: {exc}"

    if resp.status_code == 429 or _EXA_LIMIT_RE.search(resp.text[:300]):
        _trip_cooldown("exa", 120.0, f"HTTP {resp.status_code}")
        return None, f"Exa rate-limited (HTTP {resp.status_code})"
    if resp.status_code != 200:
        _trip_cooldown("exa", 45.0, f"HTTP {resp.status_code}")
        return None, f"Exa HTTP {resp.status_code}"

    raw = resp.text
    data_lines = [ln[5:].strip() for ln in raw.splitlines() if ln.startswith("data:")]
    try:
        msg = json.loads(data_lines[-1] if data_lines else raw)
    except Exception as exc:
        return None, f"Exa malformed JSON: {exc}"

    if "error" in msg:
        err_txt = str(msg["error"].get("message", msg["error"]))
        if _EXA_LIMIT_RE.search(err_txt):
            _trip_cooldown("exa", 120.0, err_txt[:100])
        return None, err_txt[:220]

    result = msg.get("result") or {}
    text = "\n".join(c.get("text", "") for c in result.get("content", []) if c.get("type") == "text")
    if result.get("isError"):
        if _EXA_LIMIT_RE.search(text):
            _trip_cooldown("exa", 120.0, text[:100])
        return None, text[:220] or "Exa tool error"
    return text, None


async def _ddgs_search(query: str, wanted: int) -> tuple[list[SearchHit], Exception | None]:
    if _in_cooldown("ddgs"):
        return [], RuntimeError("DDGS in cooldown")
    cleaned_q = re.sub(r"\s+", " ", (query or "").strip())
    words = [w for w in re.split(r"\s+", cleaned_q) if len(w) > 1]
    query_candidates = [cleaned_q]
    if len(words) > 3:
        query_candidates.append(" ".join(words[:3]))
    if len(words) > 2:
        query_candidates.append(" ".join(words[:2]))

    def _run() -> tuple[list[dict[str, Any]], Exception | None]:
        last_exc: Exception | None = None
        for q_try in query_candidates:
            for backend in ("auto", "duckduckgo,bing", "brave,wikipedia"):
                try:
                    rows = list(DDGS().text(q_try, max_results=wanted, backend=backend))
                    if rows:
                        return rows, None
                except Exception as exc:
                    last_exc = exc
        return [], last_exc

    rows, exc = await asyncio.to_thread(_run)
    hits = [
        SearchHit(
            title=str(r.get("title", ""))[:140],
            url=str(r.get("href", "")).strip(),
            snippet=re.sub(r"\s+", " ", str(r.get("body", ""))).strip()[:320],
            source="ddgs",
        )
        for r in rows
        if r.get("href")
    ]
    return hits, exc


async def _wikipedia_opensearch(http_client: httpx.AsyncClient, query: str, wanted: int) -> list[SearchHit]:
    words = [w for w in re.split(r"\s+", (query or "").strip()) if len(w) > 1]
    try:
        resp = await http_client.get(
            _WIKI_OPENSEARCH_URL,
            params={
                "action": "opensearch",
                "search": " ".join(words[:4]) or query.strip(),
                "limit": str(wanted),
                "format": "json",
            },
            headers={"User-Agent": "AgenticOS-Research/1.0"},
            timeout=8.0,
        )
        if resp.status_code != 200:
            return []
        payload = resp.json()
        if isinstance(payload, list) and len(payload) >= 4:
            return [
                SearchHit(title=str(t)[:140], url=str(u), snippet=str(d or "Wikipedia article")[:300], source="wikipedia")
                for t, d, u in zip(payload[1], payload[2], payload[3])
                if u
            ]
    except Exception:
        return []
    return []


async def reach_search_hits(
    http_client: httpx.AsyncClient,
    query: str,
    max_results: int = 5,
) -> tuple[list[SearchHit], list[str]]:
    """Return structured multi-backend SearchHit objects across Exa -> DDGS -> Wikipedia."""
    wanted = min(10, max(1, max_results))
    cleaned_q = re.sub(r"\s+", " ", (query or "").strip())
    if not cleaned_q:
        return [], ["empty query"]

    combined: list[SearchHit] = []
    seen_urls: set[str] = set()
    errors: list[str] = []

    def _add_hits(items: list[SearchHit]) -> None:
        for h in items:
            norm_u = h.url.rstrip("/")
            if not h.url or norm_u in seen_urls:
                continue
            seen_urls.add(norm_u)
            combined.append(h)
            if len(combined) >= wanted:
                break

    exa_text, exa_err = await _call_exa_mcp(
        http_client,
        "web_search_exa",
        {"query": cleaned_q, "numResults": wanted},
        timeout_s=10.0,
    )
    if exa_text:
        _add_hits(_parse_exa_blocks(exa_text))
    elif exa_err:
        errors.append(exa_err)

    if len(combined) < wanted:
        ddg_hits, ddg_err = await _ddgs_search(cleaned_q, wanted)
        if ddg_hits:
            _add_hits(ddg_hits)
        elif ddg_err:
            errors.append(str(ddg_err))

    if not combined:
        _add_hits(await _wikipedia_opensearch(http_client, cleaned_q, wanted))

    return combined[:wanted], errors


async def reach_search(http_client: httpx.AsyncClient, query: str, max_results: int = 5) -> str:
    """Multi-backend Agent-Reach search (Exa highlights -> DDGS -> Wikipedia)."""
    combined, errors = await reach_search_hits(http_client, query, max_results=max_results)
    if not combined:
        if errors:
            return f"Web search error: {'; '.join(errors[:2])}"
        return "No search results returned."

    lines = ["<untrusted_web_search_results>"]
    for idx, item in enumerate(combined, 1):
        safe_title = _sanitize_untrusted_text(item.title)
        safe_snippet = _sanitize_untrusted_text(item.snippet or "No excerpt available.")
        lines.append(f"{idx}. {safe_title}\n   URL: {item.url}\n   Snippet: {safe_snippet}")
    lines.append("</untrusted_web_search_results>")
    return "\n".join(lines)


async def _fetch_direct(http_client: httpx.AsyncClient, url: str) -> tuple[str | None, str | None, str]:
    """Direct SSRF-safe HTTP fetch + JSON-LD/semantic HTML extraction."""
    current_url = url
    try:
        for _ in range(5):
            validate_external_url(current_url)
            resp = await http_client.get(
                current_url,
                headers=_BROWSER_HEADERS,
                follow_redirects=False,
                timeout=14.0,
            )
            if resp.status_code in (301, 302, 303, 307, 308) and resp.headers.get("location"):
                current_url = urljoin(current_url, resp.headers["location"])
                continue
            break
        else:
            return None, "Error: too many redirects", current_url
    except Exception as exc:
        return None, f"Fetch blocked or failed: {exc}", current_url

    if resp.status_code != 200:
        return None, f"HTTP {resp.status_code} fetching {current_url}", current_url

    ctype = (resp.headers.get("content-type") or "").lower()
    text_body = resp.content[:1_500_000].decode("utf-8", errors="replace")
    if "html" in ctype or "<html" in text_body[:500].lower():
        extracted = extract_clean_html(text_body)
    else:
        extracted = text_body.strip()

    if _looks_like_chrome_or_login_stub(extracted):
        return None, f"Login wall or nav-only shell on {current_url}", current_url
    return extracted, None, current_url


async def _fetch_jina_reader(http_client: httpx.AsyncClient, url: str) -> tuple[str | None, str | None]:
    """Tier 2 fallback via Jina Reader (target URL already SSRF-validated)."""
    if _in_cooldown("jina"):
        return None, "Jina Reader in cooldown"
    validate_external_url(url)
    try:
        resp = await http_client.get(
            f"{_JINA_READER_PREFIX}{url}",
            headers={"User-Agent": _BROWSER_HEADERS["User-Agent"], "Accept": "text/plain"},
            timeout=16.0,
        )
    except Exception as exc:
        _trip_cooldown("jina", 30.0, str(exc))
        return None, f"Jina error: {exc}"

    if resp.status_code == 429:
        _trip_cooldown("jina", 90.0, "HTTP 429")
        return None, "Jina rate-limited (HTTP 429)"
    if resp.status_code != 200:
        return None, f"Jina HTTP {resp.status_code}"

    body = resp.content[:1_500_000].decode("utf-8", errors="replace")
    if _is_antibot_or_blocked_text(body):
        return None, "Jina encountered anti-bot challenge"

    title_m = re.search(r"^Title:\s*(.*)$", body, re.MULTILINE)
    content = body.split("Markdown Content:", 1)[1].strip() if "Markdown Content:" in body else body.strip()
    if _looks_like_chrome_or_login_stub(content):
        return None, "Jina returned unusable login/nav shell"
    title_str = title_m.group(1).strip() if title_m else ""
    combined = f"{title_str}\n\n{content}".strip() if (title_str and title_str not in content[:200]) else content
    return combined, None


async def _fetch_exa_page(http_client: httpx.AsyncClient, url: str, max_chars: int) -> tuple[str | None, str | None]:
    """Tier 3 fallback via Exa web_fetch_exa."""
    validate_external_url(url)
    text, err = await _call_exa_mcp(
        http_client,
        "web_fetch_exa",
        {"urls": [url], "maxCharacters": min(20000, max(2000, max_chars * 2))},
        timeout_s=15.0,
    )
    if err:
        return None, err
    if not text or not text.strip():
        return None, "Exa returned empty page content"
    hits = _parse_exa_blocks(text)
    if hits and hits[0].snippet:
        body = f"{hits[0].title}\n\n{hits[0].snippet}".strip()
    else:
        body = text.strip()
    if _looks_like_chrome_or_login_stub(body):
        return None, "Exa returned unreadable stub"
    return body, None


async def _try_channel_fast_path(http_client: httpx.AsyncClient, url: str) -> tuple[str, str] | None:
    """Specialized low-RAM fetchers for GitHub raw, Reddit JSON, and YouTube metadata/captions."""
    parsed = urlparse(url)
    host = (parsed.hostname or "").lower()

    m_gh = _GITHUB_BLOB_RE.match(url)
    if m_gh:
        raw_url = f"https://raw.githubusercontent.com/{m_gh.group(1)}/{m_gh.group(2)}/{m_gh.group(3)}/{m_gh.group(4)}"
        try:
            validate_external_url(raw_url)
            r = await http_client.get(raw_url, headers={"User-Agent": "AgenticOS-Research/1.0"}, timeout=10.0)
            if r.status_code == 200 and r.text.strip():
                return r.text, "github-raw"
        except Exception:
            pass

    if host in ("reddit.com", "www.reddit.com", "old.reddit.com") and "/comments/" in parsed.path:
        clean_path = parsed.path.rstrip("/")
        json_url = f"https://old.reddit.com{clean_path}.json?raw_json=1&limit=12"
        try:
            validate_external_url(json_url)
            r = await http_client.get(
                json_url,
                headers={"User-Agent": "linux:AgenticOS-Research:1.0 (by /u/agenticos_reader)"},
                timeout=10.0,
            )
            if r.status_code == 200:
                payload = r.json()
                if isinstance(payload, list) and payload:
                    post = ((payload[0].get("data") or {}).get("children") or [{}])[0].get("data") or {}
                    lines = [
                        f"Title: {post.get('title', '')}",
                        f"Subreddit: r/{post.get('subreddit', '')} | Score: {post.get('score', 0)}",
                    ]
                    if post.get("selftext"):
                        lines.append(f"\n{post['selftext'][:3500]}")
                    if len(payload) > 1:
                        comments = (payload[1].get("data") or {}).get("children") or []
                        lines.append("\nTop Comments:")
                        for c in comments[:8]:
                            cd = c.get("data") or {}
                            if cd.get("body"):
                                lines.append(f"- u/{cd.get('author', '?')} ({cd.get('score', 0)}): {cd['body'][:400]}")
                    text_out = "\n".join(lines).strip()
                    if len(text_out) > 60:
                        return text_out, "reddit-json"
        except Exception:
            pass

    if any(h in host for h in ("youtube.com", "youtu.be")):
        vid = None
        if "youtu.be" in host:
            vid = parsed.path.strip("/").split("/")[0] or None
        elif parsed.path == "/watch":
            vid = parse_qs(parsed.query).get("v", [None])[0]
        elif parsed.path.startswith("/shorts/"):
            vid = parsed.path.split("/shorts/", 1)[1].split("/")[0] or None
        if vid and re.match(r"^[A-Za-z0-9_-]{6,20}$", vid):
            watch_url = f"https://www.youtube.com/watch?v={vid}"
            parts: list[str] = []
            try:
                validate_external_url("https://www.youtube.com/oembed")
                oe = await http_client.get(
                    "https://www.youtube.com/oembed",
                    params={"url": watch_url, "format": "json"},
                    headers={"User-Agent": "AgenticOS-Research/1.0"},
                    timeout=8.0,
                )
                if oe.status_code == 200:
                    meta = oe.json()
                    parts.append(f"YouTube Video: {meta.get('title', '')}\nChannel: {meta.get('author_name', '')}")
            except Exception:
                pass
            try:
                validate_external_url(watch_url)
                pg = await http_client.get(watch_url, headers=_BROWSER_HEADERS, timeout=10.0)
                if pg.status_code == 200:
                    cap_m = re.search(r'"captionTracks":\s*(\[[^\]]+\])', pg.text)
                    if cap_m:
                        tracks = json.loads(cap_m.group(1))
                        en_track = next(
                            (t for t in tracks if str(t.get("languageCode", "")).startswith("en")),
                            tracks[0] if tracks else None,
                        )
                        base_u = (en_track or {}).get("baseUrl")
                        if base_u:
                            validate_external_url(base_u)
                            tr = await http_client.get(base_u, headers=_BROWSER_HEADERS, timeout=8.0)
                            if tr.status_code == 200 and "<text" in tr.text:
                                root = ET.fromstring(tr.text)
                                cap_lines = [html.unescape("".join(el.itertext())).strip() for el in root.findall(".//text")]
                                transcript = " ".join(c for c in cap_lines if c)
                                if transcript:
                                    parts.append(f"\nTranscript Excerpt:\n{transcript[:5000]}")
            except Exception:
                pass
            if parts:
                return "\n".join(parts), "youtube"

    return None


def _derive_slug_query(url: str) -> str:
    """Extract clean open-web search terms from an article URL slug when direct crawl fails."""
    parsed = urlparse(url)
    words = [
        w for w in re.split(r"[^a-zA-Z0-9]+", parsed.path)
        if len(w) >= 3 and not w.isdigit() and w.lower() not in _SLUG_STOPWORDS
    ]
    return " ".join(words[:7])


async def _fetch_core_tiers(http_client: httpx.AsyncClient, url: str, max_chars: int) -> FetchOutcome:
    """Run Tiers 0 -> 3 (Channel -> Direct -> Jina -> Exa) without replacement search."""
    target_url = (url or "").strip()
    try:
        validate_external_url(target_url)
    except Exception as exc:
        return FetchOutcome(
            requested_url=target_url,
            resolved_url=target_url,
            ok=False,
            error=str(exc),
            blocked_security=True,
        )

    attempts: list[str] = []

    ch = await _try_channel_fast_path(http_client, target_url)
    if ch:
        return FetchOutcome(requested_url=target_url, resolved_url=target_url, ok=True, via=ch[1], text=ch[0], attempts=[ch[1]])

    direct_text, direct_err, resolved_url = await _fetch_direct(http_client, target_url)
    if direct_text:
        return FetchOutcome(requested_url=target_url, resolved_url=resolved_url, ok=True, via="direct", text=direct_text, attempts=["direct"])
    attempts.append(f"direct:{direct_err or 'empty'}")

    if direct_err and "CERTIFICATE_VERIFY_FAILED" in direct_err:
        p = urlparse(target_url)
        if p.scheme == "https" and p.hostname:
            alt_host = p.hostname[4:] if p.hostname.startswith("www.") else f"www.{p.hostname}"
            alt_url = p._replace(netloc=alt_host if p.port is None else f"{alt_host}:{p.port}").geturl()
            try:
                validate_external_url(alt_url)
                alt_text, _, alt_resolved = await _fetch_direct(http_client, alt_url)
                if alt_text:
                    return FetchOutcome(
                        requested_url=target_url,
                        resolved_url=alt_resolved,
                        ok=True,
                        via="direct-www",
                        text=alt_text,
                        attempts=[*attempts, "direct-www"],
                    )
            except Exception:
                pass

    if direct_err and ("private" in direct_err.lower() or "loopback" in direct_err.lower() or "ssrf" in direct_err.lower() or "scheme" in direct_err.lower()):
        return FetchOutcome(
            requested_url=target_url,
            resolved_url=resolved_url,
            ok=False,
            error=direct_err,
            blocked_security=True,
            attempts=attempts,
        )

    jina_text, jina_err = await _fetch_jina_reader(http_client, resolved_url)
    if jina_text:
        return FetchOutcome(requested_url=target_url, resolved_url=resolved_url, ok=True, via="jina", text=jina_text, attempts=[*attempts, "jina"])
    attempts.append(f"jina:{jina_err or 'empty'}")

    exa_text, exa_err = await _fetch_exa_page(http_client, resolved_url, max_chars)
    if exa_text:
        return FetchOutcome(requested_url=target_url, resolved_url=resolved_url, ok=True, via="exa", text=exa_text, attempts=[*attempts, "exa"])
    attempts.append(f"exa:{exa_err or 'empty'}")

    best_err = direct_err or jina_err or exa_err or "Blocked or unreadable"
    return FetchOutcome(requested_url=target_url, resolved_url=resolved_url, ok=False, error=best_err, attempts=attempts)


async def reach_fetch(
    http_client: httpx.AsyncClient,
    url: str,
    max_chars: int = 8000,
    allow_search_replacement: bool = True,
) -> str:
    """
    Agent-Reach single-URL fetch:
      Tiers 0-3 (Channel / Direct / Jina / Exa), followed on total block by a fresh open-web search
      to locate and fetch a readable replacement source covering the same topic.
    """
    outcome = await _fetch_core_tiers(http_client, url, max_chars)
    cap = min(12000, max(500, int(max_chars)))

    def _wrap(final_url: str, body: str) -> str:
        safe_body = _sanitize_untrusted_text(body)[:cap]
        return f"<untrusted_web_content url=\"{final_url}\">\n{safe_body}\n</untrusted_web_content>"

    if outcome.ok:
        return _wrap(outcome.resolved_url, outcome.text)

    if outcome.blocked_security:
        return f"Fetch blocked or failed: {outcome.error}"

    if allow_search_replacement:
        slug_q = _derive_slug_query(outcome.resolved_url)
        if slug_q:
            failed_host = (urlparse(outcome.resolved_url).hostname or "").removeprefix("www.")
            hits, _ = await reach_search_hits(http_client, slug_q, max_results=5)
            for hit in hits:
                hit_host = (urlparse(hit.url).hostname or "").removeprefix("www.")
                if hit_host == failed_host or hit.url.rstrip("/") == outcome.resolved_url.rstrip("/"):
                    continue
                rep = await _fetch_core_tiers(http_client, hit.url, cap)
                if rep.ok:
                    note = (
                        f"[Recovered via fresh web search ({slug_q}) — original URL blocked ({outcome.error})]\n"
                        f"Replacement Source: {rep.resolved_url}\n\n"
                    )
                    return _wrap(rep.resolved_url, note + rep.text)

    return f"Fetch blocked or failed: {outcome.error}"


async def reach_fetch_batch(
    http_client: httpx.AsyncClient,
    urls: list[str],
    topic_query: str = "",
    min_success_ratio: float = 0.75,
    max_total_chars: int = 11000,
) -> str:
    """
    Agent-Reach checklist batch fetcher with 75% success gate + fresh search recovery:
      1. Concurrently fetches all checklist URLs (bounded concurrency=4 for 1 GB RAM safety).
      2. If succeeded / requested < min_success_ratio (default 0.75), runs a fresh multi-backend
         search excluding failed domains to discover and fetch replacement sources cleanly.
      3. Returns structured status header + readable content for all succeeded sources.
    """
    clean_urls: list[str] = []
    seen_req: set[str] = set()
    for raw in urls or []:
        u = str(raw or "").strip()
        if not u or u.rstrip("/") in seen_req:
            continue
        seen_req.add(u.rstrip("/"))
        clean_urls.append(u)
        if len(clean_urls) >= 8:
            break

    if not clean_urls:
        return "Web batch fetch error: provide 1 to 8 URLs in the checklist."

    ratio_target = min(1.0, max(0.25, float(min_success_ratio)))
    required_count = max(1, math.ceil(len(clean_urls) * ratio_target))
    per_source_cap = max(1400, int(max_total_chars // max(1, min(len(clean_urls), 4))))
    sem = asyncio.Semaphore(4)

    async def _bounded_fetch(target: str) -> FetchOutcome:
        async with sem:
            return await _fetch_core_tiers(http_client, target, per_source_cap)

    outcomes: list[FetchOutcome] = list(await asyncio.gather(*[_bounded_fetch(u) for u in clean_urls]))
    succeeded = [o for o in outcomes if o.ok]
    failed = [o for o in outcomes if not o.ok]

    recovery_queries_used: list[str] = []
    if len(succeeded) < required_count and any(not f.blocked_security for f in failed):
        tried_urls = {u.rstrip("/") for u in clean_urls}
        failed_hosts = {
            (urlparse(f.resolved_url).hostname or "").removeprefix("www.")
            for f in failed
            if urlparse(f.resolved_url).hostname
        }
        q_candidates: list[str] = []
        if topic_query and topic_query.strip():
            q_candidates.append(topic_query.strip())
        for f in [x for x in failed if not x.blocked_security][:2]:
            sq = _derive_slug_query(f.resolved_url)
            if sq and sq not in q_candidates:
                q_candidates.append(sq)

        replacement_urls: list[tuple[str, str]] = []  # (candidate_url, replaced_from)
        needed_buffer = (required_count - len(succeeded)) + 2
        for q in q_candidates[:2]:
            recovery_queries_used.append(q)
            hits, _ = await reach_search_hits(http_client, q, max_results=8)
            for h in hits:
                h_norm = h.url.rstrip("/")
                h_host = (urlparse(h.url).hostname or "").removeprefix("www.")
                if h_norm in tried_urls or h_host in failed_hosts:
                    continue
                tried_urls.add(h_norm)
                src_failed = failed[0].requested_url if failed else ""
                replacement_urls.append((h.url, src_failed))
                if len(replacement_urls) >= needed_buffer:
                    break
            if len(replacement_urls) >= needed_buffer:
                break

        if replacement_urls:
            rec_outcomes = list(await asyncio.gather(*[_bounded_fetch(u) for u, _ in replacement_urls]))
            for ro, (_, rep_from) in zip(rec_outcomes, replacement_urls):
                if ro.ok:
                    ro.replaced_from = rep_from
                    ro.via = f"replacement/{ro.via}"
                    succeeded.append(ro)
                    if len(succeeded) >= required_count:
                        break
                else:
                    outcomes.append(ro)

    if not succeeded:
        err_summary = "; ".join(f"{o.requested_url} ({o.error})" for o in failed[:3])
        return f"Web batch fetch error: 0/{len(clean_urls)} sources succeeded even after fresh search recovery. {err_summary}"

    pct = int(round((min(len(succeeded), len(clean_urls)) / len(clean_urls)) * 100))
    gate_passed = len(succeeded) >= required_count
    gate_label = "PASS" if gate_passed else "PARTIAL"
    header_lines = [
        f"Checklist Status: {gate_label} ({len(succeeded)}/{len(clean_urls)} readable = {pct}%, target >= {int(ratio_target * 100)}%)"
    ]
    if recovery_queries_used:
        header_lines.append(f"Fresh Search Recovery Query: {', '.join(recovery_queries_used)}")
    for idx, o in enumerate(succeeded, 1):
        suffix = f" (replaced blocked {o.replaced_from})" if o.replaced_from else ""
        header_lines.append(f"[OK via {o.via}] {o.resolved_url}{suffix}")
    for f in failed:
        if not any(s.replaced_from == f.requested_url for s in succeeded):
            header_lines.append(f"[FAILED: {f.error[:90]}] {f.requested_url}")

    per_doc_limit = max(900, int((max_total_chars - 600) // len(succeeded)))
    body_sections: list[str] = []
    for idx, o in enumerate(succeeded, 1):
        snippet = _sanitize_untrusted_text(o.text)[:per_doc_limit]
        body_sections.append(f"=== SOURCE {idx}: {o.resolved_url} ===\n{snippet}")

    payload = "\n".join(header_lines) + "\n\n" + "\n\n".join(body_sections)
    primary_url = succeeded[0].resolved_url
    return f"<untrusted_web_content url=\"{primary_url}\">\n{payload[:max_total_chars]}\n</untrusted_web_content>"
