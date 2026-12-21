"""Settings for the agent, kept in agent/config.json (created on first run, never committed)."""
import json
import os
import secrets
import socket
from pathlib import Path

CONFIG_PATH = Path(os.environ.get("STRINGDECK_CONFIG", Path(__file__).resolve().parent.parent / "config.json"))
# The running agent says where it is (port, pairing code, settings file) here, so the Windows app can sign in to it
# wherever it was installed, and a newly installed agent can take over the settings of the one it replaces.
RUNNING_PATH = Path(os.environ.get("STRINGDECK_RUNNING",
                                   Path(os.environ.get("LOCALAPPDATA", Path.home())) / "StringDeck" / "agent.json"))

DEFAULT_APPS = [
    {"name": "File Explorer", "run": "explorer.exe"},
    {"name": "Downloads", "run": "%USERPROFILE%\\Downloads"},
    {"name": "Task Manager", "run": "taskmgr.exe"},
    {"name": "Calculator", "run": "calc.exe"},
    {"name": "Settings", "run": "ms-settings:"},
]


def announce(cfg: dict, version: str) -> None:
    """Called once the agent listens, and again when its pairing code changes."""
    try:
        RUNNING_PATH.parent.mkdir(parents=True, exist_ok=True)
        RUNNING_PATH.write_text(json.dumps({"config": str(CONFIG_PATH), "port": cfg["port"], "pair_code": cfg["pair_code"],
                                            "pid": os.getpid(), "version": version}), encoding="utf-8")
    except OSError:
        pass


def withdraw() -> None:
    try:
        if json.loads(RUNNING_PATH.read_text(encoding="utf-8")).get("pid") == os.getpid():
            RUNNING_PATH.unlink()
    except (OSError, ValueError):
        pass


def _previous() -> dict:
    """The settings of the agent that ran here before (another install or a copy of the repository), if any."""
    try:
        old = Path(json.loads(RUNNING_PATH.read_text(encoding="utf-8"))["config"])
        if old.resolve() != CONFIG_PATH.resolve() and old.exists():
            return json.loads(old.read_text(encoding="utf-8"))
    except (OSError, ValueError, KeyError, TypeError):
        pass
    return {}


def load() -> dict:
    cfg = {} if CONFIG_PATH.exists() else _previous()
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
