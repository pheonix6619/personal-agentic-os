"""Authentication routes (Sign Up, Sign In, Change Password, Recovery Code, and Reset)."""

import asyncio
import logging
import secrets
import time
import uuid

import httpx
import sqlite3
from fastapi import APIRouter, Depends, HTTPException, Request, Response, status
from pydantic import BaseModel, Field

from ..config import Settings, get_settings
from ..db import get_db
from ..models_registry import probe_all_working_models
from ..security import (
    AuthenticatedUser,
    encrypt_api_key,
    get_current_user,
    hash_api_key,
    hash_password,
    limiter,
    mask_api_key,
    new_csrf_token,
    record_audit_log,
    sign_session_id,
    utc_now_iso,
    verify_password,
)

router = APIRouter(prefix="/api/auth", tags=["auth"])
_auth_logger = logging.getLogger("agenticos.auth")
_auth_bg_tasks: set[asyncio.Task] = set()


class AuthCredentials(BaseModel):
    """Username and password credentials payload."""

    username: str = Field(min_length=3, max_length=64, pattern=r"^[a-zA-Z0-9_.-]+$")
    password: str = Field(min_length=10, max_length=128)


class ChangeCredentialsBody(BaseModel):
    """Authenticated password / username update payload."""

    current_password: str = Field(min_length=1, max_length=128)
    new_password: str | None = Field(default=None, min_length=10, max_length=128)
    new_username: str | None = Field(default=None, min_length=3, max_length=64, pattern=r"^[a-zA-Z0-9_.-]+$")


class ResetWithRecoveryBody(BaseModel):
    """Reset password using username and one-time recovery code."""

    username: str = Field(min_length=3, max_length=64, pattern=r"^[a-zA-Z0-9_.-]+$")
    recovery_code: str = Field(min_length=8, max_length=64)
    new_password: str = Field(min_length=10, max_length=128)


class SaveUserApiKeyBody(BaseModel):
    """Save and optionally verify a user's personal NVIDIA NIM API key."""

    api_key: str = Field(min_length=12, max_length=256)
    validate_key: bool = True


async def _fetch_user_key_summary(conn, user_id: str, settings: Settings) -> dict:
    """Return non-secret API key status fields for user profile payloads."""
    async with conn.execute(
        "SELECT key_hash, masked_hint, updated_at, last_validated_at FROM user_api_keys WHERE user_id = ? AND provider_id = 'nvidia_nim'",
        (user_id,),
    ) as cur:
        key_row = await cur.fetchone()
    if key_row:
        return {
            "has_api_key": True,
            "api_key_masked": key_row["masked_hint"],
            "key_hash_prefix": (key_row["key_hash"] or "")[:12],
            "api_key_updated_at": key_row["updated_at"],
            "api_key_validated_at": key_row["last_validated_at"],
            "server_fallback_available": False,
        }
    return {
        "has_api_key": False,
        "api_key_masked": None,
        "key_hash_prefix": None,
        "api_key_updated_at": None,
        "api_key_validated_at": None,
        "server_fallback_available": False,
    }


def _generate_recovery_code() -> str:
    alphabet = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
    groups = ["".join(secrets.choice(alphabet) for _ in range(4)) for _ in range(3)]
    return "AOS-" + "-".join(groups)


async def _issue_session_cookie(
    conn: any,
    response: Response,
    settings: Settings,
    user_id: str,
) -> str:
    session_id = str(uuid.uuid4())
    csrf = new_csrf_token()
    expires_at = int(time.time()) + settings.session_ttl_seconds
    await conn.execute(
        "INSERT INTO sessions (id, user_id, csrf_token, expires_at, created_at) VALUES (?, ?, ?, ?, ?)",
        (session_id, user_id, csrf, expires_at, utc_now_iso()),
    )
    response.set_cookie(
        key=settings.session_cookie_name,
        value=sign_session_id(session_id, settings),
        httponly=True,
        secure=settings.cookie_secure,
        samesite="lax",
        max_age=settings.session_ttl_seconds,
        path="/",
    )
    return csrf


