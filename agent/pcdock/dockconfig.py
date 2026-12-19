"""The dock's look, layout and behaviour. Stored in config.json under "dock", edited from the Windows app,
pushed to every phone the moment it changes. validate() never trusts its input: unknown keys are dropped,
colours must be #RRGGBB, numbers are clamped, lists only keep known ids."""
import copy
import re

HEX = re.compile(r"^#[0-9A-Fa-f]{6}$")

COLOR_KEYS = ("background", "surface", "tile", "line", "text", "textMuted", "textFaint", "accent", "onAccent", "warm", "hot")

PRESETS = {
    # Fluent 2 dark neutrals (Background4/3/2, Stroke, Foreground1-3) with the Windows accent filled in live.
    "Fluent": {"background": "#0A0A0A", "surface": "#141414", "tile": "#242424", "line": "#383838", "text": "#FFFFFF",
               "textMuted": "#D6D6D6", "textFaint": "#ADADAD", "accent": "#4CC2FF", "onAccent": "#000000",
               "warm": "#FCE100", "hot": "#FF99A4"},
    "Phosphor": {"background": "#000000", "surface": "#0E0F10", "tile": "#17191B", "line": "#24272A", "text": "#ECEDEE",
                 "textMuted": "#A3A8AD", "textFaint": "#767C82", "accent": "#C6F36B", "onAccent": "#0E0F10",
                 "warm": "#F5B942", "hot": "#FF6A4D"},
    "Ice": {"background": "#000000", "surface": "#0B0F14", "tile": "#131A22", "line": "#1F2A36", "text": "#E8F1F8",
            "textMuted": "#9FB3C4", "textFaint": "#6E8294", "accent": "#8AD4FF", "onAccent": "#06263A",
            "warm": "#F5B942", "hot": "#FF6A4D"},
    "Amber": {"background": "#000000", "surface": "#100C06", "tile": "#1A140B", "line": "#2B2214", "text": "#FFE9C2",
              "textMuted": "#C9AE80", "textFaint": "#8F7A57", "accent": "#FFB000", "onAccent": "#241800",
              "warm": "#FF8A3D", "hot": "#FF4F4F"},
    "Midnight": {"background": "#05070D", "surface": "#0A0F1C", "tile": "#121A2E", "line": "#1D2742", "text": "#E9EDFF",
                 "textMuted": "#A6B0D6", "textFaint": "#737DA6", "accent": "#9DB4FF", "onAccent": "#0B1330",
                 "warm": "#F5B942", "hot": "#FF6A4D"},
    "Paper": {"background": "#F4F4F1", "surface": "#E9E9E5", "tile": "#FFFFFF", "line": "#D5D5CF", "text": "#1A1A1A",
              "textMuted": "#474747", "textFaint": "#666666", "accent": "#2E6B00", "onAccent": "#FFFFFF",
              "warm": "#9A5B00", "hot": "#B3261E"},
}

HEROES = ("cpu_temp", "cpu_load", "gpu_temp", "gpu_load", "memory", "clock")
READOUTS = ("cpu", "gpu", "memory", "disk", "network", "battery", "volume", "uptime")
QUICK_ACTIONS = ("lock", "toggle_mute", "play_pause", "prev", "next", "vol_down", "vol_up", "screen_off", "sleep")
PAGES = ("apps", "controls", "clipboard", "processes", "docker")
NAV_STYLES = ("rail", "icons", "floating", "tabs")   # labelled rail | slim icon rail | floating pill | tabs on top
FONTS = ("system", "plex")

DEFAULT = {
    "version": 2,
    "theme": {
        "preset": "Fluent",
        "colors": dict(PRESETS["Fluent"]),
        "accentFromWindows": True,    # use the PC's Windows accent colour, so phone and PC match
        "backgroundStyle": "solid",   # solid | gradient
        "gradientTo": "#0A1626",
        "radius": 8,                  # Fluent "Large"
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
        "pages": ["apps", "controls", "clipboard", "processes", "docker"],
        "railSide": "left",
        "navStyle": "rail",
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
        dt["backgroundStyle"] = _pick(t.get("backgroundStyle"), ("solid", "gradient"), dt["backgroundStyle"])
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
