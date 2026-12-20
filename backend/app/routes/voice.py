"""Server-proxied Voice routes (NVIDIA NVCF Magpie TTS + Parakeet/Whisper ASR)."""

import time
from typing import Any

import httpx
from fastapi import APIRouter, Depends, File, Form, HTTPException, Request, Response, UploadFile, status
from pydantic import BaseModel, Field

from ..config import Settings, get_settings
from ..security import AuthenticatedUser, get_current_user, limiter, resolve_user_nvidia_api_key

router = APIRouter(prefix="/api/voice", tags=["voice"])

_MAX_AUDIO_UPLOAD_BYTES = 6 * 1024 * 1024
_VOICE_CACHE_TTL_S = 900.0
_voices_cache: tuple[float, list[str]] = (0.0, [])

_PERSONA_MAGPIE_VOICE_MAP: dict[str, tuple[str, str]] = {
    "ultron": ("Magpie-Multilingual.EN-US.Jason.Angry", "Magpie-Multilingual.EN-US.Jason"),
    "jarvis": ("Magpie-Multilingual.EN-US.Leo.Calm", "Magpie-Multilingual.EN-US.Leo"),
    "friday": ("Magpie-Multilingual.EN-US.Aria", "Magpie-Multilingual.EN-US.Aria"),
    "edith": ("Magpie-Multilingual.EN-US.Sofia", "Magpie-Multilingual.EN-US.Sofia"),
    "tony_stark": ("Magpie-Multilingual.EN-US.Ray", "Magpie-Multilingual.EN-US.Ray"),
    "deadpool": ("Magpie-Multilingual.EN-US.Jason.Happy", "Magpie-Multilingual.EN-US.Jason"),
}


class TtsRequestBody(BaseModel):
    """TTS synthesis request payload."""

    text: str = Field(min_length=1, max_length=2000)
    personality_id: str = Field(default="jarvis", max_length=64)
    voice: str = Field(default="", max_length=120)
    language: str = Field(default="en-US", max_length=24)
    sample_rate_hz: int = Field(default=22050, ge=16000, le=48000)


def _resolve_magpie_voice(personality_id: str, explicit_voice: str) -> tuple[str, str]:
    clean_explicit = (explicit_voice or "").strip()
    if clean_explicit:
        base = ".".join(clean_explicit.split(".")[:3]) if clean_explicit.count(".") >= 3 else clean_explicit
        return clean_explicit, base
    return _PERSONA_MAGPIE_VOICE_MAP.get(
        (personality_id or "").strip().lower(),
        ("Magpie-Multilingual.EN-US.Aria", "Magpie-Multilingual.EN-US.Aria"),
    )


def _normalize_magpie_language(language: str) -> str:
    low = (language or "").strip().lower()
    if low.startswith("hi"):
        return "hi-IN"
    return "en-US"


def _normalize_asr_language(language: str) -> str:
    low = (language or "").strip().lower()
    if low.startswith("te"):
        return "te"
    if low in ("", "auto"):
        return ""
    if low == "en-in":
        return "en-IN"
    return "en-US"


def _parse_upstream_error(resp: httpx.Response) -> str:
    try:
        obj = resp.json()
        if isinstance(obj, dict):
            err = obj.get("error")
            if isinstance(err, dict) and err.get("message"):
                return str(err["message"])
            if obj.get("detail"):
                return str(obj["detail"])
            if obj.get("message"):
                return str(obj["message"])
    except Exception:
        pass
    return resp.text[:300] or f"HTTP {resp.status_code}"


@router.get("/voices")
async def list_server_voices(
    request: Request,
    user: AuthenticatedUser = Depends(get_current_user),
    settings: Settings = Depends(get_settings),
) -> dict[str, Any]:
    """List available NVIDIA Magpie TTS voices (cached briefly to save quota)."""
    global _voices_cache
    now = time.monotonic()
    if _voices_cache[1] and (now - _voices_cache[0]) < _VOICE_CACHE_TTL_S:
        return {"voices": _voices_cache[1], "cached": True}

    api_key, _ = await resolve_user_nvidia_api_key(settings, user.user_id)
    defaults = [
        "Magpie-Multilingual.EN-US.Aria",
        "Magpie-Multilingual.EN-US.Jason",
        "Magpie-Multilingual.EN-US.Jason.Angry",
        "Magpie-Multilingual.EN-US.Jason.Happy",
        "Magpie-Multilingual.EN-US.Leo",
        "Magpie-Multilingual.EN-US.Leo.Calm",
        "Magpie-Multilingual.EN-US.Sofia",
        "Magpie-Multilingual.EN-US.Ray",
        "Magpie-Multilingual.EN-US.Mia",
    ]
    if not api_key:
        return {"voices": defaults, "cached": False}

    url = f"https://{settings.nvcf_tts_function_id}.invocation.api.nvcf.nvidia.com/v1/audio/list_voices"
    client: httpx.AsyncClient = request.app.state.http_client
    try:
        resp = await client.get(
            url,
            headers={"Authorization": f"Bearer {api_key}"},
            timeout=httpx.Timeout(12.0),
        )
        if resp.status_code == 200:
            payload = resp.json()
            extracted: list[str] = []
            if isinstance(payload, dict):
                for val in payload.values():
                    if isinstance(val, dict):
                        voices_list = val.get("voices")
                        if isinstance(voices_list, list):
                            extracted.extend(str(v) for v in voices_list if v)
                    elif isinstance(val, list):
                        extracted.extend(str(v) for v in val if isinstance(v, str) and v)
            elif isinstance(payload, list):
                extracted = [str(v) for v in payload if isinstance(v, str) and v]
            en_voices = sorted({v for v in extracted if "EN-US" in v or "HI-IN" in v or "Magpie" in v})
            if en_voices:
                _voices_cache = (now, en_voices)
                return {"voices": en_voices, "cached": False}
    except Exception:
        pass
    return {"voices": defaults, "cached": False}