async def _create_user_account(
    payload: AuthCredentials,
    response: Response,
    settings: Settings,
    owner_only: bool,
) -> dict:
    recovery_code = _generate_recovery_code()
    pw_hash = await hash_password(payload.password)
    rec_hash = await hash_password(recovery_code)
    user_id = str(uuid.uuid4())
    now_iso = utc_now_iso()

    async with get_db(settings.db_path) as conn:
        await conn.execute("BEGIN IMMEDIATE")
        async with conn.execute("SELECT COUNT(*) AS cnt FROM users") as cur:
            row = await cur.fetchone()
        existing_count = int(row["cnt"]) if row else 0

        if owner_only and existing_count > 0:
            await conn.rollback()
            raise HTTPException(status_code=status.HTTP_409_CONFLICT, detail="Owner account already exists")
        if existing_count > 0 and not settings.allow_registration:
            await conn.rollback()
            raise HTTPException(status_code=status.HTTP_403_FORBIDDEN, detail="New user registration is disabled")

        async with conn.execute("SELECT id FROM users WHERE LOWER(username) = LOWER(?)", (payload.username,)) as cur:
            if await cur.fetchone():
                await conn.rollback()
                raise HTTPException(status_code=status.HTTP_409_CONFLICT, detail="Username is already taken")

        role = "owner" if existing_count == 0 else "member"
        try:
            await conn.execute(
                """
                INSERT INTO users (id, username, password_hash, recovery_code_hash, role, created_at)
                VALUES (?, ?, ?, ?, ?, ?)
                """,
                (user_id, payload.username.strip(), pw_hash, rec_hash, role, now_iso),
            )
        except sqlite3.IntegrityError as exc:
            await conn.rollback()
            raise HTTPException(status_code=status.HTTP_409_CONFLICT, detail="Account creation conflict") from exc
        csrf = await _issue_session_cookie(conn, response, settings, user_id)
        await conn.commit()

    await record_audit_log(settings, user_id, "auth.register", "success", payload.username, f"role={role}")
    return {
        "user": {"id": user_id, "username": payload.username.strip(), "role": role},
        "csrf_token": csrf,
        "recovery_code": recovery_code,
    }


@router.get("/status")
async def auth_status(settings: Settings = Depends(get_settings)) -> dict:
    """Return initialization and registration status."""
    async with get_db(settings.db_path) as conn:
        async with conn.execute("SELECT COUNT(*) AS cnt FROM users") as cur:
            row = await cur.fetchone()
    return {
        "initialized": bool(row and int(row["cnt"]) > 0),
        "allow_registration": settings.allow_registration,
    }


@router.post("/bootstrap", status_code=status.HTTP_201_CREATED)
@limiter.limit("5/minute")
async def bootstrap_owner(
    request: Request,
    payload: AuthCredentials,
    response: Response,
    settings: Settings = Depends(get_settings),
) -> dict:
    """Create the initial owner account only when the users table is empty."""
    return await _create_user_account(payload, response, settings, owner_only=True)


@router.post("/register", status_code=status.HTTP_201_CREATED)
@limiter.limit("5/minute")
async def register_user(
    request: Request,
    payload: AuthCredentials,
    response: Response,
    settings: Settings = Depends(get_settings),
) -> dict:
    """Sign up a new user account with isolated personal storage and recovery code."""
    return await _create_user_account(payload, response, settings, owner_only=False)


@router.post("/login")
@limiter.limit("5/minute")
async def login(
    request: Request,
    payload: AuthCredentials,
    response: Response,
    settings: Settings = Depends(get_settings),
) -> dict:
    """Verify Argon2id credentials and issue signed HTTP-only session cookie."""
    async with get_db(settings.db_path) as conn:
        async with conn.execute(
            "SELECT id, username, password_hash, role FROM users WHERE LOWER(username) = LOWER(?)",
            (payload.username.strip(),),
        ) as cur:
            user_row = await cur.fetchone()

    if not user_row or not await verify_password(payload.password, user_row["password_hash"]):
        await record_audit_log(settings, None, "auth.login", "denied", payload.username)
        raise HTTPException(status_code=status.HTTP_401_UNAUTHORIZED, detail="Invalid credentials")

    async with get_db(settings.db_path) as conn:
        csrf = await _issue_session_cookie(conn, response, settings, user_row["id"])
        await conn.commit()

    await record_audit_log(settings, user_row["id"], "auth.login", "success", user_row["username"])
    return {
        "user": {"id": user_row["id"], "username": user_row["username"], "role": user_row["role"]},
        "csrf_token": csrf,
    }


