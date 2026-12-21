"""Reads hardware readings: load, memory, disk, network, battery, temperatures, GPU.

Temperatures come from, in order:
1. LibreHardwareMonitor, if it is running (it publishes every sensor to WMI). Best: real CPU package
   temperature, clocks, GPU.
2. ACPI thermal zone (only when the agent runs as administrator; on many laptops it is coarse).
3. nvidia-smi for NVIDIA GPUs (no admin needed).
"""
import os
import shutil
import subprocess
import threading
import time
import winreg

import psutil

NO_WINDOW = 0x08000000


def cpu_name() -> str:
    try:
        with winreg.OpenKey(winreg.HKEY_LOCAL_MACHINE, r"HARDWARE\DESCRIPTION\System\CentralProcessor\0") as k:
            return winreg.QueryValueEx(k, "ProcessorNameString")[0].strip()
    except OSError:
        import platform
        return platform.processor()


class SensorThread(threading.Thread):
    """Slow readings (WMI, nvidia-smi) on their own thread so the socket loop never waits."""

    def __init__(self, gpu_polling: bool = True):
        super().__init__(daemon=True, name="sensors")
        self.gpu_polling = gpu_polling
        self.cpu_temp = None
        self.cpu_clock = None
        self.gpu = None
        self.brightness = None
        self.temp_source = None
        self.nvidia_smi = shutil.which("nvidia-smi") or (
            r"C:\Windows\System32\nvidia-smi.exe" if os.path.exists(r"C:\Windows\System32\nvidia-smi.exe") else None)
        self._lhm = None
        self._acpi = None
        self._wmi = None
        self._tick = 0
        # Set while someone is connected: with no phone and no app to show the readings, the thread rests.
        self.wanted = threading.Event()

    def run(self):
        import pythoncom
        import win32com.client
        pythoncom.CoInitialize()
        self._connect = lambda ns: win32com.client.GetObject(f"winmgmts:{{impersonationLevel=impersonate}}!\\\\.\\{ns}")
        while True:
            self.wanted.wait()
            try:
                self._read()
            except Exception as e:  # keep the thread alive whatever a sensor does
                print(f"[sensors] {e}")
            self._tick += 1
            time.sleep(2)

    def _read(self):
        got_lhm = self._read_lhm()
        if not got_lhm:
            self._read_acpi()
            if self.gpu_polling and self.nvidia_smi:
                self._read_nvidia()
        if self._tick % 5 == 0:
            self._read_brightness()

    def _read_lhm(self) -> bool:
        try:
            if self._lhm is None:
                self._lhm = self._connect("root\\LibreHardwareMonitor")
            rows = self._lhm.ExecQuery(
                "SELECT Identifier, Name, SensorType, Value FROM Sensor "
                "WHERE SensorType='Temperature' OR SensorType='Clock' OR SensorType='Load' OR SensorType='SmallData'")
            rows = [(r.Identifier, r.Name, r.SensorType, r.Value) for r in rows]
        except Exception:
            self._lhm = None
            return False
        if not rows:
            return False
        cpu_temps, clocks, gpu = {}, [], {}
        for ident, name, kind, value in rows:
            if value is None:
                continue
            if ident.startswith(("/intelcpu", "/amdcpu")):
                if kind == "Temperature":
                    cpu_temps[name] = value
                elif kind == "Clock" and "Core #" in name:
                    clocks.append(value)
            elif ident.startswith(("/gpu-nvidia", "/gpu-amd")):  # the dedicated GPU, not integrated graphics
                if kind == "Temperature" and name == "GPU Core":
                    gpu["temp"] = value
                elif kind == "Load" and name == "GPU Core":
                    gpu["load"] = value
                elif kind == "SmallData" and name == "GPU Memory Used":
                    gpu["mem_used"] = value * 1024 * 1024
                elif kind == "SmallData" and name == "GPU Memory Total":
                    gpu["mem_total"] = value * 1024 * 1024
        for key in ("CPU Package", "Core (Tctl/Tdie)", "Core Max", "Core Average"):
            if key in cpu_temps:
                self.cpu_temp = round(cpu_temps[key], 1)
                break
        else:
            self.cpu_temp = round(max(cpu_temps.values()), 1) if cpu_temps else None
        self.cpu_clock = round(sum(clocks) / len(clocks)) if clocks else None
        if gpu:
            self.gpu = {**(self.gpu or {}), **gpu}
        self.temp_source = "LibreHardwareMonitor"
        return True

    def _read_acpi(self):
        if self._acpi is False:
            return
        try:
            if self._acpi is None:
                self._acpi = self._connect("root\\wmi")
            temps = [(z.CurrentTemperature / 10.0) - 273.15
                     for z in self._acpi.ExecQuery("SELECT CurrentTemperature FROM MSAcpi_ThermalZoneTemperature")]
            if temps:
                self.cpu_temp = round(max(temps), 1)
                self.temp_source = "ACPI"
        except Exception:
            self._acpi = False  # needs administrator; don't keep trying
            self.temp_source = None

    def _read_nvidia(self):
        try:
            out = subprocess.run(
                [self.nvidia_smi, "--query-gpu=name,temperature.gpu,utilization.gpu,memory.used,memory.total",
                 "--format=csv,noheader,nounits"],
                capture_output=True, text=True, timeout=5, creationflags=NO_WINDOW).stdout.strip()
            name, temp, load, used, total = [p.strip() for p in out.splitlines()[0].split(",")]
            num = lambda s: float(s) if s.replace(".", "", 1).isdigit() else None
            self.gpu = {"name": name, "temp": num(temp), "load": num(load),
                        "mem_used": (num(used) or 0) * 1024 * 1024, "mem_total": (num(total) or 0) * 1024 * 1024}
        except Exception:
            pass

    def _read_brightness(self):
        try:
            if self._wmi is None:
                self._wmi = self._connect("root\\wmi")
            for m in self._wmi.ExecQuery("SELECT CurrentBrightness FROM WmiMonitorBrightness"):
                self.brightness = int(m.CurrentBrightness)
                return
        except Exception:
            self.brightness = None


