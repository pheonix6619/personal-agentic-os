"""Memory-safe image validation and adaptive compression for 1 GB RAM + NVIDIA NIM."""

import asyncio
import base64
import hashlib
import io
from dataclasses import dataclass
from pathlib import Path

from PIL import Image, ImageOps

# Prevent decompression bombs from exhausting 1 GB physical RAM.
Image.MAX_IMAGE_PIXELS = 16_000_000

# Serialize image decode/re-encode to avoid concurrent RAM spikes.
media_semaphore = asyncio.Semaphore(1)

ALLOWED_IMAGE_FORMATS = {
    "JPEG": "image/jpeg",
    "PNG": "image/png",
    "WEBP": "image/webp",
    "GIF": "image/gif",
}


@dataclass(slots=True)
class ProcessedImage:
    """Result of validating and preparing an uploaded image."""

    raw_path: Path
    nim_path: Path
    mime_type: str
    raw_bytes: int
    nim_bytes: int
    width: int
    height: int
    sha256: str


def _process_image_sync(
    raw_bytes: bytes,
    raw_dest: Path,
    nim_dest: Path,
    target_nim_kb: int,
) -> ProcessedImage:
    """Validate image magic bytes, strip EXIF, and produce a NIM-safe JPEG <= target_nim_kb."""
    sha256 = hashlib.sha256(raw_bytes).hexdigest()

    with Image.open(io.BytesIO(raw_bytes)) as img:
        fmt = (img.format or "").upper()
        if fmt not in ALLOWED_IMAGE_FORMATS:
            raise ValueError(f"Unsupported image format: {fmt or 'unknown'}")

        mime_type = ALLOWED_IMAGE_FORMATS[fmt]
        img = ImageOps.exif_transpose(img)
        orig_width, orig_height = img.size

        # Persist original validated bytes (without trusting user-supplied extension).
        raw_dest.write_bytes(raw_bytes)

        # Convert alpha/palette formats onto a white background for deterministic JPEG output.
        if img.mode in ("RGBA", "LA") or (img.mode == "P" and "transparency" in img.info):
            background = Image.new("RGB", img.size, (255, 255, 255))
            rgba = img.convert("RGBA")
            background.paste(rgba, mask=rgba.split()[-1])
            work_img = background
        elif img.mode != "RGB":
            work_img = img.convert("RGB")
        else:
            work_img = img.copy()

    # Keep raw base64 encoded payload under target_nim_kb (~165 KB binary -> ~220 KB base64,
    # or target raw bytes so base64 data URI fits cleanly below NIM's ~180-200 KB payload cap).
    # Base64 expands bytes by ~4/3, so raw JPEG target = int(target_nim_kb * 1024 * 0.72).
    max_raw_for_b64 = int(target_nim_kb * 1024 * 0.72)

    encoded = b""
    for max_edge in (1536, 1280, 1024, 768, 512):
        candidate = work_img.copy()
        candidate.thumbnail((max_edge, max_edge), Image.Resampling.LANCZOS)
        for quality in (84, 74, 64, 54):
            buf = io.BytesIO()
            candidate.save(buf, format="JPEG", quality=quality, optimize=True)
            encoded = buf.getvalue()
            if len(encoded) <= max_raw_for_b64:
                nim_dest.write_bytes(encoded)
                return ProcessedImage(
                    raw_path=raw_dest,
                    nim_path=nim_dest,
                    mime_type=mime_type,
                    raw_bytes=len(raw_bytes),
                    nim_bytes=len(encoded),
                    width=orig_width,
                    height=orig_height,
                    sha256=sha256,
                )

    nim_dest.write_bytes(encoded)
    return ProcessedImage(
        raw_path=raw_dest,
        nim_path=nim_dest,
        mime_type=mime_type,
        raw_bytes=len(raw_bytes),
        nim_bytes=len(encoded),
        width=orig_width,
        height=orig_height,
        sha256=sha256,
    )


async def validate_and_prepare_image(
    raw_bytes: bytes,
    raw_dest: Path,
    nim_dest: Path,
    target_nim_kb: int = 165,
) -> ProcessedImage:
    """Process an uploaded image safely inside the global media semaphore."""
    async with media_semaphore:
        return await asyncio.to_thread(
            _process_image_sync,
            raw_bytes,
            raw_dest,
            nim_dest,
            target_nim_kb,
        )


def encode_nim_data_uri(nim_path: Path) -> str:
    """Encode the pre-compressed NIM JPEG file as an inline data URI."""
    payload = nim_path.read_bytes()
    b64 = base64.b64encode(payload).decode("ascii")
    return f"data:image/jpeg;base64,{b64}"
