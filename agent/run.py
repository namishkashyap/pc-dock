"""Start the PC Dock agent:  py run.py"""
import asyncio
import sys

from pcdock import config, server

if __name__ == "__main__":
    if sys.platform != "win32":
        sys.exit("The PC Dock agent supports Windows for now.")
    try:
        asyncio.run(server.main(config.load()))
    except KeyboardInterrupt:
        pass
