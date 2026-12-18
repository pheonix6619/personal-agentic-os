#!/usr/bin/env python3
"""Local OpenAI-compatible rate-limiting proxy for NVIDIA NIM (1.5s-2.0s request pacing).

Usage:
  NIM_MIN_INTERVAL_S=1.65 python3 scripts/nim_throttle_proxy.py
Then point LLM_API_BASE=http://127.0.0.1:4100/v1.
"""

from __future__ import annotations

import asyncio
import os
import time
from contextlib import asynccontextmanager
from typing import AsyncIterator

import httpx
import uvicorn
from starlette.applications import Starlette
from starlette.requests import Request
from starlette.responses import JSONResponse, Response, StreamingResponse
from starlette.routing import Route

UPSTREAM_BASE_URL = os.getenv("UPSTREAM_BASE_URL", "https://integrate.api.nvidia.com/v1").rstrip("/")
MIN_INTERVAL_S = max(0.0, float(os.getenv("NIM_MIN_INTERVAL_S", "1.65")))
PROXY_HOST = os.getenv("PROXY_HOST", "127.0.0.1")
PROXY_PORT = int(os.getenv("PROXY_PORT", "4100"))
MAX_429_RETRIES = int(os.getenv("NIM_PROXY_MAX_RETRIES", "3"))

_rate_lock = asyncio.Lock()
_last_dispatch_ts = 0.0
_client: httpx.AsyncClient | None = None


async def _acquire_slot() -> None:
    global _last_dispatch_ts
    async with _rate_lock:
        now = time.monotonic()
        elapsed = now - _last_dispatch_ts
        if _last_dispatch_ts > 0.0 and elapsed < MIN_INTERVAL_S:
            await asyncio.sleep(MIN_INTERVAL_S - elapsed)
        _last_dispatch_ts = time.monotonic()


def _build_upstream_url(path: str, query: str) -> str:
    upstream_origin = UPSTREAM_BASE_URL.removesuffix("/v1").rstrip("/")
    if path.startswith("/v1/") or path == "/v1":
        base = f"{upstream_origin}{path}"
    else:
        base = f"{UPSTREAM_BASE_URL}/{path.lstrip('/')}"
    return f"{base}?{query}" if query else base


async def healthz(_request: Request) -> JSONResponse:
    return JSONResponse({"ok": True, "min_interval_s": MIN_INTERVAL_S, "upstream": UPSTREAM_BASE_URL})


async def proxy_request(request: Request) -> Response:
    assert _client is not None
    body = await request.body()
    target_url = _build_upstream_url(request.url.path, request.url.query)

    forward_headers = {
        k: v
        for k, v in request.headers.items()
        if k.lower() not in {"host", "content-length", "connection", "accept-encoding"}
    }

    upstream_resp: httpx.Response | None = None
    for attempt in range(MAX_429_RETRIES + 1):
        await _acquire_slot()
        req = _client.build_request(
            method=request.method,
            url=target_url,
            headers=forward_headers,
            content=body,
        )
        upstream_resp = await _client.send(req, stream=True)
        if upstream_resp.status_code in {429, 502, 503} and attempt < MAX_429_RETRIES:
            retry_after_raw = upstream_resp.headers.get("retry-after", "")
            await upstream_resp.aclose()
            try:
                wait_s = max(MIN_INTERVAL_S, min(float(retry_after_raw), 20.0))
            except ValueError:
                wait_s = MIN_INTERVAL_S * (attempt + 2)
            await asyncio.sleep(wait_s)
            continue
        break

    assert upstream_resp is not None
    resp_headers = {
        k: v
        for k, v in upstream_resp.headers.items()
        if k.lower() not in {"content-length", "transfer-encoding", "connection", "content-encoding"}
    }

    async def stream_body() -> AsyncIterator[bytes]:
        try:
            async for chunk in upstream_resp.aiter_raw():
                if chunk:
                    yield chunk
        finally:
            await upstream_resp.aclose()

    return StreamingResponse(
        stream_body(),
        status_code=upstream_resp.status_code,
        headers=resp_headers,
        media_type=upstream_resp.headers.get("content-type"),
    )


@asynccontextmanager
async def lifespan(_app: Starlette) -> AsyncIterator[None]:
    global _client
    _client = httpx.AsyncClient(
        http2=False,
        timeout=httpx.Timeout(connect=15.0, read=180.0, write=30.0, pool=15.0),
        limits=httpx.Limits(max_connections=10, max_keepalive_connections=5),
    )
    try:
        yield
    finally:
        if _client is not None:
            await _client.aclose()
            _client = None


app = Starlette(
    routes=[
        Route("/healthz", healthz, methods=["GET"]),
        Route("/{path:path}", proxy_request, methods=["GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"]),
    ],
    lifespan=lifespan,
)


if __name__ == "__main__":
    uvicorn.run(app, host=PROXY_HOST, port=PROXY_PORT, log_level="warning")
