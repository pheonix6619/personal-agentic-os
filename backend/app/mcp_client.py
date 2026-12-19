"""Lightweight, SSRF-safe MCP Client (Streamable HTTP, SSE, and Owner-Only Sandboxed stdio)."""

from __future__ import annotations

import asyncio
import json
import os
import re
import shlex
import time
import uuid
from dataclasses import dataclass
from typing import Any

import httpx

from .config import Settings
from .security import decrypt_api_key, validate_external_url

_CACHE_TTL_S = 300.0
_MAX_TOOLS_PER_SERVER = 20
_MAX_TOOL_OUTPUT_CHARS = 12000
_SAFE_IDENT_RE = re.compile(r"[^a-zA-Z0-9_]+")
_ALLOWED_STDIO_BINS = frozenset({"npx", "uvx", "uv", "python", "python3", "node"})
_DANGEROUS_STDIO_PAT = re.compile(r"[;|&`$<>]|(?:^|\s)(?:sudo|su|rm|sh\s+-c|bash\s+-c)(?:\s|$)", re.IGNORECASE)

# Per-(user_id, server_id) cached discovery entries: (expires_at_mono, list[McpDiscoveredTool])
_MCP_TOOL_CACHE: dict[tuple[str, str], tuple[float, list[dict[str, Any]]]] = {}


@dataclass(slots=True)
class McpToolTarget:
    """Resolved MCP execution target for a namespaced `mcp__<server>__<tool>` call."""

    server_entry: dict[str, Any]
    remote_tool_name: str
    read_only_hint: bool


def invalidate_mcp_cache(user_id: str | None = None) -> None:
    """Clear cached MCP tool schemas for one user or globally."""
    if user_id is None:
        _MCP_TOOL_CACHE.clear()
        return
    for k in [key for key in _MCP_TOOL_CACHE if key[0] == user_id]:
        _MCP_TOOL_CACHE.pop(k, None)


def _safe_slug(raw: str, max_len: int = 22) -> str:
    cleaned = _SAFE_IDENT_RE.sub("_", (raw or "").strip()).strip("_").lower()
    return (cleaned or "srv")[:max_len]


def build_mcp_function_name(server_id: str, tool_name: str) -> str:
    """Build deterministic OpenAI-compatible function name (`<= 64` chars)."""
    s_slug = _safe_slug(server_id, 18)
    t_slug = _safe_slug(tool_name, 36)
    return f"mcp__{s_slug}__{t_slug}"[:64]


def validate_stdio_command(command_str: str) -> list[str]:
    """Validate an owner-only stdio MCP command string without shell interpolation."""
    raw = (command_str or "").strip()
    if not raw or len(raw) > 400:
        raise ValueError("stdio MCP command must be 1-400 characters")
    if _DANGEROUS_STDIO_PAT.search(raw):
        raise ValueError("stdio MCP command contains forbidden shell operators or commands")
    argv = shlex.split(raw)
    if not argv:
        raise ValueError("Empty stdio MCP command")
    exe = os.path.basename(argv[0])
    if exe not in _ALLOWED_STDIO_BINS:
        raise ValueError(
            f"stdio MCP executable '{exe}' is not in allowlist ({', '.join(sorted(_ALLOWED_STDIO_BINS))})"
        )
    return argv


def _resolve_server_headers(
    settings: Settings,
    user_id: str,
    server_entry: dict[str, Any],
) -> dict[str, str]:
    headers = {
        "Content-Type": "application/json",
        "Accept": "application/json, text/event-stream",
    }
    enc = str(server_entry.get("auth_token_enc") or "").strip()
    header_name = str(server_entry.get("auth_header_name") or "Authorization").strip()
    if enc and user_id:
        try:
            secret = decrypt_api_key(enc, user_id, settings).strip()
        except Exception:
            secret = ""
        if secret:
            if header_name.lower() == "authorization" and not secret.lower().startswith(("bearer ", "basic ", "token ")):
                headers["Authorization"] = f"Bearer {secret}"
            else:
                headers[header_name[:64]] = secret
    return headers


