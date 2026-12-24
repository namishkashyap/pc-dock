"""The dock's look, layout and behaviour. Stored in config.json under "dock", edited from the Windows app,
pushed to every phone the moment it changes. validate() never trusts its input: unknown keys are dropped,
colours must be #RRGGBB, numbers are clamped, lists only keep known ids."""
import copy
import re

HEX = re.compile(r"^#[0-9A-Fa-f]{6}$")

COLOR_KEYS = ("background", "surface", "tile", "line", "text", "textMuted", "textFaint", "accent", "onAccent", "warm", "hot", "accent2")

PRESETS = {
    # Bento: soft graphite tiles, electric blue and mint, on an aurora background (chosen look since 0.4).
    "Bento": {"background": "#0B0C10", "surface": "#15161B", "tile": "#1D1E24", "line": "#2A2B33", "text": "#FFFFFF",
              "textMuted": "#B4B5BF", "textFaint": "#868794", "accent": "#3B82F6", "onAccent": "#FFFFFF",
              "warm": "#FBBF24", "hot": "#F87171", "accent2": "#34D399"},
    # Fluent 2 dark neutrals (Background4/3/2, Stroke, Foreground1-3) with the Windows accent filled in live.
    "Fluent": {"background": "#0A0A0A", "surface": "#141414", "tile": "#242424", "line": "#383838", "text": "#FFFFFF",
               "textMuted": "#D6D6D6", "textFaint": "#ADADAD", "accent": "#4CC2FF", "onAccent": "#000000",
               "warm": "#FCE100", "hot": "#FF99A4", "accent2": "#6CCB5F"},
    "Phosphor": {"background": "#000000", "surface": "#0E0F10", "tile": "#17191B", "line": "#24272A", "text": "#ECEDEE",
                 "textMuted": "#A3A8AD", "textFaint": "#767C82", "accent": "#C6F36B", "onAccent": "#0E0F10",
                 "warm": "#F5B942", "hot": "#FF6A4D", "accent2": "#7EE0C3"},
    "Ice": {"background": "#000000", "surface": "#0B0F14", "tile": "#131A22", "line": "#1F2A36", "text": "#E8F1F8",
            "textMuted": "#9FB3C4", "textFaint": "#6E8294", "accent": "#8AD4FF", "onAccent": "#06263A",
            "warm": "#F5B942", "hot": "#FF6A4D", "accent2": "#B9A6FF"},
    "Amber": {"background": "#000000", "surface": "#100C06", "tile": "#1A140B", "line": "#2B2214", "text": "#FFE9C2",
              "textMuted": "#C9AE80", "textFaint": "#8F7A57", "accent": "#FFB000", "onAccent": "#241800",
              "warm": "#FF8A3D", "hot": "#FF4F4F", "accent2": "#FF7A59"},
    "Midnight": {"background": "#05070D", "surface": "#0A0F1C", "tile": "#121A2E", "line": "#1D2742", "text": "#E9EDFF",
                 "textMuted": "#A6B0D6", "textFaint": "#737DA6", "accent": "#9DB4FF", "onAccent": "#0B1330",
                 "warm": "#F5B942", "hot": "#FF6A4D", "accent2": "#7CE0D3"},
    "Paper": {"background": "#F4F4F1", "surface": "#E9E9E5", "tile": "#FFFFFF", "line": "#D5D5CF", "text": "#1A1A1A",
              "textMuted": "#474747", "textFaint": "#666666", "accent": "#2E6B00", "onAccent": "#FFFFFF",
              "warm": "#9A5B00", "hot": "#B3261E", "accent2": "#1F6FB2"},
}

# How each preset looks beyond its colours.
PRESET_LOOK = {
    "Bento": {"backgroundStyle": "aurora", "radius": 20, "accentFromWindows": False},
    "Fluent": {"backgroundStyle": "solid", "radius": 8, "accentFromWindows": True},
}

# Home is a bento grid: tiles in reading order, each w x h cells, packed first-fit (the phone and the
# Windows designer use the same packing, so what you drag on the PC is what the phone shows).
TILES = ("hero", "cpu", "gpu", "memory", "disk", "network", "battery", "volume", "uptime", "pc", "clock", "apps", "actions", "media",
         "assistant", "stats", "sound", "meeting")
