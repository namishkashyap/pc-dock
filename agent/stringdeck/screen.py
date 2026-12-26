"""Remote screen: stream one monitor to the phone as H.264 and replay the phone's touches as mouse and keyboard input.

Capture and encoding run in an ffmpeg process: Windows.Graphics.Capture (ffmpeg's gfxcapture, which also works on
laptops whose screen hangs off the Intel chip while the encoder is on NVIDIA) into a hardware H.264 encoder
(NVENC, then Media Foundation, then x264 on the CPU). Python only cuts the byte stream into frames and forwards them.

Control runs on a WebSocket that said hello with role "screen" (so it needs the pairing code):
  agent -> text    {"t":"info","monitors":[...],"monitor":i,"encoder":"nvenc","width":w,"height":h,
                    "video":{"port":p,"token":hex}}
Video runs on its own plain TCP connection, kept off the agent's asyncio loop: the phone connects to "port", sends the
32-character token, then reads frames: [4 bytes length][1 byte flags: 1=keyframe][8 bytes PC time µs][H.264 access unit]
(big-endian). The agent's reader thread writes each frame the moment ffmpeg hands it over.
  phone -> text    {"t":"start","monitor":i,"fps":60,"mbps":12} | {"t":"stop"} | {"t":"sync","c":phone_us}
                   {"t":"move","x":0..1,"y":0..1} | {"t":"rel","dx":px,"dy":px} | {"t":"button","b":"left|right|middle","down":bool}
                   {"t":"click","b":"left|right|middle","x"?,"y"?,"n"?} | {"t":"scroll","dx":notches,"dy":notches}  (fractions are fine)
                   {"t":"zoom","d":notches (+ = in),"x"?,"y"?} | {"t":"zoom_end"}: zooms inside the app under the pointer
                   {"t":"key","k":"enter|esc|...|<vk int>","down"?:bool} | {"t":"combo","keys":["ctrl","c"]} | {"t":"text","s":"..."}
"""
import ctypes
import ctypes.wintypes as wt
import msvcrt
import os
import secrets
import shutil
import socket
import struct
import subprocess
import threading
import time
import _winapi

user32 = ctypes.windll.user32
kernel32 = ctypes.windll.kernel32
NO_WINDOW = 0x08000000

# Physical pixels everywhere (monitor rectangles, cursor position, SendInput), whatever the display scaling.
try:
    user32.SetProcessDpiAwarenessContext(ctypes.c_void_p(-4))  # per-monitor v2
except (AttributeError, OSError):
    pass


# ---------- monitors ----------

class MONITORINFOEXW(ctypes.Structure):
    _fields_ = [("cbSize", wt.DWORD), ("rcMonitor", wt.RECT), ("rcWork", wt.RECT),
                ("dwFlags", wt.DWORD), ("szDevice", wt.WCHAR * 32)]


_MonitorEnumProc = ctypes.WINFUNCTYPE(wt.BOOL, wt.HMONITOR, wt.HDC, ctypes.POINTER(wt.RECT), wt.LPARAM)


def monitors() -> list:
    """Every monitor in physical pixels, the main one first, then left to right."""
    found = []

    def each(handle, _hdc, _rect, _lp):
        mi = MONITORINFOEXW()
        mi.cbSize = ctypes.sizeof(mi)
        user32.GetMonitorInfoW(handle, ctypes.byref(mi))
        r = mi.rcMonitor
        found.append({"handle": int(handle), "x": r.left, "y": r.top, "w": r.right - r.left, "h": r.bottom - r.top,
                      "primary": bool(mi.dwFlags & 1)})
        return True

    user32.EnumDisplayMonitors(None, None, _MonitorEnumProc(each), 0)
    found.sort(key=lambda m: (not m["primary"], m["x"], m["y"]))
    for i, m in enumerate(found):
        m["index"] = i
        m["name"] = "Main screen" if m["primary"] else f"Screen {i + 1}"
    return found


def public(mons: list) -> list:
    return [{"index": m["index"], "name": m["name"], "w": m["w"], "h": m["h"], "primary": m["primary"]} for m in mons]