def _parse_jsonrpc_response(resp: httpx.Response) -> dict[str, Any]:
    ctype = (resp.headers.get("content-type") or "").lower()
    text = resp.text or ""
    if "text/event-stream" in ctype or text.lstrip().startswith("event:") or "\ndata:" in text:
        last_obj: dict[str, Any] | None = None
        for line in text.splitlines():
            stripped = line.strip()
            if not stripped.startswith("data:"):
                continue
            payload = stripped[5:].strip()
            if not payload or payload == "[DONE]":
                continue
            try:
                parsed = json.loads(payload)
                if isinstance(parsed, dict) and ("result" in parsed or "error" in parsed):
                    last_obj = parsed
            except json.JSONDecodeError:
                continue
        if last_obj is not None:
            return last_obj
        raise ValueError("MCP SSE response contained no valid JSON-RPC payload")

    parsed = resp.json()
    if not isinstance(parsed, dict):
        raise ValueError("MCP HTTP response was not a JSON object")
    return parsed


async def _http_mcp_rpc(
    http_client: httpx.AsyncClient,
    settings: Settings,
    user_id: str,
    server_entry: dict[str, Any],
    method: str,
    params: dict[str, Any] | None = None,
    timeout_s: float = 15.0,
) -> dict[str, Any]:
    url = str(server_entry.get("url") or "").strip()
    validate_external_url(url)
    headers = _resolve_server_headers(settings, user_id, server_entry)

    # Streamable HTTP MCP handshake + request
    init_body = {
        "jsonrpc": "2.0",
        "id": str(uuid.uuid4()),
        "method": "initialize",
        "params": {
            "protocolVersion": "2024-11-05",
            "capabilities": {},
            "clientInfo": {"name": "personal-agentic-os", "version": "2.0.0"},
        },
    }
    init_resp = await http_client.post(url, json=init_body, headers=headers, timeout=timeout_s)
    if init_resp.status_code >= 400:
        raise ValueError(f"MCP initialize HTTP {init_resp.status_code}")

    session_id = init_resp.headers.get("mcp-session-id") or init_resp.headers.get("Mcp-Session-Id")
    if session_id:
        headers["Mcp-Session-Id"] = session_id

    call_body = {
        "jsonrpc": "2.0",
        "id": str(uuid.uuid4()),
        "method": method,
        "params": params or {},
    }
    resp = await http_client.post(url, json=call_body, headers=headers, timeout=timeout_s)
    if resp.status_code >= 400:
        raise ValueError(f"MCP {method} HTTP {resp.status_code}")
    data = _parse_jsonrpc_response(resp)
    if "error" in data and data["error"]:
        err = data["error"]
        msg = err.get("message") if isinstance(err, dict) else str(err)
        raise ValueError(f"MCP error: {msg}")
    return data.get("result") if isinstance(data.get("result"), dict) else {}


