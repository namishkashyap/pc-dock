"""Your own keys: a name, an icon, a colour and the steps the PC does when you tap it.

A custom key in config.json (beside the launcher's app, run and action items):
  {"id": "9f2c01ab", "name": "Export PNG", "icon": "image", "color": "#FF7A59", "page": "3b0d",
   "steps": [{"do": "keys", "keys": ["ctrl", "alt", "s"]}, {"do": "wait", "ms": 500}, {"do": "text", "text": "final"}],
   "off":  {"name": "...", "steps": [...]},     an on/off key: the second tap does these
   "hold": {"steps": [...]}}                    holding the key does these
Steps: keys | text | open {"app": id} or {"run": file, folder, link or program} | wait {"ms"} | action {"action": one of ACTIONS}.
Pages of keys are config.json's "key_pages": [{"id": "main", "name": "Keys"}, ...]; a key without "page" is on the first.
"""
import asyncio
import ctypes
import json
import os
import re
import secrets
import threading
import time
from ctypes import wintypes as wt
from pathlib import Path

from . import apps as launcher
from . import screen

MAX_KEYS, MAX_PER_PAGE, MAX_PAGES, MAX_STEPS, MAX_WAIT, MAX_TEXT = 200, 48, 12, 20, 30_000, 2000
# What an "action" step can do, besides the built-in shortcut keys. Nothing here can lose work.
ACTIONS = {"toggle_mute", "vol_up", "vol_down", "play_pause", "next", "prev", "lock", "screen_off", "sleep"}
MODS = ("ctrl", "shift", "alt", "win")


# ---------- making items safe to store ----------

def _keys(value) -> list:
    """["CTRL","s"] -> ["ctrl","s"], modifiers first, or [] when a key isn't known."""
    if not isinstance(value, list):
        return []
    names = [str(k).lower() for k in value][:5]
    try:
        for k in names:
            screen._vk(k)
    except ValueError:
        return []
    return [m for m in MODS if m in names] + list(dict.fromkeys(k for k in names if k not in MODS))


def _step(s) -> dict | None:
    if not isinstance(s, dict):
        return None
    do = s.get("do")
    if do == "keys":
        keys = _keys(s.get("keys"))
        return {"do": "keys", "keys": keys} if keys else None
    if do == "text":
        text = str(s.get("text", ""))[:MAX_TEXT]
        return {"do": "text", "text": text} if text else None
    if do == "open":
        name = str(s.get("name", "")).strip()[:60]
        named = {"name": name} if name else {}
        if s.get("app"):
            return {"do": "open", "app": str(s["app"]).strip()[:300], **named}
        run = str(s.get("run", "")).strip().strip('"')[:400]
        return {"do": "open", "run": run, **named} if run else None
    if do == "wait":
        try:
            return {"do": "wait", "ms": max(50, min(MAX_WAIT, int(s.get("ms", 500))))}
        except (TypeError, ValueError):
            return None
    if do == "action" and (s.get("action") in ACTIONS or s.get("action") in launcher.KEYS):
        return {"do": "action", "action": s["action"]}
    return None


def _steps(value) -> list:
    return [c for c in (_step(s) for s in (value if isinstance(value, list) else [])[:MAX_STEPS]) if c]


def look(item: dict) -> dict:
    """The parts any key can have: its page, icon and colour."""
    out = {}
    if re.fullmatch(r"[a-z0-9]{1,16}", str(item.get("page") or "")) and item["page"] != "main":
        out["page"] = item["page"]
    if re.fullmatch(r"[a-z0-9_]{1,30}", str(item.get("icon") or "")):
        out["icon"] = item["icon"]
    if re.fullmatch(r"#[0-9A-Fa-f]{6}", str(item.get("color") or "")):
        out["color"] = item["color"].upper()
    return out


def clean(item: dict) -> dict | None:
    """A custom key made safe to store, or None."""
    name, steps = str(item.get("name", "")).strip()[:40], _steps(item.get("steps"))
    if not name or not steps:
        return None
    kid = str(item.get("id") or "")
    out = {"id": kid if re.fullmatch(r"[0-9a-f]{8}", kid) else secrets.token_hex(4), "name": name, "steps": steps, **look(item)}
    off, hold = item.get("off"), item.get("hold")
    if isinstance(off, dict) and _steps(off.get("steps")):
        out["off"] = {"name": str(off.get("name", "")).strip()[:40], "steps": _steps(off["steps"])}
    if isinstance(hold, dict) and _steps(hold.get("steps")):
        out["hold"] = {"steps": _steps(hold["steps"])}
    return out


