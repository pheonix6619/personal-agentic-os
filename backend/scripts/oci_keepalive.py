#!/usr/bin/env python3
"""Lightweight Always Free anti-idle heartbeat and health probe.

Designed for 1 OCPU / 1 GB RAM OCI Micro instances under ₹0 constraints:
- Checks local FastAPI /health endpoint (zero external egress).
- Performs a low-priority (nice 19) pulsed SHA-256 workload (~35% duty cycle
  over ~42s every 10 min) to keep 7-day 95th-percentile CPU above OCI's 20%
  idle threshold while staying idle >92% of the hour and capping RSS <15 MB.
"""

from __future__ import annotations

import argparse
import hashlib
import os
import time
import urllib.request
from datetime import datetime, timezone


def check_local_health(url: str) -> str:
    """Ping local backend health endpoint and return compact status."""
    try:
        with urllib.request.urlopen(url, timeout=4.0) as resp:
            return f"HTTP {resp.status}"
    except Exception as exc:  # pragma: no cover - best-effort local check
        return f"ERR ({exc})"


def pulse_cpu(duration_sec: float, duty: float) -> int:
    """Run low-priority pulsed hashing so interactive latency is not starved."""
    try:
        os.nice(19)
    except OSError:
        pass

    duty = max(0.05, min(0.85, duty))
    slice_sec = 0.1
    work_sec = slice_sec * duty
    sleep_sec = slice_sec - work_sec

    iterations = 0
    payload = b"agentic-os-oci-keepalive-block"
    end_at = time.monotonic() + max(1.0, duration_sec)
    while time.monotonic() < end_at:
        burst_end = min(end_at, time.monotonic() + work_sec)
        digest = payload
        while time.monotonic() < burst_end:
            digest = hashlib.sha256(digest).digest()
            iterations += 1
        if sleep_sec > 0 and time.monotonic() < end_at:
            time.sleep(sleep_sec)
    return iterations


def trim_log(log_path: str, max_bytes: int = 65536) -> None:
    """Keep local log compact so boot volume stays bounded."""
    try:
        if os.path.exists(log_path) and os.path.getsize(log_path) > max_bytes:
            with open(log_path, "rb") as f:
                tail = f.read()[-32768:]
            with open(log_path, "wb") as f:
                f.write(tail)
    except OSError:
        pass


def main() -> int:
    parser = argparse.ArgumentParser(description="OCI Always Free keepalive cron helper")
    parser.add_argument("--health-url", default="http://127.0.0.1:8000/health")
    parser.add_argument("--duration", type=float, default=42.0)
    parser.add_argument("--duty", type=float, default=0.38)
    parser.add_argument("--log-file", default="/var/log/oci-anti-idle.log")
    args = parser.parse_args()

    ts = datetime.now(timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ")
    health = check_local_health(args.health_url)
    iters = pulse_cpu(args.duration, args.duty)
    line = f"[{ts}] health={health} pulse_iters={iters} duration={args.duration}s duty={args.duty}\n"

    if args.log_file:
        trim_log(args.log_file)
        try:
            with open(args.log_file, "a", encoding="utf-8") as f:
                f.write(line)
        except OSError:
            print(line.strip())
    else:
        print(line.strip())
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
