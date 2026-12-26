"""WebSocket server the phone and the Windows app connect to, plus a UDP responder so phones can find the PC.

Protocol (JSON text frames):
  client -> {"type":"hello","code":"123456","app":"stringdeck-android/0.2","role":"dock"|"admin"}
            (code is the 6-digit pairing code, or the key a phone got by asking to pair, below)
  agent  -> {"type":"welcome", ...PC info...}   or {"type":"denied","reason":...}
Pair by asking (no code typed): client -> {"type":"pair_request","name":"Pixel 7a"}
  agent  -> {"type":"pair_wait","match":"4821"} while this PC asks its person (the same 4 digits show on both screens),
  then {"type":"paired","key":...} or {"type":"denied","reason":...}. The phone then says hello with code = key.
  agent  -> {"type":"dock","config":{...}}      on connect and whenever the look/layout changes
  agent  -> {"type":"stats",...} every refreshMs, {"type":"procs",...} every 3 s
  client -> {"type":"cmd","id":7,"action":"lock","args":{}}
  agent  -> {"type":"result","id":7,"ok":true,"message":"Locked"}
Launcher: agent -> {"type":"launcher","items":[{"name","kind":"app|run|link|key","icon":key|null,"action"}]}
  Also in launcher: "pages":[{"id","name"}], and per item "page", "glyph", "color", and for your own keys "own" (keys.py) and "on".
  client -> set_key{index?, page, item}, set_look{index,name,icon,color}, key_page{index,page}, try_steps{steps}, page_add{name},
  page_rename{id,name}, page_remove{id}, record_keys -> {"type":"recorded","keys"} (one shortcut from the PC's keyboard), record_stop,
  layout_list -> {"type":"layouts"}, layout_save{name}, layout_load{file}
  client -> launch{index, hold?}, get_icon{key} -> {"type":"icon","key","png":base64}, get_installed -> {"type":"installed"},
  get_wallpaper -> {"type":"wallpaper","data":base64 JPEG|null} (the desktop picture, for the ambient page),
            add_app{id,name} | add_key{action}, remove_app{index}, move_app{index,to}, set_tiles{tiles, cols?, rows?}
Clipboard: agent -> {"type":"clip","text","at","from":"pc"|"phone"} and {"type":"clip_history","items":[...]};
  client -> set_clipboard{text, paste?}
Files: client -> file_begin{name,size} -> {"type":"file_ready","id"}, file_chunk{id,data(base64)}, file_end{id}
Now Playing: agent -> {"type":"media",...} and {"type":"media_art",...}; client -> media_toggle, media_next, media_prev,
  media_seek{pos}, media_skip{by}, media_select{id} (see media.py)
Stream: client -> stream_watch{on} while its Stream page shows; then agent -> {"type":"stream","obs":...,"graphics":{...}} on
  every change and {"type":"stream_shot","scene","jpg":base64}; client -> stream_obs{do,...} (see obs.py), stream_gfx{do,...}
  (see overlay.py), stream_overlay (adds the graphics to the scene), stream_open{allow?} (opens OBS)
Assistant: client -> assistant{text, rid}; agent -> {"type":"assistant","rid","heard","say","steps","undo"} (assistant.py).
  key_<name> presses one of the launcher's shortcut keys (key_screenshot, key_snip...).
Calls: stats carry "meeting" {id, app, can, mic, cam, hand, mic_apps, cam_apps} (the call on this PC, in any app or browser
  tab, and its state); client -> meeting{do: mic|cam|share|hand|leave|deafen} presses that call's own button (meeting.py).
Remote screen: a second connection with role "screen" (see screen.py for its messages).
Admin (the Windows app, from this PC only) can also: set_dock, apply_preset, reset_dock, get_apps, set_apps, new_pair_code, quit_agent,
and receives {"type":"clients","items":[...]} when phones come and go.
"""
import asyncio
import base64
import json
import os
import re
import secrets
import socket
import subprocess
import time
import traceback
from pathlib import Path

from websockets.asyncio.server import broadcast, serve
from websockets.exceptions import ConnectionClosed

from . import config as config_store
from . import apps as launcher
from . import keys as own_keys
from . import brightness, clipboard, controls, dockconfig, media, meeting, obs, overlay, pcinfo, screen, wallpaper
from .assistant import Assistant
from .sensors import SensorThread, Stats

VERSION = "0.7.1-beta.1"
ADMIN_ACTIONS = {"set_dock", "apply_preset", "reset_dock", "get_apps", "set_apps", "new_pair_code", "get_presets", "quit_agent"}
REFRESHES_STATE = {"volume", "toggle_mute", "mute", "vol_up", "vol_down", "brightness"}
INBOX = Path(os.environ.get("STRINGDECK_INBOX", Path.home() / "Downloads" / "String Deck"))
LAYOUTS = INBOX / "Layouts"
MAX_FILE = 2 * 2**30


# Commands that can run for seconds: a key's steps (with waits), and waiting for a shortcut on the PC's keyboard.
TAKES_A_WHILE = {"launch", "try_steps", "record_keys"}


class Client:
    def __init__(self, ws, ip, app, role):
        self.ws, self.ip, self.app, self.role = ws, ip, app, role
        self.since = time.time()
        self.stream = False  # its Stream page is showing
        self.tiles = None  # the Home tiles this phone's app can draw; None = an app that doesn't say


