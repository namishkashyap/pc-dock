"""The PC's running programs. psutil.process_iter shares its Process objects between threads, so two scans at once
overwrite each other's .info: every scan goes through here, one at a time, and gets its own copy."""
import threading

import psutil

_lock = threading.Lock()


def scan(*attrs) -> list:
    """[(process, {attr: value})] for every running program."""
    with _lock:
        return [(p, dict(p.info)) for p in psutil.process_iter(attrs)]