# ---------- input ----------

MOVE, LEFTDOWN, LEFTUP, RIGHTDOWN, RIGHTUP, MIDDLEDOWN, MIDDLEUP = 0x1, 0x2, 0x4, 0x8, 0x10, 0x20, 0x40
WHEEL, HWHEEL, VIRTUALDESK, ABSOLUTE = 0x800, 0x1000, 0x4000, 0x8000
KEYUP, UNICODE, EXTENDED = 0x2, 0x4, 0x1
BUTTONS = {"left": (LEFTDOWN, LEFTUP), "right": (RIGHTDOWN, RIGHTUP), "middle": (MIDDLEDOWN, MIDDLEUP)}

VKS = {
    "ctrl": 0x11, "shift": 0x10, "alt": 0x12, "win": 0x5B, "enter": 0x0D, "esc": 0x1B, "tab": 0x09, "space": 0x20,
    "backspace": 0x08, "delete": 0x2E, "insert": 0x2D, "home": 0x24, "end": 0x23, "pgup": 0x21, "pgdn": 0x22,
    "left": 0x25, "up": 0x26, "right": 0x27, "down": 0x28, "prtsc": 0x2C, "capslock": 0x14,
    **{f"f{i}": 0x6F + i for i in range(1, 25)}, **{f"num{i}": 0x60 + i for i in range(10)},
    "numplus": 0x6B, "numminus": 0x6D, "nummultiply": 0x6A, "numdivide": 0x6F, "numdot": 0x6E,
    "plus": 0xBB, "minus": 0xBD, "comma": 0xBC, "period": 0xBE,
}
EXTENDED_VKS = {0x2E, 0x2D, 0x24, 0x23, 0x21, 0x22, 0x25, 0x26, 0x27, 0x28, 0x5B, 0x2C, 0x6F}


class MOUSEINPUT(ctypes.Structure):
    _fields_ = [("dx", wt.LONG), ("dy", wt.LONG), ("mouseData", wt.DWORD), ("dwFlags", wt.DWORD),
                ("time", wt.DWORD), ("dwExtraInfo", ctypes.c_size_t)]


class KEYBDINPUT(ctypes.Structure):
    _fields_ = [("wVk", wt.WORD), ("wScan", wt.WORD), ("dwFlags", wt.DWORD), ("time", wt.DWORD),
                ("dwExtraInfo", ctypes.c_size_t)]


class _U(ctypes.Union):
    _fields_ = [("mi", MOUSEINPUT), ("ki", KEYBDINPUT), ("pad", ctypes.c_byte * 32)]


class INPUT(ctypes.Structure):
    _fields_ = [("type", wt.DWORD), ("u", _U)]


def _send(*inputs):
    arr = (INPUT * len(inputs))(*inputs)
    user32.SendInput(len(inputs), arr, ctypes.sizeof(INPUT))


def _mouse(flags, dx=0, dy=0, data=0):
    i = INPUT(type=0)
    i.u.mi = MOUSEINPUT(dx, dy, ctypes.c_ulong(data & 0xFFFFFFFF).value, flags, 0, 0)
    return i


def _key(vk, up=False, scan=0, flags=0):
    i = INPUT(type=1)
    f = flags | (KEYUP if up else 0) | (EXTENDED if vk in EXTENDED_VKS else 0)
    i.u.ki = KEYBDINPUT(vk, scan or user32.MapVirtualKeyW(vk, 0), f, 0, 0)
    return i


def _virtual_desktop():
    return (user32.GetSystemMetrics(76), user32.GetSystemMetrics(77),
            max(1, user32.GetSystemMetrics(78)), max(1, user32.GetSystemMetrics(79)))


def move_to(px: int, py: int):
    vx, vy, vw, vh = _virtual_desktop()
    ax = round((px - vx) * 65535 / max(1, vw - 1))
    ay = round((py - vy) * 65535 / max(1, vh - 1))
    _send(_mouse(MOVE | ABSOLUTE | VIRTUALDESK, ax, ay))


