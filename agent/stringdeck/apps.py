"""The launcher: installed apps (Start menu), their icons as PNG, launching, and built-in keys.

A launcher item in config.json is one of:
  {"name": "Figma", "app": "com.squirrel.Figma.Figma"}   an app from the Start menu (its AppUserModelID)
  {"name": "Downloads", "run": "%USERPROFILE%\\Downloads"} a file, folder, program or link
  {"name": "Screen record", "action": "screen_record"}    a built-in key (see KEYS)
  {"name": "Export", "steps": [...], ...}                 a key you made yourself (see keys.py)
Any of them can also have "page", "icon" and "color".
"""
import ctypes
import json
import os
import re
import struct
import subprocess
import threading
import time
import zlib
from ctypes import POINTER, byref, c_int, c_long, c_void_p, wintypes

NO_WINDOW = 0x08000000
user32 = ctypes.windll.user32
# Own handles with explicit argument types: 64-bit handles overflow ctypes' default int.
gdi32 = ctypes.WinDLL("gdi32")
_u32 = ctypes.WinDLL("user32")
gdi32.GetObjectW.argtypes = [wintypes.HANDLE, c_int, c_void_p]
gdi32.GetDIBits.argtypes = [wintypes.HDC, wintypes.HBITMAP, wintypes.UINT, wintypes.UINT, c_void_p, c_void_p, wintypes.UINT]
gdi32.DeleteObject.argtypes = [wintypes.HANDLE]
_u32.GetDC.argtypes = [wintypes.HWND]
_u32.GetDC.restype = wintypes.HDC
_u32.ReleaseDC.argtypes = [wintypes.HWND, wintypes.HDC]

# Built-in keys: shortcut keys sent to Windows. name, icon hint for the phone, key sequence (virtual-key codes).
VK_LWIN, VK_SHIFT, VK_MENU, VK_CONTROL = 0x5B, 0x10, 0x12, 0x11
KEYS = {
    "screen_record": ("Screen record", (VK_LWIN, VK_MENU, 0x52)),     # Win+Alt+R, Xbox Game Bar
    "snip": ("Snip", (VK_LWIN, VK_SHIFT, 0x53)),                      # Win+Shift+S
    "screenshot": ("Screenshot", (VK_LWIN, 0x2C)),                   # Win+PrtScn, saved to Pictures\Screenshots
    "show_desktop": ("Desktop", (VK_LWIN, 0x44)),                     # Win+D
    "task_view": ("Task view", (VK_LWIN, 0x09)),                      # Win+Tab
    "game_bar": ("Game Bar", (VK_LWIN, 0x47)),                        # Win+G
    "clipboard_history": ("Clipboard history", (VK_LWIN, 0x56)),      # Win+V
    "emoji": ("Emoji", (VK_LWIN, 0xBE)),                              # Win+.
    "copy": ("Copy", (VK_CONTROL, 0x43)),
    "paste": ("Paste", (VK_CONTROL, 0x56)),
    "undo": ("Undo", (VK_CONTROL, 0x5A)),
    "save": ("Save", (VK_CONTROL, 0x53)),
}


def send_keys(seq) -> None:
    """Press keys in order and release them in reverse, like a person holding a shortcut."""
    for vk in seq:
        user32.keybd_event(vk, 0, 0, 0)
    time.sleep(0.03)
    for vk in reversed(seq):
        user32.keybd_event(vk, 0, 2, 0)


# ---------- installed apps ----------

_installed = {"at": 0.0, "items": []}
_lock = threading.Lock()


def installed(refresh: bool = False) -> list:
    """Every app in the Start menu as {"name", "id"}, sorted by name. Cached for 10 minutes."""
    with _lock:
        if refresh or not _installed["items"] or time.time() - _installed["at"] > 600:
            r = subprocess.run(
                ["powershell", "-NoProfile", "-NonInteractive", "-Command",
                 "[Console]::OutputEncoding=[Text.Encoding]::UTF8; Get-StartApps | ConvertTo-Json -Compress"],
                capture_output=True, timeout=30, creationflags=NO_WINDOW)
            data = json.loads(r.stdout.decode("utf-8", "replace") or "[]")
            if isinstance(data, dict):
                data = [data]
            seen, items = set(), []
            for a in data:
                name, app_id = str(a.get("Name", "")).strip(), str(a.get("AppID", "")).strip()
                low = name.lower()
                # Leave out uninstallers, help files and readmes: nobody wants those on a dock.
                if len(name) < 2 or name.startswith(".") or not app_id or low in seen or any(w in low for w in ("uninstall", "readme", "help", "documentation", "release notes")):
                    continue
                if app_id.lower().endswith((".url", ".txt", ".pdf", ".chm", ".html", ".htm")):
                    continue
                seen.add(low)
                items.append({"name": name, "id": app_id})
            items.sort(key=lambda a: a["name"].lower())
            _installed.update(at=time.time(), items=items)
        return list(_installed["items"])


