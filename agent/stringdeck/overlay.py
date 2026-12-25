"""The graphics a streamer puts over the picture: a transparent web page (overlay.html) that OBS, or any streaming app
with a browser source, shows on top. The phone decides what is on it.

The page is served on this PC only (127.0.0.1). It listens on /events, a server-sent event stream:
  {"t":"state", ...}  everything that is on screen now       {"t":"fx","name":"confetti"}  one burst
  {"t":"stats", ...}  PC readings, while that panel is on    {"t":"song", ...}             what's playing
"""
import asyncio
import json
import time
from pathlib import Path

PAGE = Path(__file__).with_name("overlay.html")
PANELS = ("name", "message", "song", "stats", "score", "timer")
CARDS = ("soon", "brb", "end")
EFFECTS = ("confetti", "hearts", "fireworks", "gg", "hype", "f")
TEXTS = {"name": ("", 40), "about": ("", 60), "message": ("", 120), "soon": ("Starting soon", 40), "brb": ("Be right back", 40),
         "end": ("Thanks for watching", 40), "left": ("Us", 16), "right": ("Them", 16)}


def clean(raw) -> dict:
    """The saved part: the words, and the minutes on the countdown."""
    raw = raw if isinstance(raw, dict) else {}
    out = {k: (str(raw[k]).strip()[:n] if isinstance(raw.get(k), str) else d) for k, (d, n) in TEXTS.items()}
    try:
        out["minutes"] = max(1, min(180, int(raw.get("minutes", 5))))
    except (TypeError, ValueError):
        out["minutes"] = 5
    return out