@router.post("/change-password")
@limiter.limit("5/minute")
async def change_credentials(
    request: Request,
    body: ChangeCredentialsBody,
    user: AuthenticatedUser = Depends(get_current_user),
    settings: Settings = Depends(get_settings),
) -> dict:
    """Update username and/or password for the currently signed-in user."""
    if not body.new_password and not body.new_username:
        raise HTTPException(status_code=status.HTTP_400_BAD_REQUEST, detail="Provide new_password or new_username")

    async with get_db(settings.db_path) as conn:
        async with conn.execute("SELECT * FROM users WHERE id = ?", (user.user_id,)) as cur:
            row = await cur.fetchone()
        if not row or not await verify_password(body.current_password, row["password_hash"]):
            await record_audit_log(settings, user.user_id, "auth.change_creds", "denied_bad_password")
            raise HTTPException(status_code=status.HTTP_401_UNAUTHORIZED, detail="Current password is incorrect")

        new_username = row["username"]
        if body.new_username and body.new_username.strip().lower() != row["username"].lower():
            async with conn.execute(
                "SELECT id FROM users WHERE LOWER(username) = LOWER(?) AND id != ?",
                (body.new_username.strip(), user.user_id),
            ) as cur:
                if await cur.fetchone():
                    raise HTTPException(status_code=status.HTTP_409_CONFLICT, detail="Username is already taken")
            new_username = body.new_username.strip()

        new_hash = await hash_password(body.new_password) if body.new_password else row["password_hash"]
        await conn.execute(
            "UPDATE users SET username = ?, password_hash = ? WHERE id = ?",
            (new_username, new_hash, user.user_id),
        )
        # Revoke all other sessions when credentials change
        await conn.execute(
            "DELETE FROM sessions WHERE user_id = ? AND id != ?",
            (user.user_id, user.session_id),
        )
        await conn.commit()

    await record_audit_log(settings, user.user_id, "auth.change_creds", "success", new_username)
    return {"ok": True, "user": {"id": user.user_id, "username": new_username, "role": user.role}}


@router.post("/recovery-code/regenerate")
@limiter.limit("5/minute")
async def regenerate_recovery_code(
    request: Request,
    user: AuthenticatedUser = Depends(get_current_user),
    settings: Settings = Depends(get_settings),
) -> dict:
    """Generate and store a fresh one-time recovery code for password reset."""
    code = _generate_recovery_code()
    rec_hash = await hash_password(code)
    async with get_db(settings.db_path) as conn:
        await conn.execute("UPDATE users SET recovery_code_hash = ? WHERE id = ?", (rec_hash, user.user_id))
        await conn.commit()
    await record_audit_log(settings, user.user_id, "auth.recovery_code_rotated", "success")
    return {"recovery_code": code}


