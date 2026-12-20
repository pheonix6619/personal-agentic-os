"""Application configuration loaded from environment variables and .env."""

import secrets
from functools import lru_cache
from pathlib import Path
from pydantic import Field
from pydantic_settings import BaseSettings, SettingsConfigDict

_INSECURE_DEFAULT_SECRETS = {
    "dev-insecure-change-me-32-bytes-minimum!!",
    "changeme",
    "secret",
}


class Settings(BaseSettings):
    """Runtime settings calibrated for a 1 OCPU / 1 GB RAM host."""

    model_config = SettingsConfigDict(
        env_file=".env",
        env_file_encoding="utf-8",
        extra="ignore",
    )

    app_name: str = "Personal Agentic OS"
    environment: str = "production"
    host: str = "127.0.0.1"
    port: int = 8000

    # Storage paths
    data_dir: Path = Path("./data")
    db_path: Path = Path("./data/agentic_os.db")
    uploads_dir: Path = Path("./data/uploads")
    workspace_dir: Path = Path("./data/workspace")
    static_dir: Path | None = None

    # Security & Auth
    secret_key: str = Field(default="")
    session_cookie_name: str = "aos_session"
    session_ttl_seconds: int = 60 * 60 * 24 * 180  # 180 days with sliding renewal
    cookie_secure: bool = False  # True behind HTTPS Caddy/Nginx in production
    allow_registration: bool = True

    # NVIDIA NIM Gateway (server fallback disabled: each user must configure their own key)
    nvidia_api_key: str = ""
    nvidia_base_url: str = "https://integrate.api.nvidia.com/v1"
    nvcf_tts_function_id: str = "877104f7-e885-42b9-8de8-f6e4c6303969"
    nvcf_asr_en_function_id: str = "d3fe9151-442b-4204-a70d-5fcc597fd610"
    nvcf_asr_multi_function_id: str = "b702f636-f60c-4a3d-a6f4-f3568c13bd7d"
    nim_connect_timeout_s: float = 10.0
    nim_ttft_timeout_s: float = 60.0
    nim_stream_idle_timeout_s: float = 300.0
    nim_total_timeout_s: float = 360.0
    sse_heartbeat_interval_s: float = 15.0
    nim_min_request_interval_s: float = 1.65
    user_nim_max_rpm: int = 24
    user_nim_min_cooldown_s: float = 1.75
    user_nim_max_concurrent_turns: int = 1

    # Periodic latency ranking probe (RPM-safe defaults)
    enable_latency_probe: bool = True
    latency_probe_interval_s: int = 300  # probe 1 model every 5 minutes (<=0.2 RPM)
    latency_probe_pause_rpm: int = 20  # pause probes if live user RPM >= 20

    # Media constraints (prevent 1 GB OOM & NIM 413)
    max_upload_bytes: int = 12 * 1024 * 1024  # 12 MB raw upload cap
    max_image_pixels: int = 16_000_000
    target_nim_image_kb: int = 165  # safe margin below ~180-200 KB NVCF ceiling
    max_images_per_message: int = 4

    # Ephemeral file expiration (TTL)
    file_ttl_hours: int = 48
    file_cleanup_interval_s: int = 300

    # Intelligent Context Manager & Execution Policies
    max_context_tokens: int = 16384
    reserved_response_tokens: int = 2048
    chat_max_tool_rounds: int = 8
    agent_max_tool_retries: int = 2
    expose_debug_context_stats: bool = True


def validate_runtime_security(settings: Settings) -> Settings:
    """Enforce strong SECRET_KEY in production; mint ephemeral key for dev/test if unset."""
    raw = (settings.secret_key or "").strip()
    if not raw or len(raw) < 32 or raw in _INSECURE_DEFAULT_SECRETS:
        if settings.environment.strip().lower() == "production":
            raise RuntimeError(
                "SECRET_KEY must be set to a random value >= 32 chars in production (check .env)."
            )
        settings.secret_key = secrets.token_urlsafe(48)
    return settings


@lru_cache
def get_settings() -> Settings:
    """Return cached settings instance and ensure data directories exist."""
    settings = validate_runtime_security(Settings())
    settings.data_dir.mkdir(parents=True, exist_ok=True)
    settings.uploads_dir.mkdir(parents=True, exist_ok=True)
    settings.workspace_dir.mkdir(parents=True, exist_ok=True)
    settings.db_path.parent.mkdir(parents=True, exist_ok=True)
    return settings