def launch(item: dict) -> str:
    name = item.get("name", "App")
    if item.get("action"):
        key = KEYS.get(item["action"])
        if not key:
            raise ValueError("Unknown key")
        send_keys(key[1])
        return key[0]
    if item.get("app"):
        subprocess.Popen(["explorer.exe", "shell:AppsFolder\\" + item["app"]], creationflags=NO_WINDOW)
        return f"Opening {name}"
    target = os.path.expandvars(item["run"])
    try:
        os.startfile(target)
    except OSError:
        subprocess.Popen(target, shell=True, creationflags=NO_WINDOW)
    return f"Opening {name}"


def icon_key(item: dict):
    """What the phone asks for to get this item's icon, or None (built-in keys and links use phone icons)."""
    if item.get("app"):
        return "app:" + item["app"]
    run = item.get("run", "")
    if run and "://" not in run and not run.endswith(":"):
        return "run:" + run
    return None


# ---------- icons (IShellItemImageFactory: works for desktop and Store apps alike) ----------

class _SIZE(ctypes.Structure):
    _fields_ = [("cx", c_long), ("cy", c_long)]


class _BITMAP(ctypes.Structure):
    _fields_ = [("bmType", c_long), ("bmWidth", c_long), ("bmHeight", c_long), ("bmWidthBytes", c_long),
                ("bmPlanes", wintypes.WORD), ("bmBitsPixel", wintypes.WORD), ("bmBits", c_void_p)]


class _BITMAPINFOHEADER(ctypes.Structure):
    _fields_ = [("biSize", wintypes.DWORD), ("biWidth", c_long), ("biHeight", c_long), ("biPlanes", wintypes.WORD),
                ("biBitCount", wintypes.WORD), ("biCompression", wintypes.DWORD), ("biSizeImage", wintypes.DWORD),
                ("biXPelsPerMeter", c_long), ("biYPelsPerMeter", c_long), ("biClrUsed", wintypes.DWORD),
                ("biClrImportant", wintypes.DWORD)]


_factory_iface = None


def _factory():
    global _factory_iface
    if _factory_iface is None:
        from comtypes import COMMETHOD, GUID, HRESULT, IUnknown

        class IShellItemImageFactory(IUnknown):
            _iid_ = GUID("{bcc18b79-ba16-442f-80c4-8a59c30c463b}")
            _methods_ = [COMMETHOD([], HRESULT, "GetImage", (["in"], _SIZE, "size"), (["in"], c_int, "flags"),
                                   (["out"], POINTER(wintypes.HBITMAP), "phbm"))]

        _factory_iface = IShellItemImageFactory
    return _factory_iface


def _png(width: int, height: int, rgba: bytes) -> bytes:
    def chunk(kind, data):
        return struct.pack(">I", len(data)) + kind + data + struct.pack(">I", zlib.crc32(kind + data) & 0xFFFFFFFF)
    rows = b"".join(b"\x00" + rgba[y * width * 4:(y + 1) * width * 4] for y in range(height))
    return (b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", struct.pack(">IIBBBBB", width, height, 8, 6, 0, 0, 0))
            + chunk(b"IDAT", zlib.compress(rows, 9)) + chunk(b"IEND", b""))


_icon_cache: dict = {}


