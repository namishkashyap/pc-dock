"""Now Playing: what any app on the PC is playing, from Windows' system media controls (the same source as the
volume flyout), with album art and remote control. Works with Spotify, browsers (YouTube, Netflix...), VLC,
Media Player and anything else that reports to Windows.

Messages (to dock clients):
  {"type":"media","active":true,"app":"Spotify","title","artist","album","playing":true,"pos":61.2,"dur":215.0,
   "at":<PC time ms when pos was true>,"rate":1.0,"canSeek","canNext","canPrev","canPlayPause","art":"<key>"|null,
   "sessions":[{"id","app","title","current"}]}
  {"type":"media_art","key","mime","data":base64}   once per new picture
Commands: media_toggle, media_play, media_pause, media_next, media_prev, media_seek{pos seconds},
          media_skip{by seconds}, media_select{id}
"""
import asyncio
import base64
import hashlib
import threading
import time

try:
    from winrt.windows.media.control import (
        GlobalSystemMediaTransportControlsSessionManager as Manager,
        GlobalSystemMediaTransportControlsSessionPlaybackStatus as Status,
    )
    from winrt.windows.storage.streams import Buffer, InputStreamOptions
    AVAILABLE = True
except ImportError:  # the winrt packages aren't installed: Now Playing stays empty
    AVAILABLE = False

TICKS = 10_000_000  # Windows time spans are in 100 ns ticks

# Friendly names for the app ids Windows reports.
NAMES = {
    "spotify": "Spotify", "chrome": "Chrome", "msedge": "Edge", "firefox": "Firefox", "308046b0af4a39cb": "Firefox",
    "brave": "Brave", "opera": "Opera", "vlc": "VLC", "microsoft.zunemusic": "Media Player",
    "microsoft.zunevideo": "Films & TV", "microsoft.media.player": "Media Player", "mpv": "mpv",
    "foobar2000": "foobar2000", "musicbee": "MusicBee", "itunes": "iTunes", "applemusic": "Apple Music",
    "discord": "Discord", "telegram": "Telegram", "whatsapp": "WhatsApp", "python": "Python", "pythonw": "Python",
}


def app_name(aumid: str) -> str:
    raw = (aumid or "").split("!")[-1]
    base = raw.rsplit("\\", 1)[-1]
    if base.lower().endswith(".exe"):
        base = base[:-4]
    key = base.lower()
    for k, v in NAMES.items():
        if key == k or key.startswith(k + "_") or key.startswith(k + "."):
            return v
    if "." in base:  # Store app ids look like Company.AppName_hash
        base = base.split("_")[0].split(".")[-1]
    return base[:1].upper() + base[1:] if base else "An app"


def _secs(span) -> float:
    try:
        return span.total_seconds()
    except AttributeError:
        return (span or 0) / TICKS