def pages(value) -> list:
    """The key pages made safe: the first is always "main"."""
    out = [{"id": "main", "name": "Keys"}]
    for p in value if isinstance(value, list) else []:
        if not isinstance(p, dict):
            continue
        pid, name = str(p.get("id", "")), str(p.get("name", "")).strip()[:24]
        if pid == "main":
            out[0]["name"] = name or "Keys"
        elif re.fullmatch(r"[a-z0-9]{1,16}", pid) and pid not in {q["id"] for q in out} and len(out) < MAX_PAGES:
            out.append({"id": pid, "name": name or f"Page {len(out) + 1}"})
    return out


def settle(items: list, key_pages: list) -> list:
    """Keys whose page is gone go to the first page, and no two keys share an id."""
    known, seen = {p["id"] for p in key_pages}, set()
    for a in items:
        if a.get("page") and a["page"] not in known:
            del a["page"]
        if a.get("id"):
            while a["id"] in seen:
                a["id"] = secrets.token_hex(4)
            seen.add(a["id"])
    return items


# ---------- doing the steps ----------

def _open(step: dict):
    if step.get("app"):
        launcher.launch({"name": "", "app": step["app"]})
        return
    target = os.path.expandvars(step["run"])
    try:
        os.startfile(target)   # never through a command line
    except OSError:
        raise ValueError(f"Couldn't open {target}") from None


async def run(steps: list, act):
    """Do the steps one after the other. [act] runs one of the agent's own commands."""
    loop = asyncio.get_running_loop()
    for i, s in enumerate(steps):
        do = s["do"]
        if do == "wait":
            await asyncio.sleep(s["ms"] / 1000)
            continue
        if i and steps[i - 1]["do"] != "wait":
            await asyncio.sleep(0.06)   # apps drop keys that arrive back to back
        if do == "keys":
            if set(s["keys"]) == {"win", "l"}:   # Windows ignores this one from programs
                await act("lock", {})
            else:
                await loop.run_in_executor(None, screen.combo, s["keys"])
        elif do == "text":
            await loop.run_in_executor(None, screen.type_text, s["text"])
        elif do == "open":
            await loop.run_in_executor(None, _open, s)
        elif do == "action":
            await act(s["action"] if s["action"] in ACTIONS else "key_" + s["action"], {})


# ---------- "press it on the PC": reading one shortcut from the PC's keyboard ----------

_LR = {0xA0: "shift", 0xA1: "shift", 0xA2: "ctrl", 0xA3: "ctrl", 0xA4: "alt", 0xA5: "alt", 0x5B: "win", 0x5C: "win",
       0x10: "shift", 0x11: "ctrl", 0x12: "alt"}


def key_name(vk: int) -> str | None:
    """The name of a key by its code: "s", "f5", "enter", "plus"..."""
    for name, code in screen.VKS.items():
        if code == vk:
            return name
    if 0x30 <= vk <= 0x39 or 0x41 <= vk <= 0x5A:
        return chr(vk).lower()
    ch = ctypes.windll.user32.MapVirtualKeyW(vk, 2) & 0x7FFF
    return chr(ch).lower() if 0x20 < ch < 0x250 else None


class _KBD(ctypes.Structure):
    _fields_ = [("vk", wt.DWORD), ("scan", wt.DWORD), ("flags", wt.DWORD), ("time", wt.DWORD), ("extra", ctypes.c_size_t)]


