"""Authentication, Argon2id (1 GB RAM tuned), CSRF, rate limiting, and SSRF guards."""

import asyncio
import base64
import hashlib
import hmac
import ipaddress
import secrets
import socket
import time
from datetime import datetime, timezone
from typing import Any
from urllib.parse import urlparse

import httpx
from cryptography.hazmat.primitives import hashes
from cryptography.hazmat.primitives.ciphers.aead import AESGCM
from cryptography.hazmat.primitives.kdf.hkdf import HKDF

from fastapi import Depends, HTTPException, Request, status
from itsdangerous import BadSignature, SignatureExpired, URLSafeTimedSerializer
from pwdlib import PasswordHash
from pwdlib.hashers.argon2 import Argon2Hasher
from slowapi import Limiter
from slowapi.util import get_remote_address

from .config import Settings, get_settings
from .db import get_db

# Serialize memory-intensive Argon2id operations on a 1 GB RAM host.
_auth_semaphore = asyncio.Semaphore(1)

# Tuned Argon2id (~19 MiB per hash instead of 64 MiB default) per OWASP & 1 GB budget.
_password_hasher = PasswordHash(
    (
        Argon2Hasher(
            time_cost=2,
            memory_cost=19456,
            parallelism=1,
        ),
    )
)

limiter = Limiter(key_func=get_remote_address)


def utc_now_iso() -> str:
    """Return current UTC timestamp in ISO-8601 format."""
    return datetime.now(timezone.utc).isoformat()


async def hash_password(password: str) -> str:
    """Hash a password with Argon2id inside a single-flight semaphore."""
    async with _auth_semaphore:
        return await asyncio.to_thread(_password_hasher.hash, password)


async def verify_password(password: str, stored_hash: str) -> bool:
    """Verify a password against its Argon2id hash inside a single-flight semaphore."""
    async with _auth_semaphore:
        return await asyncio.to_thread(_password_hasher.verify, password, stored_hash)


def sign_session_id(session_id: str, settings: Settings) -> str:
    """Sign a session ID for storage in an HTTP-only cookie."""
    serializer = URLSafeTimedSerializer(settings.secret_key, salt="aos-session-v1")
    return serializer.dumps(session_id)


def verify_signed_session_id(token: str, settings: Settings) -> str | None:
    """Verify signed session cookie token and return session_id if valid."""
    serializer = URLSafeTimedSerializer(settings.secret_key, salt="aos-session-v1")
    try:
        value = serializer.loads(token, max_age=settings.session_ttl_seconds)
        return str(value)
    except (BadSignature, SignatureExpired):
        return None


async def record_audit_log(
    settings: Settings,
    user_id: str | None,
    action: str,
    outcome: str,
    resource: str | None = None,
    detail: str | None = None,
) -> None:
    """Persist a security or operational audit event in SQLite."""
    async with get_db(settings.db_path) as conn:
        await conn.execute(
            """
            INSERT INTO audit_logs (user_id, action, resource, outcome, detail, created_at)
            VALUES (?, ?, ?, ?, ?, ?)
            """,
            (user_id, action, resource, outcome, detail, utc_now_iso()),
        )
        await conn.commit()


class AuthenticatedUser:
    """Authenticated user context bound to an active SQLite session."""

    def __init__(self, user_id: str, username: str, role: str, session_id: str, csrf_token: str):
        self.user_id = user_id
        self.username = username
        self.role = role
        self.session_id = session_id
        self.csrf_token = csrf_token