async def _stdio_mcp_rpc(
    server_entry: dict[str, Any],
    user_role: str,
    method: str,
    params: dict[str, Any] | None = None,
    timeout_s: float = 15.0,
) -> dict[str, Any]:
    if user_role != "owner":
        raise PermissionError("stdio MCP subprocesses are strictly restricted to the server owner.")

    argv = validate_stdio_command(str(server_entry.get("url") or ""))
    safe_env = {
        "PATH": os.environ.get("PATH", "/usr/local/bin:/usr/bin:/bin"),
        "HOME": "/tmp",
        "LANG": "C.UTF-8",
        "NO_COLOR": "1",
    }
    proc = await asyncio.create_subprocess_exec(
        *argv,
        stdin=asyncio.subprocess.PIPE,
        stdout=asyncio.subprocess.PIPE,
        stderr=asyncio.subprocess.PIPE,
        env=safe_env,
    )
    try:
        init_id = "init-1"
        call_id = "call-2"
        lines = [
            json.dumps(
                {
                    "jsonrpc": "2.0",
                    "id": init_id,
                    "method": "initialize",
                    "params": {
                        "protocolVersion": "2024-11-05",
                        "capabilities": {},
                        "clientInfo": {"name": "personal-agentic-os", "version": "2.0.0"},
                    },
                }
            ),
            json.dumps({"jsonrpc": "2.0", "method": "notifications/initialized"}),
            json.dumps({"jsonrpc": "2.0", "id": call_id, "method": method, "params": params or {}}),
        ]
        assert proc.stdin is not None and proc.stdout is not None
        proc.stdin.write(("\n".join(lines) + "\n").encode("utf-8"))
        await proc.stdin.drain()
        proc.stdin.close()

        deadline = time.monotonic() + timeout_s
        while time.monotonic() < deadline:
            remaining = max(0.2, deadline - time.monotonic())
            raw_line = await asyncio.wait_for(proc.stdout.readline(), timeout=remaining)
            if not raw_line:
                break
            txt = raw_line.decode("utf-8", errors="replace").strip()
            if not txt:
                continue
            try:
                msg = json.loads(txt)
            except json.JSONDecodeError:
                continue
            if isinstance(msg, dict) and msg.get("id") == call_id:
                if "error" in msg and msg["error"]:
                    err = msg["error"]
                    raise ValueError(f"stdio MCP error: {err.get('message') if isinstance(err, dict) else err}")
                return msg.get("result") if isinstance(msg.get("result"), dict) else {}
        raise ValueError("stdio MCP server closed without returning JSON-RPC result")
    finally:
        if proc.returncode is None:
            proc.kill()
            try:
                await asyncio.wait_for(proc.wait(), timeout=2.0)
            except Exception:
                pass


async def _mcp_rpc(
    http_client: httpx.AsyncClient,
    settings: Settings,
    user_id: str,
    user_role: str,
    server_entry: dict[str, Any],
    method: str,
    params: dict[str, Any] | None = None,
    timeout_s: float = 15.0,
) -> dict[str, Any]:
    transport = str(server_entry.get("transport") or "http").strip().lower()
    if transport == "stdio":
        return await _stdio_mcp_rpc(server_entry, user_role=user_role, method=method, params=params, timeout_s=timeout_s)
    if transport in ("http", "sse"):
        return await _http_mcp_rpc(
            http_client=http_client,
            settings=settings,
            user_id=user_id,
            server_entry=server_entry,
            method=method,
            params=params,
            timeout_s=timeout_s,
        )
    raise ValueError(f"Unsupported MCP transport: {transport}")


async def discover_mcp_tools(
    settings: Settings,
    http_client: httpx.AsyncClient,
    user_id: str,
    user_role: str,
    server_entry: dict[str, Any],
    force_refresh: bool = False,
) -> list[dict[str, Any]]:
    """Discover and cache `tools/list` schemas from an enabled MCP server."""
    sid = str(server_entry.get("id") or "")
    cache_key = (user_id, sid)
    now_mono = time.monotonic()
    if not force_refresh and cache_key in _MCP_TOOL_CACHE:
        exp, cached = _MCP_TOOL_CACHE[cache_key]
        if exp > now_mono:
            return cached

    result = await _mcp_rpc(
        http_client=http_client,
        settings=settings,
        user_id=user_id,
        user_role=user_role,
        server_entry=server_entry,
        method="tools/list",
        params={},
        timeout_s=12.0,
    )
    raw_tools = result.get("tools") if isinstance(result.get("tools"), list) else []
    normalized: list[dict[str, Any]] = []
    for item in raw_tools[:_MAX_TOOLS_PER_SERVER]:
        if not isinstance(item, dict) or not item.get("name"):
            continue
        annotations = item.get("annotations") if isinstance(item.get("annotations"), dict) else {}
        read_only = bool(server_entry.get("read_only", False) or annotations.get("readOnlyHint", False))
        schema = item.get("inputSchema") if isinstance(item.get("inputSchema"), dict) else {"type": "object", "properties": {}}
        normalized.append(
            {
                "name": str(item["name"]),
                "description": str(item.get("description") or "")[:360],
                "input_schema": schema,
                "read_only": read_only,
            }
        )
    _MCP_TOOL_CACHE[cache_key] = (now_mono + _CACHE_TTL_S, normalized)
    return normalized


