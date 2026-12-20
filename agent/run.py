"""Start the String Deck agent:  py run.py   (the Windows app starts it for you with pythonw)"""
import asyncio
import sys
from pathlib import Path


def sync_packages():
    """Install what requirements.txt asks for when it changed since the last install (an update added a package)."""
    import shutil
    import subprocess
    here = Path(__file__).resolve().parent
    req, stamp = here / "requirements.txt", here / ".venv" / "requirements.installed"
    if not req.exists() or not stamp.parent.exists():
        return
    if stamp.exists() and stamp.read_bytes() == req.read_bytes():
        return
    print("Updating the agent's Python packages...")
    done = subprocess.run([sys.executable, "-m", "pip", "install", "-q", "-r", str(req)], cwd=here,
                          creationflags=getattr(subprocess, "CREATE_NO_WINDOW", 0)).returncode == 0
    if done:
        shutil.copyfile(req, stamp)
    else:  # offline or blocked: run with what is there (new features stay off) and try again next start
        print("Couldn't update the packages; starting anyway.")


if __name__ == "__main__":
    if sys.platform != "win32":
        sys.exit("The String Deck agent supports Windows for now.")
    if sys.stdout is None:  # started without a console (pythonw): keep a log next to the agent
        log = open(Path(__file__).resolve().parent / "agent.log", "w", encoding="utf-8", buffering=1)
        sys.stdout = sys.stderr = log
    sync_packages()
    from stringdeck import config, server
    try:
        asyncio.run(server.main(config.load()))
    except KeyboardInterrupt:
        pass
