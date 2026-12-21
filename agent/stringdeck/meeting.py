"""Meetings, the mic and the camera.

- Which apps are using the mic and the camera right now: Windows records it per app in the registry
  (CapabilityAccessManager), the same list the privacy icon in the taskbar shows.
- Which meeting is on: Zoom, Teams, Google Meet (in a browser), Discord or Slack, told apart by which app holds the mic
  or camera and by its window.
- The meeting's own buttons (mute, camera, share, raise hand, leave) are its keyboard shortcuts, pressed in its window;
  the window you were in comes back to the front right after.
- The PC's mic: mutes the default recording devices, so every app hears silence, in a meeting or not.
"""
import ctypes
import time
import winreg
from ctypes import wintypes

import psutil

from .apps import send_keys

user32 = ctypes.windll.user32
kernel32 = ctypes.windll.kernel32

CTRL, SHIFT, ALT = 0x11, 0x10, 0x12

# The shortcut each app answers to. Leave in Zoom only opens its own "Leave / End meeting" question (Enter there could
# end it for everyone, so it's left to you); Teams hangs up straight away; Meet has no leave key, so its tab is closed.
APPS = {
    "zoom": {"name": "Zoom", "keys": {"mic": (ALT, 0x41), "cam": (ALT, 0x56), "share": (ALT, 0x53), "hand": (ALT, 0x59),
                                      "leave": (ALT, 0x51)}},
    "teams": {"name": "Teams", "keys": {"mic": (CTRL, SHIFT, 0x4D), "cam": (CTRL, SHIFT, 0x4F), "share": (CTRL, SHIFT, 0x45),
                                        "hand": (CTRL, SHIFT, 0x4B), "leave": (CTRL, SHIFT, 0x48)}},
    "meet": {"name": "Google Meet", "keys": {"mic": (CTRL, 0x44), "cam": (CTRL, 0x45), "hand": (CTRL, ALT, 0x48),
                                             "leave": (CTRL, 0x57)}},
    "discord": {"name": "Discord", "keys": {"mic": (CTRL, SHIFT, 0x4D), "deafen": (CTRL, SHIFT, 0x44)}},
    "slack": {"name": "Slack huddle", "keys": {"mic": (CTRL, SHIFT, 0x20)}},
}
DONE = {"mic": "Mute toggled in {app}", "cam": "Camera toggled in {app}", "share": "Share opened in {app}",
        "hand": "Hand toggled in {app}", "deafen": "Deafen toggled in {app}",
        "leave": "Left the meeting in {app}"}

# Executable (or Store package) -> how people call it.
FRIENDLY = {
    "zoom": "Zoom", "ms-teams": "Teams", "msteams": "Teams", "teams": "Teams", "chrome": "Chrome", "msedge": "Edge",
    "firefox": "Firefox", "brave": "Brave", "opera": "Opera", "comet": "Comet", "arc": "Arc", "discord": "Discord",
    "slack": "Slack", "obs64": "OBS", "obs32": "OBS", "windowscamera": "Camera", "windowssoundrecorder": "Sound Recorder",
    "screensketch": "Snipping Tool", "resolve": "DaVinci Resolve", "skype": "Skype", "webex": "Webex",
    "ciscocollabhost": "Webex", "whatsapp": "WhatsApp", "telegram": "Telegram",
}
BROWSERS = {"chrome", "msedge", "firefox", "brave", "opera", "comet", "arc", "vivaldi"}


def _short(key_name: str) -> str:
    """'C:#Program Files#Zoom#bin#Zoom.exe' -> 'zoom'; 'MSTeams_8wekyb3d8bbwe' -> 'msteams'."""
    if "#" in key_name:
        name = key_name.rsplit("#", 1)[-1]
        return name[:-4].lower() if name.lower().endswith(".exe") else name.lower()
    return key_name.split("_", 1)[0].rsplit(".", 1)[-1].lower()