def cursor() -> tuple:
    p = wt.POINT()
    user32.GetCursorPos(ctypes.byref(p))
    return p.x, p.y


def _vk(name) -> int:
    if isinstance(name, int):
        return name
    name = str(name).lower()
    if name in VKS:
        return VKS[name]
    if len(name) == 1:
        r = user32.VkKeyScanW(ord(name))
        if r != -1:
            return r & 0xFF
    raise ValueError(f"Unknown key {name}")


# What zooms inside each app, held while the wheel turns. Ctrl for nearly everything (browsers, Office, Figma, FigCraft).
ZOOM_KEYS = {"photoshop": "alt", "illustrator": "alt", "indesign": "alt", "adobe premiere pro": "alt",
             **{exe: None for exe in ("blender", "maya", "3dsmax", "adobe substance 3d painter", "adobe substance 3d designer",
                                      "adobe substance 3d stager", "toolbag", "houdini", "cinema 4d", "rhino", "acad", "fusion360",
                                      "resolve", "unrealeditor", "unity")}}
# Windows that take part-notches, so they can scroll as smoothly as the finger. The rest get whole notches (120),
# since many older apps round anything smaller down to nothing.
SMOOTH = ("Chrome_", "Mozilla", "Window Class", "Windows.UI.", "ApplicationFrame", "Microsoft.UI.")

user32.WindowFromPoint.argtypes = [wt.POINT]
user32.WindowFromPoint.restype = wt.HWND


def under_pointer() -> tuple:
    """(exe name without .exe in lower case, window class) of the window the wheel would reach."""
    p = wt.POINT()
    user32.GetCursorPos(ctypes.byref(p))
    hwnd = user32.WindowFromPoint(p)
    if not hwnd:
        return "", ""
    cls = ctypes.create_unicode_buffer(256)
    user32.GetClassNameW(wt.HWND(hwnd), cls, 256)
    pid = wt.DWORD()
    user32.GetWindowThreadProcessId(wt.HWND(hwnd), ctypes.byref(pid))
    exe = ""
    k32 = ctypes.windll.kernel32
    k32.OpenProcess.restype = wt.HANDLE
    h = k32.OpenProcess(0x1000, False, pid.value)  # PROCESS_QUERY_LIMITED_INFORMATION
    if h:
        h = wt.HANDLE(h)
        buf, n = ctypes.create_unicode_buffer(1024), wt.DWORD(1024)
        if k32.QueryFullProcessImageNameW(h, 0, buf, ctypes.byref(n)):
            exe = os.path.splitext(os.path.basename(buf.value))[0].lower()
        k32.CloseHandle(h)
    return exe, cls.value


def combo(keys: list):
    """Hold the keys down in order and let them go in reverse, like a person pressing a shortcut."""
    vks = [_vk(k) for k in keys][:5]
    _send(*[_key(v) for v in vks])
    time.sleep(0.02)
    _send(*[_key(v, up=True) for v in reversed(vks)])


def type_text(s: str):
    """Type text into the app in front, whatever the keyboard layout."""
    ev = []
    for ch in s.replace("\r\n", "\n"):
        if ch == "\n":
            ev += [_key(0x0D), _key(0x0D, up=True)]
            continue
        for unit in _utf16(ch):
            ev += [_key(0, scan=unit, flags=UNICODE), _key(0, up=True, scan=unit, flags=UNICODE)]
    for i in range(0, len(ev), 64):
        _send(*ev[i:i + 64])


