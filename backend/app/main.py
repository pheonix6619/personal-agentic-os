"""FastAPI application entrypoint with lifespan-managed DB, HTTP pool, and latency prober."""

import asyncio
import logging
from contextlib import asynccontextmanager
from pathlib import Path
from typing import AsyncIterator

import httpx
from fastapi import FastAPI
from fastapi.staticfiles import StaticFiles
from slowapi import _rate_limit_exceeded_handler
from slowapi.errors import RateLimitExceeded

from .cleanup import cleanup_expired_files
from .config import Settings, get_settings, validate_runtime_security
from .db import init_db
from .models_registry import probe_next_stale_model, seed_default_models
from .routes import auth, conversations, extensions, files, health, memory, models, ota, personas, tasks, voice, workspace
from .security import limiter

logger = logging.getLogger("agenticos")


async def _latency_probe_loop(settings: Settings, client: httpx.AsyncClient) -> None:
    """Staggered per-user latency prober using ONLY each user's own encrypted NVIDIA NIM key."""
    from .db import get_db
    from .security import resolve_user_nvidia_api_key

    await asyncio.sleep(3)
    while True:
        try:
            async with get_db(settings.db_path) as conn:
                async with conn.execute("SELECT DISTINCT user_id FROM user_api_keys WHERE provider_id = 'nvidia_nim'") as cur:
                    user_rows = await cur.fetchall()
            for urow in user_rows:
                uid = urow["user_id"]
                ukey, _ = await resolve_user_nvidia_api_key(settings, uid)
                if ukey:
                    await probe_next_stale_model(settings, client, api_key=ukey, user_id=uid)
                    await asyncio.sleep(2.5)
        except asyncio.CancelledError:
            raise
        except Exception as exc:
            logger.warning("Background latency probe error: %s", exc)
        await asyncio.sleep(settings.latency_probe_interval_s)


async def _file_cleanup_loop(settings: Settings) -> None:
    """Periodically reap expired uploads, artifacts, workspace deliverables, and stale sessions."""
    while True:
        await asyncio.sleep(max(30, int(settings.file_cleanup_interval_s)))
        try:
            await cleanup_expired_files(settings)
        except asyncio.CancelledError:
            raise
        except Exception as exc:
            logger.warning("Background file cleanup error: %s", exc)


def create_app(custom_settings: Settings | None = None) -> FastAPI:
    """Construct and configure the FastAPI application instance."""
    settings = validate_runtime_security(custom_settings or get_settings())
    settings.data_dir.mkdir(parents=True, exist_ok=True)
    settings.uploads_dir.mkdir(parents=True, exist_ok=True)
    settings.workspace_dir.mkdir(parents=True, exist_ok=True)
    settings.db_path.parent.mkdir(parents=True, exist_ok=True)

    @asynccontextmanager
    async def lifespan(app: FastAPI) -> AsyncIterator[None]:
        await init_db(settings.db_path)
        await seed_default_models(settings)
        await cleanup_expired_files(settings)

        limits = httpx.Limits(max_connections=20, max_keepalive_connections=10)
        http_client = httpx.AsyncClient(limits=limits, http2=False)
        app.state.http_client = http_client

        probe_task: asyncio.Task | None = None
        if settings.enable_latency_probe:
            probe_task = asyncio.create_task(_latency_probe_loop(settings, http_client))
        cleanup_task: asyncio.Task | None = asyncio.create_task(_file_cleanup_loop(settings))

        try:
            yield
        finally:
            for bg_task in (probe_task, cleanup_task):
                if bg_task:
                    bg_task.cancel()
                    try:
                        await bg_task
                    except asyncio.CancelledError:
                        pass
            await http_client.aclose()

    app = FastAPI(title=settings.app_name, lifespan=lifespan)
    app.dependency_overrides[get_settings] = lambda: settings

    app.state.limiter = limiter
    app.add_exception_handler(RateLimitExceeded, _rate_limit_exceeded_handler)

    app.include_router(health.router)
    app.include_router(auth.router)
    app.include_router(models.router)
    app.include_router(memory.router)
    app.include_router(files.router)
    app.include_router(conversations.router)
    app.include_router(tasks.router)
    app.include_router(workspace.router)
    app.include_router(extensions.router)
    app.include_router(personas.router)
    app.include_router(ota.router)
    app.include_router(voice.router)

    if settings.static_dir and Path(settings.static_dir).is_dir():
        app.mount("/", StaticFiles(directory=str(settings.static_dir), html=True), name="spa")

    return app


app = create_app()
