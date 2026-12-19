"""WebSocket server the phone and the Windows app connect to, plus a UDP responder so phones can find the PC.

Protocol (JSON text frames):
  client -> {"type":"hello","code":"123456","app":"pcdock-android/0.2","role":"dock"|"admin"}
  agent  -> {"type":"welcome", ...PC info...}   or {"type":"denied","reason":...}
  agent  -> {"type":"dock","config":{...}}      on connect and whenever the look/layout changes
  agent  -> {"type":"stats",...} every refreshMs, {"type":"procs",...} every 3 s
  client -> {"type":"cmd","id":7,"action":"lock","args":{}}
  agent  -> {"type":"result","id":7,"ok":true,"message":"Locked"}
Admin (the Windows app, from this PC only) can also: set_dock, apply_preset, reset_dock, get_apps, set_apps, new_pair_code,
and receives {"type":"clients","items":[...]} when phones come and go.
"""
import asyncio
import json
import platform
import secrets
import socket
import time

from websockets.asyncio.server import broadcast, serve
from websockets.exceptions import ConnectionClosed

from . import config as config_store
from . import controls, dockconfig
from .sensors import SensorThread, Stats

VERSION = "0.2.0"
ADMIN_ACTIONS = {"set_dock", "apply_preset", "reset_dock", "get_apps", "set_apps", "new_pair_code", "get_presets"}
REFRESHES_STATE = {"volume", "toggle_mute", "mute", "vol_up", "vol_down", "brightness"}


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

    # ---------- info ----------

    def welcome(self, role: str) -> dict:
        gpu = self.sensors.gpu or {}
        msg = {
            "type": "welcome",
            "version": VERSION,
            "name": self.cfg["name"],
            "os": f"{platform.system()} {platform.release()}",
            "cpu": self.stats.cpu_name,
            "cores": self.stats.cores,
            "gpu": gpu.get("name"),
            "apps": [a["name"] for a in self.cfg["apps"]],
        }
        if role == "admin":
            msg.update(port=self.cfg["port"], addresses=local_ips(), pair_code=self.cfg["pair_code"])
        return msg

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
            return controls.launch(self.cfg["apps"][int(args["index"])])
        if action == "end_process":
            return controls.end_process(int(args["pid"]))
        if action == "docker_list":
            return await blocking(controls.docker_list)
        if action in ("docker_start", "docker_stop", "docker_restart"):
            return await blocking(controls.docker_action, action.split("_")[1], str(args["id"]))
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
            apps = []
            for a in (args.get("apps") or [])[:24]:
                name, run = str(a.get("name", "")).strip()[:40], str(a.get("run", "")).strip()[:400]
                if name and run:
                    apps.append({"name": name, "run": run})
            self.cfg["apps"] = apps
            config_store.save(self.cfg)
            names = json.dumps({"type": "apps", "items": [a["name"] for a in apps]})
            self._send_all(names)
            return "Shortcuts saved"
        if action == "new_pair_code":
            self.cfg["pair_code"] = f"{secrets.randbelow(10**6):06d}"
            config_store.save(self.cfg)
            return {"type": "pair_code", "code": self.cfg["pair_code"]}
        raise ValueError(f"Unknown action: {action}")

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
                    if isinstance(out, dict):  # a data reply (docker list, presets...)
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
    await loop.create_datagram_endpoint(lambda: Discovery(cfg), local_addr=("0.0.0.0", cfg["discovery_port"]),
                                        allow_broadcast=True)
    # compression=None: frames are tiny, so deflate only adds latency on Wi-Fi.
    async with serve(agent.handler, "0.0.0.0", cfg["port"], ping_interval=10, ping_timeout=10,
                     max_size=2**18, compression=None):
        print("")
        print(f"  PC Dock agent {VERSION} on {cfg['name']}")
        print(f"  Pairing code:  {cfg['pair_code']}")
        print(f"  Address:       {', '.join(local_ips()) or 'unknown'} : {cfg['port']}")
        print(f"  USB:           adb reverse tcp:{cfg['port']} tcp:{cfg['port']}  then 127.0.0.1")
        print("")
        await agent.pump()
