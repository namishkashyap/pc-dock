"""Calls on this PC: find the one that is on, read its buttons and press them.

Any call app works the same way: Google Meet, Teams, Zoom, Discord, Slack, Webex and others, in their own app or in a
browser. Windows' UI Automation lists the buttons of a window with their names ("Turn off microphone", "Leave call",
"Unmute", "Stop video"...), so the agent:
- finds a call: a window of a call app (or a browser tab) that has a leave / hang up / disconnect button, or a browser
  tab that is recording;
- reads the call's state from those names (mic on or muted, camera on or off, hand up);
- presses the call's own button, so only that call's mic is muted, never the PC's. Where a button can't be found, the
  app's keyboard shortcut is pressed in its window instead, and the window you were in comes back to the front.
Chromium-based apps (Chrome, Edge, Teams, Discord, Slack) list a page's buttons only once something asks for them, so
the agent asks each such window once.

Also: which apps use the mic and camera right now, from Windows' own record (the taskbar's privacy icon).
All UI Automation work runs on one thread of its own, and only while a phone is connected.
"""
import ctypes
import queue
import re
import threading
import time
import winreg
from ctypes import wintypes

import psutil

from .apps import send_keys

user32 = ctypes.windll.user32
kernel32 = ctypes.windll.kernel32

CTRL, SHIFT, ALT = 0x11, 0x10, 0x12

# Keyboard shortcuts, for when a button can't be read. Leave in Zoom only opens its own question (Enter there could end
# the meeting for everyone), so it is left to you; Meet has no leave key.
KEYS = {
    "zoom": {"mic": (ALT, 0x41), "cam": (ALT, 0x56), "share": (ALT, 0x53), "hand": (ALT, 0x59), "leave": (ALT, 0x51)},
    "teams": {"mic": (CTRL, SHIFT, 0x4D), "cam": (CTRL, SHIFT, 0x4F), "share": (CTRL, SHIFT, 0x45), "hand": (CTRL, SHIFT, 0x4B),
              "leave": (CTRL, SHIFT, 0x48)},
    "meet": {"mic": (CTRL, 0x44), "cam": (CTRL, 0x45), "hand": (CTRL, ALT, 0x48)},
    "discord": {"mic": (CTRL, SHIFT, 0x4D), "deafen": (CTRL, SHIFT, 0x44)},
    "slack": {"mic": (CTRL, SHIFT, 0x20)},
}

BROWSERS = {"chrome", "msedge", "firefox", "brave", "opera", "comet", "arc", "vivaldi", "chromium", "thorium"}
CALL_APPS = {"zoom": "zoom", "ms-teams": "teams", "teams": "teams", "msteams": "teams", "discord": "discord", "slack": "slack",
             "webex": "webex", "ciscocollabhost": "webex", "whatsapp": "whatsapp", "skype": "skype", "telegram": "telegram",
             "signal": "signal", "ringcentral": "ringcentral", "gotomeeting": "goto"}
NAMES = {"meet": "Google Meet", "teams": "Teams", "zoom": "Zoom", "discord": "Discord", "slack": "Slack", "webex": "Webex",
         "whatsapp": "WhatsApp", "skype": "Skype", "telegram": "Telegram", "signal": "Signal", "jitsi": "Jitsi",
         "whereby": "Whereby", "ringcentral": "RingCentral", "goto": "GoTo Meeting"}
# Which call a browser tab is, from its title.
SITES = [("meet", re.compile(r"^Meet\s*[-–—:]|Google Meet|\b[a-z]{3}-[a-z]{4}-[a-z]{3}\b")),
         ("teams", re.compile(r"Microsoft Teams|\| Teams\b")), ("zoom", re.compile(r"\bZoom\b")),
         ("discord", re.compile(r"\bDiscord\b")), ("slack", re.compile(r"\bSlack\b|[Hh]uddle")),
         ("webex", re.compile(r"\bWebex\b")), ("jitsi", re.compile(r"Jitsi")), ("whereby", re.compile(r"Whereby")),
         ("whatsapp", re.compile(r"WhatsApp")), ("skype", re.compile(r"Skype"))]
RECORDING = re.compile(r"\b(camera|microphone|mic)\b[^-]*\brecording\b", re.I)

# Button names, lower case, shortcut hints taken off ("Turn off microphone (ctrl + d)" -> "turn off microphone").
SKIP = re.compile(r"\b(tab|notification|notifications|channel|server|chat|conversation|everyone|all|participant|speaker|sound|"
                  r"settings|options|thread|dm|user)\b")
