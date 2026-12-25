"""The deck's assistant: turns what you say ("open VS Code and Spotify", "mute for an hour", "how hot is the GPU?")
into actions on this PC and a short spoken answer.

It runs here, offline and instantly: a small command interpreter over the agent's own actions, no cloud model.
Several commands can be joined with "and" / "then". Every reply is

    {"type":"assistant","rid":..., "heard":"...", "say":"...", "steps":[{"ok":true,"text":"Opened Spotify"}],
     "undo":[{"action":"volume","args":{"level":40}}]}

`undo` holds the commands that put things back (volume, mute, brightness, a pending shutdown), or is empty.
"""
import asyncio
import difflib
import os
import re
import subprocess
import time
import urllib.parse
from datetime import datetime
from pathlib import Path

import psutil

from . import apps as launcher
from . import procs

NO_WINDOW = 0x08000000

# What people call apps -> how the Start menu names them.
ALIASES = {
    "vs code": "visual studio code", "vscode": "visual studio code", "code": "visual studio code",
    "chrome": "google chrome", "explorer": "file explorer", "files": "file explorer", "file manager": "file explorer",
    "my files": "file explorer", "cmd": "command prompt", "command line": "command prompt", "edge": "microsoft edge",
    "word": "word", "excel": "excel", "powerpoint": "powerpoint", "outlook": "outlook", "calc": "calculator",
    "settings": "settings", "task manager": "task manager", "store": "microsoft store", "obs": "obs studio",
    "photoshop": "photoshop", "illustrator": "illustrator", "premiere": "premiere pro", "after effects": "after effects",
}
# Websites to open when no app of that name is installed.
SITES = {
    "youtube": "https://www.youtube.com", "gmail": "https://mail.google.com", "google": "https://www.google.com",
    "github": "https://github.com", "chatgpt": "https://chatgpt.com", "claude": "https://claude.ai",
    "netflix": "https://www.netflix.com", "instagram": "https://www.instagram.com", "twitter": "https://x.com",
    "x": "https://x.com", "reddit": "https://www.reddit.com", "linkedin": "https://www.linkedin.com",
    "whatsapp": "https://web.whatsapp.com", "maps": "https://maps.google.com", "google maps": "https://maps.google.com",
    "drive": "https://drive.google.com", "google drive": "https://drive.google.com", "figma": "https://www.figma.com",
    "spotify": "https://open.spotify.com", "amazon": "https://www.amazon.com",
}
FOLDERS = {"downloads": "Downloads", "documents": "Documents", "desktop": "Desktop", "pictures": "Pictures",
           "photos": "Pictures", "music": "Music", "videos": "Videos", "home": ""}
# Process names for "close X" when the spoken name and the .exe differ.
PROCS = {"visual studio code": "code", "vs code": "code", "google chrome": "chrome", "microsoft edge": "msedge",
         "edge": "msedge", "file explorer": "explorer", "word": "winword", "powerpoint": "powerpnt",
         "photoshop": "photoshop", "illustrator": "illustrator", "obs": "obs64", "obs studio": "obs64",
         "teams": "ms-teams", "whatsapp": "whatsapp"}
# Never closed by voice: Windows itself, and the agent.
PROTECTED = {"explorer", "csrss", "winlogon", "wininit", "services", "lsass", "svchost", "dwm", "system", "smss",
             "python", "pythonw", "stringdeck", "registry", "fontdrvhost", "sihost", "taskhostw", "ctfmon"}

KEY_WORDS = [
    (r"(take (a )?)?screen ?shot|capture (the )?screen|print screen", "screenshot"),
    (r"snip|snipping( tool)?|(take a )?(screen )?clip", "snip"),
    (r"(start |begin )?(screen )?record(ing)?( the screen| my screen)?|record (the |my )?screen", "screen_record"),
    (r"show (the )?desktop|minimi[sz]e (everything|all( windows)?)|hide (all )?windows", "show_desktop"),
    (r"(open )?task view|show (all )?(my )?windows", "task_view"),
    (r"(open )?(the )?emoji( picker| panel| keyboard)?", "emoji"),
    (r"(open )?(the )?clipboard history", "clipboard_history"),
    (r"(open )?(the )?game bar", "game_bar"),
]

