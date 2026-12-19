"""Start the PC Dock agent:  py run.py   (the Windows app starts it for you with pythonw)"""
import asyncio
import sys
from pathlib import Path

from pcdock import config, server

if __name__ == "__main__":
    if sys.platform != "win32":
        sys.exit("The PC Dock agent supports Windows for now.")
    if sys.stdout is None:  # started without a console (pythonw): keep a log next to the agent
        log = open(Path(__file__).resolve().parent / "agent.log", "w", encoding="utf-8", buffering=1)
        sys.stdout = sys.stderr = log
    try:
        asyncio.run(server.main(config.load()))
    except KeyboardInterrupt:
        pass
