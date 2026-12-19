"""Everything the phone can change on the PC. Each action returns a short message for the phone."""
import ctypes
import json
import os
import shutil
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

class Audio:
    """Master volume of the default output device (pycaw). Call from one thread only."""

    def __init__(self):
        self._ep = None

    def _endpoint(self):
        if self._ep is None:
            from pycaw.pycaw import AudioUtilities, IAudioEndpointVolume
            dev = AudioUtilities.GetSpeakers()
            ep = getattr(dev, "EndpointVolume", None)
            if ep is None:
                from ctypes import POINTER, cast
                from comtypes import CLSCTX_ALL
                ep = cast(dev.Activate(IAudioEndpointVolume._iid_, CLSCTX_ALL, None), POINTER(IAudioEndpointVolume))
            self._ep = ep
        return self._ep

    def reset(self):
        self._ep = None

    def state(self):
        try:
            ep = self._endpoint()
            return {"volume": round(ep.GetMasterVolumeLevelScalar() * 100), "muted": bool(ep.GetMute())}
        except Exception:
            self._ep = None
            return None

    def set_volume(self, level: float):
        self._endpoint().SetMasterVolumeLevelScalar(max(0.0, min(1.0, level / 100)), None)
        if level > 0 and self._endpoint().GetMute():
            self._endpoint().SetMute(0, None)

    def toggle_mute(self):
        ep = self._endpoint()
        ep.SetMute(0 if ep.GetMute() else 1, None)


# ---------- display ----------

def set_brightness(level: int) -> str:
    import pythoncom
    import win32com.client
    pythoncom.CoInitialize()
    try:
        wmi = win32com.client.GetObject("winmgmts:{impersonationLevel=impersonate}!\\\\.\\root\\wmi")
        methods = list(wmi.InstancesOf("WmiMonitorBrightnessMethods"))
        if not methods:
            return "This screen's brightness can't be changed from software"
        for m in methods:
            m.WmiSetBrightness(1, int(level))  # (Timeout, Brightness)
        return f"Brightness {int(level)}%"
    finally:
        pythoncom.CoUninitialize()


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


# ---------- docker ----------

def _docker(*args, timeout=20):
    exe = shutil.which("docker")
    if not exe:
        raise RuntimeError("Docker isn't installed")
    r = subprocess.run([exe, *args], capture_output=True, text=True, timeout=timeout, creationflags=NO_WINDOW)
    if r.returncode != 0:
        err = r.stderr.strip().splitlines()[-1] if r.stderr.strip() else "Docker command failed"
        if "pipe" in err.lower() or "daemon" in err.lower():
            err = "Docker Desktop isn't running"
        raise RuntimeError(err)
    return r.stdout


def docker_list() -> dict:
    items = []
    for line in _docker("ps", "-a", "--format", "{{json .}}").splitlines():
        c = json.loads(line)
        items.append({"id": c["ID"], "name": c["Names"], "image": c["Image"],
                      "state": c["State"], "status": c["Status"]})
    return {"type": "docker", "items": items}


def docker_action(action: str, cid: str) -> str:
    if action not in ("start", "stop", "restart"):
        raise ValueError("Unknown Docker action")
    _docker(action, cid, timeout=60)
    return {"start": "Started", "stop": "Stopped", "restart": "Restarted"}[action]