TILE_MIN_W = {"apps": 2, "media": 2, "assistant": 2, "stats": 3, "sound": 2, "meeting": 2}
# Home (6 x 4): every reading in one slim strip, then the controls (sound, call, player, buttons), then apps.
DEFAULT_TILES = [{"id": "stats", "w": 6, "h": 1}, {"id": "sound", "w": 2, "h": 2}, {"id": "meeting", "w": 2, "h": 2},
                 {"id": "media", "w": 2, "h": 1}, {"id": "actions", "w": 2, "h": 1}, {"id": "apps", "w": 6, "h": 1}]
# The Home of 0.4 to 0.5 (5 x 3): big readings, no controls. A Home still on it moves to the one above.
CLASSIC_TILES = [{"id": "hero", "w": 2, "h": 2}, {"id": "gpu", "w": 1, "h": 1}, {"id": "memory", "w": 1, "h": 1},
                 {"id": "disk", "w": 1, "h": 1}, {"id": "network", "w": 1, "h": 1}, {"id": "battery", "w": 1, "h": 1},
                 {"id": "pc", "w": 1, "h": 1}, {"id": "apps", "w": 5, "h": 1}]

# Phones say which tiles they can draw when they connect; apps up to 0.5 don't, and know only these.
OLD_TILES = tuple(t for t in TILES if t not in ("stats", "sound", "meeting"))

HEROES = ("cpu_temp", "cpu_load", "gpu_temp", "gpu_load", "memory", "clock")
READOUTS = ("cpu", "gpu", "memory", "disk", "network", "battery", "volume", "uptime")
QUICK_ACTIONS = ("lock", "toggle_mute", "play_pause", "prev", "next", "vol_down", "vol_up", "screen_off", "sleep", "screenshot")
PAGES = ("apps", "controls", "clipboard", "processes")
NAV_STYLES = ("rail", "icons", "floating", "tabs")   # labelled rail | slim icon rail | floating pill | tabs on top
FONTS = ("system", "plex")

DEFAULT = {
    "version": 4,
    "theme": {
        "preset": "Bento",
        "colors": dict(PRESETS["Bento"]),
        "accentFromWindows": False,   # use the PC's Windows accent colour, so phone and PC match
        "backgroundStyle": "aurora",  # solid | gradient | aurora (soft glows of the two accents)
        "gradientTo": "#0A1626",
        "radius": 20,
        "font": "system",             # Fluent: native font per platform (Roboto on Android)
        "monoNumbers": False,         # tabular figures in the system font
        "fontScale": 1.0,
    },
    "layout": {
        "hero": "cpu_temp",
        "heroGraph": True,
        "heroStyle": "number",        # number | gauge (a dial around the big reading)
        "readouts": ["gpu", "memory", "disk", "network", "battery"],
        "quickActions": ["lock", "toggle_mute", "play_pause", "screen_off"],
        "pages": ["apps", "controls", "clipboard", "processes"],
        "railSide": "left",
        "navStyle": "tabs",
        "tiles": [dict(t) for t in DEFAULT_TILES],
        "gridCols": 6,
        "gridRows": 4,
        "homeRow": "apps",            # apps | actions: what runs along the bottom of the home screen
        "appColumns": 6,              # keys per row on the Apps page
        "keyStyle": "tiles",          # tiles (Stream Deck-like keys) | plain (icons on the background)
        "showClock": True,
        "density": "comfortable",     # comfortable | compact
    },
    "behavior": {
        "refreshMs": 1000,
        "dimAfterMin": 5,             # 0 = never dim
        "burnInShift": True,
        "tempUnit": "C",
        "warmAt": 70,
        "hotAt": 85,
        "clipToPhone": True,          # send text copied on the PC to the phone
        "clipAutoCopy": False,        # and put it on the phone's clipboard straight away
    },
}


def _clamp(v, lo, hi, default):
    try:
        return max(lo, min(hi, type(default)(v)))
    except (TypeError, ValueError):
        return default


def _pick(v, allowed, default):
    return v if v in allowed else default


def _ids(v, allowed, default, max_len=None):
    if not isinstance(v, list):
        return list(default)
    out = []
    for x in v:
        if x in allowed and x not in out:
            out.append(x)
    return out[:max_len] if max_len else out


