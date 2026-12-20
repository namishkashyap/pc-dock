"""The PC's desktop wallpaper, shrunk for the phone's ambient page (a JPEG of at most 1920 px on its long side)."""
import ctypes
import io
import os
from pathlib import Path

SPI_GETDESKWALLPAPER = 0x0073


def _path() -> Path | None:
    buf = ctypes.create_unicode_buffer(520)
    if ctypes.windll.user32.SystemParametersInfoW(SPI_GETDESKWALLPAPER, len(buf), buf, 0) and buf.value:
        p = Path(buf.value)
        if p.is_file():
            return p
    # Slideshows and Spotlight leave the picture Windows actually shows here.
    p = Path(os.environ.get("APPDATA", "")) / "Microsoft" / "Windows" / "Themes" / "TranscodedWallpaper"
    return p if p.is_file() else None


def jpeg(long_side: int = 1920) -> bytes | None:
    """The wallpaper as JPEG bytes, or None when the desktop is a plain colour."""
    p = _path()
    if p is None:
        return None
    from PIL import Image  # imported here: only this feature needs it
    with Image.open(p) as im:
        im = im.convert("RGB")
        im.thumbnail((long_side, long_side))
        out = io.BytesIO()
        im.save(out, "JPEG", quality=82, optimize=True)
        return out.getvalue()
