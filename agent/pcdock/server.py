"""WebSocket server the phone connects to, plus a UDP responder so the phone can find the PC on Wi-Fi.

Protocol (JSON text frames):
  phone -> {"type":"hello","code":"123456","app":"pcdock-android/1"}
  agent -> {"type":"welcome", ...PC info...}   or {"type":"denied","reason":...}
  agent -> {"type":"stats",...} every second, {"type":"procs",...} every 3 s
  phone -> {"type":"cmd","id":7,"action":"lock","args":{}}
  agent -> {"type":"result","id":7,"ok":true,"message":"Locked"}
"""
import asyncio
import json
import platform
import socket
import time

from websockets.asyncio.server import broadcast, serve
from websockets.exceptions import ConnectionClosed

from . import controls
from .sensors import SensorThread, Stats

VERSION = "0.1.0"


class Agent:
    def __init__(self, cfg: dict):
        self.cfg = cfg
        self.sensors = SensorThread(cfg.get("gpu_polling", True))
        self.stats = Stats(self.sensors)
        self.audio = controls.Audio()
        self.clients = set()
        self._failed = {}

    # ---------- info ----------

    def welcome(self) -> dict:
        gpu = self.sensors.gpu or {}
        return {
            "type": "welcome",
            "version": VERSION,
            "name": self.cfg["name"],
            "os": f"{platform.system()} {platform.release()}",
            "cpu": self.stats.cpu_name,
            "cores": self.stats.cores,
            "gpu": gpu.get("name"),
            "apps": [a["name"] for a in self.cfg["apps"]],
        }

    # ---------- commands ----------

    async def run_cmd(self, action: str, args: dict):
        loop = asyncio.get_running_loop()
        blocking = lambda fn, *a: loop.run_in_executor(None, fn, *a)

        if action in controls.VK:
            controls.press(controls.VK[action])
            return {"mute": "Mute toggled", "play_pause": "Play / pause", "next": "Next track",
                    "prev": "Previous track", "vol_up": "Volume up", "vol_down": "Volume down"}[action]
        if action == "volume":
            self.audio.set_volume(float(args["level"]))
            return f"Volume {int(args['level'])}%"
        if action == "toggle_mute":
            self.audio.toggle_mute()
            return "Unmuted" if not (self.audio.state() or {}).get("muted") else "Muted"
        if action == "brightness":
            return await blocking(controls.set_brightness, int(args["level"]))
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
        print(f"[dock] phone connected from {ip}")
        await ws.send(json.dumps(self.welcome()))
        await ws.send(json.dumps(self.stats.snapshot(self.audio.state())))
        self.clients.add(ws)
        try:
            async for raw in ws:
                try:
                    msg = json.loads(raw)
                except ValueError:
                    continue
                if msg.get("type") != "cmd":
                    continue
                reply = {"type": "result", "id": msg.get("id"), "action": msg.get("action")}
                try:
                    out = await self.run_cmd(msg.get("action", ""), msg.get("args") or {})
                    if isinstance(out, dict):  # a data reply (e.g. docker list)
                        await ws.send(json.dumps(out))
                        out = None
                    reply.update(ok=True, message=out)
                except Exception as e:
                    reply.update(ok=False, message=str(e) or e.__class__.__name__)
                await ws.send(json.dumps(reply))
        except ConnectionClosed:
            pass
        finally:
            self.clients.discard(ws)
            print(f"[dock] phone disconnected ({ip})")

    async def pump(self):
        tick = 0
        while True:
            await asyncio.sleep(1)
            if not self.clients:
                continue
            broadcast(self.clients, json.dumps(self.stats.snapshot(self.audio.state())))
            if tick % 3 == 0:
                procs = await asyncio.get_running_loop().run_in_executor(None, self.stats.processes)
                broadcast(self.clients, json.dumps(procs))
            if tick % 10 == 0:
                self.audio.reset()  # pick up a changed default output device
            tick += 1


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
    agent.sensors.start()
    loop = asyncio.get_running_loop()
    await loop.create_datagram_endpoint(lambda: Discovery(cfg), local_addr=("0.0.0.0", cfg["discovery_port"]),
                                        allow_broadcast=True)
    async with serve(agent.handler, "0.0.0.0", cfg["port"], ping_interval=10, ping_timeout=10, max_size=2**16):
        print("")
        print(f"  PC Dock agent {VERSION} on {cfg['name']}")
        print(f"  Pairing code:  {cfg['pair_code']}")
        print(f"  Address:       {', '.join(local_ips()) or 'unknown'} : {cfg['port']}")
        print(f"  USB:           adb reverse tcp:{cfg['port']} tcp:{cfg['port']}  then 127.0.0.1")
        print("")
        await agent.pump()