def tiles_from(v, cols: int, rows: int, fallback):
    """A clean tile list: known ids, each once, sizes clamped to the grid."""
    if not isinstance(v, list):
        return [dict(t) for t in fallback]
    out, seen = [], set()
    for t in v[:len(TILES)]:
        if not isinstance(t, dict) or t.get("id") not in TILES or t["id"] in seen:
            continue
        seen.add(t["id"])
        w = _clamp(t.get("w", 1), TILE_MIN_W.get(t["id"], 1), cols, 1)
        h = _clamp(t.get("h", 1), 1, rows, 1)
        out.append({"id": t["id"], "w": w, "h": h})
    return out


def _tiles_from_v2(l: dict) -> list:
    """Configs from 0.3 had a hero, a list of readouts and a bottom row: turn them into tiles."""
    tiles = [{"id": "hero", "w": 2, "h": 2}]
    tiles += [{"id": r, "w": 1, "h": 1} for r in (l.get("readouts") or [])[:6] if r in TILES]
    if len(tiles) < 7:
        tiles.append({"id": "pc", "w": 1, "h": 1})
    tiles.append({"id": "apps" if l.get("homeRow", "apps") == "apps" else "actions", "w": 5, "h": 1})
    return tiles


def validate(cfg) -> dict:
    """Return a complete, safe dock config built from cfg (which may be partial or junk)."""
    d = copy.deepcopy(DEFAULT)
    if not isinstance(cfg, dict):
        return d
    t, l, b = cfg.get("theme") or {}, cfg.get("layout") or {}, cfg.get("behavior") or {}
    if isinstance(t, dict):
        dt = d["theme"]
        dt["preset"] = str(t.get("preset", dt["preset"]))[:40]
        colors = t.get("colors") or {}
        if isinstance(colors, dict):
            for k in COLOR_KEYS:
                if isinstance(colors.get(k), str) and HEX.match(colors[k]):
                    dt["colors"][k] = colors[k].upper()
        dt["accentFromWindows"] = bool(t.get("accentFromWindows", dt["accentFromWindows"]))
        dt["backgroundStyle"] = _pick(t.get("backgroundStyle"), ("solid", "gradient", "aurora"), dt["backgroundStyle"])
        if isinstance(t.get("gradientTo"), str) and HEX.match(t["gradientTo"]):
            dt["gradientTo"] = t["gradientTo"].upper()
        dt["radius"] = _clamp(t.get("radius", dt["radius"]), 0, 28, 12)
        dt["font"] = _pick(t.get("font"), FONTS, dt["font"])
        dt["monoNumbers"] = bool(t.get("monoNumbers", dt["monoNumbers"]))
        dt["fontScale"] = round(_clamp(t.get("fontScale", 1.0), 0.8, 1.4, 1.0), 2)
    if isinstance(l, dict):
        dl = d["layout"]
        dl["hero"] = _pick(l.get("hero"), HEROES, dl["hero"])
        dl["heroGraph"] = bool(l.get("heroGraph", dl["heroGraph"]))
        dl["heroStyle"] = _pick(l.get("heroStyle"), ("number", "gauge"), dl["heroStyle"])
        dl["readouts"] = _ids(l.get("readouts"), READOUTS, dl["readouts"], 6)
        dl["quickActions"] = _ids(l.get("quickActions"), QUICK_ACTIONS, dl["quickActions"], 6)
        dl["pages"] = _ids(l.get("pages"), PAGES, dl["pages"])
        if cfg.get("version", 1) < 2:  # configs from 0.2 predate the Apps and Clipboard pages: switch them on
            dl["pages"] = ["apps"] + [p for p in dl["pages"] if p != "apps"]
            if "clipboard" not in dl["pages"]:
                dl["pages"].insert(min(2, len(dl["pages"])), "clipboard")
        dl["railSide"] = _pick(l.get("railSide"), ("left", "right"), dl["railSide"])
        dl["navStyle"] = _pick(l.get("navStyle"), NAV_STYLES, dl["navStyle"])
        dl["homeRow"] = _pick(l.get("homeRow"), ("apps", "actions"), dl["homeRow"])
        dl["appColumns"] = _clamp(l.get("appColumns", 6), 3, 8, 6)
        dl["keyStyle"] = _pick(l.get("keyStyle"), ("tiles", "plain"), dl["keyStyle"])
        dl["showClock"] = bool(l.get("showClock", dl["showClock"]))
        dl["density"] = _pick(l.get("density"), ("comfortable", "compact"), dl["density"])
        dl["gridCols"] = _clamp(l.get("gridCols", 5 if set(l) & {"tiles", "readouts", "homeRow"} else 6), 4, 6, 5)
        dl["gridRows"] = _clamp(l.get("gridRows", 3 if set(l) & {"tiles", "readouts", "homeRow"} else 4), 2, 4, 3)
        if "tiles" not in l and cfg.get("version", 1) < 3 and ("readouts" in l or "homeRow" in l):
            dl["tiles"] = tiles_from(_tiles_from_v2(l), dl["gridCols"], dl["gridRows"], DEFAULT_TILES)
        else:
            dl["tiles"] = tiles_from(l.get("tiles"), dl["gridCols"], dl["gridRows"], DEFAULT_TILES)
            if cfg.get("version", 1) == 3 and dl["tiles"] == CLASSIC_TILES and (dl["gridCols"], dl["gridRows"]) == (5, 3):
                dl["tiles"] = [dict(t) for t in DEFAULT_TILES]
                dl["gridCols"], dl["gridRows"] = 6, 4
    if isinstance(b, dict):
        db = d["behavior"]
        db["refreshMs"] = _clamp(b.get("refreshMs", 1000), 250, 3000, 1000)
        db["dimAfterMin"] = _clamp(b.get("dimAfterMin", 5), 0, 60, 5)
        db["burnInShift"] = bool(b.get("burnInShift", True))
        db["tempUnit"] = _pick(b.get("tempUnit"), ("C", "F"), "C")
        db["warmAt"] = _clamp(b.get("warmAt", 70), 30, 105, 70)
        db["hotAt"] = _clamp(b.get("hotAt", 85), db["warmAt"] + 1, 110, 85)
        db["clipToPhone"] = bool(b.get("clipToPhone", True))
        db["clipAutoCopy"] = bool(b.get("clipAutoCopy", False))
    return d


