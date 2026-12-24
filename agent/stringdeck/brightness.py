"""Screen brightness: the laptop's own panel through WMI, external monitors through DDC/CI (the monitor's own setting).

One thread does all of it. A slider sends many levels in a row and a monitor needs about 0.1 s for each, so only the
newest one is applied.
"""
import ctypes
import threading
import time
from ctypes import wintypes

KEEP = 600  # seconds before looking for screens again anyway; a screen plugged in or out is noticed at once

user32 = ctypes.WinDLL("user32")
dxva2 = ctypes.WinDLL("dxva2")


class _Physical(ctypes.Structure):
    _fields_ = [("handle", wintypes.HANDLE), ("name", wintypes.WCHAR * 128)]


_EnumProc = ctypes.WINFUNCTYPE(wintypes.BOOL, wintypes.HMONITOR, wintypes.HDC, ctypes.POINTER(wintypes.RECT), wintypes.LPARAM)
_DWORD_P = ctypes.POINTER(wintypes.DWORD)
user32.EnumDisplayMonitors.argtypes = [wintypes.HDC, ctypes.c_void_p, _EnumProc, wintypes.LPARAM]
dxva2.GetNumberOfPhysicalMonitorsFromHMONITOR.argtypes = [wintypes.HMONITOR, _DWORD_P]
dxva2.GetPhysicalMonitorsFromHMONITOR.argtypes = [wintypes.HMONITOR, wintypes.DWORD, ctypes.POINTER(_Physical)]
dxva2.GetMonitorBrightness.argtypes = [wintypes.HANDLE, _DWORD_P, _DWORD_P, _DWORD_P]
dxva2.SetMonitorBrightness.argtypes = [wintypes.HANDLE, wintypes.DWORD]
dxva2.DestroyPhysicalMonitor.argtypes = [wintypes.HANDLE]


class Panel:
    """The laptop's built-in screen."""

    def __init__(self, wmi, methods):
        self.wmi, self.methods = wmi, methods

    def get(self):
        for m in self.wmi.ExecQuery("SELECT CurrentBrightness FROM WmiMonitorBrightness"):
            return int(m.CurrentBrightness)
        return None

    def set(self, level: int):
        # The parameters go in by name: calling WmiSetBrightness(timeout, level) is refused as "Invalid parameter".
        args = self.methods.Methods_("WmiSetBrightness").InParameters.SpawnInstance_()
        args.Properties_("Timeout").Value = 0
        args.Properties_("Brightness").Value = level
        self.methods.ExecMethod_("WmiSetBrightness", args)

    def close(self):
        pass


class Monitor:
    """An external monitor that takes commands over its cable (DDC/CI)."""

    def __init__(self, handle, lo, hi):
        self.handle, self.lo, self.hi = handle, lo, hi

    def get(self):
        r = _read(self.handle)
        return round(100 * (r[1] - self.lo) / (self.hi - self.lo)) if r else None

    def set(self, level: int):
        if not dxva2.SetMonitorBrightness(self.handle, round(self.lo + (self.hi - self.lo) * level / 100)):
            raise OSError("The monitor didn't take the new brightness")

    def close(self):
        dxva2.DestroyPhysicalMonitor(self.handle)


def _read(handle):
    lo, now, hi = wintypes.DWORD(), wintypes.DWORD(), wintypes.DWORD()
    ok = dxva2.GetMonitorBrightness(handle, ctypes.byref(lo), ctypes.byref(now), ctypes.byref(hi))
    return (lo.value, now.value, hi.value) if ok and hi.value > lo.value else None


def _panels() -> list:
    import win32com.client
    try:
        wmi = win32com.client.GetObject("winmgmts:{impersonationLevel=impersonate}!\\\\.\\root\\wmi")
        return [Panel(wmi, m) for m in wmi.ExecQuery("SELECT * FROM WmiMonitorBrightnessMethods WHERE Active=TRUE")]
    except Exception:  # a desktop PC has no such panel
        return []


def _displays() -> list:
    found = []
    user32.EnumDisplayMonitors(None, None, _EnumProc(lambda h, *_: (found.append(h), True)[1]), 0)
    return found


def _monitors() -> list:
    out = []
    for h in _displays():
        n = wintypes.DWORD()
        if not dxva2.GetNumberOfPhysicalMonitorsFromHMONITOR(h, ctypes.byref(n)) or not n.value:
            continue
        many = (_Physical * n.value)()
        if not dxva2.GetPhysicalMonitorsFromHMONITOR(h, n.value, many):
            continue
        for p in many:
            r = _read(p.handle) or _read(p.handle)  # some monitors miss the first question
            if r:
                out.append(Monitor(p.handle, r[0], r[2]))
            else:
                dxva2.DestroyPhysicalMonitor(p.handle)
    return out


class Brightness(threading.Thread):
    """[level]: 0-100, or None when no screen on this PC can be dimmed. Every screen that can is set to the same level."""

    def __init__(self, wanted: threading.Event, failed=lambda text: None):
        super().__init__(daemon=True, name="brightness")
        self.level = None
        self.failed = failed      # called from this thread
        self._wanted = wanted     # set while a phone or the app is connected
        self._target = None
        self._lock = threading.Lock()
        self._go = threading.Event()
        self._screens = []
        self._found_at = None
        self._seen = None         # the displays Windows had at that time

    def set(self, level: int):
        if self.level is None:
            raise RuntimeError("This screen's brightness can't be changed from software")
        with self._lock:
            self._target = self.level = max(0, min(100, int(level)))
        self._go.set()

    def run(self):
        import pythoncom
        pythoncom.CoInitialize()
        while True:
            self._wanted.wait()
            try:
                self._turn()
            except Exception as e:  # keep the thread alive whatever a screen does
                print(f"[brightness] {e}")
                self._found_at = None
            self._go.wait(10)

    def _turn(self):
        with self._lock:
            target, self._target = self._target, None
            self._go.clear()
        # Looking takes over half a second, so a slider only waits for it when the displays changed.
        old = self._found_at is None or (target is None and time.monotonic() - self._found_at > KEEP)
        if old or _displays() != self._seen:
            self._find()
        if target is None:
            level = next((v for v in (s.get() for s in self._screens) if v is not None), None)
            with self._lock:
                if self._target is None:
                    self.level = level
            return
        if not self._apply(target):
            self._find()  # a screen came, went or woke up: look again, once
            if not self._apply(target):
                self._found_at = None
                self.failed("The PC's screen didn't take the new brightness")

    def _find(self):
        for s in self._screens:
            s.close()
        self._seen = _displays()
        self._screens = _panels() + _monitors()
        self._found_at = time.monotonic()

    def _apply(self, level: int) -> bool:
        """True if at least one screen took it, and none that was found refused."""
        ok = bool(self._screens)
        for s in self._screens:
            try:
                s.set(level)
            except Exception as e:
                print(f"[brightness] {e}")
                ok = False
        return ok
