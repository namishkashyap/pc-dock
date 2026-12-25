"""OBS Studio, driven over its own remote control (obs-websocket 5, built into OBS since version 28).

The connection is made only while a phone has its Stream page open. The port and password come from OBS's own settings
file on this PC, so nobody has to type them; they never leave the PC.

`state["obs"]` says where things stand:
  "connecting" the first look isn't in yet
  "none"       OBS isn't installed (or was never opened)
  "off"        OBS's WebSocket server is turned off in its settings
  "closed"     the server is on, but OBS isn't running
  "refused"    OBS turned the connection down (its password changed and OBS wasn't restarted, for example)
  "connected"  everything below is live
"""
import asyncio
import base64
import hashlib
import itertools
import json
import os
import subprocess
import time
from pathlib import Path

from websockets.asyncio.client import connect

from . import procs

HOME = Path(os.environ.get("STRINGDECK_OBS_HOME", Path(os.environ.get("APPDATA", Path.home())) / "obs-studio"))
EXES = [Path(os.environ.get(v, "C:/")) / "obs-studio" / "bin" / "64bit" / "obs64.exe" for v in ("ProgramFiles", "ProgramFiles(x86)")]
OVERLAY = "String Deck graphics"  # the browser source the phone's button adds
SHOT = {"imageFormat": "jpg", "imageCompressionQuality": 60}
MAX_SCENES = 24


class ObsError(RuntimeError):
    pass


class NotReady(ObsError):
    """OBS is still starting up: it answers, but can't say anything yet."""


def settings() -> dict:
    """obs-websocket's own settings file: {server_enabled, server_port, server_password, auth_required}."""
    try:
        return json.loads((HOME / "plugin_config" / "obs-websocket" / "config.json").read_text(encoding="utf-8-sig"))
    except (OSError, ValueError):
        return {}


def exe():
    return next((e for e in EXES if e.exists()), None)


def running() -> bool:
    return any((info["name"] or "").lower() == "obs64.exe" for _, info in procs.scan("name"))


def launch() -> str:
    path = exe()
    if not path:
        raise ObsError("OBS isn't installed on this PC")
    if running():
        return "OBS is already open"
    subprocess.Popen([str(path)], cwd=path.parent)  # OBS only starts from its own folder
    return "Opening OBS"


def allow_and_launch() -> str:
    """Turns OBS's WebSocket server on. OBS writes this file when it closes, so it can only be changed while OBS is shut."""
    if running():
        raise ObsError("OBS is open. Turn it on in OBS: Tools > WebSocket Server Settings > Enable WebSocket server")
    cfg = settings()
    if not cfg.get("server_password"):
        import secrets
        cfg.update(auth_required=True, server_password=secrets.token_urlsafe(16))
    cfg.update(server_enabled=True, server_port=cfg.get("server_port") or 4455)
    path = HOME / "plugin_config" / "obs-websocket" / "config.json"
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(json.dumps(cfg, indent=4), encoding="utf-8")
    return launch()


def fader(mul: float) -> int:
    """OBS stores a volume as a plain multiplier; a slider feels right on a cubic curve."""
    return round(max(0.0, min(1.0, mul)) ** (1 / 3) * 100)


def multiplier(level: float) -> float:
    return (max(0.0, min(100.0, level)) / 100) ** 3