MIC = re.compile(r"^(turn (on|off) (the |your )?(microphone|mic)|turn (microphone|mic) (on|off)|(un)?mute( my| your)?"
                 r"( audio| mic| microphone)?|microphone|mic)$")
CAM = re.compile(r"^(turn (on|off) (the |your )?(camera|video)|turn (camera|video) (on|off)|(start|stop)( my| your)? video|camera|video)$")
SHARE = re.compile(r"^(share( screen| content| your screen| now)?|present( now)?|start sharing|stop sharing|stop presenting|"
                   r"share screen|screen share)$")
HAND = re.compile(r"^(raise|lower) (my |your )?hand$|^(raise|lower)$")
LEAVE = re.compile(r"^(leave( call| meeting| huddle| the call| the meeting)?|hang up|end call|disconnect|leave voice)$")
DEAFEN = re.compile(r"^(un)?deafen$")
KINDS = [("leave", LEAVE), ("mic", MIC), ("cam", CAM), ("share", SHARE), ("hand", HAND), ("deafen", DEAFEN)]


def clean(name: str) -> str:
    name = re.sub(r"\s*[(\[].*?[)\]]\s*", " ", name).strip().lower()
    name = name.split(",")[0].split(" - ")[0].strip()
    return re.sub(r"\s+", " ", name)


def kind_of(name: str):
    n = clean(name)
    if not n or len(n) > 40 or SKIP.search(n):
        return None
    for kind, rx in KINDS:
        if rx.match(n):
            return kind
    return None


def is_on(kind: str, name: str, toggled):
    """What a button says about now: mic or camera on (True) or off/muted (False), hand raised. None when it doesn't say."""
    n = clean(name)
    if kind in ("mic", "cam"):
        if n.startswith(("turn off", "stop")) or (n.startswith("turn ") and n.endswith(" off")):
            return True
        if n.startswith(("turn on", "start", "unmute")) or (n.startswith("turn ") and n.endswith(" on")):
            return False
        if n == "mute":  # a plain "Mute" button: a switch that is on means muted; without a switch, the mic is on
            return True if toggled is None else not toggled
        if n.startswith("mute"):
            return True
        return toggled
    if kind == "hand":
        return True if n.startswith("lower") else (False if toggled is None else toggled)
    return None


# ---------- who uses the mic and camera ----------

FRIENDLY = {
    "zoom": "Zoom", "ms-teams": "Teams", "msteams": "Teams", "teams": "Teams", "chrome": "Chrome", "msedge": "Edge",
    "firefox": "Firefox", "brave": "Brave", "opera": "Opera", "comet": "Comet", "arc": "Arc", "discord": "Discord",
    "slack": "Slack", "obs64": "OBS", "obs32": "OBS", "windowscamera": "Camera", "windowssoundrecorder": "Sound Recorder",
    "screensketch": "Snipping Tool", "resolve": "DaVinci Resolve", "skype": "Skype", "webex": "Webex",
    "ciscocollabhost": "Webex", "whatsapp": "WhatsApp", "telegram": "Telegram",
}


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
                    if start and not stop and _short(sub) not in found:
                        found.append(_short(sub))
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
        if len(_pid_names) > 500:
            _pid_names.clear()
        try:
            _pid_names[pid] = psutil.Process(pid).name().lower().removesuffix(".exe")
        except psutil.Error:
            _pid_names[pid] = ""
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


def _children(hwnd, cls: str) -> list[int]:
    out = []
    buf = ctypes.create_unicode_buffer(64)
    proc = ctypes.WINFUNCTYPE(wintypes.BOOL, wintypes.HWND, wintypes.LPARAM)

    def each(child, _):
        user32.GetClassNameW(child, buf, 64)
        if buf.value == cls:
            out.append(child)
        return True

    user32.EnumChildWindows(hwnd, proc(each), 0)
    return out


def site_of(title: str):
    for sid, rx in SITES:
        if rx.search(title):
            return sid
    return None


# ---------- keyboard fallback ----------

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


# ---------- the call ----------