NUM_WORDS = {"a": 1, "an": 1, "one": 1, "two": 2, "three": 3, "four": 4, "five": 5, "six": 6, "seven": 7, "eight": 8,
             "nine": 9, "ten": 10, "fifteen": 15, "twenty": 20, "thirty": 30, "forty": 40, "fifty": 50, "sixty": 60,
             "seventy": 70, "eighty": 80, "ninety": 90, "hundred": 100, "half an": 0.5, "half": 0.5}

HELP = ("I can open and close apps and websites, search the web, play, pause and skip music, set the volume and "
        "brightness, mute for a while, lock, sleep or restart the PC, take screenshots, and tell you how hot or busy "
        "the PC is. Try \"open VS Code and Spotify\" or \"what's using the CPU?\".")


class Reply:
    def __init__(self):
        self.steps, self.say, self.undo = [], [], []

    def step(self, ok: bool, text: str, say: str = None):
        self.steps.append({"ok": ok, "text": text})
        self.say.append(say if say is not None else text)

    def answer(self, text: str):
        self.say.append(text)


class Assistant:
    def __init__(self, agent):
        self.agent = agent
        self._unmute = None  # the timer of "mute for an hour"

    # ---------------------------------------------------------------- entry

    async def respond(self, client, text: str, rid=None) -> dict:
        heard = " ".join(str(text).split())[:400]
        r = Reply()
        clauses = split(clean(heard))
        if not clauses:
            r.answer("I didn't catch that.")
        verb = None
        for c in clauses:
            # "open VS Code and Spotify": a clause with no verb of its own borrows the last one.
            if verb and not re.match(r"^(open|launch|start|run|close|quit|exit|kill|search|google|play|mute|unmute|lock|"
                                     r"sleep|set|turn|volume|brightness|what|how|show|take|pause|next|skip)\b", c):
                c = f"{verb} {c}"
            m = re.match(r"^(open|launch|start|run|close|quit|exit|kill)\b", c)
            verb = m.group(1) if m else None
            try:
                if not await self.one(client, c, r):
                    r.step(False, f"Didn't understand \"{c}\"", f"I don't know how to \"{c}\" yet.")
            except Exception as e:  # one failed step shouldn't lose the others
                r.step(False, f"{c}: {e or e.__class__.__name__}")
        say = " ".join(s.rstrip(".") + "." for s in r.say if s)
        if len(r.steps) == 1 and not r.steps[0]["ok"] and "don't know" in say:
            say += " Say \"help\" to hear what I can do."
        return {"type": "assistant", "rid": rid, "heard": heard, "say": say, "steps": r.steps if len(r.steps) > 0 else [],
                "undo": r.undo}

    async def run(self, client, action: str, args: dict = None):
        return await self.agent.run_cmd(client, action, args or {})

    # ---------------------------------------------------------------- one command

    async def one(self, client, c: str, r: Reply) -> bool:
        a = self.agent
        stats = a.last_stats or {}
        audio = a.audio.state() or {}
        media = (a.media.state if a.media else None) or {}

        if re.fullmatch(r"(help|what can you do|what do you do|commands)", c):
            r.answer(HELP); return True
        if re.fullmatch(r"(hi|hello|hey|yo|good (morning|afternoon|evening))( there)?", c):
            r.answer("Hi. What should I do on the PC?"); return True
        if re.fullmatch(r"(thanks|thank you|cheers|nice|great|cool|ok|okay)( so much)?", c):
            r.answer("You're welcome."); return True

        # ---- undo-able settings
        m = re.fullmatch(r"(?:un ?mute|turn (?:the )?sound (?:back )?on|sound on)(?: the (?:pc|sound|audio))?", c)
        if m:
            self._cancel_unmute()
            if audio.get("muted"):
                await self.run(client, "toggle_mute")
                r.undo.append({"action": "toggle_mute", "args": {}})
            r.step(True, "Unmuted"); return True
        m = re.fullmatch(r"(?:mute|silence|turn (?:the )?sound off|sound off)(?: the)?(?: pc| sound| audio| volume| it)?"
                         r"(?: for (?:(\d+|[a-z ]+?) )?(second|minute|hour)s?)?", c)
        if m:
            was = bool(audio.get("muted"))
            if not was:
                await self.run(client, "toggle_mute")
            self._cancel_unmute()
            text = "Muted"
            if m.group(2):
                secs = number(m.group(1) or "1") * {"second": 1, "minute": 60, "hour": 3600}[m.group(2)]
                if secs <= 0 or secs > 24 * 3600:
                    raise ValueError("Pick up to 24 hours")
                self._unmute = asyncio.get_running_loop().call_later(secs, self._auto_unmute, client)
                text = f"Muted for {duration(secs)}"
            if not was:
                r.undo.append({"action": "toggle_mute", "args": {}})
            r.step(True, text); return True

        vol = audio.get("volume")
        m = re.fullmatch(r"(?:set |change |put |turn )?(?:the )?(?:volume|sound)(?: level)? (?:to |at )?(\d{1,3}) ?%?", c) \
            or re.fullmatch(r"(?:set |change |put )?(?:the )?volume (?:to |at )?(max(?:imum)?|full|zero|half)", c)
        if m:
            level = {"max": 100, "maximum": 100, "full": 100, "zero": 0, "half": 50}.get(m.group(1)) \
                if not m.group(1).isdigit() else int(m.group(1))
            return await self._level(client, r, "volume", vol, level)
        m = re.fullmatch(r"(?:turn (?:it |the volume |the sound )?up|volume up|louder|increase (?:the )?volume|"
                         r"raise (?:the )?volume|more volume)(?: by (\d+) ?%?)?(?: a (?:bit|little))?", c)
        if m:
            return await self._level(client, r, "volume", vol, (vol or 0) + int(m.group(1) or 10))
        m = re.fullmatch(r"(?:turn (?:it |the volume |the sound )?down|volume down|quieter|softer|lower (?:the )?volume|"
                         r"decrease (?:the )?volume|less volume)(?: by (\d+) ?%?)?(?: a (?:bit|little))?", c)
        if m:
            return await self._level(client, r, "volume", vol, (vol or 0) - int(m.group(1) or 10))
        if re.fullmatch(r"(?:max(?:imum)?|full) volume", c):
            return await self._level(client, r, "volume", vol, 100)

        bright = a.brightness.level
        m = re.fullmatch(r"(?:set |change |put |turn )?(?:the )?(?:screen )?brightness (?:to |at )?(\d{1,3}) ?%?", c)
        if m:
            return await self._level(client, r, "brightness", bright, int(m.group(1)))
        m = re.fullmatch(r"(?:brighter|brightness up|increase (?:the )?brightness|turn (?:the )?brightness up)(?: by (\d+) ?%?)?", c)
        if m:
            return await self._level(client, r, "brightness", bright, (bright or 50) + int(m.group(1) or 20))
        m = re.fullmatch(r"(?:dimmer|dim (?:the )?screen|darker|brightness down|decrease (?:the )?brightness|"
                         r"lower (?:the )?brightness|turn (?:the )?brightness down)(?: by (\d+) ?%?)?", c)
        if m:
            return await self._level(client, r, "brightness", bright, (bright or 50) - int(m.group(1) or 20))

        # ---- power
        if re.fullmatch(r"lock(?: the| my)?(?: pc| computer| laptop| screen| it| up)?", c):
            r.step(True, await self.run(client, "lock")); return True
        if re.fullmatch(r"(?:go to )?sleep|put (?:the |my )?(?:pc|computer|laptop) to sleep|sleep (?:the )?(?:pc|computer|laptop)", c):
            r.step(True, await self.run(client, "sleep")); return True
        if re.fullmatch(r"(?:turn|switch) off (?:the )?(?:screen|display|monitor)|screen off|(?:the )?(?:screen|display) off", c):
            r.step(True, await self.run(client, "screen_off"), "Turning the screen off"); return True
        if re.fullmatch(r"(?:restart|reboot)(?: the| my)?(?: pc| computer| laptop| windows)?", c):
            r.step(True, await self.run(client, "restart"))
            r.undo.append({"action": "cancel_shutdown", "args": {}}); return True
        if re.fullmatch(r"(?:shut ?down|power off|turn off|switch off)(?: the| my)?(?: pc| computer| laptop| windows)?", c):
            r.step(True, await self.run(client, "shutdown"))
            r.undo.append({"action": "cancel_shutdown", "args": {}}); return True
        if re.fullmatch(r"(?:cancel|abort|stop) (?:the )?(?:shut ?down|restart|reboot)", c):
            r.step(True, await self.run(client, "cancel_shutdown")); return True

        # ---- shortcut keys
        for pat, key in KEY_WORDS:
            if re.fullmatch(pat, c):
                launcher.send_keys(launcher.KEYS[key][1])
                r.step(True, {"screenshot": "Screenshot saved to Pictures", "snip": "Snip opened",
                              "screen_record": "Screen recording toggled"}.get(key, launcher.KEYS[key][0])); return True

        # ---- media
        playing = bool(media.get("active"))
        if re.fullmatch(r"(?:pause|stop)(?: the)?(?: music| song| video| playback| it| playing| track)?", c):
            r.step(True, await self._media(client, "media_pause", "play_pause"), "Paused"); return True
        if re.fullmatch(r"(?:play|resume|continue|unpause|start)(?: the)?(?: music| song| video| playback| it| playing)?", c):
            r.step(True, await self._media(client, "media_play", "play_pause"), "Playing"); return True
        if re.fullmatch(r"(?:next|skip)(?: the)?(?: song| track| video| one| this)?|play the next (?:song|track|one)", c):
            r.step(True, await self._media(client, "media_next", "next"), "Next track"); return True
        if re.fullmatch(r"(?:previous|prev|last|go back)(?: song| track| video| one)?|play the (?:previous|last) (?:song|track|one)", c):
            r.step(True, await self._media(client, "media_prev", "prev"), "Previous track"); return True
        m = re.fullmatch(r"(?:skip|jump|go|fast forward|forward|rewind|back)(?: ahead| forward| back)?(?: by)? (\d+|[a-z ]+?) (second|minute)s?(?: back)?", c)
        if m and playing:
            by = number(m.group(1)) * (60 if m.group(2) == "minute" else 1)
            if re.search(r"rewind|back", c):
                by = -by
            await self.run(client, "media_skip", {"by": by})
            r.step(True, f"{'Back' if by < 0 else 'Forward'} {duration(abs(by))}"); return True
        if re.fullmatch(r"what(?:'s| is)(?: this| the)? (?:playing|song)(?: now)?|what song is (?:this|playing)|who (?:is )?sings? this", c):
            if not playing or not media.get("title"):
                r.answer("Nothing is playing on the PC."); return True
            who = f" by {media['artist']}" if media.get("artist") else ""
            r.answer(f"{media['title']}{who}, {'playing' if media.get('playing') else 'paused'} in {media.get('app') or 'an app'}.")
            return True

        # ---- search and play
        m = re.fullmatch(r"(?:search|look up|google|find)(?: on)?(?: the web| google| youtube)?(?: for)? (.+?)(?: on (youtube|google))?", c)
        if m and not c.startswith("find my"):
            where = "youtube" if "youtube" in c else "google"
            return self._search(r, m.group(1), where)
        m = re.fullmatch(r"play (.+?) on (youtube|spotify)", c) or re.fullmatch(r"play (.+)", c)
        if m:
            q = re.sub(r"^(my|some|the)\s+", "", m.group(1))
            where = m.group(2) if m.re.groups > 1 else None
            if where == "youtube" or (where is None and not self._find_app("spotify")):
                return self._search(r, q, "youtube")
            os.startfile("spotify:search:" + urllib.parse.quote(q))
            r.step(True, f"Searching Spotify for \"{q}\"", f"Looking for {q} in Spotify"); return True

        # ---- open and close
        m = re.fullmatch(r"(?:open|launch|start|run|bring up|go to)(?: up)?(?: the| my)? (.+?)(?: app| application| program| website| site)?", c)
        if m:
            return await self._open(client, r, m.group(1))
        m = re.fullmatch(r"(close|quit|exit|kill|end|force close)(?: the| my)? (.+?)(?: app| application| program| window)?", c)
        if m:
            return await asyncio.get_running_loop().run_in_executor(None, self._close, r, m.group(2), m.group(1) in ("kill", "force close"))

        # ---- questions about the PC
        return await self._question(c, r, stats, audio)

    # ---------------------------------------------------------------- helpers

    async def _level(self, client, r: Reply, what: str, before, level: int) -> bool:
        level = max(0, min(100, int(level)))
        await self.run(client, what, {"level": level})
        if what == "volume" and level > 0:
            self._cancel_unmute()
        r.step(True, f"{what.capitalize()} {level}%")
        if before is not None and int(before) != level:
            r.undo.append({"action": what, "args": {"level": int(before)}})
        return True

    async def _media(self, client, smtc_action: str, key_action: str) -> str:
        if self.agent.media and (self.agent.media.state or {}).get("active"):
            await self.run(client, smtc_action)
            return {"media_pause": "Paused", "media_play": "Playing", "media_next": "Next track",
                    "media_prev": "Previous track"}[smtc_action]
        return await self.run(client, key_action)

    def _search(self, r: Reply, q: str, where: str) -> bool:
        q = q.strip(" .?")
        url = ("https://www.youtube.com/results?search_query=" if where == "youtube" else "https://www.google.com/search?q=")
        os.startfile(url + urllib.parse.quote_plus(q))
        r.step(True, f"Searched {'YouTube' if where == 'youtube' else 'the web'} for \"{q}\"",
               f"Here's {'YouTube' if where == 'youtube' else 'Google'} for {q}")
        return True

    def _find_app(self, name: str):
        """The best launcher or Start-menu app for a spoken name, or None."""
        q = ALIASES.get(name, name)
        items = [{"name": x["name"], "app": x["app"]} for x in self.agent.cfg.get("apps", []) if x.get("app")]
        items += [{"name": x["name"], "app": x["id"]} for x in launcher.installed()]
        best, score = None, 0.0
        for it in items:
            n = norm(it["name"])
            short = norm(launcher.short_name(it["name"]))
            if q in (n, short):
                s = 1.0
            elif re.search(rf"\b{re.escape(q)}\b", n):
                s = 0.92 - 0.002 * len(n)  # prefer "Photoshop" over "Photoshop Elements Organizer"
            elif all(w in n.split() for w in q.split()):
                s = 0.85
            else:
                s = max(difflib.SequenceMatcher(None, q, n).ratio(), difflib.SequenceMatcher(None, q, short).ratio()) * 0.9
            if s > score:
                best, score = it, s
        return best if score >= 0.72 else None

    async def _open(self, client, r: Reply, what: str) -> bool:
        what = what.strip(" .?")
        m = re.fullmatch(r"(?:(\w+) )?(downloads|documents|desktop|pictures|photos|music|videos|home)(?: folder)?", what)
        if m and (m.group(1) in (None, "my", "the")):
            path = Path.home() / FOLDERS[m.group(2)]
            os.startfile(str(path))
            r.step(True, f"Opened {m.group(2).capitalize()}"); return True
        m = re.fullmatch(r"([a-z]) drive|drive ([a-z])", what)
        if m:
            letter = (m.group(1) or m.group(2)).upper()
            if not Path(f"{letter}:\\").exists():
                raise ValueError(f"There's no {letter}: drive")
            os.startfile(f"{letter}:\\")
            r.step(True, f"Opened {letter}: drive"); return True
        if re.fullmatch(r"[\w-]+(\.[\w-]+)+(/\S*)?", what):  # "github.com"
            os.startfile("https://" + what)
            r.step(True, f"Opened {what}"); return True
        loop = asyncio.get_running_loop()
        app = await loop.run_in_executor(None, self._find_app, what)
        if app:
            await loop.run_in_executor(None, launcher.launch, {"name": app["name"], "app": app["app"]})
            r.step(True, f"Opened {launcher.short_name(app['name'])}"); return True
        if what in SITES:
            os.startfile(SITES[what])
            r.step(True, f"Opened {what.capitalize()} in the browser"); return True
        r.step(False, f"No app called \"{what}\"", f"I couldn't find an app called {what}")
        return True

    def _close(self, r: Reply, what: str, force: bool) -> bool:
        what = what.strip(" .?")
        target = PROCS.get(what) or PROCS.get(ALIASES.get(what, "")) or re.sub(r"[^a-z0-9]", "", what)
        if len(target) < 2:
            return False
        me = {os.getpid(), *[p.pid for p in psutil.Process().parents()]}
        hits = []
        for p, info in procs.scan("name"):
            base = (info["name"] or "").lower().removesuffix(".exe")
            if p.pid in me or base in PROTECTED:
                continue
            if base == target or (len(target) >= 4 and base.startswith(target)):
                hits.append(p)
        if not hits:
            r.step(False, f"{what.capitalize()} isn't running"); return True
        for p in hits:
            subprocess.run(["taskkill", "/PID", str(p.pid)] + (["/F"] if force else []), creationflags=NO_WINDOW,
                           capture_output=True)
        r.step(True, f"Closed {what.capitalize()}" if not force else f"Ended {what.capitalize()}"); return True

    async def _question(self, c: str, r: Reply, s: dict, audio: dict) -> bool:
        a = self.agent
        cpu, gpu, mem, disk = s.get("cpu") or {}, s.get("gpu") or {}, s.get("mem") or {}, s.get("disk") or {}
        unit = "°"
        if re.search(r"what(?:'s| is)? (?:using|eating|hogging|slowing)|slowing (?:down )?(?:my |the )?(?:pc|computer)|"
                     r"(?:top|busiest|heaviest) (?:apps|processes|programs)|which (?:app|process|program)", c):
            by_mem = bool(re.search(r"memory|ram", c))
            rows = list((a.last_procs or {}).get("items") or [])
            if not rows:
                r.answer("I don't have the process list yet; ask again in a few seconds."); return True
            rows.sort(key=lambda x: x["mem"] if by_mem else x["cpu"], reverse=True)
            own = {os.getpid()}
            top = [x for x in rows if x["name"].lower() not in ("system idle process", "idle") and x.get("pid") not in own]
            if not by_mem:
                busy = [x for x in top if x["cpu"] >= 1]
                if not busy:
                    r.answer("Nothing much: the CPU is nearly idle."); return True
                top = busy
            top = top[:3]
            parts = [f"{pname(x['name'])} {gb(x['mem'])}" if by_mem else f"{pname(x['name'])} {x['cpu']:.0f}%" for x in top]
            r.answer(f"Most {'memory' if by_mem else 'CPU'}: " + ", ".join(parts) + "."); return True
        if re.search(r"\bgpu\b|graphics", c) and re.search(r"temp|hot|warm|cool|heat", c):
            t = gpu.get("temp")
            r.answer(f"The GPU is at {t:.0f}{unit}C{feel(t)}." if t is not None else "I can't read the GPU temperature on this PC.")
            return True
        if re.search(r"\bcpu\b|processor", c) and re.search(r"temp|hot|warm|cool|heat", c):
            t = cpu.get("temp")
            r.answer(f"The CPU is at {t:.0f}{unit}C{feel(t)}." if t is not None else
                     "I can't read the CPU temperature. Run LibreHardwareMonitor on the PC and I will.")
            return True
        if re.search(r"(?:how )?(?:hot|warm|temperature|temp)s?\b", c) and re.search(r"pc|computer|laptop|it|temps?$|temperatures?", c):
            bits = [f"CPU {cpu['temp']:.0f}{unit}C" if cpu.get("temp") is not None else None,
                    f"GPU {gpu['temp']:.0f}{unit}C" if gpu.get("temp") is not None else None]
            bits = [b for b in bits if b]
            r.answer(", ".join(bits) + "." if bits else "I can't read temperatures on this PC."); return True
        if re.search(r"\bgpu\b|graphics card", c):
            load = gpu.get("load")
            r.answer(f"The GPU is {load:.0f}% busy" + (f" at {gpu['temp']:.0f}{unit}C." if gpu.get("temp") is not None else ".")
                     if load is not None else "I can't read the GPU on this PC."); return True
        if re.search(r"\bcpu\b|processor|how busy", c):
            r.answer(f"The CPU is {cpu.get('load', 0):.0f}% busy" + (f" at {cpu['temp']:.0f}{unit}C." if cpu.get("temp") is not None else "."))
            return True
        if re.search(r"memory|\bram\b", c):
            if mem:
                r.answer(f"{gb(mem['used'])} of {gb(mem['total'])} memory in use ({mem['used'] / mem['total'] * 100:.0f}%).")
                return True
        if re.search(r"disk|storage|space|drive", c) and not c.startswith(("open", "show")):
            if disk:
                free = disk["total"] - disk["used"]
                r.answer(f"{gb(free)} free on {disk.get('name', 'C:')}, of {gb(disk['total'])}."); return True
        if re.search(r"battery|charge|charging|plugged", c):
            b = s.get("battery")
            r.answer(f"Battery {b['percent']:.0f}%, {'plugged in' if b.get('plugged') else 'on battery'}." if b else
                     "This PC has no battery."); return True
        if re.search(r"internet|network|download|upload|speed|bandwidth", c):
            n = s.get("net") or {}
            r.answer(f"Right now: {rate(n.get('down', 0))} down, {rate(n.get('up', 0))} up."); return True
        if re.search(r"up ?time|how long .*(?:on|running|up)|since (?:last )?(?:restart|boot)", c):
            r.answer(f"The PC has been on for {duration(s.get('uptime', 0), long=True)}."); return True
        if re.search(r"(?:what(?:'s| is)? the )?volume|how loud", c) and not re.search(r"\d", c):
            r.answer("Muted." if audio.get("muted") else f"Volume is {audio.get('volume', '?')}%."); return True
        if re.fullmatch(r"what(?:'s| is) the time|what time is it|time", c):
            r.answer(datetime.now().strftime("It's %I:%M %p.").lstrip("0").replace(" 0", " ")); return True
        if re.fullmatch(r"what(?:'s| is) the date|what day is (?:it|today)|(?:today'?s )?date", c):
            r.answer(datetime.now().strftime("It's %A, %B %d.").replace(" 0", " ")); return True
        if re.search(r"how(?:'s| is) (?:my |the )?(?:pc|computer|laptop)|(?:system )?status|health|how are (?:you|things)", c):
            bits = [f"CPU {cpu.get('load', 0):.0f}%" + (f" at {cpu['temp']:.0f}{unit}C" if cpu.get("temp") is not None else "")]
            if gpu.get("temp") is not None:
                bits.append(f"GPU {gpu['temp']:.0f}{unit}C")
            if mem:
                bits.append(f"memory {mem['used'] / mem['total'] * 100:.0f}%")
            if s.get("battery"):
                bits.append(f"battery {s['battery']['percent']:.0f}%")
            hot = max([t for t in (cpu.get("temp"), gpu.get("temp")) if t is not None] or [0])
            r.answer(("All good: " if hot < 85 and cpu.get("load", 0) < 85 else "Working hard: ") + ", ".join(bits) + ".")
            return True
        return False

    def _cancel_unmute(self):
        if self._unmute:
            self._unmute.cancel()
            self._unmute = None

    def _auto_unmute(self, client):
        self._unmute = None
        if (self.agent.audio.state() or {}).get("muted"):
            asyncio.ensure_future(self.run(client, "toggle_mute"))