@router.post("/reset-password")
@limiter.limit("5/minute")
async def reset_password_with_recovery(
    request: Request,
    body: ResetWithRecoveryBody,
    response: Response,
    settings: Settings = Depends(get_settings),
) -> dict:
    """Reset password using a valid one-time recovery code and rotate the recovery code."""
    async with get_db(settings.db_path) as conn:
        async with conn.execute(
            "SELECT id, username, recovery_code_hash, role FROM users WHERE LOWER(username) = LOWER(?)",
            (body.username.strip(),),
        ) as cur:
            row = await cur.fetchone()

    if not row or not row["recovery_code_hash"] or not await verify_password(
        body.recovery_code.strip().upper(), row["recovery_code_hash"]
    ):
        await record_audit_log(settings, None, "auth.reset_password", "denied", body.username)
        raise HTTPException(status_code=status.HTTP_401_UNAUTHORIZED, detail="Invalid username or recovery code")

    new_pw_hash = await hash_password(body.new_password)
    next_recovery = _generate_recovery_code()
    next_rec_hash = await hash_password(next_recovery)

    async with get_db(settings.db_path) as conn:
        await conn.execute(
            "UPDATE users SET password_hash = ?, recovery_code_hash = ? WHERE id = ?",
            (new_pw_hash, next_rec_hash, row["id"]),
        )
        await conn.execute("DELETE FROM sessions WHERE user_id = ?", (row["id"],))
        csrf = await _issue_session_cookie(conn, response, settings, row["id"])
        await conn.commit()

    await record_audit_log(settings, row["id"], "auth.reset_password", "success", row["username"])
    return {
        "user": {"id": row["id"], "username": row["username"], "role": row["role"]},
        "csrf_token": csrf,
        "recovery_code": next_recovery,
    }


@router.post("/logout")
async def logout(
    response: Response,
    user: AuthenticatedUser = Depends(get_current_user),
    settings: Settings = Depends(get_settings),
) -> dict:
    """Revoke active session row and clear session cookie."""
    async with get_db(settings.db_path) as conn:
        await conn.execute("DELETE FROM sessions WHERE id = ?", (user.session_id,))
        await conn.commit()
    response.delete_cookie(key=settings.session_cookie_name, path="/")
    await record_audit_log(settings, user.user_id, "auth.logout", "success")
    return {"ok": True}