class Meetings:
    """Finds the call and presses its buttons on a thread of its own. state() and press() are safe from any thread."""

    IDLE_EVERY, CALL_EVERY = 5.0, 2.5

    def __init__(self):
        self._state = {"id": None, "app": None, "can": [], "mic": None, "cam": None, "hand": None,
                       "mic_apps": [], "cam_apps": []}
        self._active = threading.Event()
        self._jobs: queue.Queue = queue.Queue()
        self._call = None      # {"id", "hwnd", "exe", "tab": tab name or None}
        self._poked: set[int] = set()
        self._thread = None
        self._b = {}           # the call's buttons from the last look, pressed straight away by press()
        self._expect = {}      # kind -> (value, until): a press's result, shown before the app's button catches up
        self._recheck: list[float] = []  # when to look again after a press

    # -- called by the agent --

    def set_active(self, on: bool):
        """Only look for calls while a phone is connected."""
        if on:
            self._active.set()
            if self._thread is None:
                self._thread = threading.Thread(target=self._run, name="meetings", daemon=True)
                self._thread.start()
        else:
            self._active.clear()

    def state(self) -> dict:
        return self._state

    def press(self, what: str) -> str:
        fast = self._press_now(what)
        if fast:
            return fast
        done = threading.Event()
        box = {}
        self._jobs.put((what, box, done))
        self.set_active(True)
        if not done.wait(12):
            raise RuntimeError("The PC took too long to answer")
        if "error" in box:
            raise RuntimeError(box["error"])
        return box["said"]

    def _press_now(self, what: str):
        """Presses the button found by the last look, at once: no new search, no waiting for the app.
        None when that isn't possible (no call yet, a background tab, a keyboard-only app, the button went away)."""
        call, b = self._call, self._b
        if not call or call["tab"] or what not in b:
            return None
        el, name, toggled = b[what]
        before = is_on(what, name, toggled)
        if what in self._expect and time.monotonic() < self._expect[what][1]:
            before = self._expect[what][0]  # pressed again before the app's button caught up
        box = {}

        def go():
            import comtypes
            try:
                comtypes.CoInitializeEx(comtypes.COINIT_MULTITHREADED)
            except OSError:
                pass
            try:
                box["ok"] = self._invoke(el, toggled)
            except Exception:
                box["ok"] = False

        t = threading.Thread(target=go, daemon=True)
        t.start()
        t.join(0.15)  # a button that's gone fails at once; Chrome holds a working press until the page acts
        if box.get("ok") is False:
            self._call = None  # look for it afresh on the slow path
            return None
        app = self._state.get("app") or "the call"
        now = time.monotonic()
        if before is not None and what in ("mic", "cam", "hand"):
            self._expect[what] = (not before, now + 3.0)
            self._state = {**self._state, what: not before}
        self._recheck = [now + 0.4, now + 1.2, now + 3.2]
        if what == "mic" and before is not None:
            return f"{'Muted' if before else 'Mic on'} in {app}"
        if what == "cam" and before is not None:
            return f"Camera {'off' if before else 'on'} in {app}"
        if what == "leave":
            return f"Left the {app} call"
        return {"mic": f"Mic toggled in {app}", "cam": f"Camera toggled in {app}", "share": f"Share opened in {app}",
                "hand": f"Hand {'lowered' if before else 'raised'} in {app}", "deafen": f"Deafen toggled in {app}"}.get(what, "Done")

    # -- the thread --

    def _run(self):
        import comtypes
        import comtypes.client
        try:
            comtypes.CoInitializeEx(comtypes.COINIT_MULTITHREADED)
        except OSError:
            pass  # importing comtypes already set COM up on this thread
        self.U = comtypes.client.GetModule("UIAutomationCore.dll")
        self.auto = comtypes.client.CreateObject(self.U.CUIAutomation, interface=self.U.IUIAutomation)
        U = self.U
        a = self.auto
        types = [U.UIA_ButtonControlTypeId, U.UIA_CheckBoxControlTypeId, U.UIA_MenuItemControlTypeId]
        self._cond = a.CreateOrConditionFromArray([a.CreatePropertyCondition(U.UIA_ControlTypePropertyId, t) for t in types]) \
            if hasattr(a, "CreateOrConditionFromArray") else None
        if self._cond is None:
            c = a.CreatePropertyCondition(U.UIA_ControlTypePropertyId, types[0])
            for t in types[1:]:
                c = a.CreateOrCondition(c, a.CreatePropertyCondition(U.UIA_ControlTypePropertyId, t))
            self._cond = c
        self._tabcond = a.CreatePropertyCondition(U.UIA_ControlTypePropertyId, U.UIA_TabItemControlTypeId)
        last = 0.0
        while True:
            every = self.CALL_EVERY if self._call else self.IDLE_EVERY
            try:
                job = self._jobs.get(timeout=0.25)
            except queue.Empty:
                job = None
            if job:
                what, box, done = job
                try:
                    box["said"] = self._press(what)
                except Exception as e:
                    box["error"] = str(e) or "That didn't work"
                done.set()
                last = 0.0
                continue
            due = bool(self._recheck) and time.monotonic() >= self._recheck[0]
            if due:
                self._recheck.pop(0)
            elif not self._active.is_set() or time.monotonic() - last < every:
                continue
            last = time.monotonic()
            try:
                self._look()
            except Exception as e:
                print(f"[meeting] {e}")

    def _buttons(self, hwnd):
        """The window's call buttons: {kind: (element, name, toggled)}."""
        if hwnd not in self._poked:
            # Chromium lists a page's controls only after someone asks it: WM_GETOBJECT, OBJID_CLIENT.
            for child in _children(hwnd, "Chrome_RenderWidgetHostHWND"):
                user32.SendMessageTimeoutW(child, 0x003D, 0, ctypes.c_long(-4).value, 0x2, 200, None)
            self._poked.add(hwnd)
            if len(self._poked) > 200:
                self._poked.clear()
            time.sleep(0.3)
        U = self.U
        found = {}
        try:
            arr = self.auto.ElementFromHandle(hwnd).FindAll(U.TreeScope_Descendants, self._cond)
        except Exception:
            return found
        for i in range(arr.Length):
            el = arr.GetElement(i)
            try:
                name = el.CurrentName or ""
                kind = kind_of(name)
                if not kind or kind in found:
                    continue
                toggled = None
                try:
                    tp = el.GetCurrentPattern(U.UIA_TogglePatternId)
                    if tp:
                        toggled = tp.QueryInterface(U.IUIAutomationTogglePattern).CurrentToggleState == 1
                except Exception:
                    pass
                found[kind] = (el, name, toggled)
            except Exception:
                continue
        return found

    def _tabs(self, hwnd):
        """A browser window's tabs: [(element, name, selected)]."""
        U = self.U
        out = []
        try:
            arr = self.auto.ElementFromHandle(hwnd).FindAll(U.TreeScope_Descendants, self._tabcond)
        except Exception:
            return out
        for i in range(arr.Length):
            el = arr.GetElement(i)
            try:
                sel = False
                sp = el.GetCurrentPattern(U.UIA_SelectionItemPatternId)
                if sp:
                    sel = bool(sp.QueryInterface(U.IUIAutomationSelectionItemPattern).CurrentIsSelected)
                out.append((el, el.CurrentName or "", sel))
            except Exception:
                continue
        return out

    def _find(self):
        """The call that's on: (call, buttons) or (None, {})."""
        wins = windows()
        # A call's own window first (the app, or the browser tab showing it), front to back.
        for hwnd, title, exe in wins:
            app = CALL_APPS.get(exe)
            site = site_of(title) if exe in BROWSERS else None
            if not app and not site:
                continue
            if exe == "zoom" and re.search(r"Zoom (Meeting|Webinar)", title):
                return {"id": "zoom", "hwnd": hwnd, "exe": exe, "tab": None}, self._buttons(hwnd)
            b = self._buttons(hwnd)
            if "leave" in b:
                return {"id": app or site, "hwnd": hwnd, "exe": exe, "tab": None}, b
        # A browser tab that is recording but isn't the one showing.
        for hwnd, title, exe in wins:
            if exe not in BROWSERS:
                continue
            for el, name, sel in self._tabs(hwnd):
                if RECORDING.search(name):
                    if sel:
                        b = self._buttons(hwnd)
                        return {"id": site_of(name) or "browser", "hwnd": hwnd, "exe": exe, "tab": None}, b
                    return {"id": site_of(name) or "browser", "hwnd": hwnd, "exe": exe, "tab": name}, {}
        return None, {}

    def _publish(self, call, b):
        try:
            mic_apps, cam_apps = [friendly(x) for x in in_use("microphone")], [friendly(x) for x in in_use("webcam")]
        except Exception:
            mic_apps, cam_apps = [], []
        if not call:
            self._state = {"id": None, "app": None, "can": [], "mic": None, "cam": None, "hand": None,
                           "mic_apps": mic_apps, "cam_apps": cam_apps}
            return
        cid = call["id"]
        name = NAMES.get(cid) or (friendly(call["exe"]) + " call")
        can = list(b) or list(KEYS.get(cid, {}))
        if call["tab"]:  # buttons show once the tab is picked; the usual ones are offered
            can = list(dict.fromkeys(["mic", "cam", "share", "hand", "leave"] + can))
        on_now = lambda k: is_on(k, b[k][1], b[k][2]) if k in b else None
        now = time.monotonic()

        def on(k):
            # Right after a press the app's button may still say the old state: keep the press's result for a moment.
            seen = on_now(k)
            if k in self._expect:
                want, until = self._expect[k]
                if seen == want or now > until:
                    del self._expect[k]
                else:
                    return want
            return seen
        self._state = {"id": cid, "app": name, "can": [k for k in ("mic", "cam", "share", "hand", "deafen", "leave") if k in can],
                       "mic": on("mic"), "cam": on("cam"), "hand": on("hand"), "mic_apps": mic_apps, "cam_apps": cam_apps}

    def _look(self):
        call, b = self._find()
        self._call, self._b = call, b
        self._publish(call, b)

    def _invoke(self, el, toggled) -> bool:
        U = self.U
        try:
            ip = el.GetCurrentPattern(U.UIA_InvokePatternId)
            if ip:
                ip.QueryInterface(U.IUIAutomationInvokePattern).Invoke()
                return True
        except Exception:
            pass
        try:
            tp = el.GetCurrentPattern(U.UIA_TogglePatternId)
            if tp:
                tp.QueryInterface(U.IUIAutomationTogglePattern).Toggle()
                return True
        except Exception:
            pass
        return False

    def _invoke_soon(self, el, toggled) -> bool:
        """Presses on a helper thread: Chrome holds a press until the page has acted (a camera takes seconds to start),
        and the phone shouldn't wait for that."""
        box = {}

        def go():
            import comtypes
            try:
                comtypes.CoInitializeEx(comtypes.COINIT_MULTITHREADED)
            except OSError:
                pass
            box["ok"] = self._invoke(el, toggled)

        t = threading.Thread(target=go, daemon=True)
        t.start()
        t.join(1.5)
        return box.get("ok", True)  # still pressing: the app has it

    def _press(self, what: str) -> str:
        call, b = self._find()
        if not call:
            raise RuntimeError("No call found on the PC")
        cid, hwnd = call["id"], call["hwnd"]
        name = NAMES.get(cid) or (friendly(call["exe"]) + " call")
        back = None
        if call["tab"]:
            # Show the call's tab for a moment, press, then go back to the tab you were on.
            tabs = self._tabs(hwnd)
            back = next((el for el, n, sel in tabs if sel), None)
            target = next((el for el, n, sel in tabs if n == call["tab"]), None)
            if target is None:
                raise RuntimeError(f"Couldn't find the {name} tab")
            target.GetCurrentPattern(self.U.UIA_SelectionItemPatternId).QueryInterface(
                self.U.IUIAutomationSelectionItemPattern).Select()
            time.sleep(0.6)
            self._poked.discard(hwnd)
            b = self._buttons(hwnd)
        before = is_on(what, b[what][1], b[what][2]) if what in b else None
        try:
            if what in b and self._invoke_soon(b[what][0], b[what][2]):
                pass
            elif what in KEYS.get(cid, {}):
                if not press_in(hwnd, KEYS[cid][what]):
                    raise RuntimeError(f"Couldn't reach {name}")
            else:
                raise RuntimeError(f"{name} has no {dict(mic='mic', cam='camera', share='share', hand='hand', deafen='deafen', leave='leave').get(what, what)} button here")
            # The app takes a moment (a camera up to a couple of seconds): wait until its button says the new state.
            after = {}
            until = time.monotonic() + 3
            while time.monotonic() < until:
                time.sleep(0.3)
                after = self._buttons(hwnd)
                if what not in ("mic", "cam", "hand") or before is None or what not in after or \
                        is_on(what, after[what][1], after[what][2]) != before:
                    break
        finally:
            if back is not None:
                try:
                    back.GetCurrentPattern(self.U.UIA_SelectionItemPatternId).QueryInterface(
                        self.U.IUIAutomationSelectionItemPattern).Select()
                except Exception:
                    pass
        self._look()
        if what == "leave":
            return "Zoom asks on the PC: choose Leave there" if cid == "zoom" and "leave" not in b else f"Left the {name} call"
        if what in ("mic", "cam") and what in after:
            now_on = is_on(what, after[what][1], after[what][2])
            if now_on is not None:
                return f"{'Mic' if what == 'mic' else 'Camera'} {'on' if now_on else ('muted' if what == 'mic' else 'off')} in {name}"
        return {"mic": f"Mic toggled in {name}", "cam": f"Camera toggled in {name}", "share": f"Share opened in {name}",
                "hand": f"Hand toggled in {name}", "deafen": f"Deafen toggled in {name}"}.get(what, "Done")