# ---------------------------------------------------------------- text

def clean(text: str) -> str:
    t = text.lower().replace("’", "'").replace(" percent", "%").replace("per cent", "%")
    t = re.sub(r"[!?;:\"]", " ", t)
    t = re.sub(r"(?<!\d)\.(?!\w)", " ", t)  # sentence dots, not "github.com" or "2.5"
    t = re.sub(r"^(?:ok(?:ay)? |hey |hi )?(?:jarvis|deck|computer|pc)\b[, ]*", "", t.strip())
    t = re.sub(r"^(?:please |can you |could you |would you |will you |i want you to |i'd like you to |go ahead and |just )+", "", t.strip())
    t = re.sub(r"\s+(?:please|for me|now|right now|thanks|thank you)$", "", t.strip())
    return " ".join(t.split())


def split(text: str) -> list:
    parts = re.split(r"\s*(?:,|\band then\b|\bthen\b|\band also\b|\balso\b|\band\b)\s*", text)
    out = []
    for p in parts:
        p = re.sub(r"^(?:please |can you |could you |and )+", "", p.strip()).strip()
        if p:
            out.append(p)
    return out


def norm(name: str) -> str:
    return " ".join(re.sub(r"[^a-z0-9 ]", " ", name.lower()).split())


def number(word: str) -> float:
    word = (word or "").strip()
    if word.replace(".", "", 1).isdigit():
        return float(word)
    if word in NUM_WORDS:
        return NUM_WORDS[word]
    total = 0
    for w in word.split():
        total += NUM_WORDS.get(w, 0)
    if not total:
        raise ValueError(f"\"{word}\" isn't a number I know")
    return total