def windows_accent(dark: bool = True):
    """The user's Windows accent, the shade WinUI uses for accent fills: Light 2 in dark mode, Dark 1 in light."""
    try:
        import winreg
        with winreg.OpenKey(winreg.HKEY_CURRENT_USER, r"Software\Microsoft\Windows\CurrentVersion\Explorer\Accent") as k:
            p = winreg.QueryValueEx(k, "AccentPalette")[0]
        i = 1 if dark else 4
        return "#{:02X}{:02X}{:02X}".format(p[i * 4], p[i * 4 + 1], p[i * 4 + 2])
    except OSError:
        return None


def _luminance(hex_color: str) -> float:
    r, g, b = (int(hex_color[i:i + 2], 16) / 255 for i in (1, 3, 5))
    lin = lambda c: c / 12.92 if c <= 0.03928 else ((c + 0.055) / 1.055) ** 2.4
    return 0.2126 * lin(r) + 0.7152 * lin(g) + 0.0722 * lin(b)


def effective(cfg: dict) -> dict:
    """What the phone actually gets: the stored config with the live Windows accent filled in."""
    out = copy.deepcopy(cfg)
    t = out["theme"]
    if t.get("accentFromWindows"):
        dark_bg = _luminance(t["colors"]["background"]) < 0.4
        accent = windows_accent(dark=dark_bg)
        if accent:
            t["colors"]["accent"] = accent
            t["colors"]["onAccent"] = "#000000" if _luminance(accent) > 0.35 else "#FFFFFF"
    return out


def for_phone(eff: dict, known) -> dict:
    """The config a phone can draw: a Home with tiles its app doesn't know would show holes, so it gets the classic one."""
    known = set(known or OLD_TILES)
    if all(t["id"] in known for t in eff["layout"]["tiles"]):
        return eff
    return {**eff, "layout": {**eff["layout"], "tiles": [dict(t) for t in CLASSIC_TILES], "gridCols": 5, "gridRows": 3}}


def merge(current: dict, patch: dict) -> dict:
    """Apply a partial update ({"theme": {"radius": 8}}) on top of the current config, then validate."""
    out = copy.deepcopy(current)
    for section, values in (patch or {}).items():
        if isinstance(values, dict) and isinstance(out.get(section), dict):
            for k, v in values.items():
                if k == "colors" and isinstance(v, dict):
                    out[section].setdefault("colors", {}).update(v)
                else:
                    out[section][k] = v
        else:
            out[section] = values
    return validate(out)