class MediaWatcher(threading.Thread):
    """Polls the media sessions on its own thread and event loop. on_state(dict) and on_art(dict) are called from
    this thread whenever something the phone shows changes."""

    def __init__(self, on_state, on_art):
        super().__init__(daemon=True, name="media")
        self.on_state, self.on_art = on_state, on_art
        self.loop = asyncio.new_event_loop()
        self.state = {"type": "media", "active": False, "sessions": []}
        self.art = None          # the last media_art message
        self._art_for = None     # (app, title, artist) the art belongs to
        self._pick = None        # session id the phone chose, or None for Windows' current one
        self._manager = None
        self._sent = None
        self._sent_at = 0.0
        self._seek = None        # (target pos, time.time() of the seek): some players report the old position for a while

    def run(self):
        if not AVAILABLE:
            return
        asyncio.set_event_loop(self.loop)
        self.loop.run_until_complete(self._main())

    async def _main(self):
        while True:
            try:
                if self._manager is None:
                    self._manager = await Manager.request_async()
                await self._poll()
            except Exception as e:
                print(f"[media] {e.__class__.__name__}: {e}")
                self._manager = None
                await asyncio.sleep(3)
            await asyncio.sleep(0.5)

    def _sessions(self):
        out = []
        for s in self._manager.get_sessions():
            out.append(s)
        return out

    def _session(self):
        sessions = self._sessions()
        if self._pick:
            for s in sessions:
                if s.source_app_user_model_id == self._pick:
                    return s, sessions
            self._pick = None
        cur = self._manager.get_current_session()
        return (cur or (sessions[0] if sessions else None)), sessions

    async def _poll(self):
        s, sessions = self._session()
        if s is None:
            state = {"type": "media", "active": False, "sessions": []}
            self._publish(state, force=False)
            return
        props = await s.try_get_media_properties_async()
        tl = s.get_timeline_properties()
        pb = s.get_playback_info()
        ctl = pb.controls
        playing = pb.playback_status == Status.PLAYING
        rate = pb.playback_rate or 1.0
        start, end = _secs(tl.start_time), _secs(tl.end_time)
        pos = _secs(tl.position) - start
        dur = max(0.0, end - start)
        # Windows reports the position when it last changed; while playing, add the time since then.
        try:
            updated = tl.last_updated_time.timestamp()
            if playing and 0 < updated <= time.time():
                pos += (time.time() - updated) * rate
        except (AttributeError, OSError, ValueError, OverflowError):
            pass
        if self._seek:
            target, when = self._seek
            expected = target + ((time.time() - when) * rate if playing else 0)
            if abs(pos - expected) < 2 or time.time() - when > 10:
                self._seek = None  # the player caught up (or never will)
            else:
                pos = expected
        if dur:
            pos = min(max(pos, 0.0), dur)
        app = app_name(s.source_app_user_model_id)
        title, artist, album = props.title or "", props.artist or "", props.album_title or ""
        names = []
        for x in sessions:
            names.append({"id": x.source_app_user_model_id, "app": app_name(x.source_app_user_model_id),
                          "current": x.source_app_user_model_id == s.source_app_user_model_id})
        ident = (s.source_app_user_model_id, title, artist)
        if ident != self._art_for:
            self._art_for = ident
            self.art = await self._read_art(props.thumbnail) if props.thumbnail else None
            if self.art:
                self.on_art(self.art)
        state = {
            "type": "media", "active": True, "id": s.source_app_user_model_id, "app": app,
            "title": title, "artist": artist, "album": album, "playing": playing, "status": int(pb.playback_status),
            "pos": round(pos, 2), "dur": round(dur, 2), "at": int(time.time() * 1000), "rate": rate,
            "canSeek": bool(ctl.is_playback_position_enabled) and dur > 0,
            "canNext": bool(ctl.is_next_enabled), "canPrev": bool(ctl.is_previous_enabled),
            "canPlayPause": bool(ctl.is_play_pause_toggle_enabled or ctl.is_play_enabled or ctl.is_pause_enabled),
            "art": self.art["key"] if self.art else None, "sessions": names,
        }
        self._publish(state)

    def _publish(self, state, force=True):
        """Send when anything but the clock moved, when the position jumped (a seek), and every 5 s while playing
        to keep the phone's clock in step."""
        old = self._sent
        changed = old is None or {k: v for k, v in state.items() if k not in ("pos", "at")} != \
            {k: v for k, v in old.items() if k not in ("pos", "at")}
        jumped = False
        if not changed and state.get("active") and old.get("active"):
            expected = old["pos"] + ((state["at"] - old["at"]) / 1000 * old["rate"] if old["playing"] else 0)
            jumped = abs(expected - state["pos"]) > 1.5
        stale = state.get("playing") and time.time() - self._sent_at > 5
        if changed or jumped or stale:
            self._sent, self._sent_at = state, time.time()
            self.state = state
            self.on_state(state)

    async def _read_art(self, ref):
        try:
            stream = await ref.open_read_async()
            size = int(stream.size)
            if not size or size > 4 * 2**20:
                return None
            buf = Buffer(size)
            got = await stream.read_async(buf, size, InputStreamOptions.READ_AHEAD)
            data = bytes(got)
            mime = stream.content_type or "image/jpeg"
        except Exception as e:
            print(f"[media] no album art: {e}")
            return None
        return {"type": "media_art", "key": hashlib.sha1(data).hexdigest()[:12], "mime": mime,
                "data": base64.b64encode(data).decode()}

    # ---------- commands (from the agent's loop) ----------

    def command(self, action: str, args: dict) -> str:
        if not AVAILABLE:
            raise RuntimeError("Now Playing needs the winrt packages on the PC")
        fut = asyncio.run_coroutine_threadsafe(self._command(action, args), self.loop)
        return fut.result(5)

    async def _command(self, action, args):
        if self._manager is None:
            raise RuntimeError("Windows media controls aren't ready")
        if action == "media_select":
            self._pick = str(args.get("id") or "") or None
            self._sent = None
            await self._poll()
            return "Switched"
        s, _ = self._session()
        if s is None:
            raise RuntimeError("Nothing is playing on the PC")
        if action == "media_toggle":
            ok = await s.try_toggle_play_pause_async()
        elif action == "media_play":
            ok = await s.try_play_async()
        elif action == "media_pause":
            ok = await s.try_pause_async()
        elif action == "media_next":
            ok = await s.try_skip_next_async()
        elif action == "media_prev":
            ok = await s.try_skip_previous_async()
        elif action in ("media_seek", "media_skip"):
            st = self.state
            if action == "media_seek":
                target = float(args.get("pos", 0))
            else:
                now = st.get("pos", 0) + ((time.time() * 1000 - st.get("at", 0)) / 1000 if st.get("playing") else 0)
                target = now + float(args.get("by", 0))
            if st.get("dur"):
                target = min(max(target, 0.0), st["dur"] - 0.5)
            start = _secs(s.get_timeline_properties().start_time)
            target = max(0.0, target)
            ok = await s.try_change_playback_position_async(int((start + target) * TICKS))
            if ok:
                self._seek = (target, time.time())
        else:
            raise ValueError(f"Unknown media action {action}")
        await asyncio.sleep(0.15)
        self._sent = None  # send the new state at once
        await self._poll()
        if not ok:
            raise RuntimeError(f"{self.state.get('app', 'The app')} didn't accept that")
        return None
