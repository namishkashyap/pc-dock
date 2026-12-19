"""WebSocket server the phone and the Windows app connect to, plus a UDP responder so phones can find the PC.

Protocol (JSON text frames):
  client -> {"type":"hello","code":"123456","app":"pcdock-android/0.2","role":"dock"|"admin"}
  agent  -> {"type":"welcome", ...PC info...}   or {"type":"denied","reason":...}
  agent  -> {"type":"dock","config":{...}}      on connect and whenever the look/layout changes
  agent  -> {"type":"stats",...} every refreshMs, {"type":"procs",...} every 3 s
  client -> {"type":"cmd","id":7,"action":"lock","args":{}}
  agent  -> {"type":"result","id":7,"ok":true,"message":"Locked"}
Launcher: agent -> {"type":"launcher","items":[{"name","kind":"app|run|link|key","icon":key|null,"action"}]}
  client -> launch{index}, get_icon{key} -> {"type":"icon","key","png":base64}, get_installed -> {"type":"installed"},
            add_app{id,name} | add_key{action}, remove_app{index}, move_app{index,to}, set_tiles{tiles}
Clipboard: agent -> {"type":"clip","text","at","from":"pc"|"phone"} and {"type":"clip_history","items":[...]};
  client -> set_clipboard{text, paste?}
Files: client -> file_begin{name,size} -> {"type":"file_ready","id"}, file_chunk{id,data(base64)}, file_end{id}
Admin (the Windows app, from this PC only) can also: set_dock, apply_preset, reset_dock, get_apps, set_apps, new_pair_code,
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
from pathlib import Path

from websockets.asyncio.server import broadcast, serve
from websockets.exceptions import ConnectionClosed

from . import config as config_store
from . import apps as launcher
from . import clipboard, controls, dockconfig, pcinfo
from .sensors import SensorThread, Stats

VERSION = "0.3.0"
ADMIN_ACTIONS = {"set_dock", "apply_preset", "reset_dock", "get_apps", "set_apps", "new_pair_code", "get_presets"}
REFRESHES_STATE = {"volume", "toggle_mute", "mute", "vol_up", "vol_down", "brightness"}
INBOX = Path.home() / "Downloads" / "PC Dock"
MAX_FILE = 2 * 2**30


class Client:
    def __init__(self, ws, ip, app, role):
        self.ws, self.ip, self.app, self.role = ws, ip, app, role
        self.since = time.time()


class Agent:
    def __init__(self, cfg: dict):
        self.cfg = cfg
        self.cfg["dock"] = dockconfig.validate(cfg.get("dock"))
        self.sensors = SensorThread(cfg.get("gpu_polling", True))
        self.stats = Stats(self.sensors)
        self.audio = controls.Audio()
        self.clients: dict = {}  # ws -> Client
        self._failed = {}
        self._dock_eff = dockconfig.effective(self.cfg["dock"])
        if not self.cfg.get("launcher_seeded"):
            self.cfg["apps"] = launcher.seed(self.cfg.get("apps") or [])
            self.cfg["launcher_seeded"] = True
        self.cfg["apps"] = [c for c in (launcher.clean(a) for a in self.cfg["apps"]) if c]
        self.details = {}
        self.clips = []        # last 20 clipboard entries, newest last
        self._clip_seq = clipboard.sequence()
        self._uploads = {}     # id -> {"path", "file", "size", "got", "client"}
        self.last_file = None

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
            kind = "key" if a.get("action") else "app" if a.get("app") else "link" if "://" in run or run.endswith(":") else "run"
            items.append({"name": a["name"], "kind": kind, "icon": launcher.icon_key(a), "action": a.get("action")})
        return json.dumps({"type": "launcher", "items": items})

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

    def dock_msg(self) -> str:
        return json.dumps({"type": "dock", "config": self._dock_eff})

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
        self._send_all(self.dock_msg())

    def _stats_text(self) -> str:
        return json.dumps(self.stats.snapshot(self.audio.state()))

    # ---------- commands ----------

    async def run_cmd(self, client: Client, action: str, args: dict):
        loop = asyncio.get_running_loop()
        blocking = lambda fn, *a: loop.run_in_executor(None, fn, *a)

        if action in ADMIN_ACTIONS and client.role != "admin":
            raise PermissionError("Only the PC Dock app on this PC can change that")

        if action in controls.VK:
            controls.press(controls.VK[action])
            return {"mute": "Mute toggled", "play_pause": "Play / pause", "next": "Next track",
                    "prev": "Previous track", "vol_up": "Volume up", "vol_down": "Volume down"}[action]
        if action == "volume":
            self.audio.set_volume(float(args["level"]))
            return f"Volume {int(args['level'])}%"
        if action == "toggle_mute":
            self.audio.toggle_mute()
            return "Muted" if (self.audio.state() or {}).get("muted") else "Unmuted"
        if action == "brightness":
            msg = await blocking(controls.set_brightness, int(args["level"]))
            self.sensors.brightness = int(args["level"])
            return msg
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
            return await blocking(launcher.launch, self.cfg["apps"][int(args["index"])])
        if action == "get_icon":
            key = str(args.get("key", ""))
            if key not in {launcher.icon_key(a) for a in self.cfg["apps"]} and not key.startswith("app:"):
                raise ValueError("Unknown icon")
            png = await blocking(launcher.icon_png, key)
            return {"type": "icon", "key": key, "png": base64.b64encode(png).decode() if png else None}
        if action == "get_installed":
            items = await blocking(launcher.installed, bool(args.get("refresh")))
            return {"type": "installed", "items": items}
        if action == "add_app":
            if len(self.cfg["apps"]) >= 48:
                raise ValueError("The launcher is full (48 apps)")
            hit = next((a for a in await blocking(launcher.installed) if a["id"] == args.get("id")), None)
            if not hit:
                raise ValueError("That app isn't installed on the PC")
            name = launcher.short_name(str(args.get("name") or hit["name"]))
            self.cfg["apps"].append({"name": name, "app": hit["id"]})
            self._launcher_changed()
            return f"Added {name}"
        if action == "add_key":
            if args.get("action") not in launcher.KEYS:
                raise ValueError("Unknown key")
            self.cfg["apps"].append(launcher.clean({"action": args["action"]}))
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
        if action == "set_tiles":  # the phone rearranged its home screen
            lay = self.cfg["dock"]["layout"]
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
        if action == "docker_list":
            return await blocking(controls.docker_list)
        if action in ("docker_start", "docker_stop", "docker_restart"):
            return await blocking(controls.docker_action, action.split("_")[1], str(args["id"]))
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
            self.cfg["apps"] = [c for c in (launcher.clean(a) for a in (args.get("apps") or [])[:48]) if c]
            self._launcher_changed()
            return "Apps saved"
        if action == "get_keys":
            return {"type": "keys", "items": [{"action": k, "name": v[0]} for k, v in launcher.KEYS.items()]}
        if action == "new_pair_code":
            self.cfg["pair_code"] = f"{secrets.randbelow(10**6):06d}"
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
        return f"Saved {up['path'].name} in Downloads\\PC Dock"

    def _file_abort(self, tid: str):
        up = self._uploads.pop(tid, None)
        if up:
            up["file"].close()
            up["path"].with_suffix(up["path"].suffix + ".part").unlink(missing_ok=True)

    # ---------- connection ----------

    async def handler(self, ws):
        ip = ws.remote_address[0] if ws.remote_address else "?"
        try:
            hello = json.loads(await asyncio.wait_for(ws.recv(), 10))
        except (asyncio.TimeoutError, ConnectionClosed, ValueError):
            return
        if hello.get("type") != "hello" or str(hello.get("code")) != str(self.cfg["pair_code"]):
            self._failed[ip] = self._failed.get(ip, 0) + 1
            print(f"[dock] refused {ip}: wrong pairing code")
            await asyncio.sleep(min(2 ** self._failed[ip], 30))  # slow down guessing
            try:
                await ws.send(json.dumps({"type": "denied", "reason": "Wrong pairing code"}))
            except ConnectionClosed:
                pass
            return
        self._failed.pop(ip, None)
        # Admin (settings) access only from this PC itself.
        role = "admin" if hello.get("role") == "admin" and ip in ("127.0.0.1", "::1") else "dock"
        client = Client(ws, ip, str(hello.get("app", "?"))[:40], role)
        print(f"[dock] {role} connected from {ip} ({client.app})")
        await ws.send(json.dumps(self.welcome(role)))
        await ws.send(self.dock_msg())
        await ws.send(self.launcher_msg())
        if role == "dock":
            await ws.send(self.clip_history_msg())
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
                action = msg.get("action", "")
                reply = {"type": "result", "id": msg.get("id"), "action": action}
                try:
                    out = await self.run_cmd(client, action, msg.get("args") or {})
                    if isinstance(out, dict):  # a data reply (docker list, presets, icons...)
                        await ws.send(json.dumps(out))
                        out = None
                    reply.update(ok=True, message=out)
                except Exception as e:
                    reply.update(ok=False, message=str(e) or e.__class__.__name__)
                await ws.send(json.dumps(reply))
                if action in REFRESHES_STATE:
                    self._send_all(self._stats_text())  # show the new volume/brightness everywhere at once
        except ConnectionClosed:
            pass
        finally:
            for tid in [t for t, u in self._uploads.items() if u["client"] is client]:
                self._file_abort(tid)
            self.clients.pop(ws, None)
            self._send_all(self.clients_msg(), role="admin")
            print(f"[dock] {role} disconnected ({ip})")

    async def pump(self):
        last_procs = 0.0
        last_accent = 0.0
        while True:
            await asyncio.sleep(self.cfg["dock"]["behavior"]["refreshMs"] / 1000)
            if not self.clients:
                continue
            now = time.monotonic()
            self._send_all(self._stats_text())
            if now - last_procs >= 3:
                last_procs = now
                procs = await asyncio.get_running_loop().run_in_executor(None, self.stats.processes)
                self._send_all(json.dumps(procs))
                self.audio.reset()  # pick up a changed default output device
            if now - last_accent >= 5:
                # Follow the Windows accent colour if the user changes it in Settings.
                last_accent = now
                eff = dockconfig.effective(self.cfg["dock"])
                if eff != self._dock_eff:
                    self._dock_eff = eff
                    self._send_all(self.dock_msg())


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
            text = await loop.run_in_executor(None, clipboard.read_text)
            if text and (not self.clips or self.clips[-1]["text"] != text):
                self._clip(text, "pc")


class Discovery(asyncio.DatagramProtocol):
    """Answers "PCDOCK_DISCOVER" broadcasts with this PC's name and port."""

    def __init__(self, cfg):
        self.cfg = cfg

    def connection_made(self, transport):
        self.transport = transport

    def datagram_received(self, data, addr):
        if data.strip() == b"PCDOCK_DISCOVER":
            reply = {"service": "pcdock", "name": self.cfg["name"], "port": self.cfg["port"], "version": VERSION}
            self.transport.sendto(json.dumps(reply).encode(), addr)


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
    agent.details = await loop.run_in_executor(None, pcinfo.details)
    asyncio.create_task(agent.watch_clipboard())
    await loop.create_datagram_endpoint(lambda: Discovery(cfg), local_addr=("0.0.0.0", cfg["discovery_port"]),
                                        allow_broadcast=True)
    # compression=None: frames are tiny, so deflate only adds latency on Wi-Fi.
    async with serve(agent.handler, "0.0.0.0", cfg["port"], ping_interval=10, ping_timeout=10,
                     max_size=2**20, compression=None):
        print("")
        print(f"  PC Dock agent {VERSION} on {cfg['name']}")
        print(f"  Pairing code:  {cfg['pair_code']}")
        print(f"  Address:       {', '.join(local_ips()) or 'unknown'} : {cfg['port']}")
        print(f"  USB:           adb reverse tcp:{cfg['port']} tcp:{cfg['port']}  then 127.0.0.1")
        print("")
        await agent.pump()