async def get_current_user(
    request: Request,
    settings: Settings = Depends(get_settings),
) -> AuthenticatedUser:
    """Authenticate caller from signed HTTP-only session cookie and SQLite sessions."""
    cookie_val = request.cookies.get(settings.session_cookie_name)
    if not cookie_val:
        raise HTTPException(status_code=status.HTTP_401_UNAUTHORIZED, detail="Authentication required")

    session_id = verify_signed_session_id(cookie_val, settings)
    if not session_id:
        raise HTTPException(status_code=status.HTTP_401_UNAUTHORIZED, detail="Invalid or expired session")

    now_ts = int(time.time())
    async with get_db(settings.db_path) as conn:
        async with conn.execute(
            """
            SELECT s.id AS session_id, s.csrf_token, s.expires_at,
                   u.id AS user_id, u.username, u.role
            FROM sessions s
            JOIN users u ON u.id = s.user_id
            WHERE s.id = ?
            """,
            (session_id,),
        ) as cur:
            row = await cur.fetchone()

    if not row or int(row["expires_at"]) < now_ts:
        raise HTTPException(status_code=status.HTTP_401_UNAUTHORIZED, detail="Session expired")

    # Enforce CSRF header on all state-mutating cookie-authenticated requests.
    if request.method in {"POST", "PUT", "PATCH", "DELETE"}:
        csrf_header = request.headers.get("X-CSRF-Token", "")
        if not csrf_header or not hmac.compare_digest(csrf_header, row["csrf_token"]):
            raise HTTPException(status_code=status.HTTP_403_FORBIDDEN, detail="Invalid CSRF token")

    return AuthenticatedUser(
        user_id=row["user_id"],
        username=row["username"],
        role=row["role"],
        session_id=row["session_id"],
        csrf_token=row["csrf_token"],
    )


def new_csrf_token() -> str:
    """Generate a high-entropy CSRF token."""
    return secrets.token_urlsafe(32)


def _ensure_public_ip(ip_str: str) -> ipaddress.IPv4Address | ipaddress.IPv6Address:
    """Validate that an IP literal belongs strictly to the public internet."""
    ip_obj = ipaddress.ip_address(ip_str)
    if (
        ip_obj.is_private
        or ip_obj.is_loopback
        or ip_obj.is_link_local
        or ip_obj.is_multicast
        or ip_obj.is_reserved
        or ip_obj.is_unspecified
    ):
        raise ValueError(f"Blocked non-public IP resolution: {ip_str}")
    return ip_obj


def validate_external_url(raw_url: str) -> tuple[str, list[str]]:
    """
    Validate an external URL against SSRF targets (OCI IMDS 169.254.169.254,
    RFC1918 private ranges, loopback, link-local, multicast).
    Returns normalized URL and resolved safe public IP strings.
    """
    parsed = urlparse(raw_url)
    if parsed.scheme not in {"http", "https"} or not parsed.hostname:
        raise ValueError("Only http/https URLs with a valid hostname are permitted")

    hostname = parsed.hostname.strip().lower()
    if hostname in {"localhost", "metadata.google.internal"}:
        raise ValueError("Blocked internal hostname")

    port = parsed.port or (443 if parsed.scheme == "https" else 80)
    try:
        addr_infos = socket.getaddrinfo(hostname, port, type=socket.SOCK_STREAM)
    except socket.gaierror as exc:
        raise ValueError(f"DNS resolution failed: {exc}") from exc

    resolved_ips: list[str] = []
    for _, _, _, _, sockaddr in addr_infos:
        ip_str = sockaddr[0]
        _ensure_public_ip(ip_str)
        if ip_str not in resolved_ips:
            resolved_ips.append(ip_str)

    if not resolved_ips:
        raise ValueError("No valid public IP addresses resolved")
    return raw_url, resolved_ips


async def ssrf_safe_get(http_client: httpx.AsyncClient, raw_url: str, **kwargs: Any) -> httpx.Response:
    """
    Perform an SSRF-hardened GET with DNS pinning to prevent TOCTOU DNS rebinding.
    Pins the validated public IP + Host/SNI for live AsyncHTTPTransport connections while
    preserving full URL compatibility for unit-test MockTransport harnesses.
    """
    _, resolved_ips = validate_external_url(raw_url)
    parsed = urlparse(raw_url)
    transport = getattr(http_client, "_transport", None)
    call_kwargs = dict(kwargs)
    call_kwargs.setdefault("follow_redirects", False)

    target_url = raw_url
    if isinstance(transport, httpx.AsyncHTTPTransport) and resolved_ips:
        pinned_ip = resolved_ips[0]
        ip_host = f"[{pinned_ip}]" if ":" in pinned_ip else pinned_ip
        port_suffix = f":{parsed.port}" if parsed.port else ""
        path_part = parsed.path or "/"
        query_part = f"?{parsed.query}" if parsed.query else ""
        target_url = f"{parsed.scheme}://{ip_host}{port_suffix}{path_part}{query_part}"

        merged_headers = dict(call_kwargs.pop("headers", None) or {})
        merged_headers.setdefault("Host", parsed.netloc)
        call_kwargs["headers"] = merged_headers

        if parsed.scheme == "https" and parsed.hostname:
            merged_ext = dict(call_kwargs.pop("extensions", None) or {})
            merged_ext.setdefault("sni_hostname", parsed.hostname)
            call_kwargs["extensions"] = merged_ext

    resp = await http_client.get(target_url, **call_kwargs)
    net_stream = resp.extensions.get("network_stream")
    if net_stream is not None:
        try:
            peer = net_stream.get_extra_info("peername")
            if peer and isinstance(peer, tuple) and peer[0]:
                _ensure_public_ip(str(peer[0]))
        except ValueError:
            await resp.aclose()
            raise
    return resp