@router.post("/tts")
@limiter.limit("60/minute")
async def synthesize_server_speech(
    body: TtsRequestBody,
    request: Request,
    user: AuthenticatedUser = Depends(get_current_user),
    settings: Settings = Depends(get_settings),
) -> Response:
    """Synthesize natural neural speech via NVIDIA Magpie TTS using the user's encrypted NIM key."""
    api_key, _ = await resolve_user_nvidia_api_key(settings, user.user_id)
    if not api_key:
        raise HTTPException(
            status_code=status.HTTP_400_BAD_REQUEST,
            detail="Add your NVIDIA NIM API key in Profile to use Server Voice.",
        )

    primary_voice, fallback_voice = _resolve_magpie_voice(body.personality_id, body.voice)
    magpie_lang = _normalize_magpie_language(body.language)
    url = f"https://{settings.nvcf_tts_function_id}.invocation.api.nvcf.nvidia.com/v1/audio/synthesize"
    client: httpx.AsyncClient = request.app.state.http_client

    async def _call_magpie(voice_id: str) -> httpx.Response:
        files = {
            "text": (None, body.text.strip()),
            "language": (None, magpie_lang),
            "voice": (None, voice_id),
            "encoding": (None, "LINEAR_PCM"),
            "sample_rate_hz": (None, str(body.sample_rate_hz)),
        }
        return await client.post(
            url,
            headers={"Authorization": f"Bearer {api_key}"},
            files=files,
            timeout=httpx.Timeout(connect=8.0, read=25.0, write=10.0, pool=8.0),
        )

    resp = await _call_magpie(primary_voice)
    if resp.status_code in (400, 422) and fallback_voice != primary_voice:
        resp = await _call_magpie(fallback_voice)

    if resp.status_code != 200:
        raise HTTPException(
            status_code=status.HTTP_502_BAD_GATEWAY if resp.status_code >= 500 else resp.status_code,
            detail=f"NVIDIA TTS error: {_parse_upstream_error(resp)}",
        )

    return Response(
        content=resp.content,
        media_type="audio/wav",
        headers={"Cache-Control": "no-store"},
    )


@router.post("/stt")
@limiter.limit("90/minute")
async def transcribe_server_speech(
    request: Request,
    file: UploadFile = File(...),
    language: str = Form(default="en-US"),
    user: AuthenticatedUser = Depends(get_current_user),
    settings: Settings = Depends(get_settings),
) -> dict[str, Any]:
    """Transcribe captured 16kHz audio via NVIDIA Parakeet TDT (or Whisper Large-v3 for multilingual)."""
    api_key, _ = await resolve_user_nvidia_api_key(settings, user.user_id)
    if not api_key:
        raise HTTPException(
            status_code=status.HTTP_400_BAD_REQUEST,
            detail="Add your NVIDIA NIM API key in Profile to use Server Voice.",
        )

    audio_bytes = await file.read(_MAX_AUDIO_UPLOAD_BYTES + 1)
    if not audio_bytes:
        raise HTTPException(status_code=status.HTTP_400_BAD_REQUEST, detail="Audio clip is empty")
    if len(audio_bytes) > _MAX_AUDIO_UPLOAD_BYTES:
        raise HTTPException(status_code=status.HTTP_413_CONTENT_TOO_LARGE, detail="Audio clip exceeds 6 MB limit")

    asr_lang = _normalize_asr_language(language)
    use_multi = asr_lang in ("te", "")
    primary_fid = settings.nvcf_asr_multi_function_id if use_multi else settings.nvcf_asr_en_function_id
    fallback_fid = settings.nvcf_asr_en_function_id if use_multi else settings.nvcf_asr_multi_function_id

    client: httpx.AsyncClient = request.app.state.http_client

    async def _call_asr(fid: str, lang_tag: str) -> httpx.Response:
        url = f"https://{fid}.invocation.api.nvcf.nvidia.com/v1/audio/transcriptions"
        form_files: dict[str, Any] = {
            "file": (file.filename or "audio.wav", audio_bytes, file.content_type or "audio/wav"),
        }
        if lang_tag:
            form_files["language"] = (None, "en" if lang_tag == "en-IN" and fid == settings.nvcf_asr_multi_function_id else lang_tag)
        return await client.post(
            url,
            headers={"Authorization": f"Bearer {api_key}"},
            files=form_files,
            timeout=httpx.Timeout(connect=8.0, read=25.0, write=15.0, pool=8.0),
        )

    used_fid = primary_fid
    resp = await _call_asr(primary_fid, asr_lang)
    if resp.status_code in (400, 404, 422) and fallback_fid and fallback_fid != primary_fid:
        used_fid = fallback_fid
        resp = await _call_asr(fallback_fid, "en" if asr_lang.startswith("en") else asr_lang)

    if resp.status_code != 200:
        raise HTTPException(
            status_code=status.HTTP_502_BAD_GATEWAY if resp.status_code >= 500 else resp.status_code,
            detail=f"NVIDIA STT error: {_parse_upstream_error(resp)}",
        )

    try:
        data = resp.json()
        transcript = str(data.get("text") or "").strip()
    except Exception:
        transcript = resp.text.strip()

    provider_name = "nvidia_whisper" if used_fid == settings.nvcf_asr_multi_function_id else "nvidia_parakeet"
    return {"text": transcript, "provider": provider_name}