class Overlay:
    def __init__(self, cfg: dict, save, changed):
        self.cfg, self.save, self.changed = cfg, save, changed
        self.texts = cfg["stream"] = clean(cfg.get("stream"))
        self.on = set()        # the panels showing
        self.card = None       # one full-screen card at a time
        self.ends = None       # when the countdown reaches zero (Unix time)
        self.score = [0, 0]
        self.colors = {}
        self.port = None
        self.song = {}
        self._pages = set()    # a queue for each open page
        self._server = None

    @property
    def url(self):
        return f"http://127.0.0.1:{self.port}/" if self.port else None

    @property
    def open(self) -> bool:
        """A streaming app has the page open."""
        return bool(self._pages)

    async def start(self, port: int):
        for p in range(port, port + 5):  # another program may have the port
            try:
                self._server = await asyncio.start_server(self._serve, "127.0.0.1", p)
                self.port = p
                return
            except OSError:
                continue
        print("[stream] no free port for the graphics page")

    # ---------- the phone's side ----------

    def public(self) -> dict:
        return {"on": sorted(self.on), "card": self.card, "ends": self.ends, "score": self.score, "texts": self.texts,
                "url": self.url, "pages": len(self._pages), "left": max(0, round(self.ends - time.time())) if self.ends else None}

    def do(self, what: str, a: dict):
        if what == "fx":
            if a.get("name") not in EFFECTS:
                raise ValueError("Unknown effect")
            if not self._pages:
                raise ValueError("Nothing shows the graphics yet. Open OBS, or add their link to your streaming app")
            self._send({"t": "fx", "name": a["name"]})
            return None
        if what == "show":
            name, on = a.get("name"), bool(a.get("on"))
            if name in CARDS:
                self.card = name if on else None
            elif name in PANELS:
                if on and name in ("name", "message") and not self.texts[name]:
                    raise ValueError("Write the text first")
                (self.on.add if on else self.on.discard)(name)
            else:
                raise ValueError("Unknown graphic")
            if on and name in ("soon", "timer"):  # both count down; showing one starts it afresh
                self.ends = time.time() + self.texts["minutes"] * 60
            elif self.card != "soon" and "timer" not in self.on:
                self.ends = None
        elif what == "score":
            side = 1 if a.get("side") == "right" else 0
            self.score = [0, 0] if a.get("reset") else [max(0, min(999, s + (int(a.get("by", 1)) if i == side else 0)))
                                                        for i, s in enumerate(self.score)]
        elif what == "text":
            self.texts = self.cfg["stream"] = clean({**self.texts, **(a.get("texts") or {})})
            self.on -= {n for n in ("name", "message") if not self.texts[n]}
            self.save()
        elif what == "clear":
            self.on, self.card, self.ends = set(), None, None
        else:
            raise ValueError(f"Unknown stream action: {what}")
        self._refresh()
        return None

    def set_colors(self, colors: dict):
        pick = {k: colors.get(k) for k in ("background", "text", "accent", "accent2")}
        if pick != self.colors:
            self.colors = pick
            self._send(self._state())

    def set_song(self, m: dict):
        song = {"title": m.get("title") or "", "artist": m.get("artist") or "", "playing": bool(m.get("active") and m.get("playing"))}
        if song != self.song:
            self.song = song
            self._send({"t": "song", **song})

    def set_stats(self, s: dict):
        if "stats" not in self.on or not self._pages:
            return
        gpu, cpu = s.get("gpu") or {}, s.get("cpu") or {}
        mem = s.get("mem") or {}
        self._send({"t": "stats", "cpu": cpu.get("load"), "cpuTemp": cpu.get("temp"), "gpu": gpu.get("load"), "gpuTemp": gpu.get("temp"),
                    "ram": 100 * mem["used"] / mem["total"] if mem.get("total") else None})

    def _refresh(self):
        self._send(self._state())
        self.changed()

    # ---------- the page's side ----------

    def _state(self) -> dict:
        return {"t": "state", "on": sorted(self.on), "card": self.card, "ends": self.ends, "score": self.score,
                "texts": self.texts, "colors": self.colors}

    def _send(self, m: dict):
        for q in self._pages:
            if q.qsize() < 200:  # a page that stopped reading must not fill the memory
                q.put_nowait(m)

    async def _serve(self, reader, writer):
        try:
            head = (await asyncio.wait_for(reader.readuntil(b"\r\n\r\n"), 5)).decode("latin-1").split("\r\n")
            path = head[0].split(" ")[1].split("?")[0]
            host = next((h.split(":", 1)[1].strip() for h in head[1:] if h.lower().startswith("host:")), "")
            # A website can point its own name at this address; answer only to the PC's own names.
            if not head[0].startswith("GET ") or host.rsplit(":", 1)[0] not in ("127.0.0.1", "localhost"):
                writer.write(b"HTTP/1.1 403 Forbidden\r\nContent-Length: 0\r\nConnection: close\r\n\r\n")
            elif path == "/":
                body = PAGE.read_bytes()
                writer.write(b"HTTP/1.1 200 OK\r\nContent-Type: text/html; charset=utf-8\r\nCache-Control: no-store\r\n"
                             b"Connection: close\r\nContent-Length: %d\r\n\r\n" % len(body) + body)
            elif path == "/events":
                await self._events(reader, writer)
            else:
                writer.write(b"HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\nConnection: close\r\n\r\n")
            await writer.drain()
        except (OSError, asyncio.TimeoutError, asyncio.IncompleteReadError, asyncio.LimitOverrunError, IndexError):
            pass
        finally:
            writer.close()

    async def _events(self, reader, writer):
        writer.write(b"HTTP/1.1 200 OK\r\nContent-Type: text/event-stream\r\nCache-Control: no-store\r\nConnection: keep-alive\r\n\r\nretry: 1500\n\n")
        q = asyncio.Queue()
        q.put_nowait(self._state())
        q.put_nowait({"t": "song", **self.song})
        self._pages.add(q)
        self.changed()
        gone = asyncio.ensure_future(reader.read())  # ends when the page closes
        try:
            while not gone.done():
                get = asyncio.ensure_future(q.get())
                await asyncio.wait({get, gone}, timeout=15, return_when=asyncio.FIRST_COMPLETED)
                if get.done():
                    writer.write(b"data: " + json.dumps(get.result()).encode() + b"\n\n")
                else:
                    get.cancel()
                    writer.write(b": still here\n\n")
                await writer.drain()
        finally:
            gone.cancel()
            self._pages.discard(q)
            self.changed()