class Stats:
    def __init__(self, sensors: SensorThread):
        self.sensors = sensors
        psutil.cpu_percent(None)
        self._net = psutil.net_io_counters()
        self._net_t = time.monotonic()
        self._procs = {}
        self.cpu_name = cpu_name()
        self.cores = psutil.cpu_count()
        self.system_drive = os.environ.get("SystemDrive", "C:")

    def snapshot(self, audio=None) -> dict:
        now = time.monotonic()
        net = psutil.net_io_counters()
        dt = max(now - self._net_t, 0.001)
        down = (net.bytes_recv - self._net.bytes_recv) / dt
        up = (net.bytes_sent - self._net.bytes_sent) / dt
        self._net, self._net_t = net, now
        vm = psutil.virtual_memory()
        disk = psutil.disk_usage(self.system_drive + "\\")
        bat = psutil.sensors_battery()
        s = self.sensors
        clock = s.cpu_clock
        if clock is None:
            f = psutil.cpu_freq()
            clock = round(f.current) if f else None
        return {
            "type": "stats",
            "cpu": {"load": psutil.cpu_percent(None), "temp": s.cpu_temp, "clock": clock},
            "gpu": s.gpu,
            "mem": {"used": vm.used, "total": vm.total},
            "disk": {"name": self.system_drive, "used": disk.used, "total": disk.total},
            "net": {"down": max(down, 0), "up": max(up, 0)},
            "battery": {"percent": bat.percent, "plugged": bat.power_plugged} if bat else None,
            "uptime": int(time.time() - psutil.boot_time()),
            "temp_source": s.temp_source,
            "brightness": s.brightness,
            "audio": audio,
        }

    def processes(self, limit: int = 15) -> dict:
        seen = {}
        rows = []
        for p in psutil.process_iter(["pid", "name", "memory_info"]):
            proc = self._procs.get(p.pid) or p
            seen[p.pid] = proc
            try:
                cpu = proc.cpu_percent(None) / self.cores
                mem = p.info["memory_info"].rss if p.info["memory_info"] else 0
            except (psutil.NoSuchProcess, psutil.AccessDenied):
                continue
            if p.pid == 0 or not p.info["name"]:
                continue
            rows.append({"pid": p.pid, "name": p.info["name"], "cpu": round(cpu, 1), "mem": mem})
        self._procs = seen
        rows.sort(key=lambda r: (r["cpu"], r["mem"]), reverse=True)
        return {"type": "procs", "items": rows[:limit]}