def in_use(capability: str) -> list[str]:
    """Short names of the apps using the mic ("microphone") or camera ("webcam") right now."""
    base = rf"Software\Microsoft\Windows\CurrentVersion\CapabilityAccessManager\ConsentStore\{capability}"
    found = []

    def scan(path):
        try:
            with winreg.OpenKey(winreg.HKEY_CURRENT_USER, path) as k:
                i = 0
                while True:
                    try:
                        sub = winreg.EnumKey(k, i)
                    except OSError:
                        break
                    i += 1
                    if sub == "NonPackaged":
                        scan(path + "\\" + sub)
                        continue
                    try:
                        with winreg.OpenKey(k, sub) as s:
                            start = winreg.QueryValueEx(s, "LastUsedTimeStart")[0]
                            stop = winreg.QueryValueEx(s, "LastUsedTimeStop")[0]
                    except OSError:
                        continue
                    if start and not stop:
                        name = _short(sub)
                        if name not in found:
                            found.append(name)
        except OSError:
            pass

    scan(base)
    return found


def friendly(short: str) -> str:
    return FRIENDLY.get(short, short[:1].upper() + short[1:])


# ---------- windows ----------

_pid_names: dict[int, str] = {}


def _exe(pid: int) -> str:
    if pid not in _pid_names:
        try:
            _pid_names[pid] = psutil.Process(pid).name().lower().removesuffix(".exe")
        except psutil.Error:
            _pid_names[pid] = ""
        if len(_pid_names) > 500:
            _pid_names.clear()
    return _pid_names[pid]


def windows() -> list[tuple[int, str, str]]:
    """Visible top-level windows with a title: (hwnd, title, exe), front to back."""
    out = []
    proc = ctypes.WINFUNCTYPE(wintypes.BOOL, wintypes.HWND, wintypes.LPARAM)

    def each(hwnd, _):
        if user32.IsWindowVisible(hwnd):
            n = user32.GetWindowTextLengthW(hwnd)
            if n:
                buf = ctypes.create_unicode_buffer(n + 1)
                user32.GetWindowTextW(hwnd, buf, n + 1)
                pid = wintypes.DWORD()
                user32.GetWindowThreadProcessId(hwnd, ctypes.byref(pid))
                out.append((hwnd, buf.value, _exe(pid.value)))
        return True

    user32.EnumWindows(proc(each), 0)
    return out


def _find(mic: list[str], cam: list[str]):
    """The meeting going on, as (app id, window), or None."""
    using = set(mic) | set(cam)
    wins = windows()
    # Zoom shows a "Zoom Meeting" window for the whole call.
    for hwnd, title, exe in wins:
        if exe == "zoom" and ("zoom meeting" in title.lower() or "zoom" in using and "zoom workplace" not in title.lower()):
            return "zoom", hwnd
    if using & {"msteams", "ms-teams", "teams"}:
        teams = [(h, t) for h, t, e in wins if e in ("ms-teams", "teams")]
        for h, t in teams:  # the call's own window, when it has one
            if "meeting" in t.lower() or "call" in t.lower():
                return "teams", h
        if teams:
            return "teams", teams[0][0]
    if using & BROWSERS:
        for hwnd, title, exe in wins:
            if exe in BROWSERS and (title.startswith("Meet - ") or title.startswith("Meet – ") or "Google Meet" in title):
                return "meet", hwnd
    for app in ("discord", "slack"):
        if app in using:
            for hwnd, title, exe in wins:
                if exe == app:
                    return app, hwnd
    return None


class Meetings:
    """Called from the agent's loop; the window search runs at most every 1.5 s."""

    def __init__(self):
        self._at = 0.0
        self._state = {"app": None, "id": None, "can": [], "mic_apps": [], "cam_apps": []}
        self._hwnd = None

    def state(self) -> dict:
        now = time.monotonic()
        if now - self._at >= 1.5:
            self._at = now
            try:
                mic, cam = in_use("microphone"), in_use("webcam")
                hit = _find(mic, cam)
            except Exception:
                mic, cam, hit = [], [], None
            self._hwnd = hit[1] if hit else None
            app = APPS[hit[0]] if hit else None
            self._state = {
                "id": hit[0] if hit else None, "app": app["name"] if app else None,
                "can": list(app["keys"]) if app else [],
                "mic_apps": [friendly(a) for a in mic], "cam_apps": [friendly(a) for a in cam],
            }
        return self._state

    def press(self, what: str) -> str:
        self._at = 0.0
        st = self.state()
        if not st["id"]:
            raise RuntimeError("No meeting found on the PC")
        keys = APPS[st["id"]]["keys"].get(what)
        if not keys:
            raise RuntimeError(f"{st['app']} has no shortcut for that")
        if not press_in(self._hwnd, keys):
            raise RuntimeError(f"Couldn't bring {st['app']} to the front")
        self._at = 0.0  # look again soon: the camera or the call may have changed
        if what == "leave" and st["id"] == "zoom":
            return "Zoom asks on the PC: choose Leave there"
        return DONE[what].format(app=st["app"])


