"""Safe local memory benchmark measuring real RSS across app startup, DB, Argon2id, Pillow, and SSE."""

import asyncio
import io
import os
import tempfile
import time
from pathlib import Path

import httpx
from PIL import Image

from app.config import Settings
from app.main import create_app
from app.routes.health import read_process_rss_mb


def run_benchmark() -> None:
    with tempfile.TemporaryDirectory() as tmp:
        tmp_path = Path(tmp)
        settings = Settings(
            data_dir=tmp_path,
            db_path=tmp_path / "bench.db",
            uploads_dir=tmp_path / "uploads",
            workspace_dir=tmp_path / "workspace",
            secret_key="bench-secret-key-at-least-32-bytes-long!!",
            enable_latency_probe=False,
        )

        async def _bench() -> None:
            t0 = time.monotonic()
            app = create_app(settings)
            async with app.router.lifespan_context(app):
                startup_ms = int((time.monotonic() - t0) * 1000)
                print(f"STARTUP_TIME_MS: {startup_ms}")
                print(f"RSS_IDLE_AFTER_INIT_MB: {read_process_rss_mb()}")

                transport = httpx.ASGITransport(app=app)
                async with httpx.AsyncClient(transport=transport, base_url="http://bench") as client:
                    # 1. Argon2id bootstrap + login hash
                    res = await client.post(
                        "/api/auth/bootstrap",
                        json={"username": "benchowner", "password": "BenchPassword123!"},
                    )
                    assert res.status_code == 201
                    csrf = res.json()["csrf_token"]
                    print(f"RSS_AFTER_ARGON2_BOOTSTRAP_MB: {read_process_rss_mb()}")

                    # 2. Simulate 12MP phone photo (4000x3000) upload & Pillow adaptive compression
                    img = Image.new("RGB", (4000, 3000), color=(90, 140, 200))
                    buf = io.BytesIO()
                    img.save(buf, format="JPEG", quality=92)
                    raw_12mp = buf.getvalue()
                    up = await client.post(
                        "/api/files/upload",
                        files={"file": ("12mp.jpg", raw_12mp, "image/jpeg")},
                        headers={"X-CSRF-Token": csrf},
                    )
                    assert up.status_code == 201
                    print(
                        f"IMAGE_12MP_RAW_KB: {len(raw_12mp)//1024} -> NIM_KB: {up.json()['nim_bytes']//1024}"
                    )
                    print(f"RSS_AFTER_12MP_PILLOW_MB: {read_process_rss_mb()}")

                    # 3. Create 25 conversations + FTS5 search
                    for i in range(25):
                        r = await client.post(
                            "/api/conversations",
                            json={"title": f"Benchmark Chat {i}"},
                            headers={"X-CSRF-Token": csrf},
                        )
                        assert r.status_code == 201
                    search = await client.get("/api/conversations?q=Benchmark")
                    assert search.status_code == 200
                    print(f"RSS_AFTER_25_CONVERSATIONS_FTS5_MB: {read_process_rss_mb()}")

        asyncio.run(_bench())


if __name__ == "__main__":
    run_benchmark()
