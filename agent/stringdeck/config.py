"""Settings for the agent, kept in agent/config.json (created on first run, never committed)."""
import json
import os
import secrets
import socket
from pathlib import Path

CONFIG_PATH = Path(os.environ.get("STRINGDECK_CONFIG", Path(__file__).resolve().parent.parent / "config.json"))

DEFAULT_APPS = [
    {"name": "File Explorer", "run": "explorer.exe"},
    {"name": "Downloads", "run": "%USERPROFILE%\\Downloads"},
    {"name": "Task Manager", "run": "taskmgr.exe"},
    {"name": "Calculator", "run": "calc.exe"},
    {"name": "Settings", "run": "ms-settings:"},
]


def load() -> dict:
    cfg = {}
    if CONFIG_PATH.exists():
        cfg = json.loads(CONFIG_PATH.read_text(encoding="utf-8"))
    changed = False
    defaults = {
        "name": socket.gethostname(),
        "port": 8765,
        "discovery_port": 8766,
        "pair_code": f"{secrets.randbelow(10**6):06d}",
        "gpu_polling": True,
        "apps": DEFAULT_APPS,
    }
    for key, value in defaults.items():
        if key not in cfg:
            cfg[key] = value
            changed = True
    if changed:
        save(cfg)
    return cfg


def save(cfg: dict) -> None:
    CONFIG_PATH.write_text(json.dumps(cfg, indent=2), encoding="utf-8")