class Recorder:
    """Waits for one shortcut on the PC's keyboard. The keys pressed meanwhile stay out of the app in front, and only that
    one shortcut is read. Runs only while a phone's key editor asks for it, ten seconds at most."""

    def __init__(self):
        self._busy = threading.Lock()
        self._stop = threading.Event()

    def stop(self):
        self._stop.set()

    def feed(self, st: dict, vk: int, down: bool) -> bool:
        """One key going down or up; True keeps it from the app in front. A key held since before isn't ours, so its up passes."""
        if down:
            if st["keys"] is not None and vk not in st["held"]:
                return False   # we have the shortcut: what is typed next belongs to the person
            st["held"].add(vk)
            if st["keys"] is None and vk not in _LR:
                name = key_name(vk)
                if name:
                    mods = {_LR[v] for v in st["held"] if v in _LR}
                    st["keys"] = [m for m in MODS if m in mods] + [name]
            return True
        if vk in st["held"]:
            st["held"].discard(vk)
            return True
        return False

    def record(self, seconds: float = 10) -> list | None:
        if not self._busy.acquire(blocking=False):
            raise ValueError("Already listening for a shortcut")
        self._stop.clear()
        u32 = ctypes.WinDLL("user32", use_last_error=True)
        st = {"held": set(), "keys": None}
        proto = ctypes.WINFUNCTYPE(ctypes.c_ssize_t, ctypes.c_int, wt.WPARAM, wt.LPARAM)
        u32.SetWindowsHookExW.argtypes = [ctypes.c_int, proto, wt.HINSTANCE, wt.DWORD]
        u32.SetWindowsHookExW.restype = wt.HHOOK
        u32.CallNextHookEx.argtypes = [wt.HHOOK, ctypes.c_int, wt.WPARAM, wt.LPARAM]
        u32.CallNextHookEx.restype = ctypes.c_ssize_t
        u32.UnhookWindowsHookEx.argtypes = [wt.HHOOK]

        def on_key(code, wparam, lparam):
            if code == 0:
                k = ctypes.cast(lparam, ctypes.POINTER(_KBD)).contents
                if self.feed(st, k.vk, wparam in (0x100, 0x104)):
                    return 1
            return u32.CallNextHookEx(None, code, wparam, lparam)

        cb = proto(on_key)
        hook = None
        try:
            hook = u32.SetWindowsHookExW(13, cb, None, 0)
            if not hook:
                raise ValueError("Windows didn't let String Deck listen for the shortcut")
            msg = wt.MSG()
            end = time.monotonic() + seconds
            while time.monotonic() < end and not self._stop.is_set():
                while u32.PeekMessageW(ctypes.byref(msg), None, 0, 0, 1):
                    pass
                if st["keys"] is not None and not st["held"]:
                    break
                if st["keys"] is not None:   # a moment for the fingers to come up
                    end = min(end, time.monotonic() + 1.5) if "late" not in st else end
                    st["late"] = True
                time.sleep(0.004)
            return st["keys"]
        finally:
            if hook:
                u32.UnhookWindowsHookEx(hook)
            self._busy.release()


# ---------- layouts kept as files ----------

EXT = ".stringdeck.json"


def save_layout(folder: Path, name: str, items: list, key_pages: list) -> Path:
    folder.mkdir(parents=True, exist_ok=True)
    stem = re.sub(r'[<>:"/\\|?*\x00-\x1f]', "_", name).strip(" .")[:60] or "My keys"
    path, n = folder / (stem + EXT), 1
    while path.exists():
        n += 1
        path = folder / f"{stem} ({n}){EXT}"
    path.write_text(json.dumps({"string_deck_keys": 1, "name": stem, "pages": key_pages, "keys": items}, indent=2, ensure_ascii=False),
                    encoding="utf-8")
    return path


def read_layout(path: Path) -> tuple:
    """(pages, keys) of a layout file, checked like anything else that is stored."""
    if path.stat().st_size > 2_000_000:
        raise ValueError("That file is too big to be a key layout")
    try:
        data = json.loads(path.read_text(encoding="utf-8-sig"))
        assert isinstance(data, dict) and data.get("string_deck_keys") and isinstance(data.get("keys"), list)
    except (ValueError, AssertionError):
        raise ValueError("That isn't a String Deck key layout") from None
    ps = pages(data.get("pages"))
    return ps, settle([c for c in (launcher.clean(a) for a in data["keys"][:MAX_KEYS]) if c], ps)


def opens(items: list) -> list:
    """Every program, file, folder and link these keys can open, to look at before using someone else's layout."""
    out = []
    for a in items:
        if a.get("run"):
            out.append(a["run"])
        for part in (a, a.get("off") or {}, a.get("hold") or {}):
            out += [s.get("run") or s.get("name") or s["app"] for s in part.get("steps") or [] if s["do"] == "open"]
    return list(dict.fromkeys(out))


def types_text(items: list) -> list:
    """Every text these keys type. Shown whole: a text can be a command typed into the Run box."""
    return list(dict.fromkeys(s["text"] for a in items for part in (a, a.get("off") or {}, a.get("hold") or {})
                              for s in part.get("steps") or [] if s["do"] == "text"))


def layouts(folders: list) -> list:
    out = []
    for folder in folders:
        for p in folder.glob("*" + EXT) if folder.is_dir() else []:
            try:
                ps, items = read_layout(p)
                out.append({"file": p.name, "name": p.name[:-len(EXT)], "at": int(p.stat().st_mtime), "keys": len(items),
                            "pages": [q["name"] for q in ps], "opens": opens(items), "types": types_text(items)})
            except (OSError, ValueError):
                continue
    return sorted(out, key=lambda x: -x["at"])[:40]