class Obs:
    def __init__(self, changed, shot, failed=print):
        # Callbacks: the state changed; a new picture of a scene; something that was asked for didn't happen after all.
        self.changed, self.shot, self.failed = changed, shot, failed
        self._pressed = 0  # counts presses, so a look that began before one doesn't put the old state back
        self._checks = set()
        self.wanted = asyncio.Event()            # set while a phone shows the Stream page
        self.state = {"obs": "connecting"}
        self._ws = None
        self._ids = itertools.count(1)
        self._waiting = {}
        self._dirty = asyncio.Event()
        self._bytes = None  # (when, bytes sent) of the last look, for the bitrate
        self._size = (1920, 1080)

    # ---------- connection ----------

    async def run(self):
        while True:
            await self.wanted.wait()
            cfg = settings()
            if not cfg and not exe():
                self._be("none")
            elif not cfg.get("server_enabled"):
                self._be("off")
            else:
                try:
                    await self._session(cfg)
                    self._be("connecting")  # let go on purpose; the next phone starts with a fresh look
                    continue
                except NotReady:
                    self._be("connecting")
                except ObsError as e:
                    print(f"[obs] {e}")
                    self._be("refused")
                except Exception as e:  # OBS isn't open, or was closed
                    if self.state["obs"] == "connected":
                        print(f"[obs] connection ended: {type(e).__name__}")
                    self._be("closed")
            await asyncio.sleep(2)

    def _be(self, what: str):
        if self.state != {"obs": what}:
            self.state = {"obs": what}
            self.changed()

    async def _session(self, cfg: dict):
        url = f"ws://127.0.0.1:{int(cfg.get('server_port') or 4455)}"
        async with connect(url, max_size=2**24, open_timeout=4, compression=None, proxy=None) as ws:
            hello = json.loads(await asyncio.wait_for(ws.recv(), 5))["d"]
            ident = {"rpcVersion": 1}
            if "authentication" in hello:
                a = hello["authentication"]
                digest = lambda t: base64.b64encode(hashlib.sha256(t.encode()).digest()).decode()
                ident["authentication"] = digest(digest(str(cfg.get("server_password", "")) + a["salt"]) + a["challenge"])
            await ws.send(json.dumps({"op": 1, "d": ident}))
            try:
                answer = json.loads(await asyncio.wait_for(ws.recv(), 5))
            except Exception:
                raise ObsError("OBS refused the connection") from None
            if answer.get("op") != 2:
                raise ObsError("OBS refused the connection")
            self._ws, self._bytes = ws, None
            print("[obs] connected")
            tasks = [asyncio.create_task(t) for t in (self._read(ws), self._follow(), self._pictures(), self._until_unwanted())]
            try:
                done, _ = await asyncio.wait(tasks, return_when=asyncio.FIRST_COMPLETED)
                for t in done:
                    t.result()
            finally:
                self._ws = None
                for t in tasks:
                    t.cancel()
                await asyncio.gather(*tasks, return_exceptions=True)
                for f in self._waiting.values():
                    f.cancel()
                self._waiting.clear()

    async def _until_unwanted(self):
        """The last phone left the Stream page: let go of OBS after a moment."""
        gone = 0
        while gone < 5:
            await asyncio.sleep(1)
            gone = 0 if self.wanted.is_set() else gone + 1

    async def _read(self, ws):
        async for raw in ws:
            m = json.loads(raw)
            if m["op"] == 7:
                f = self._waiting.pop(m["d"]["requestId"], None)
                if f and not f.done():
                    f.set_result(m["d"])
            elif m["op"] == 5:
                self._dirty.set()

    async def ask(self, kind: str, **data) -> dict:
        ws = self._ws
        if ws is None:
            raise ObsError("OBS isn't connected")
        rid = str(next(self._ids))
        f = self._waiting[rid] = asyncio.get_running_loop().create_future()
        try:
            await ws.send(json.dumps({"op": 6, "d": {"requestType": kind, "requestId": rid, "requestData": data}}))
            d = await asyncio.wait_for(f, 6)
        except asyncio.TimeoutError:
            raise ObsError("OBS didn't answer") from None
        finally:
            self._waiting.pop(rid, None)
        if d["requestStatus"].get("code") == 207:
            raise NotReady("OBS is still starting")
        if not d["requestStatus"]["result"]:
            raise ObsError(d["requestStatus"].get("comment") or f"OBS said no ({d['requestStatus'].get('code')})")
        return d.get("responseData") or {}

    async def _try(self, kind: str, **data):
        try:
            return await self.ask(kind, **data)
        except ObsError:
            return None

    # ---------- what OBS is doing ----------

    async def _follow(self):
        """A fresh look after every event (a burst counts as one), and once a second for the clocks and the bitrate."""
        again = False
        while True:
            self._dirty.clear()
            before = self._pressed
            state = await self._look()
            if before != self._pressed:
                await asyncio.sleep(0.15)
                continue
            if state != self.state:
                self.state = state
                self.changed()
            try:
                await asyncio.wait_for(self._dirty.wait(), 0.25 if again else 1)
                again = True  # OBS announces some changes a moment before they can be read: look once more after this one
                await asyncio.sleep(0.08)
            except asyncio.TimeoutError:
                again = False

    async def _look(self) -> dict:
        scenes, inputs, live, rec, cam, replay, video, health = await asyncio.gather(
            self.ask("GetSceneList"), self.ask("GetInputList"), self.ask("GetStreamStatus"), self.ask("GetRecordStatus"),
            self._try("GetVirtualCamStatus"), self._try("GetReplayBufferStatus"), self.ask("GetVideoSettings"), self.ask("GetStats"))
        self._size = (video["baseWidth"], video["baseHeight"])
        now = scenes.get("currentProgramSceneName")
        items, audio = await asyncio.gather(
            self._try("GetSceneItemList", sceneName=now) if now else asyncio.sleep(0),
            asyncio.gather(*(self._sound(i["inputName"]) for i in inputs["inputs"])))
        items = list(reversed((items or {}).get("sceneItems", [])))  # OBS lists the bottom layer first
        frames = live.get("outputTotalFrames") or 0
        return {
            "obs": "connected",
            "scene": now,
            "scenes": [s["sceneName"] for s in reversed(scenes["scenes"])][:MAX_SCENES],
            "live": bool(live["outputActive"]), "reconnecting": bool(live.get("outputReconnecting")),
            "time": int(live.get("outputDuration", 0) / 1000), "kbps": self._rate(live),
            "dropped": round(100 * (live.get("outputSkippedFrames") or 0) / frames, 1) if frames else 0.0,
            "rec": bool(rec["outputActive"]), "recPaused": bool(rec.get("outputPaused")), "recTime": int(rec.get("outputDuration", 0) / 1000),
            "vcam": cam and bool(cam["outputActive"]), "replay": replay and bool(replay["outputActive"]),
            "fps": round(health.get("activeFps") or 0),
            "audio": [a for a in audio if a],
            "sources": [{"id": i["sceneItemId"], "name": i["sourceName"], "on": bool(i["sceneItemEnabled"])}
                        for i in items if i["sourceName"] != OVERLAY],
            "overlay": any(i["sourceName"] == OVERLAY and i["sceneItemEnabled"] for i in items),
        }

    async def _sound(self, name: str):
        volume, mute = await asyncio.gather(self._try("GetInputVolume", inputName=name), self._try("GetInputMute", inputName=name))
        if volume is None or mute is None or name == OVERLAY:  # a source without sound
            return None
        return {"name": name, "level": fader(volume["inputVolumeMul"]), "muted": bool(mute["inputMuted"])}

    def _rate(self, live: dict) -> int:
        sent, now = live.get("outputBytes") or 0, time.monotonic()
        if not live["outputActive"]:
            self._bytes = None
            return 0
        old = self._bytes
        if old and now - old[0] < 0.9:  # an event came in between: keep the last figure
            return self.state.get("kbps", 0)
        self._bytes = (now, sent)
        return round((sent - old[1]) * 8 / 1000 / (now - old[0])) if old and sent >= old[1] else 0

    async def _pictures(self):
        """Small pictures for the phone: the live scene about once a second, the others in turn."""
        turn = 0
        while True:
            now, scenes = self.state.get("scene"), self.state.get("scenes") or []
            others = [s for s in scenes if s != now]
            todo = [(now, 480)] if now else []
            if others:
                turn += 1
                todo.append((others[turn % len(others)], 256))
            for scene, width in todo:
                pic = await self._try("GetSourceScreenshot", sourceName=scene, imageWidth=width,
                                      imageHeight=round(width * self._size[1] / self._size[0]), **SHOT)
                if pic:
                    self.shot(scene, pic["imageData"].split(",", 1)[-1])
            await asyncio.sleep(0.8)

    # ---------- what the phone can press ----------

    def _now(self, **patch):
        """Shows a press on the phone at once; the next look confirms it."""
        self._pressed += 1
        if self.state["obs"] == "connected":
            self.state = {**self.state, **patch}
            self.changed()
        self._dirty.set()

    def _each(self, key: str, field: str, value, **patch):
        return {key: [{**x, **patch} if x[field] == value else x for x in self.state.get(key, [])]}

    def _check(self, kind: str, on: bool, seconds: float, text: str):
        """OBS says yes to starting even when its encoder or the connection then fails: look a little later."""
        async def later():
            await asyncio.sleep(seconds)
            s = await self._try(kind)
            if s is not None and bool(s["outputActive"]) != on:
                self.failed(text)
        t = asyncio.create_task(later())
        self._checks.add(t)
        t.add_done_callback(self._checks.discard)

    async def do(self, what: str, a: dict):
        if what == "scene":
            await self.ask("SetCurrentProgramScene", sceneName=str(a["name"]))
            self._now(scene=str(a["name"]))
            return None
        if what == "live":
            on = bool(a["on"])
            if on == bool((await self.ask("GetStreamStatus"))["outputActive"]):
                return "You're already live" if on else "The stream has already ended"
            await self.ask("StartStream" if on else "StopStream")
            if on:
                self._check("GetStreamStatus", True, 6, "The stream didn't start. OBS shows why on the PC")
            return "Going live" if on else "Stream ended"
        if what == "record":
            on = bool(a["on"])
            await self.ask("StartRecord" if on else "StopRecord")
            if on:
                self._check("GetRecordStatus", True, 2, "OBS couldn't start recording. It shows why on the PC")
            return "Recording" if on else "Recording saved"
        if what == "pause":
            await self.ask("ToggleRecordPause")
            return None
        if what == "vcam":
            await self.ask("ToggleVirtualCam")
            return None
        if what == "clip":
            return await self._clip()
        if what == "mute":
            await self.ask("SetInputMute", inputName=str(a["name"]), inputMuted=bool(a["on"]))
            self._now(**self._each("audio", "name", str(a["name"]), muted=bool(a["on"])))
            return None
        if what == "level":
            await self.ask("SetInputVolume", inputName=str(a["name"]), inputVolumeMul=multiplier(float(a["level"])))
            self._now(**self._each("audio", "name", str(a["name"]), level=round(float(a["level"]))))
            return None
        if what == "source":
            await self.ask("SetSceneItemEnabled", sceneName=self.state["scene"], sceneItemId=int(a["id"]), sceneItemEnabled=bool(a["on"]))
            self._now(**self._each("sources", "id", int(a["id"]), on=bool(a["on"])))
            return None
        raise ValueError(f"Unknown stream action: {what}")

    async def _clip(self) -> str:
        """Saves the last moments with OBS's replay buffer; the first press turns the buffer on."""
        try:
            on = (await self.ask("GetReplayBufferStatus"))["outputActive"]
        except ObsError:
            raise ObsError("Turn on Replay Buffer in OBS first: Settings > Output > Replay Buffer") from None
        if not on:
            await self.ask("StartReplayBuffer")
            return "Clips are on. Press again to save the last moments"
        await self.ask("SaveReplayBuffer")
        return "Clip saved"

    async def add_overlay(self, url: str) -> str:
        """Puts the graphics page on top of the current scene, as one browser source shared by every scene."""
        scene = self.state.get("scene")
        if not scene:
            raise ObsError("OBS isn't connected")
        page = {"url": url, "width": self._size[0], "height": self._size[1], "shutdown": False, "css": ""}
        have = {i["inputName"] for i in (await self.ask("GetInputList"))["inputs"]}
        if OVERLAY not in have:
            item = await self.ask("CreateInput", sceneName=scene, inputName=OVERLAY, inputKind="browser_source", inputSettings=page)
        else:
            await self.ask("SetInputSettings", inputName=OVERLAY, inputSettings=page)
            here = [i for i in (await self.ask("GetSceneItemList", sceneName=scene))["sceneItems"] if i["sourceName"] == OVERLAY]
            item = here[0] if here else await self.ask("CreateSceneItem", sceneName=scene, sourceName=OVERLAY)
        sid = item["sceneItemId"]
        await self.ask("SetSceneItemEnabled", sceneName=scene, sceneItemId=sid, sceneItemEnabled=True)
        top = len((await self.ask("GetSceneItemList", sceneName=scene))["sceneItems"]) - 1
        await self.ask("SetSceneItemIndex", sceneName=scene, sceneItemId=sid, sceneItemIndex=top)
        self._dirty.set()
        return f"Graphics added to {scene}"