def duration(secs: float, long: bool = False) -> str:
    secs = int(secs)
    if secs >= 86400 and long:
        return f"{secs // 86400} days and {secs % 86400 // 3600} hours"
    if secs >= 3600:
        h, m = secs // 3600, secs % 3600 // 60
        return f"{h} hour{'s' if h != 1 else ''}" + (f" {m} min" if m else "")
    if secs >= 60:
        return f"{secs // 60} minute{'s' if secs // 60 != 1 else ''}"
    return f"{secs} seconds"


def gb(b: float) -> str:
    return f"{b / 1024 ** 3:.1f} GB" if b >= 1024 ** 3 else f"{b / 1024 ** 2:.0f} MB"


def rate(bps: float) -> str:
    return f"{bps / 1024 ** 2:.1f} MB/s" if bps >= 1024 ** 2 else f"{bps / 1024:.0f} KB/s"


# Windows' own process names, said the way people know them.
FRIENDLY = {
    "msmpeng": "Windows Defender", "msedge": "Edge", "msedgewebview2": "Edge WebView", "dwm": "the desktop compositor",
    "explorer": "File Explorer", "searchhost": "Windows Search", "svchost": "Windows services", "chrome": "Chrome",
    "firefox": "Firefox", "code": "VS Code", "system": "Windows", "memory compression": "Windows memory compression",
    "audiodg": "Windows audio", "spoolsv": "the print spooler", "tiworker": "Windows Update", "wmiprvse": "Windows management",
}


def pname(name: str) -> str:
    base = name[:-4] if name.lower().endswith(".exe") else name
    return FRIENDLY.get(base.lower(), base)


def feel(t) -> str:
    if t is None:
        return ""
    return ", that's hot" if t >= 88 else ", warm" if t >= 75 else ", nice and cool" if t < 55 else ""