def icon_png(key: str, size: int = 128):
    """PNG bytes of an item's icon, or None. Call from a worker thread (it initialises COM itself)."""
    if key in _icon_cache:
        return _icon_cache[key]
    kind, _, value = key.partition(":")
    if kind == "app":
        path = "shell:AppsFolder\\" + value
    elif kind == "run":
        path = os.path.normpath(os.path.expandvars(value))
        if not os.path.isabs(path):
            import shutil
            path = shutil.which(path) or path
    else:
        return None
    import comtypes
    comtypes.CoInitialize()
    hbm = None
    try:
        factory_t = _factory()
        sh = ctypes.windll.shell32
        sh.SHCreateItemFromParsingName.argtypes = [wintypes.LPCWSTR, c_void_p, POINTER(comtypes.GUID), POINTER(c_void_p)]
        ptr = c_void_p()
        if sh.SHCreateItemFromParsingName(path, None, byref(factory_t._iid_), byref(ptr)) != 0 or not ptr:
            _icon_cache[key] = None
            return None
        factory = ctypes.cast(ptr, POINTER(factory_t))
        hbm = factory.GetImage(_SIZE(size, size), 0x4 | 0x1)  # SIIGBF_ICONONLY | SIIGBF_BIGGERSIZEOK
        bm = _BITMAP()
        gdi32.GetObjectW(hbm, ctypes.sizeof(bm), byref(bm))
        w, h = bm.bmWidth, bm.bmHeight
        bih = _BITMAPINFOHEADER(ctypes.sizeof(_BITMAPINFOHEADER), w, -h, 1, 32, 0, 0, 0, 0, 0, 0)
        buf = ctypes.create_string_buffer(w * h * 4)
        dc = _u32.GetDC(None)
        gdi32.GetDIBits(dc, hbm, 0, h, buf, byref(bih), 0)
        _u32.ReleaseDC(None, dc)
        src = buf.raw
        out = bytearray(len(src))
        any_alpha = any(src[i] for i in range(3, len(src), 4))
        for i in range(0, len(src), 4):
            b, g, r, a = src[i], src[i + 1], src[i + 2], src[i + 3]
            if not any_alpha:
                a = 255
            elif 0 < a < 255:  # the shell hands back premultiplied alpha
                r, g, b = min(255, r * 255 // a), min(255, g * 255 // a), min(255, b * 255 // a)
            out[i:i + 4] = bytes((r, g, b, a))
        if not any_alpha:
            # An old-style icon without transparency comes back on a solid plate: clear the plate,
            # filling inward from the edges so the same colour inside the icon stays.
            plate = bytes(out[0:3])
            seen = bytearray(w * h)
            stack = [p for p in range(w)] + [(h - 1) * w + p for p in range(w)] + [y * w for y in range(h)] + [y * w + w - 1 for y in range(h)]
            while stack:
                p = stack.pop()
                if seen[p]:
                    continue
                seen[p] = 1
                if max(abs(out[p * 4 + k] - plate[k]) for k in range(3)) > 6:
                    continue
                out[p * 4 + 3] = 0
                x, y = p % w, p // w
                if x > 0: stack.append(p - 1)
                if x < w - 1: stack.append(p + 1)
                if y > 0: stack.append(p - w)
                if y < h - 1: stack.append(p + w)
        # Trim the empty margin some apps' small icons come with, keeping the icon square and centred.
        xs = [i // 4 % w for i in range(3, len(out), 4) if out[i] > 100]
        ys = [i // 4 // w for i in range(3, len(out), 4) if out[i] > 100]
        if xs:
            x0, x1, y0, y1 = min(xs), max(xs) + 1, min(ys), max(ys) + 1
            side = max(x1 - x0, y1 - y0)
            cx, cy = (x0 + x1) // 2, (y0 + y1) // 2
            x0, y0 = max(0, min(w - side, cx - side // 2)), max(0, min(h - side, cy - side // 2))
            if side < w:
                out = b"".join(bytes(out[((y0 + y) * w + x0) * 4:((y0 + y) * w + x0 + side) * 4]) for y in range(side))
                w = h = side
        data = _png(w, h, bytes(out))
        _icon_cache[key] = data
        return data
    except Exception:
        _icon_cache[key] = None
        return None
    finally:
        if hbm:
            gdi32.DeleteObject(hbm)


# ---------- first-run launcher ----------

# Popular apps put on the launcher the first time, if this PC has them (Start menu names, matched by prefix).
POPULAR = ("ChatGPT", "Claude", "Antigravity", "Adobe Photoshop", "Adobe Illustrator", "Adobe Substance 3D Painter",
           "Corel Painter", "Figma", "Google Chrome", "Microsoft Edge", "Firefox", "Blender", "Bambu Studio",
           "Visual Studio Code", "Spotify", "Discord", "Steam", "OBS Studio", "Docker Desktop")


def short_name(name: str) -> str:
    """"Adobe Photoshop 2027" -> "Photoshop", "Blender 5.1" -> "Blender", "OBS Studio (64bit)" -> "OBS Studio"."""
    n = re.sub(r"\s*\(.*?\)$", "", name)
    n = re.sub(r"^(Adobe|Google|Microsoft)\s+(?=\S)", "", n) if len(n.split()) > 1 else n
    n = re.sub(r"\s+(20\d\d|\d+(\.\d+)+)$", "", n)
    return n.strip()[:40] or name[:40]


def clean(item) -> dict | None:
    """A launcher item made safe to store, or None."""
    if not isinstance(item, dict):
        return None
    from . import keys  # it needs this module too
    if item.get("steps"):
        return keys.clean(item)
    look = keys.look(item)
    name = str(item.get("name", "")).strip()[:40]
    if item.get("action") in KEYS:
        return {"name": name or KEYS[item["action"]][0], "action": item["action"], **look}
    if item.get("app"):
        return {"name": name, "app": str(item["app"]).strip()[:300], **look} if name else None
    run = str(item.get("run", "")).strip()[:400]
    return {"name": name, "run": run, **look} if name and run else None


def seed(current: list) -> list:
    """Add this PC's popular apps and the screen-record and snip keys in front of the current items."""
    try:
        found = installed()
    except Exception:
        found = []
    out = []
    for want in POPULAR:
        hit = next((a for a in found if a["name"].lower().startswith(want.lower())), None)
        if hit and not any(x.get("app") == hit["id"] for x in out):
            name = short_name(hit["name"])
            out.append({"name": name, "app": hit["id"]})
        if len(out) >= 14:
            break
    out += [{"name": "Screen record", "action": "screen_record"}, {"name": "Snip", "action": "snip"}]
    for a in current:
        c = clean(a)
        if c and c not in out:
            out.append(c)
    return out[:48]
