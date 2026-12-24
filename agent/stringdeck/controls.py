"""Everything the phone can change on the PC. Each action returns a short message for the phone."""
import ctypes
import json
import os
import subprocess
import threading

import psutil

NO_WINDOW = 0x08000000
user32 = ctypes.windll.user32

VK = {"mute": 0xAD, "vol_down": 0xAE, "vol_up": 0xAF, "next": 0xB0, "prev": 0xB1, "play_pause": 0xB3}


def press(vk: int) -> None:
    user32.keybd_event(vk, 0, 0, 0)
    user32.keybd_event(vk, 0, 2, 0)


# ---------- sound ----------

class Audio(threading.Thread):
    """Master volume of the output Windows plays through now (pycaw), on its own thread: asking Windows can take 0.1 s
    and more, and a slider sends many levels in a row, so callers never wait and only the newest level is applied."""

    def __init__(self, wanted: threading.Event):
        super().__init__(daemon=True, name="audio")
        self._wanted = wanted   # set while a phone or the app is connected
        self._state = None
        self._level = self._mute = None   # what was asked for and not done yet
        self._lock = threading.Lock()
        self._go = threading.Event()
        self._ep = self._id = self._enum = None

    # ---- for everyone else: answers at once

    def state(self):
        """{"volume", "muted"}, or None when there is no sound output."""
        return dict(self._state) if self._state else None

    def set_volume(self, level: float):
        with self._lock:
            if self._state is None:
                raise RuntimeError("This PC has no sound output right now")
            self._level = max(0, min(100, round(level)))
            if self._level > 0 and (self._state["muted"] or self._mute is not None):
                self._mute = False
            self._state = {"volume": self._level, "muted": self._state["muted"] and self._level == 0}
        self._go.set()

    def toggle_mute(self):
        with self._lock:
            if self._state is None:
                raise RuntimeError("This PC has no sound output right now")
            self._mute = not self._state["muted"]
            self._state = {**self._state, "muted": self._mute}
        self._go.set()

    def look(self):
        """Something else changed the sound (a volume key): read it again now."""
        self._go.set()

    # ---- the thread

    def run(self):
        import pythoncom
        pythoncom.CoInitialize()
        while True:
            self._wanted.wait()
            try:
                self._turn()
            except Exception as e:  # headphones came or went: start again from the default output
                self._ep = self._id = self._enum = None
                try:
                    self._turn()
                except Exception:
                    print(f"[audio] {e}")
                    with self._lock:
                        self._state = self._level = self._mute = None
            self._go.wait(1)

    def _turn(self):
        with self._lock:
            level, mute = self._level, self._mute
            self._go.clear()
        ep = self._endpoint()
        if level is not None:
            ep.SetMasterVolumeLevelScalar(level / 100, None)
        if mute is not None:
            ep.SetMute(int(mute), None)
        now = {"volume": round(ep.GetMasterVolumeLevelScalar() * 100), "muted": bool(ep.GetMute())}
        with self._lock:
            if self._level == level:
                self._level = None
            if self._mute == mute:
                self._mute = None
            if self._level is None and self._mute is None:  # nothing newer was asked for meanwhile
                self._state = now

    def _endpoint(self):
        from pycaw.pycaw import AudioUtilities, IAudioEndpointVolume
        if self._enum is None:
            self._enum = AudioUtilities.GetDeviceEnumerator()
        dev = self._enum.GetDefaultAudioEndpoint(0, 1)
        now = dev.GetId()
        if self._ep is None or now != self._id:  # first time, or the sound moved to other speakers
            from ctypes import POINTER, cast
            from comtypes import CLSCTX_ALL
            self._ep = cast(dev.Activate(IAudioEndpointVolume._iid_, CLSCTX_ALL, None), POINTER(IAudioEndpointVolume))
            self._id = now
        return self._ep


# ---------- display ----------

def screen_off() -> str:
    # SC_MONITORPOWER, 2 = off. Posted (not sent) so a hung window can't block us.
    user32.PostMessageW(0xFFFF, 0x0112, 0xF170, 2)
    return "Screen off"


# ---------- power ----------

def lock() -> str:
    user32.LockWorkStation()
    return "Locked"


def sleep() -> str:
    threading.Timer(1.5, lambda: ctypes.windll.powrprof.SetSuspendState(False, False, False)).start()
    return "Going to sleep"


def shutdown(restart: bool) -> str:
    subprocess.run(["shutdown", "/r" if restart else "/s", "/t", "10"], creationflags=NO_WINDOW)
    return "Restarting in 10 s" if restart else "Shutting down in 10 s"


def cancel_shutdown() -> str:
    r = subprocess.run(["shutdown", "/a"], creationflags=NO_WINDOW, capture_output=True, text=True)
    return "Cancelled" if r.returncode == 0 else "Nothing to cancel"


# ---------- apps and processes ----------

def launch(app: dict) -> str:
    target = os.path.expandvars(app["run"])
    try:
        os.startfile(target)
    except OSError:
        subprocess.Popen(target, shell=True, creationflags=NO_WINDOW)
    return f"Opened {app['name']}"


def end_process(pid: int) -> str:
    p = psutil.Process(pid)
    name = p.name()
    p.terminate()
    return f"Ended {name}"