def _derive_api_key_cipher_key(settings: Settings) -> bytes:
    """Derive a 256-bit AES-GCM key from the backend secret key using HKDF-SHA256."""
    return HKDF(
        algorithm=hashes.SHA256(),
        length=32,
        salt=b"aos-user-api-key-enc-v1",
        info=b"nvidia-nim-key-v1",
    ).derive(settings.secret_key.encode("utf-8"))


def hash_api_key(api_key: str, settings: Settings) -> str:
    """Compute a keyed HMAC-SHA256 fingerprint of a user API key (never raw plaintext)."""
    cleaned = api_key.strip()
    return hmac.new(
        settings.secret_key.encode("utf-8"),
        f"aos-api-key-hash-v1:{cleaned}".encode("utf-8"),
        hashlib.sha256,
    ).hexdigest()


def encrypt_api_key(api_key: str, user_id: str, settings: Settings) -> str:
    """Encrypt a user's API key using AES-256-GCM bound to user_id via AAD."""
    cleaned = api_key.strip()
    nonce = secrets.token_bytes(12)
    ciphertext = AESGCM(_derive_api_key_cipher_key(settings)).encrypt(
        nonce,
        cleaned.encode("utf-8"),
        user_id.encode("utf-8"),
    )
    return "v1:" + base64.urlsafe_b64encode(nonce + ciphertext).decode("ascii")


def decrypt_api_key(token: str, user_id: str, settings: Settings) -> str:
    """Decrypt a user's AES-256-GCM encrypted API key verifying user_id AAD binding."""
    if not token or not token.startswith("v1:"):
        raise ValueError("Unsupported encrypted API key format")
    raw = base64.urlsafe_b64decode(token[3:].encode("ascii"))
    if len(raw) <= 12:
        raise ValueError("Corrupted encrypted API key payload")
    nonce, ciphertext = raw[:12], raw[12:]
    plaintext = AESGCM(_derive_api_key_cipher_key(settings)).decrypt(
        nonce,
        ciphertext,
        user_id.encode("utf-8"),
    )
    return plaintext.decode("utf-8")


def mask_api_key(api_key: str) -> str:
    """Return a display-safe masked representation of an API key (e.g., nvapi-••••abcd)."""
    cleaned = api_key.strip()
    tail = cleaned[-4:] if len(cleaned) >= 4 else cleaned
    if cleaned.startswith("nvapi-"):
        return f"nvapi-••••{tail}"
    return f"••••{tail}"


async def resolve_user_nvidia_api_key(settings: Settings, user_id: str | None) -> tuple[str | None, str]:
    """
    Resolve effective NVIDIA NIM API key strictly from the user's encrypted `user_api_keys` row.
    Server-level fallback is disabled so every user uses their own API key.
    Returns (api_key, source) where source is 'user' or 'none'.
    """
    if user_id:
        async with get_db(settings.db_path) as conn:
            async with conn.execute(
                "SELECT key_hash, encrypted_key FROM user_api_keys WHERE user_id = ? AND provider_id = 'nvidia_nim'",
                (user_id,),
            ) as cur:
                row = await cur.fetchone()
        if row:
            try:
                decrypted = decrypt_api_key(row["encrypted_key"], user_id, settings)
                if hmac.compare_digest(hash_api_key(decrypted, settings), row["key_hash"]):
                    return decrypted, "user"
            except Exception:
                pass
    return None, "none"