async def collect_user_mcp_tools(
    settings: Settings,
    http_client: httpx.AsyncClient,
    user_id: str,
    user_role: str,
    mcp_servers: list[dict[str, Any]] | None,
    mode: str,
) -> tuple[list[dict[str, Any]], dict[str, McpToolTarget]]:
    """
    Collect OpenAI-format tool definitions + target dispatch map across all enabled MCP servers.
    Discovery failures on one server are isolated so chat/agent continues smoothly.
    """
    definitions: list[dict[str, Any]] = []
    targets: dict[str, McpToolTarget] = {}
    for srv in mcp_servers or []:
        if not isinstance(srv, dict) or not srv.get("enabled", True):
            continue
        if str(srv.get("transport") or "http").lower() == "stdio" and user_role != "owner":
            continue
        try:
            tools = await discover_mcp_tools(settings, http_client, user_id, user_role, srv)
        except Exception:
            continue
        srv_id = str(srv.get("id") or "mcp")
        srv_name = str(srv.get("name") or srv_id)
        for t in tools:
            if mode == "chat" and not t["read_only"]:
                continue
            fn_name = build_mcp_function_name(srv_id, t["name"])
            if fn_name in targets:
                continue
            definitions.append(
                {
                    "type": "function",
                    "function": {
                        "name": fn_name,
                        "description": f"[MCP: {srv_name}] {t['description']}".strip()[:380],
                        "parameters": t["input_schema"],
                    },
                }
            )
            targets[fn_name] = McpToolTarget(
                server_entry=srv,
                remote_tool_name=t["name"],
                read_only_hint=bool(t["read_only"]),
            )
    return definitions, targets


async def call_mcp_tool(
    settings: Settings,
    http_client: httpx.AsyncClient,
    user_id: str,
    user_role: str,
    target: McpToolTarget,
    arguments: dict[str, Any],
    timeout_s: float = 15.0,
) -> str:
    """Invoke a remote/stdio MCP tool safely and wrap external output in trust boundary tags."""
    result = await _mcp_rpc(
        http_client=http_client,
        settings=settings,
        user_id=user_id,
        user_role=user_role,
        server_entry=target.server_entry,
        method="tools/call",
        params={"name": target.remote_tool_name, "arguments": arguments or {}},
        timeout_s=timeout_s,
    )
    is_err = bool(result.get("isError", False))
    content_blocks = result.get("content") if isinstance(result.get("content"), list) else []
    parts: list[str] = []
    for block in content_blocks:
        if isinstance(block, dict):
            if block.get("type") == "text" and block.get("text"):
                parts.append(str(block["text"]))
            else:
                parts.append(json.dumps(block, ensure_ascii=False))
        elif block:
            parts.append(str(block))
    text = "\n".join(parts).strip() or json.dumps(result, ensure_ascii=False)
    clipped = text[:_MAX_TOOL_OUTPUT_CHARS]
    srv_label = str(target.server_entry.get("name") or target.server_entry.get("id") or "mcp")
    if is_err:
        return f"Error: MCP '{srv_label}' tool '{target.remote_tool_name}' failed: {clipped}"
    return f'<untrusted_mcp_output server="{srv_label}" tool="{target.remote_tool_name}">\n{clipped}\n</untrusted_mcp_output>'