class Input:
    """Turns the phone's messages into mouse and keyboard input on one monitor."""

    def __init__(self, mon: dict):
        self.mon = mon
        self._acc = {"x": 0.0, "y": 0.0, "zoom": 0.0}   # wheel movement not sent yet
        self._target = ("", "")
        self._wheel_at = 0.0
        self._held = None           # the zoom key (a virtual key code) held down now
        self._hold_lock = threading.Lock()
        self._hold_timer = None

    def _wheel(self, axis: str, flag: int, notches: float):
        """Turn the wheel by a part of a notch; what an app can't take yet is kept for the next move."""
        now = time.monotonic()
        if now - self._wheel_at > 0.3:  # a new gesture: look again at what is under the pointer
            self._target = under_pointer()
            self._acc = dict.fromkeys(self._acc, 0.0)
        self._wheel_at = now
        step = 1 if self._target[1].startswith(SMOOTH) else 120
        self._acc[axis] += max(-20.0, min(20.0, notches)) * 120
        data = int(self._acc[axis] / step) * step
        if data:
            self._acc[axis] -= data
            _send(_mouse(flag, data=data))

    def _hold(self, vk):
        """Keep the zoom key down through the pinch: apps that track keys themselves miss a tap that is over at once."""
        with self._hold_lock:
            if self._hold_timer:
                self._hold_timer.cancel()
            if self._held != vk:
                self._let_go()
                _send(_key(vk))
                self._held = vk
                time.sleep(0.012)
            self._hold_timer = threading.Timer(0.6, self.release)  # never leave a key down if the phone goes quiet
            self._hold_timer.daemon = True
            self._hold_timer.start()

    def _let_go(self):
        if self._held is not None:
            if self._held == VKS["alt"]:  # an unused key first, so letting go of Alt doesn't open the app's menu bar
                _send(_key(0xE8), _key(0xE8, up=True))
            _send(_key(self._held, up=True))
            self._held = None

    def release(self):
        with self._hold_lock:
            if self._hold_timer:
                self._hold_timer.cancel()
                self._hold_timer = None
            self._let_go()

    def zoom(self, notches: float):
        if time.monotonic() - self._wheel_at > 0.3:
            self._target = under_pointer()
            self._acc = dict.fromkeys(self._acc, 0.0)
            self._wheel_at = time.monotonic()
        name = ZOOM_KEYS.get(self._target[0], "ctrl")
        if name:
            self._hold(VKS[name])
        self._wheel("zoom", WHEEL, notches)

    def point(self, nx: float, ny: float) -> tuple:
        m = self.mon
        x = m["x"] + min(max(float(nx), 0.0), 1.0) * (m["w"] - 1)
        y = m["y"] + min(max(float(ny), 0.0), 1.0) * (m["h"] - 1)
        return round(x), round(y)

    def handle(self, msg: dict):
        t = msg.get("t")
        if self._held is not None and t != "zoom":
            self.release()
        if t == "zoom":
            if "x" in msg:
                move_to(*self.point(msg["x"], msg["y"]))
            self.zoom(float(msg.get("d", 0)))
        elif t == "zoom_end":
            pass  # the key was let go above
        elif t == "move":
            move_to(*self.point(msg["x"], msg["y"]))
        elif t == "rel":
            cx, cy = cursor()
            move_to(cx + round(float(msg.get("dx", 0))), cy + round(float(msg.get("dy", 0))))
        elif t == "button":
            down, up = BUTTONS[msg.get("b", "left")]
            _send(_mouse(down if msg.get("down") else up))
        elif t == "click":
            if "x" in msg:
                move_to(*self.point(msg["x"], msg["y"]))
            down, up = BUTTONS[msg.get("b", "left")]
            for _ in range(max(1, min(3, int(msg.get("n", 1))))):
                _send(_mouse(down), _mouse(up))
        elif t == "scroll":
            if msg.get("dy"):
                self._wheel("y", WHEEL, -float(msg["dy"]))
            if msg.get("dx"):
                self._wheel("x", HWHEEL, float(msg["dx"]))
        elif t == "key":
            vk = _vk(msg["k"])
            if "down" in msg:
                _send(_key(vk, up=not msg["down"]))
            else:
                _send(_key(vk), _key(vk, up=True))
        elif t == "combo":
            combo(msg.get("keys", []))
        elif t == "text":
            type_text(str(msg.get("s", ""))[:2000])


def _utf16(ch: str):
    b = ch.encode("utf-16-le")
    return [int.from_bytes(b[i:i + 2], "little") for i in range(0, len(b), 2)]


# ---------- capture and encoding ----------