def _to_front(hwnd) -> bool:
    """SetForegroundWindow only works for the process the person last used, so borrow that thread's input for a moment."""
    if user32.IsIconic(hwnd):
        user32.ShowWindow(hwnd, 9)  # SW_RESTORE
    fg = user32.GetForegroundWindow()
    mine = kernel32.GetCurrentThreadId()
    theirs = user32.GetWindowThreadProcessId(fg, None) if fg else 0
    if theirs and theirs != mine:
        user32.AttachThreadInput(mine, theirs, True)
    try:
        user32.BringWindowToTop(hwnd)
        user32.SetForegroundWindow(hwnd)
    finally:
        if theirs and theirs != mine:
            user32.AttachThreadInput(mine, theirs, False)
    for _ in range(20):
        if user32.GetForegroundWindow() == hwnd:
            return True
        time.sleep(0.015)
    return False


def press_in(hwnd, keys) -> bool:
    """Presses a shortcut in that window, then gives the front back to the window that had it."""
    before = user32.GetForegroundWindow()
    was_min = bool(user32.IsIconic(hwnd))
    if before != hwnd and not _to_front(hwnd):
        return False
    time.sleep(0.12)
    send_keys(keys)
    time.sleep(0.15)
    if before and before != hwnd and user32.IsWindow(before):
        _to_front(before)
        if was_min and user32.IsWindow(hwnd):
            user32.ShowWindow(hwnd, 6)  # SW_MINIMIZE, as it was
    return True


# ---------- the PC's mic ----------

class Mic:
    """Mute for the default recording devices (the one for calls and the one for everything else). One thread only."""

    def __init__(self):
        self._eps = None

    def _endpoints(self):
        if self._eps is None:
            import comtypes
            from comtypes import CLSCTX_ALL
            from pycaw.pycaw import IAudioEndpointVolume
            from pycaw.utils import CLSID_MMDeviceEnumerator, IMMDeviceEnumerator
            from ctypes import POINTER, cast
            en = comtypes.CoCreateInstance(CLSID_MMDeviceEnumerator, IMMDeviceEnumerator, comtypes.CLSCTX_INPROC_SERVER)
            eps, ids = [], set()
            for role in (2, 1):  # eCommunications, eMultimedia
                try:
                    dev = en.GetDefaultAudioEndpoint(1, role)  # eCapture
                except Exception:
                    continue
                if dev.GetId() in ids:
                    continue
                ids.add(dev.GetId())
                eps.append(cast(dev.Activate(IAudioEndpointVolume._iid_, CLSCTX_ALL, None), POINTER(IAudioEndpointVolume)))
            self._eps = eps
        return self._eps

    def reset(self):
        self._eps = None  # the levels kept for unmuting stay

    def state(self):
        try:
            eps = self._endpoints()
            if not eps:
                return None
            return {"muted": bool(eps[0].GetMute()), "level": round(eps[0].GetMasterVolumeLevelScalar() * 100)}
        except Exception:
            self._eps = None
            return None

    def set_muted(self, muted: bool):
        # Some drivers drop the level to 0 on mute and bring it back at a default of their own on unmute: keep each
        # device's level and put it back.
        eps = self._endpoints()
        if muted:
            self._levels = [ep.GetMasterVolumeLevelScalar() for ep in eps]
        for ep in eps:
            ep.SetMute(1 if muted else 0, None)
        if not muted:
            for ep, level in zip(eps, getattr(self, "_levels", None) or []):
                if level > 0 and abs(ep.GetMasterVolumeLevelScalar() - level) > 0.005:
                    ep.SetMasterVolumeLevelScalar(level, None)
            self._levels = None

    def toggle(self) -> bool:
        eps = self._endpoints()
        if not eps:
            raise RuntimeError("This PC has no microphone")
        muted = not bool(eps[0].GetMute())
        self.set_muted(muted)
        return muted