class Agent:
    def __init__(self, cfg: dict):
        self.cfg = cfg
        self.cfg["dock"] = dockconfig.validate(cfg.get("dock"))
        self.sensors = SensorThread(cfg.get("gpu_polling", True))
        self.stats = Stats(self.sensors)
        self.audio = controls.Audio(self.sensors.wanted)
        self.brightness = brightness.Brightness(self.sensors.wanted)
        self.meetings = meeting.Meetings()
        self.clients: dict = {}  # ws -> Client
        self._stats_due = False
        self._failed = {}
        self._asking = False   # a pairing question is on screen
        self._declined = {}    # ip -> time of the last "No", so one phone can't keep asking
        self._dock_eff = dockconfig.effective(self.cfg["dock"])
        if not self.cfg.get("launcher_seeded"):
            self.cfg["apps"] = launcher.seed(self.cfg.get("apps") or [])
            self.cfg["launcher_seeded"] = True
        self.cfg["key_pages"] = own_keys.pages(self.cfg.get("key_pages"))
        self.cfg["apps"] = own_keys.settle([c for c in (launcher.clean(a) for a in self.cfg["apps"]) if c], self.cfg["key_pages"])
        self.key_on = set()         # ids of the on/off keys that are on
        self._key_runs = {}         # id of a key whose steps are running -> (task, how long its waits are)
        self._recording = None      # the client whose key editor waits for a shortcut
        self._tasks = set()
        self.recorder = own_keys.Recorder()
        self.details = {}
        self.clips = []        # last 20 clipboard entries, newest last
        self._clip_seq = clipboard.sequence()
        self._uploads = {}     # id -> {"path", "file", "size", "got", "client"}
        self.last_file = None
        self.screen_encoder = None  # the first encoder that worked on this PC
        self.viewers = {}           # ws -> ip, phones watching the screen
        self.media = None           # media.MediaWatcher, started in main()
        self.last_stats = None      # the latest stats and process list, for the assistant's answers
        self.last_procs = None
        self.assistant = Assistant(self)
        self.obs = None             # obs.Obs, started in main()
        self._adding = asyncio.Lock()
        self.overlay = overlay.Overlay(self.cfg, lambda: config_store.save(self.cfg), self._stream_soon)
        self._stream_due = False

    def start_media(self, loop):
        def send(m):
            loop.call_soon_threadsafe(self._send_all, json.dumps(m), "dock")
            if m["type"] == "media":
                loop.call_soon_threadsafe(self.overlay.set_song, m)
        self.media = media.MediaWatcher(send, send)
        self.media.start()

    # ---------- streaming ----------

    async def start_stream(self):
        self.overlay.set_colors(self._dock_eff["theme"]["colors"])
        await self.overlay.start(int(self.cfg.get("overlay_port", 8767)))
        self.obs = obs.Obs(self._stream_soon, lambda scene, jpg: self._to_streamers(
            json.dumps({"type": "stream_shot", "scene": scene, "jpg": jpg})),
            lambda text: self._to_streamers(json.dumps({"type": "result", "id": -1, "action": "stream", "ok": False, "message": text})))
        await self.obs.run()

    def stream_msg(self) -> str:
        return json.dumps({"type": "stream", **(self.obs.state if self.obs else {"obs": "closed"}), "graphics": self.overlay.public()})

    def _to_streamers(self, text: str):
        targets = [c.ws for c in self.clients.values() if c.stream]
        if targets:
            broadcast(targets, text)

    def _stream_soon(self):
        """The new state on the phones showing the Stream page, once for a burst of changes."""
        if not self._stream_due:
            self._stream_due = True

            def send():
                self._stream_due = False
                self._to_streamers(self.stream_msg())
            asyncio.get_running_loop().call_later(0.03, send)

    def _watchers_changed(self):
        if self.obs:
            (self.obs.wanted.set if any(c.stream for c in self.clients.values()) else self.obs.wanted.clear)()

    # ---------- info ----------

    def welcome(self, role: str) -> dict:
        gpu = self.sensors.gpu or {}
        msg = {
            "type": "welcome",
            "version": VERSION,
            "name": self.cfg["name"],
            "os": self.details.get("os", "Windows"),
            "model": self.details.get("model"),
            "ram": self.details.get("ram"),
            "ip": self.details.get("ip"),
            "mac": self.details.get("mac"),
            "cpu": self.stats.cpu_name,
            "cores": self.stats.cores,
            "gpu": gpu.get("name"),
            "apps": [a["name"] for a in self.cfg["apps"]],
        }
        if role == "admin":
            msg.update(port=self.cfg["port"], addresses=local_ips(), pair_code=self.cfg["pair_code"])
        return msg

    def launcher_msg(self) -> str:
        items = []
        for a in self.cfg["apps"]:
            run = a.get("run", "")
            kind = "own" if a.get("steps") else "key" if a.get("action") else "app" if a.get("app") else "link" if "://" in run or run.endswith(":") else "run"
            it = {"name": a["name"], "kind": kind, "icon": launcher.icon_key(a), "action": a.get("action"),
                  "page": a.get("page", "main"), "glyph": a.get("icon"), "color": a.get("color")}
            if kind == "own":
                on = a["id"] in self.key_on
                it.update(on=on, own=a)
                if on and a.get("off", {}).get("name"):
                    it["name"] = a["off"]["name"]
            items.append(it)
        return json.dumps({"type": "launcher", "items": items, "pages": self.cfg["key_pages"]})

    def _launcher_changed(self):
        config_store.save(self.cfg)
        self._send_all(self.launcher_msg())
        self._send_all(json.dumps({"type": "apps", "items": [a["name"] for a in self.cfg["apps"]]}))

    def _clip(self, text: str, source: str):
        entry = {"type": "clip", "text": text, "at": int(time.time()), "from": source}
        self.clips = [c for c in self.clips if c["text"] != text][-19:] + [entry]
        if self.cfg["dock"]["behavior"]["clipToPhone"] or source == "phone":
            self._send_all(json.dumps(entry), role="dock")

    def clip_history_msg(self) -> str:
        items = self.clips if self.cfg["dock"]["behavior"]["clipToPhone"] else [c for c in self.clips if c["from"] == "phone"]
        return json.dumps({"type": "clip_history", "items": items})

    def dock_msg(self, client: Client) -> str:
        cfg = self._dock_eff if client.role == "admin" else dockconfig.for_phone(self._dock_eff, client.tiles)
        return json.dumps({"type": "dock", "config": cfg})

    def _send_dock(self):
        for c in list(self.clients.values()):
            broadcast([c.ws], self.dock_msg(c))

    def clients_msg(self) -> str:
        items = [{"ip": c.ip, "app": c.app, "since": int(c.since)} for c in self.clients.values() if c.role != "admin"]
        return json.dumps({"type": "clients", "items": items})

    def _send_all(self, text: str, role: str = None):
        targets = [c.ws for c in self.clients.values() if role is None or c.role == role]
        if targets:
            broadcast(targets, text)

    def _dock_changed(self):
        config_store.save(self.cfg)
        self._dock_eff = dockconfig.effective(self.cfg["dock"])
        self.overlay.set_colors(self._dock_eff["theme"]["colors"])
        self._send_dock()

    def _stats_text(self) -> str:
        self.last_stats = self.stats.snapshot(self.audio.state(), self.brightness.level)
        self.last_stats["meeting"] = self.meetings.state()
        self.overlay.set_stats(self.last_stats)
        return json.dumps(self.last_stats)

    def _stats_soon(self):
        """The new state on every phone, once for a burst of slider steps instead of once for each."""
        if not self._stats_due:
            self._stats_due = True

            def send():
                self._stats_due = False
                self._send_all(self._stats_text())
            asyncio.get_running_loop().call_later(0.1, send)

    async def _graphics_ready(self):
        """Something is about to show: put the graphics into the OBS scene if they aren't there, and let the page open."""
        added = None
        async with self._adding:  # quick taps wait for the first one
            if self.obs and self.obs.state["obs"] == "connected" and not self.obs.state.get("overlay") and self.overlay.url:
                added = await self.obs.add_overlay(self.overlay.url)
                self.obs.state = {**self.obs.state, "overlay": True}
                self._stream_soon()
            for _ in range(50 if self.obs and self.obs.state.get("overlay") else 0):
                if self.overlay.open:
                    if added:
                        await asyncio.sleep(0.5)  # OBS draws a new page a moment after it opened
                    break
                await asyncio.sleep(0.1)
        return added

    # ---------- your own keys ----------

    def _room_on(self, page) -> dict:
        """{"page": id} for a key that goes there ({} for the first page), after checking there is room."""
        page = page if any(p["id"] == page for p in self.cfg["key_pages"]) else "main"
        if len(self.cfg["apps"]) >= own_keys.MAX_KEYS or \
                sum(a.get("page", "main") == page for a in self.cfg["apps"]) >= own_keys.MAX_PER_PAGE:
            raise ValueError("This page is full. Add another page")
        return {} if page == "main" else {"page": page}

    def _own_index(self, args: dict) -> int:
        """Which key is being changed: by its id, since another phone may have moved the keys meanwhile."""
        kid = (args.get("item") or {}).get("id")
        i = next((i for i, a in enumerate(self.cfg["apps"]) if a.get("steps") and a["id"] == kid), None)
        if i is None:
            raise ValueError("That key is gone")
        return i

    async def _run_steps(self, client: Client, kid: str, steps: list):
        """Do the steps. A second tap stops a key that waits for long; on a quick one it is ignored."""
        if kid in self._key_runs:
            task, waits = self._key_runs[kid]
            if waits >= 2000:
                task.cancel()
            return False
        task = asyncio.ensure_future(own_keys.run(steps, lambda action, args: self.run_cmd(client, action, args)))
        self._key_runs[kid] = task, sum(s.get("ms", 0) for s in steps)
        try:
            await asyncio.wait([task])
            if task.cancelled():
                raise ValueError("Stopped")
            task.result()
            return True
        finally:
            del self._key_runs[kid]

    async def _press(self, client: Client, item: dict, hold: bool):
        kid = item["id"]
        if hold and item.get("hold"):
            await self._run_steps(client, kid, item["hold"]["steps"])
        elif item.get("off"):
            on = kid in self.key_on
            if not await self._run_steps(client, kid, item["off"]["steps"] if on else item["steps"]):
                return None
            (self.key_on.discard if on else self.key_on.add)(kid)
            self._send_all(self.launcher_msg())
        else:
            await self._run_steps(client, kid, item["steps"])
        return None

    # ---------- commands ----------

    async def run_cmd(self, client: Client, action: str, args: dict):
        loop = asyncio.get_running_loop()
        blocking = lambda fn, *a: loop.run_in_executor(None, fn, *a)

        if action in ADMIN_ACTIONS and client.role != "admin":
            raise PermissionError("Only the String Deck app on this PC can change that")

        if action in controls.VK:
            controls.press(controls.VK[action])
            if action in REFRESHES_STATE:
                await asyncio.sleep(0.05)  # Windows needs a moment to act on the key
                self.audio.look()
                await asyncio.sleep(0.1)
            return {"mute": "Mute toggled", "play_pause": "Play / pause", "next": "Next track",
                    "prev": "Previous track", "vol_up": "Volume up", "vol_down": "Volume down"}[action]
        if action == "volume":
            self.audio.set_volume(float(args["level"]))
            return f"Volume {int(args['level'])}%"
        if action == "toggle_mute":
            self.audio.toggle_mute()
            return "Muted" if (self.audio.state() or {}).get("muted") else "Unmuted"
        if action == "quit_agent":  # the Windows app is closing and you asked for the agent to stop with it
            def stop():
                config_store.withdraw()
                os._exit(0)
            asyncio.get_running_loop().call_later(0.3, stop)
            return "Stopping the agent"
        if action == "meeting":
            said = await blocking(self.meetings.press, str(args.get("do", "")))
            self._send_all(self._stats_text())  # the call's new state on every phone now, not at the next tick
            return said
        if action == "brightness":
            self.brightness.set(int(args["level"]))
            return f"Brightness {self.brightness.level}%"
        if action == "screen_off":
            return controls.screen_off()
        if action == "lock":
            return controls.lock()
        if action == "sleep":
            return controls.sleep()
        if action in ("shutdown", "restart"):
            return controls.shutdown(action == "restart")
        if action == "cancel_shutdown":
            return controls.cancel_shutdown()
        if action == "launch":
            item = self.cfg["apps"][int(args["index"])]
            if item.get("steps"):
                return await self._press(client, item, bool(args.get("hold")))
            return await blocking(launcher.launch, item)
        if action == "get_icon":
            key = str(args.get("key", ""))
            if key not in {launcher.icon_key(a) for a in self.cfg["apps"]} and not key.startswith("app:"):
                raise ValueError("Unknown icon")
            png = await blocking(launcher.icon_png, key)
            return {"type": "icon", "key": key, "png": base64.b64encode(png).decode() if png else None}
        if action == "get_wallpaper":
            data = await blocking(wallpaper.jpeg)
            return {"type": "wallpaper", "data": base64.b64encode(data).decode() if data else None}
        if action == "get_installed":
            items = await blocking(launcher.installed, bool(args.get("refresh")))
            return {"type": "installed", "items": items}
        if action == "add_app":
            page = self._room_on(args.get("page"))
            hit = next((a for a in await blocking(launcher.installed) if a["id"] == args.get("id")), None)
            if not hit:
                raise ValueError("That app isn't installed on the PC")
            name = launcher.short_name(str(args.get("name") or hit["name"]))
            self.cfg["apps"].append({"name": name, "app": hit["id"], **page})
            self._launcher_changed()
            return f"Added {name}"
        if action == "add_key":
            if args.get("action") not in launcher.KEYS:
                raise ValueError("Unknown key")
            self.cfg["apps"].append(launcher.clean({"action": args["action"], **self._room_on(args.get("page"))}))
            self._launcher_changed()
            return f"Added {launcher.KEYS[args['action']][0]}"
        if action == "remove_app":
            gone = self.cfg["apps"].pop(int(args["index"]))
            self._launcher_changed()
            return f"Removed {gone['name']}"
        if action == "move_app":
            i, to = int(args["index"]), int(args["to"])
            to = max(0, min(len(self.cfg["apps"]) - 1, to))
            self.cfg["apps"].insert(to, self.cfg["apps"].pop(i))
            self._launcher_changed()
            return None
        if action == "set_key":  # a key of your own, new (no index) or changed
            item = own_keys.clean({**(args.get("item") or {}), "page": args.get("page")})
            if not item:
                raise ValueError("A key needs a name and at least one step")
            if args.get("index") is None:
                self._room_on(args.get("page"))
                item["id"] = secrets.token_hex(4)
                self.cfg["apps"].append(item)
            else:
                i = self._own_index(args)
                item["id"] = self.cfg["apps"][i]["id"]
                self.cfg["apps"][i] = item
                self.key_on.discard(item["id"])
            own_keys.settle(self.cfg["apps"], self.cfg["key_pages"])
            self._launcher_changed()
            return f"Saved {item['name']}"
        if action == "set_look":  # the name, icon and colour of any key
            i = int(args["index"])
            old = self.cfg["apps"][i]
            new = launcher.clean({**old, "name": args.get("name") or old["name"], "icon": args.get("icon"), "color": args.get("color")})
            self.cfg["apps"][i] = new or old
            self._launcher_changed()
            return None
        if action == "try_steps":  # the editor's Test button
            steps = own_keys._steps(args.get("steps"))
            if not steps:
                raise ValueError("Nothing to try yet")
            await self._run_steps(client, "try", steps)
            return None
        if action == "record_keys":
            self._recording = client
            try:
                return {"type": "recorded", "keys": await blocking(self.recorder.record)}
            finally:
                self._recording = None
        if action == "record_stop":
            self.recorder.stop()
            return None
        if action == "key_page":  # move a key to another page
            i = int(args["index"])
            page = self._room_on(args.get("page"))
            item = self.cfg["apps"].pop(i)
            item.pop("page", None)
            self.cfg["apps"].append({**item, **page})
            self._launcher_changed()
            return None
        if action == "page_add":
            ps = self.cfg["key_pages"]
            if len(ps) >= own_keys.MAX_PAGES:
                raise ValueError(f"{own_keys.MAX_PAGES} pages is the most")
            ps.append({"id": secrets.token_hex(4), "name": str(args.get("name") or "").strip()[:24] or f"Page {len(ps) + 1}"})
            self._launcher_changed()
            return None
        if action == "page_rename":
            name = str(args.get("name") or "").strip()[:24]
            for p in self.cfg["key_pages"]:
                if p["id"] == args.get("id") and name:
                    p["name"] = name
            self._launcher_changed()
            return None
        if action == "page_remove":  # only an empty page goes: its keys are moved or removed first
            pid = args.get("id")
            if pid == "main":
                raise ValueError("The first page stays")
            if any(a.get("page") == pid for a in self.cfg["apps"]):
                raise ValueError("Move or remove this page's keys first")
            self.cfg["key_pages"] = [p for p in self.cfg["key_pages"] if p["id"] != pid]
            self._launcher_changed()
            return None
        if action == "layout_list":
            return {"type": "layouts", "items": await blocking(own_keys.layouts, [LAYOUTS, INBOX])}
        if action == "layout_save":
            name = str(args.get("name") or "").strip() or time.strftime("Keys %Y-%m-%d")
            path = await blocking(own_keys.save_layout, LAYOUTS, name, self.cfg["apps"], self.cfg["key_pages"])
            return f"Saved {path.name} in Downloads\\String Deck\\Layouts"
        if action == "layout_load":
            name = os.path.basename(str(args.get("file", "")))
            path = next((d / name for d in (LAYOUTS, INBOX) if name.endswith(own_keys.EXT) and (d / name).is_file()), None)
            if not path:
                raise ValueError("That layout isn't on the PC any more")
            ps, items = await blocking(own_keys.read_layout, path)
            if not items:
                raise ValueError("There are no keys in that layout")
            await blocking(own_keys.save_layout, LAYOUTS, time.strftime("Before change %Y-%m-%d %H.%M"), self.cfg["apps"], self.cfg["key_pages"])
            self.cfg["key_pages"], self.cfg["apps"] = ps, items
            self.key_on.clear()
            self._launcher_changed()
            return "Your keys are changed. The ones you had are saved in Layouts too"
        if action == "set_tiles":  # the phone rearranged its home screen
            if dockconfig.for_phone(self._dock_eff, client.tiles) is not self._dock_eff:
                raise ValueError("Update String Deck on this phone to rearrange Home")
            lay = self.cfg["dock"]["layout"]
            if "cols" in args and "rows" in args:  # a ready-made layout brings its own grid
                lay["gridCols"], lay["gridRows"] = max(4, min(6, int(args["cols"]))), max(2, min(4, int(args["rows"])))
            lay["tiles"] = dockconfig.tiles_from(args.get("tiles"), lay["gridCols"], lay["gridRows"], lay["tiles"])
            self._dock_changed()
            return None
        if action == "set_clipboard":
            text = str(args.get("text", ""))[:clipboard.MAX_TEXT]
            if not text:
                raise ValueError("Nothing to send")
            await blocking(clipboard.write_text, text)
            self._clip_seq = clipboard.sequence()
            self._clip(text, "phone")
            if args.get("paste"):
                await asyncio.sleep(0.15)
                launcher.send_keys(launcher.KEYS["paste"][1])
                return "Pasted on the PC"
            return "Copied to the PC"
        if action == "get_clips":
            return json.loads(self.clip_history_msg())
        if action == "file_begin":
            return self._file_begin(client, str(args.get("name", "file")), int(args.get("size", 0)))
        if action == "file_chunk":
            up = self._uploads.get(str(args.get("id")))
            if not up or up["client"] is not client:
                raise ValueError("Unknown transfer")
            data = base64.b64decode(args.get("data", ""))
            up["got"] += len(data)
            if up["got"] > up["size"]:
                self._file_abort(str(args.get("id")))
                raise ValueError("More data than announced")
            await blocking(up["file"].write, data)
            return None
        if action == "file_end":
            return self._file_end(str(args.get("id")))
        if action == "file_cancel":
            self._file_abort(str(args.get("id")))
            return None
        if action == "show_last_file":
            if not self.last_file or not self.last_file.exists():
                raise ValueError("Nothing received yet")
            subprocess.Popen(["explorer.exe", "/select,", str(self.last_file)])
            return "Shown on the PC"
        if action == "end_process":
            return controls.end_process(int(args["pid"]))
        if action.startswith("media_"):
            if not self.media:
                raise RuntimeError("Now Playing isn't running")
            return await blocking(self.media.command, action, args)
        if action == "stream_watch":
            client.stream = bool(args.get("on"))
            self._watchers_changed()
            self._stream_soon()
            return None
        if action == "stream_obs":
            return await self.obs.do(str(args.get("do", "")), args)
        if action == "stream_gfx":
            shows = args.get("do") == "fx" or (args.get("do") == "show" and args.get("on"))
            added = await self._graphics_ready() if shows else None
            return self.overlay.do(str(args.get("do", "")), args) or added
        if action == "stream_overlay":
            if not self.overlay.url:
                raise RuntimeError("The graphics page couldn't start on this PC")
            return await self.obs.add_overlay(self.overlay.url)
        if action == "stream_open":
            return await blocking(obs.allow_and_launch if args.get("allow") else obs.launch)
        if action == "assistant":
            return await self.assistant.respond(client, str(args.get("text", "")), args.get("rid"))
        if action.startswith("key_") and action[4:] in launcher.KEYS:
            launcher.send_keys(launcher.KEYS[action[4:]][1])
            return {"screenshot": "Screenshot saved to Pictures"}.get(action[4:], launcher.KEYS[action[4:]][0])
        if action == "ping":
            return None
        if action == "open_url":
            url = str(args.get("url", "")).strip()
            if not re.match(r"^https?://\S+$", url) or len(url) > 2000:
                raise ValueError("Only web links can be opened")
            os.startfile(url)
            return "Opened on the PC"
        if action == "get_dock":
            return {"type": "dock", "config": self._dock_eff}

        # ---- admin ----
        if action == "set_dock":
            self.cfg["dock"] = dockconfig.merge(self.cfg["dock"], args.get("patch") or {})
            self._dock_changed()
            return None
        if action == "apply_preset":
            name = args.get("name")
            if name not in dockconfig.PRESETS:
                raise ValueError("Unknown preset")
            self.cfg["dock"]["theme"]["preset"] = name
            self.cfg["dock"]["theme"]["colors"] = dict(dockconfig.PRESETS[name])
            self.cfg["dock"]["theme"]["accentFromWindows"] = name == "Fluent"
            self.cfg["dock"]["theme"].update(dockconfig.PRESET_LOOK.get(name, {}))
            self.cfg["dock"] = dockconfig.validate(self.cfg["dock"])
            self._dock_changed()
            return f"{name} applied"
        if action == "reset_dock":
            self.cfg["dock"] = dockconfig.validate({})
            self._dock_changed()
            return "Reset to default"
        if action == "get_presets":
            return {"type": "presets", "items": dockconfig.PRESETS}
        if action == "get_apps":
            return {"type": "apps_full", "items": self.cfg["apps"]}
        if action == "set_apps":
            items = [c for c in (launcher.clean(a) for a in (args.get("apps") or [])[:own_keys.MAX_KEYS]) if c]
            self.cfg["apps"] = own_keys.settle(items, self.cfg["key_pages"])
            self._launcher_changed()
            return "Apps saved"
        if action == "get_keys":
            return {"type": "keys", "items": [{"action": k, "name": v[0]} for k, v in launcher.KEYS.items()]}
        if action == "new_pair_code":
            # A new code locks out every phone until it pairs again, including those that paired by asking.
            self.cfg["pair_code"] = f"{secrets.randbelow(10**6):06d}"
            self.cfg["phones"] = []
            config_store.announce(self.cfg, VERSION)
            config_store.save(self.cfg)
            return {"type": "pair_code", "code": self.cfg["pair_code"]}
        raise ValueError(f"Unknown action: {action}")

    # ---------- files from the phone ----------

    def _file_begin(self, client, name: str, size: int) -> dict:
        if size <= 0 or size > MAX_FILE:
            raise ValueError("Files up to 2 GB can be sent")
        name = re.sub(r'[<>:"/\\|?*\x00-\x1f]', "_", os.path.basename(name)).strip(" .") or "file"
        INBOX.mkdir(parents=True, exist_ok=True)
        path = INBOX / name
        stem, ext, n = path.stem, path.suffix, 1
        while path.exists():
            n += 1
            path = INBOX / f"{stem} ({n}){ext}"
        tid = secrets.token_hex(6)
        self._uploads[tid] = {"path": path, "file": open(path.with_suffix(path.suffix + ".part"), "wb"),
                              "size": size, "got": 0, "client": client}
        return {"type": "file_ready", "id": tid, "name": path.name}

    def _file_end(self, tid: str) -> str:
        up = self._uploads.pop(tid, None)
        if not up:
            raise ValueError("Unknown transfer")
        up["file"].close()
        part = up["path"].with_suffix(up["path"].suffix + ".part")
        if up["got"] != up["size"]:
            part.unlink(missing_ok=True)
            raise ValueError("The file arrived incomplete")
        part.rename(up["path"])
        self.last_file = up["path"]
        return f"Saved {up['path'].name} in Downloads\\String Deck"

    def _file_abort(self, tid: str):
        up = self._uploads.pop(tid, None)
        if up:
            up["file"].close()
            up["path"].with_suffix(up["path"].suffix + ".part").unlink(missing_ok=True)

    # ---------- connection ----------

    def _code_ok(self, code: str) -> bool:
        given = code.encode()
        if given and secrets.compare_digest(given, str(self.cfg["pair_code"]).encode()):
            return True
        return len(given) == 32 and any(secrets.compare_digest(given, p.get("key", "").encode()) for p in self.cfg.get("phones", []))

    async def pair_request(self, ws, ip: str, hello: dict):
        """A phone on the network asks to pair: this PC asks its person, and a "Yes" gives the phone its own key."""
        name = re.sub(r"[\x00-\x1f]", "", str(hello.get("name") or "A phone"))[:40].strip() or "A phone"

        async def refuse(reason):
            try:
                await ws.send(json.dumps({"type": "denied", "reason": reason}))
            except ConnectionClosed:
                pass

        if not self.cfg.get("pair_requests", True):
            return await refuse("This PC doesn't take pairing requests. Enter its pairing code instead.")
        if self._asking:
            return await refuse("This PC is already answering another phone. Try again in a moment.")
        if time.time() - self._declined.get(ip, 0) < 30:
            return await refuse("The PC said no. Wait a little before asking again.")
        match = f"{secrets.randbelow(10**4):04d}"
        self._asking = True
        try:
            await ws.send(json.dumps({"type": "pair_wait", "match": match, "name": self.cfg["name"]}))
            print(f"[dock] {ip} ({name}) asks to pair, match {match}")
            loop = asyncio.get_running_loop()
            ask = loop.run_in_executor(None, ask_to_pair, name, ip, match)
            gone = asyncio.ensure_future(ws.wait_closed())
            await asyncio.wait({ask, gone}, return_when=asyncio.FIRST_COMPLETED)
            if not ask.done():  # the phone gave up: the question closes by itself when it times out
                gone.cancel()
                return
            gone.cancel()
            answer = ask.result()
        except ConnectionClosed:
            return
        finally:
            self._asking = False
        if answer is None:
            return await refuse("The PC couldn't show the question. Enter its pairing code instead.")
        if answer is not True:
            if answer is False:
                self._declined[ip] = time.time()
            return await refuse("The PC said no." if answer is False else "No one answered on the PC in time.")
        key = secrets.token_hex(16)
        phones = [p for p in self.cfg.get("phones", []) if p.get("name") != name][-19:]
        self.cfg["phones"] = phones + [{"name": name, "key": key, "since": int(time.time())}]
        config_store.save(self.cfg)
        print(f"[dock] paired {name} ({ip})")
        try:
            await ws.send(json.dumps({"type": "paired", "key": key}))
        except ConnectionClosed:
            pass

    async def handler(self, ws):
        ip = ws.remote_address[0] if ws.remote_address else "?"
        try:
            hello = json.loads(await asyncio.wait_for(ws.recv(), 10))
        except (asyncio.TimeoutError, ConnectionClosed, ValueError):
            return
        if hello.get("type") == "pair_request":
            await self.pair_request(ws, ip, hello)
            return
        if hello.get("type") != "hello" or not self._code_ok(str(hello.get("code", ""))):
            self._failed[ip] = self._failed.get(ip, 0) + 1
            print(f"[dock] refused {ip}: wrong pairing code")
            await asyncio.sleep(min(2 ** self._failed[ip], 30))  # slow down guessing
            try:
                await ws.send(json.dumps({"type": "denied", "reason": "Wrong pairing code"}))
            except ConnectionClosed:
                pass
            return
        self._failed.pop(ip, None)
        if hello.get("role") == "screen":
            await self.screen_session(ws, ip)
            return
        # Admin (settings) access only from this PC itself.
        role = "admin" if hello.get("role") == "admin" and ip in ("127.0.0.1", "::1") else "dock"
        client = Client(ws, ip, str(hello.get("app", "?"))[:40], role)
        if isinstance(hello.get("tiles"), list):
            client.tiles = [str(t) for t in hello["tiles"][:60]]
        print(f"[dock] {role} connected from {ip} ({client.app})")
        await ws.send(json.dumps(self.welcome(role)))
        await ws.send(self.dock_msg(client))
        await ws.send(self.launcher_msg())
        if role == "dock":
            await ws.send(self.clip_history_msg())
            if self.media:
                if self.media.art:
                    await ws.send(json.dumps(self.media.art))
                await ws.send(json.dumps(self.media.state))
        await ws.send(self._stats_text())
        self.clients[ws] = client
        self._send_all(self.clients_msg(), role="admin")
        try:
            async for raw in ws:
                try:
                    msg = json.loads(raw)
                except ValueError:
                    continue
                if msg.get("type") != "cmd":
                    continue
                if msg.get("action") in TAKES_A_WHILE:  # the phone's other taps don't wait for it
                    task = asyncio.create_task(self._answer(client, msg))
                    self._tasks.add(task)
                    task.add_done_callback(self._tasks.discard)
                else:
                    await self._answer(client, msg)
        except ConnectionClosed:
            pass
        finally:
            for tid in [t for t, u in self._uploads.items() if u["client"] is client]:
                self._file_abort(tid)
            if self._recording is client:  # nobody is waiting for the shortcut any more
                self.recorder.stop()
            self.clients.pop(ws, None)
            self._watchers_changed()
            self._send_all(self.clients_msg(), role="admin")
            print(f"[dock] {role} disconnected ({ip})")

    async def _answer(self, client: Client, msg: dict):
        """Do one command and tell the phone how it went."""
        action = msg.get("action", "")
        reply = {"type": "result", "id": msg.get("id"), "action": action}
        try:
            out = await self.run_cmd(client, action, msg.get("args") or {})
            if isinstance(out, dict):  # a data reply (presets, icons...)
                await client.ws.send(json.dumps(out))
                out = None
            reply.update(ok=True, message=out)
        except ConnectionClosed:
            return
        except Exception as e:
            reply.update(ok=False, message=str(e) or e.__class__.__name__)
        try:
            await client.ws.send(json.dumps(reply))
        except ConnectionClosed:
            return
        if action in REFRESHES_STATE:
            self._stats_soon()  # show the new volume/brightness everywhere at once

    # ---------- remote screen ----------

    def _viewers_changed(self):
        self._send_all(json.dumps({"type": "screen_viewers", "items": sorted(set(self.viewers.values()))}), role="admin")

    async def screen_session(self, ws, ip):
        """Stream a monitor to this phone and replay its touches. Capture and video run in a child process
        (screen.VideoProcess) and reach the phone over their own TCP socket; this WebSocket carries control and input."""
        loop = asyncio.get_running_loop()
        sock = ws.transport.get_extra_info("socket") if ws.transport else None
        if sock is not None:  # input and replies go out at once: no Nagle delay
            try:
                sock.setsockopt(socket.IPPROTO_TCP, socket.TCP_NODELAY, 1)
            except OSError:
                pass
        ffmpeg = screen.find_ffmpeg()
        mons = screen.monitors()
        st = {"mon": mons[0], "gen": 0, "args": None, "fails": 0, "enc": None, "tried": (), "port": None, "token": None,
              "key_soon": False}
        inp = screen.Input(mons[0])
        notes: asyncio.Queue = asyncio.Queue()  # ("info"|"error", text) for the phone
        ready = loop.create_future()

        def info():
            return json.dumps({"t": "info", "monitors": screen.public(mons), "monitor": st["mon"]["index"],
                               "width": st["mon"]["w"], "height": st["mon"]["h"], "encoder": st["enc"],
                               "ffmpeg": bool(ffmpeg), "video": {"port": st["port"], "token": st["token"]}})

        def start(index: int, fps: int, mbps: float, tried=()):
            st["gen"] += 1
            st["mon"] = next((m for m in mons if m["index"] == index), mons[0])
            inp.mon = st["mon"]
            st["args"] = (index, fps, mbps)
            st["tried"] = tried
            order = [e for e in ((self.screen_encoder,) if self.screen_encoder else ()) + screen.ENCODERS
                     if e and e not in tried]
            if not order:
                notes.put_nowait(("error", "No video encoder worked on this PC"))
                return
            st["enc"] = order[0]
            video.send("start", st["gen"], st["mon"], st["enc"], fps, mbps)
            m = st["mon"]
            print(f"[screen] {ip}: {m['name']} {m['w']}x{m['h']} at {fps} fps, {mbps} Mbps, {st['enc']}")
            notes.put_nowait(("info", None))

        def on_event(ev):  # main loop, from the child's events
            kind = ev[0]
            if kind == "ready":
                st["port"], st["token"] = ev[1], ev[2]
                if not ready.done():
                    ready.set_result(True)
            elif kind == "log":
                print(ev[1])
            elif kind == "first" and ev[1] == st["gen"]:
                self.screen_encoder = ev[2]
                st["fails"] = 0
            elif kind == "need_key" and st["args"] and not st["key_soon"]:
                # The phone (re)connected its video socket and needs a keyframe: restart the stream, at most
                # one restart per quarter second however many requests come in.
                st["key_soon"] = True

                def fresh():
                    st["key_soon"] = False
                    if st["args"]:
                        start(*st["args"])
                loop.call_later(0.25, fresh)
            elif kind == "end" and ev[1] == st["gen"] and st["args"]:
                _, _, reason, had_frames = ev
                if not had_frames:
                    print(f"[screen] {st['enc']} failed: {reason}")
                    start(*st["args"], tried=tuple(st["tried"]) + (st["enc"],))
                    return
                st["fails"] += 1
                print(f"[screen] capture stopped ({reason}), restart {st['fails']}")
                if st["fails"] <= 5:
                    start(*st["args"])
                else:
                    notes.put_nowait(("error", f"Capture stopped: {reason}"))
            elif kind == "gone" and not closing:
                notes.put_nowait(("error", "The PC's video process stopped"))

        closing = False
        video = screen.VideoProcess(lambda ev: loop.call_soon_threadsafe(on_event, ev))

        async def notifier():
            while True:
                kind, text = await notes.get()
                await ws.send(info() if kind == "info" else json.dumps({"t": "error", "message": text}))

        self.viewers[ws] = ip
        self._viewers_changed()
        print(f"[screen] {ip} is viewing the screen")
        task = None
        try:
            await asyncio.wait_for(ready, 15)
            task = asyncio.create_task(notifier())
            await ws.send(info())
            if not ffmpeg:
                await ws.send(json.dumps({"t": "error", "message": "ffmpeg isn't installed on the PC"}))
            async for raw in ws:
                if isinstance(raw, bytes):
                    continue
                try:
                    msg = json.loads(raw)
                    t = msg.get("t")
                    if t == "sync":
                        await ws.send(json.dumps({"t": "sync", "c": msg.get("c"), "s": time.time_ns() // 1000}))
                    elif t == "start" and ffmpeg:
                        if msg.get("why"):
                            print(f"[screen] {ip} asked for a restart: {msg['why']}")
                        mons = screen.monitors()
                        start(int(msg.get("monitor", 0)), max(5, min(int(msg.get("fps", 60)), 120)),
                              max(1.0, min(float(msg.get("mbps", 12)), 60.0)))
                    elif t == "stop":
                        st["gen"] += 1
                        st["args"] = None
                        video.send("stop")
                    else:
                        inp.handle(msg)
                except Exception as e:
                    print(f"[screen] bad message: {e}")
        except asyncio.TimeoutError:
            print("[screen] the video process didn't start")
            await ws.send(json.dumps({"t": "error", "message": "The PC's video process didn't start"}))
        except ConnectionClosed:
            pass
        finally:
            closing = True
            inp.release()
            if task:
                task.cancel()
            await loop.run_in_executor(None, video.close)
            self.viewers.pop(ws, None)
            self._viewers_changed()
            print(f"[screen] {ip} stopped viewing")

    async def pump(self):
        self._procs_at = self._accent_at = 0.0
        last_error = None
        while True:
            await asyncio.sleep(self.cfg["dock"]["behavior"]["refreshMs"] / 1000)
            try:
                await self._tick()
            except Exception as e:  # one failed reading must not end the agent, and with it every phone's connection
                if repr(e) != last_error:
                    last_error = repr(e)
                    print("[stats] " + traceback.format_exc())

    async def _tick(self):
        # Read sensors only while someone is connected, and look for calls only while a phone is.
        (self.sensors.wanted.set if self.clients else self.sensors.wanted.clear)()
        self.meetings.set_active(any(c.role == "dock" for c in self.clients.values()))
        if not self.clients:
            return
        now = time.monotonic()
        self._send_all(self._stats_text())
        if now - self._procs_at >= 3:
            self._procs_at = now
            procs = await asyncio.get_running_loop().run_in_executor(None, self.stats.processes)
            self.last_procs = procs
            self._send_all(json.dumps(procs))
        if now - self._accent_at >= 5:
            # Follow the Windows accent colour if the user changes it in Settings.
            self._accent_at = now
            eff = dockconfig.effective(self.cfg["dock"])
            if eff != self._dock_eff:
                self._dock_eff = eff
                self._send_dock()

    async def watch_clipboard(self):
        """Notice text copied on the PC (polls the clipboard's sequence number, which costs nothing)."""
        loop = asyncio.get_running_loop()
        while True:
            await asyncio.sleep(0.4)
            seq = clipboard.sequence()
            if seq == self._clip_seq:
                continue
            self._clip_seq = seq
            if not any(c.role == "dock" for c in self.clients.values()):
                continue
            try:
                text = await loop.run_in_executor(None, clipboard.read_text)
            except Exception as e:  # one bad read must not end the clipboard sync
                print(f"[clipboard] {e}")
                continue
            if text and (not self.clips or self.clips[-1]["text"] != text):
                self._clip(text, "pc")


class Discovery(asyncio.DatagramProtocol):
    """Answers "STRINGDECK_DISCOVER" broadcasts with this PC's name and port."""

    def __init__(self, cfg):
        self.cfg = cfg

    def connection_made(self, transport):
        self.transport = transport

    def datagram_received(self, data, addr):
        if data.strip() == b"STRINGDECK_DISCOVER":
            reply = {"service": "stringdeck", "name": self.cfg["name"], "port": self.cfg["port"], "version": VERSION,
                     "pair": self.cfg.get("pair_requests", True)}
            self.transport.sendto(json.dumps(reply).encode(), addr)


def ask_to_pair(name: str, ip: str, match: str, seconds: int = 60):
    """Asks on this PC's screen whether a phone may connect. True, False, "timeout", or None if no question could be shown."""
    import ctypes
    text = (f"{name} ({ip}) wants to connect to this PC with String Deck.\n\n"
            f"Check that the phone shows {match}, then choose Yes to let it in.\n"
            "It will see this PC's stats and can control it like a paired phone.")
    flags = 0x4 | 0x20 | 0x100 | 0x10000 | 0x40000  # Yes/No, question icon, No by default, to the front, on top
    try:
        box = ctypes.windll.user32.MessageBoxTimeoutW
        box.argtypes = [ctypes.c_void_p, ctypes.c_wchar_p, ctypes.c_wchar_p, ctypes.c_uint, ctypes.c_ushort, ctypes.c_uint]
        result = box(None, text, "String Deck: connect a phone?", flags, 0, seconds * 1000)
    except (AttributeError, OSError):
        return None
    return {6: True, 7: False, 32000: "timeout"}.get(result)


def local_ips():
    ips = set()
    try:
        for info in socket.getaddrinfo(socket.gethostname(), None, socket.AF_INET):
            ip = info[4][0]
            if not ip.startswith(("127.", "169.254.", "172.")):
                ips.add(ip)
    except OSError:
        pass
    return sorted(ips)


async def main(cfg: dict):
    agent = Agent(cfg)
    config_store.save(agent.cfg)
    agent.sensors.start()
    loop = asyncio.get_running_loop()
    # A slider doesn't wait for the screen, so a screen that refuses is reported on its own.
    agent.brightness.failed = lambda text: loop.call_soon_threadsafe(agent._send_all, json.dumps(
        {"type": "result", "id": -1, "action": "brightness", "ok": False, "message": text}), "dock")
    agent.brightness.start()
    agent.audio.start()
    agent.details = await loop.run_in_executor(None, pcinfo.details)
    asyncio.create_task(agent.watch_clipboard())
    agent.start_media(loop)
    agent.stream_task = asyncio.create_task(agent.start_stream())
    await loop.create_datagram_endpoint(lambda: Discovery(cfg), local_addr=("0.0.0.0", cfg["discovery_port"]),
                                        allow_broadcast=True)
    # compression=None: frames are tiny, so deflate only adds latency on Wi-Fi.
    async with serve(agent.handler, "0.0.0.0", cfg["port"], ping_interval=10, ping_timeout=10,
                     max_size=2**20, compression=None):
        print("")
        print(f"  String Deck agent {VERSION} on {cfg['name']}")
        print(f"  Pairing code:  {cfg['pair_code']}")
        print(f"  Address:       {', '.join(local_ips()) or 'unknown'} : {cfg['port']}")
        print(f"  USB:           adb reverse tcp:{cfg['port']} tcp:{cfg['port']}  then 127.0.0.1")
        print("")
        config_store.announce(cfg, VERSION)
        try:
            await agent.pump()
        finally:
            config_store.withdraw()