def find_ffmpeg():
    here = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
    for c in (os.environ.get("STRINGDECK_FFMPEG"), os.path.join(here, "ffmpeg.exe"), shutil.which("ffmpeg")):
        if c and os.path.isfile(c):
            return c
    return None


def _encoder_args(name: str, mbps: float, fps: int):
    rate = f"{mbps:g}M"
    if name == "nvenc":
        return ["-c:v", "h264_nvenc", "-preset", "p1", "-tune", "ull", "-rc", "cbr", "-b:v", rate, "-maxrate", rate,
                "-bufsize", f"{mbps / 4:g}M", "-bf", "0", "-g", "600", "-delay", "0", "-zerolatency", "1",
                "-profile:v", "high"]
    if name == "mf":
        return ["-c:v", "h264_mf", "-hw_encoding", "1", "-scenario", "display_remoting",
                "-rate_control", "cbr", "-b:v", rate, "-g", "600"]
    return ["-c:v", "libx264", "-preset", "ultrafast", "-tune", "zerolatency", "-b:v", rate,
            "-maxrate", rate, "-bufsize", f"{mbps / 4:g}M", "-g", "600"]


ENCODERS = ("nvenc", "mf", "x264")
AUD = b"\x00\x00\x01\x09"


class Stream:
    """One ffmpeg process capturing one monitor. Calls on_frame(bytes access_unit, bool keyframe, int pc_time_us)
    from a reader thread, and on_end(str reason) once when it stops."""

    def __init__(self, ffmpeg: str, mon: dict, encoder: str, fps: int, mbps: float, on_frame, on_end):
        self.on_frame, self.on_end = on_frame, on_end
        self.encoder = encoder
        self.frames = 0
        self._stopped = False
        self._held = b""
        # The pixel format each encoder takes is converted inside the graph: -vf can't be added to -filter_complex.
        pix = {"nvenc": "bgra", "mf": "nv12"}.get(encoder, "yuv420p")
        graph = (f"gfxcapture=hmonitor={mon['handle']}:max_framerate={fps}:capture_cursor=1,"
                 f"hwdownload,format=bgra" + ("" if pix == "bgra" else f",format={pix}"))
        cmd = [ffmpeg, "-hide_banner", "-loglevel", "error", "-nostdin", "-filter_complex", graph,
               "-fps_mode", "passthrough", *_encoder_args(encoder, mbps, fps),
               "-bsf:v", "h264_metadata=aud=insert", "-flush_packets", "1", "-avioflags", "direct",
               "-f", "h264", "pipe:1"]
        # A 1 MB pipe holds even a big keyframe, so "nothing left to read" means a frame is complete.
        r, w = _winapi.CreatePipe(None, 1 << 20)
        self._rfd = msvcrt.open_osfhandle(r, os.O_RDONLY | os.O_BINARY)
        wfd = msvcrt.open_osfhandle(w, 0)
        try:
            self.proc = subprocess.Popen(cmd, stdout=wfd, stderr=subprocess.PIPE, stdin=subprocess.DEVNULL,
                                         creationflags=NO_WINDOW)
        finally:
            os.close(wfd)
        self._handle = msvcrt.get_osfhandle(self._rfd)
        self.errors = []  # ffmpeg's last messages; read all the time, or a full pipe would stall ffmpeg
        threading.Thread(target=self._read_errors, daemon=True, name="screen-err").start()
        threading.Thread(target=self._read, daemon=True, name="screen-read").start()

    def _read_errors(self):
        last = None
        for raw in iter(self.proc.stderr.readline, b""):
            line = raw.decode("utf-8", "replace").strip()
            if not line or "non monotonically increasing dts" in line:  # harmless for a raw H.264 stream
                continue
            self.errors = (self.errors + [line])[-20:]
            if line != last:
                print(f"[screen] ffmpeg: {line[:200]}")
                last = line

    def _available(self) -> int:
        n = wt.DWORD(0)
        if not kernel32.PeekNamedPipe(wt.HANDLE(self._handle), None, 0, None, ctypes.byref(n), None):
            return -1
        return n.value

    def _emit(self, au: bytes):
        au = self._held + au
        if not au:
            return
        types = set()
        i = 0
        while True:  # the NAL unit types in this piece
            i = au.find(b"\x00\x00\x01", i)
            if i < 0 or i + 3 >= len(au):
                break
            types.add(au[i + 3] & 0x1F)
            i += 3
        # A piece with no picture slice (an encoder that writes its own AUD or parameter sets apart) is not a frame:
        # keep it and send it with the next piece, so the phone always gets whole frames.
        if not types & {1, 2, 3, 4, 5}:
            self._held = au
            return
        self._held = b""
        key = 5 in types
        self.frames += 1
        self.on_frame(au, key, time.time_ns() // 1000)

    def _read(self):
        buf = b""
        reason = "ended"
        try:
            while True:
                chunk = os.read(self._rfd, 1 << 20)
                if not chunk:
                    break
                buf += chunk
                # Every access unit starts with an AUD: everything before the last one is complete.
                last = buf.rfind(AUD)
                if last > 0:
                    start = last - 1 if buf[last - 1] == 0 else last
                    parts = buf[:start]
                    buf = buf[start:]
                    for au in _split(parts):
                        self._emit(au)
                # Nothing more waiting: the frame in hand is finished (ffmpeg writes one frame per write).
                if self._available() == 0:
                    time.sleep(0.002)
                    if self._available() == 0:
                        self._emit(buf)
                        buf = b""
        except Exception as e:  # never leave ffmpeg blocked on a pipe nobody reads
            import traceback
            reason = f"reader stopped: {e.__class__.__name__}: {e}"
            print(f"[screen] {reason}\n{traceback.format_exc()}")
        finally:
            if not self._stopped and self.proc.poll() is None:
                self.proc.kill()
            code = self.proc.wait()
            time.sleep(0.1)  # let the error reader catch ffmpeg's last words
            if not self._stopped and not reason.startswith("reader"):
                reason = (self.errors[-1] if self.errors else f"ffmpeg exited ({code})")[:200]
            try:
                os.close(self._rfd)
            except OSError:
                pass
            self.on_end(reason if not self._stopped else "stopped")

    def stop(self):
        self._stopped = True
        try:
            self.proc.kill()
        except OSError:
            pass


def _split(data: bytes):
    """Split a run of whole access units at their AUDs."""
    out, i = [], 0
    while True:
        j = data.find(AUD, i + 4)
        if j < 0:
            out.append(data[i:])
            return [a for a in out if a]
        cut = j - 1 if data[j - 1] == 0 else j
        out.append(data[i:cut])
        i = cut


class VideoSink:
    """A one-time TCP port the phone connects to for the video. Frames are written from the reader thread with plain
    blocking sends, so nothing waits on the agent's asyncio loop. on_need_key() runs when the phone has missed frames
    and needs a fresh keyframe (the connection came late, or the network fell behind)."""

    def __init__(self, on_need_key):
        self.token = secrets.token_hex(16)
        self.on_need_key = on_need_key
        self.conn = None
        self.missed = False
        self._lock = threading.Lock()
        self._srv = socket.socket(socket.AF_INET, socket.SOCK_STREAM)
        self._srv.bind(("0.0.0.0", 0))
        self._srv.listen(2)
        self.port = self._srv.getsockname()[1]
        threading.Thread(target=self._accept, daemon=True, name="screen-accept").start()

    def _accept(self):
        while True:
            try:
                c, _ = self._srv.accept()
            except OSError:
                return
            try:
                c.settimeout(5)
                got = b""
                while len(got) < 32:
                    part = c.recv(32 - len(got))
                    if not part:
                        break
                    got += part
                if got.decode("ascii", "replace") != self.token:
                    c.close()
                    continue
                c.setsockopt(socket.IPPROTO_TCP, socket.TCP_NODELAY, 1)
                c.setsockopt(socket.SOL_SOCKET, socket.SO_SNDBUF, 4 << 20)
                c.settimeout(1.5)  # a send stuck this long means the network can't keep up
            except OSError:
                c.close()
                continue
            with self._lock:
                old, self.conn = self.conn, c
            if old:
                old.close()
            self.on_need_key()  # whatever was sent before this connection existed is lost

    def send(self, au: bytes, key: bool, at_us: int):
        c = self.conn
        if c is None:
            self.missed = True
            return
        if self.missed and not key:
            return  # the phone can't decode this until the next keyframe
        self.missed = False
        try:
            c.sendall(struct.pack(">IBQ", len(au), 1 if key else 0, at_us) + au)
        except OSError:  # gone, or stuck mid-frame (the network fell behind): drop it, the phone reconnects
            with self._lock:
                if self.conn is c:
                    self.conn = None
            c.close()
            self.missed = True

    def close(self):
        for x in (self.conn, self._srv):
            try:
                if x:
                    x.close()
            except OSError:
                pass


# ---------- the video pipeline in its own process ----------
# Capture, the frame splitter and the TCP sender run in a child process: in the agent's own process, other threads
# (sensors, the process list, the WebSocket loop) hold Python's lock and frames waited up to a second to be read.

def _video_main(conn):
    """Child process: owns ffmpeg and the video socket. Commands arrive on conn; events go back on it."""
    import sys
    lock = threading.Lock()

    def tell(*msg):
        with lock:
            try:
                conn.send(msg)
            except (OSError, EOFError, BrokenPipeError):
                pass

    class _Log:  # print() in this process ends up in the agent's log
        def write(self, s):
            if s.strip():
                tell("log", s.rstrip())

        def flush(self):
            pass

    sys.stdout = sys.stderr = _Log()
    state = {"stream": None, "gen": 0}
    sink = VideoSink(lambda: tell("need_key"))
    tell("ready", sink.port, sink.token)
    try:
        while True:
            cmd = conn.recv()
            if cmd[0] == "start":
                _, gen, mon, enc, fps, mbps = cmd
                if state["stream"]:
                    state["stream"].stop()
                state["gen"] = gen
                first = {"seen": False}

                def on_frame(au, key, at, gen=gen, first=first, enc=enc):
                    if gen != state["gen"]:
                        return
                    if not first["seen"]:
                        first["seen"] = True
                        tell("first", gen, enc)
                    sink.send(au, key, at)

                def on_end(reason, gen=gen, first=first):
                    if reason != "stopped" and gen == state["gen"]:
                        tell("end", gen, reason, first["seen"])

                sink.missed = True  # the phone waits for this stream's first keyframe
                state["stream"] = Stream(find_ffmpeg(), mon, enc, fps, mbps, on_frame, on_end)
            elif cmd[0] == "stop":
                state["gen"] += 1
                if state["stream"]:
                    state["stream"].stop()
                    state["stream"] = None
            elif cmd[0] == "quit":
                break
    except (EOFError, OSError):
        pass  # the agent went away
    finally:
        if state["stream"]:
            state["stream"].stop()
        sink.close()


class VideoProcess:
    """The agent's handle on one child process. on_event(tuple) runs on a reader thread for each event:
    ("ready", port, token), ("first", gen, encoder), ("end", gen, reason, had_frames), ("need_key",), ("log", text),
    and ("gone",) when the child exits."""

    def __init__(self, on_event):
        import multiprocessing as mp
        ctx = mp.get_context("spawn")
        self._conn, child = ctx.Pipe(duplex=True)
        self.proc = ctx.Process(target=_video_main, args=(child,), daemon=True, name="stringdeck-video")
        self.proc.start()
        child.close()
        self._lock = threading.Lock()

        def pump():
            try:
                while True:
                    on_event(self._conn.recv())
            except (EOFError, OSError):
                pass
            on_event(("gone",))

        threading.Thread(target=pump, daemon=True, name="video-events").start()

    def send(self, *cmd):
        with self._lock:
            try:
                self._conn.send(cmd)
            except (OSError, BrokenPipeError):
                pass

    def close(self):
        self.send("quit")
        self.proc.join(2)
        if self.proc.is_alive():
            self.proc.kill()