@router.get("/me")
async def me(
    request: Request,
    response: Response,
    user: AuthenticatedUser = Depends(get_current_user),
    settings: Settings = Depends(get_settings),
) -> dict:
    """Return current user profile, API key status, and CSRF token, renewing aging sessions."""
    now_ts = int(time.time())
    async with get_db(settings.db_path) as conn:
        async with conn.execute("SELECT recovery_code_hash FROM users WHERE id = ?", (user.user_id,)) as cur:
            row = await cur.fetchone()
        async with conn.execute("SELECT expires_at FROM sessions WHERE id = ?", (user.session_id,)) as cur:
            sess_row = await cur.fetchone()
        if sess_row and int(sess_row["expires_at"]) - now_ts < max(3600, settings.session_ttl_seconds // 2):
            new_exp = now_ts + settings.session_ttl_seconds
            await conn.execute("UPDATE sessions SET expires_at = ? WHERE id = ?", (new_exp, user.session_id))
            await conn.commit()
            cookie_val = request.cookies.get(settings.session_cookie_name) or sign_session_id(user.session_id, settings)
            response.set_cookie(
                key=settings.session_cookie_name,
                value=cookie_val,
                httponly=True,
                secure=settings.cookie_secure,
                samesite="lax",
                max_age=settings.session_ttl_seconds,
                path="/",
            )
        key_summary = await _fetch_user_key_summary(conn, user.user_id, settings)
    return {
        "user": {
            "id": user.user_id,
            "username": user.username,
            "role": user.role,
            "has_recovery_code": bool(row and row["recovery_code_hash"]),
            **key_summary,
        },
        "csrf_token": user.csrf_token,
    }


@router.put("/api-key")
@limiter.limit("10/minute")
async def save_user_api_key(
    request: Request,
    body: SaveUserApiKeyBody,
    user: AuthenticatedUser = Depends(get_current_user),
    settings: Settings = Depends(get_settings),
) -> dict:
    """Hash, encrypt with user-bound AES-GCM AAD, optionally verify against NIM, and store the user's API key."""
    candidate = body.api_key.strip()
    if any(ch.isspace() for ch in candidate) or len(candidate) < 12:
        raise HTTPException(
            status_code=status.HTTP_400_BAD_REQUEST,
            detail="API key must not contain spaces and must be at least 12 characters.",
        )

    validated_at: str | None = None
    if body.validate_key:
        http_client: httpx.AsyncClient | None = getattr(request.app.state, "http_client", None)
        close_after = False
        if http_client is None:
            http_client = httpx.AsyncClient(timeout=10.0)
            close_after = True
        try:
            resp = await http_client.get(
                f"{settings.nvidia_base_url.rstrip('/')}/models",
                headers={"Authorization": f"Bearer {candidate}"},
                timeout=10.0,
            )
            if resp.status_code in (401, 403):
                await record_audit_log(settings, user.user_id, "auth.api_key.save", "denied_invalid_nim_key")
                raise HTTPException(
                    status_code=status.HTTP_400_BAD_REQUEST,
                    detail=f"NVIDIA NIM rejected this API key (HTTP {resp.status_code}). Check build.nvidia.com and copy the full nvapi-... key.",
                )
            if resp.status_code == 200:
                validated_at = utc_now_iso()
        except HTTPException:
            raise
        except httpx.HTTPError as exc:
            await record_audit_log(settings, user.user_id, "auth.api_key.save", "nim_verify_network_error", detail=type(exc).__name__)
            raise HTTPException(
                status_code=status.HTTP_502_BAD_GATEWAY,
                detail=f"Could not reach NVIDIA NIM to verify key ({type(exc).__name__}). Retry or uncheck live check.",
            ) from exc
        finally:
            if close_after:
                await http_client.aclose()

    key_hash = hash_api_key(candidate, settings)
    encrypted = encrypt_api_key(candidate, user.user_id, settings)
    masked = mask_api_key(candidate)
    now_iso = utc_now_iso()

    async with get_db(settings.db_path) as conn:
        await conn.execute(
            """
            INSERT INTO user_api_keys (
                user_id, provider_id, key_hash, encrypted_key, masked_hint,
                created_at, updated_at, last_validated_at
            ) VALUES (?, 'nvidia_nim', ?, ?, ?, ?, ?, ?)
            ON CONFLICT(user_id) DO UPDATE SET
                key_hash = excluded.key_hash,
                encrypted_key = excluded.encrypted_key,
                masked_hint = excluded.masked_hint,
                updated_at = excluded.updated_at,
                last_validated_at = excluded.last_validated_at
            """,
            (user.user_id, key_hash, encrypted, masked, now_iso, now_iso, validated_at),
        )
        await conn.commit()
        key_summary = await _fetch_user_key_summary(conn, user.user_id, settings)

    await record_audit_log(settings, user.user_id, "auth.api_key.save", "success", resource=masked)
    shared_client: httpx.AsyncClient | None = getattr(request.app.state, "http_client", None)
    if shared_client is not None and body.validate_key:
        probe_task = asyncio.create_task(
            probe_all_working_models(settings, shared_client, api_key=candidate, user_id=user.user_id)
        )
        _auth_bg_tasks.add(probe_task)

        def _cleanup_probe(done_task: asyncio.Task) -> None:
            _auth_bg_tasks.discard(done_task)
            if not done_task.cancelled():
                exc = done_task.exception()
                if exc is not None:
                    _auth_logger.warning("Background NIM probe after key save failed: %s", exc)

        probe_task.add_done_callback(_cleanup_probe)
    return {"ok": True, **key_summary}


@router.delete("/api-key")
@limiter.limit("10/minute")
async def delete_user_api_key(
    request: Request,
    user: AuthenticatedUser = Depends(get_current_user),
    settings: Settings = Depends(get_settings),
) -> dict:
    """Remove the user's stored personal NVIDIA NIM API key from isolated storage."""
    async with get_db(settings.db_path) as conn:
        await conn.execute(
            "DELETE FROM user_api_keys WHERE user_id = ? AND provider_id = 'nvidia_nim'",
            (user.user_id,),
        )
        await conn.commit()
        key_summary = await _fetch_user_key_summary(conn, user.user_id, settings)
    await record_audit_log(settings, user.user_id, "auth.api_key.delete", "success")
    return {"ok": True, **key_summary}
