# String Deck

**Your Android phone, a live deck for your Windows PC.**

Stand an Android phone in landscape next to your PC and it becomes a deck for it: live stats, your apps with
their real icons, media and power controls, a voice assistant, the PC's own screen, and a timer that tracks
your hours. There is a native Android app, a small Python agent on the PC, and a Windows app to set it all up.

It's made for people who work at a desk: designers, 3D artists, developers and freelancers. It works over
Wi-Fi, the USB cable or [Tailscale](https://tailscale.com). The phone pairs with a 6-digit code, and nothing
leaves your network.

![Home: PC stats and your apps, arranged the way you work](docs/screenshots/home.png)

## What's new

- **Stream:** a page for live streams, a slide beside Home. Switch OBS scenes by their live pictures, go live (hold), record, save clips, mute the mic, mix the sound and show or hide what's in the scene. Put graphics on the picture: a Starting soon card with a countdown, Be right back, your name, a message, the song, PC stats, a score, and effects such as confetti and GG. More > **Stream only** turns the whole phone into a stream deck. See [Streaming](#streaming).
- **Your own keys:** Add key > *Make your own key*. A key can press any shortcut (tap it together, or press it once on the PC's keyboard), type text, open an app, file, folder or link, wait, and do PC actions like mute or lock, up to 20 steps in a row. Give it a name, one of 72 icons and a colour, a second tap (an on/off key) and a job for holding it. Sort keys into pages and swipe between them.
- **Save and share your keys:** all keys and pages go into one file in *Downloads\String Deck\Layouts*. Before you use a file someone sent you, the phone lists everything its keys open or type, and your current keys are saved first. Keys are stored as plain text, so keep passwords out of them.
- **Calls:** String Deck finds the call on your PC in any app or browser tab (Google Meet, Teams, Zoom, Discord, Slack, Webex and others). A chip in the top bar shows it, red when you're muted, and opens the call's own buttons: mic, camera, share, raise hand and leave (hold to confirm), each showing the call's real state. The phone presses the call's own buttons, so only that call is muted, never the PC's mic. It also shows which apps are using the mic or camera, and has a shortcut to the PC's screen.
- **Updates on the phone:** when a new version is on this GitHub page, the phone asks **Update now** or **Later**. It downloads the app, checks it against GitHub's checksum and opens Android's installer. The first time, Android asks you to allow String Deck to install apps. More > Updates shows what's new and turns the automatic check off.
- **Stable or Beta:** on More > Updates, pick **Stable** for finished versions only, or **Beta** to get new features first (they can have bugs). Betas are the pre-releases on the [Releases](../../releases) page, made from the `dev` branch; stable versions come from `main`. On the PC, run the installer of the same version.
- **Stays connected:** closing the Windows app leaves the agent running in the background (about 50 MB of memory, next to no CPU, and it rests while no phone is connected), so the phone keeps its connection. Turn that off in the app's settings to stop the agent with the window.
- **Bigger focus screen:** the time fills the phone from edge to edge, with small Pause, End (hold) and Leave buttons in the corner.
- **Focus:** a timer for your work, by client or project. See your hours and earnings, and send a CSV to the PC for invoices.
- **Home with controls:** the PC's readings share one slim strip, so there's room for sound, brightness and the call's mic, camera and leave buttons. Slide the sound card (or tap its tabs) to switch between the **PC's** volume and brightness and the **phone's** own. PC brightness sets the laptop's screen and external monitors that allow it (DDC/CI) together. The bigger readings are still there: Add tile > Ready-made.
- **Zoom inside the PC's apps:** on Screen, pinch zooms the canvas of the app under your fingers (Photoshop, Blender, Figma, a browser), one finger scrolls, and a three-finger pinch zooms the picture itself. *Gestures* swaps them.
- **Power saver:** after 10 minutes without a touch the phone goes black, with just the time, the temperatures and the mute and pause buttons. More > Power saver sets the time.
- **Your own wallpaper layout:** move and resize the clock, date, music and PC stats anywhere on the page under Home: Customise > Move on the screen.
- **The page under Home:** swipe up for a big clock over a wallpaper you pick, with what's playing and the PC's stats.
- **Clock and timer fonts:** the big clock under Home and the Focus timer each pick their own font: Digital (an LCD, its unlit segments glowing faintly), Pixel or Clean. Under Home it's in Customise; on Focus, the Aa button. Every other screen stays in the clean font.
- **Redesigned page under Home and Focus:** a big LCD clock with ticking seconds and LED gauges for the PC; a Focus timer as big as the card, an LED progress bar and the week in LED columns.
- **String wallpapers:** shuffle for a new pattern of glowing strings (one orb, two, or long waves), in seven colour sets on eight backgrounds.
- **Voice assistant:** talk or type to control the PC. It runs offline, answers out loud and can undo. No cloud, no API key.
- **The PC's screen on the phone (test build):** live, about 50 ms behind, with touch, trackpad and keyboard.

<table>
<tr>
<td width="50%"><img src="docs/screenshots/stream-live.png" alt="Stream page: the live picture, scenes and buttons"><br><sub>Stream: what viewers see, your scenes and the live buttons</sub></td>
<td width="50%"><img src="docs/screenshots/stream-graphics.png" alt="Stream graphics: cards, panels and effects"><br><sub>Graphics: cards, panels and effects on the picture</sub></td>
</tr>
<tr>
<td width="50%"><img src="docs/screenshots/focus.png" alt="Focus timer beside the week's hours and earnings"><br><sub>Focus: a block running beside the last 7 days' hours and earnings</sub></td>
<td width="50%"><img src="docs/screenshots/focus-screen.png" alt="Full-screen focus view"><br><sub>The focus view: the time across the whole phone, with small Pause, End and Leave buttons</sub></td>
</tr>
<tr>
<td width="50%"><img src="docs/screenshots/ambient.png" alt="The page under Home with flowing strings"><br><sub>Under Home: a big clock over slow strings, with PC stats</sub></td>
<td width="50%"><img src="docs/screenshots/strings.png" alt="String wallpaper colours and background"><br><sub>Shuffle for a new string pattern, then pick its colours and background</sub></td>
</tr>
<tr>
<td width="50%"><img src="docs/screenshots/apps.png" alt="Apps page"><br><sub>Apps: open PC apps and shortcut keys with one tap</sub></td>
<td width="50%"><img src="docs/screenshots/windows-layout.png" alt="Windows app: Layout designer"><br><sub>The Windows app: drag the phone's Home tiles around a live preview</sub></td>
</tr>
<tr>
<td width="50%"><img src="docs/screenshots/own-keys.png" alt="Keys with colours on two pages"><br><sub>Your own keys: colours, on/off keys that light up, and pages to swipe between</sub></td>
<td width="50%"><img src="docs/screenshots/key-editor.png" alt="Key editor with a list of steps"><br><sub>The key editor: steps for a tap, a second tap and a hold</sub></td>
</tr>
</table>

## Focus: time tracking for freelancers

Keep track of the work you do and what to bill for it. Focus puts a timer on the phone beside your PC,
logs every session and turns the hours into a CSV you can invoice from.

- Add clients or projects, each with an hourly rate and a currency.
- Count up, or pick a 25, 50 or 90-minute block with a progress ring. Pause, stop, or take a 5-minute break.
- Go full screen: black, with the time as big as the phone allows. Pause, End (hold) and Leave are small buttons in the corner. It can turn on the phone's Do Not Disturb
  while you work (Android asks you once to allow it).
- The running timer shows in the top bar on every page, and keeps going if the app is closed.
- See today's time, a 7-day bar chart, and hours and earnings per project.
- Delete a session you didn't mean to log, with Undo.
- Send the whole log to the PC as a CSV (Project, Date, Start, End, Hours, Rate, Amount). It lands in
  `Downloads\String Deck`. Everything else stays on the phone.

## Streaming

1. Install [OBS Studio](https://obsproject.com) (28 or newer) on the PC and set up your scenes and account there.
2. Open **Stream** on the phone: a swipe beside Home, or More > Stream only. The first time, tap **Turn it on and open OBS**
   (with OBS closed), or in OBS choose Tools > WebSocket Server Settings > Enable WebSocket server. String Deck reads the port
   and password from OBS's own settings on the PC, so there's nothing to type.
3. On **Graphics**, tap a graphic or an effect. The first tap in a scene adds the graphics to it in OBS, as a transparent source on top.

The graphics are a transparent web page that only this PC can open (`http://127.0.0.1:8767/`), so they also work in any
streaming app with a browser source. **Clips** uses OBS's replay buffer: turn it on in OBS under Settings > Output.
Chat, alerts and stream markers need a sign-in to Twitch or YouTube and aren't here yet.

## What's in it

- **Native Android app** (Kotlin, Jetpack Compose). Full screen, landscape, always on, built for OLED.
  Home is a bento grid of tiles: hold one and drag it somewhere else, or drag its corner to make it bigger.
- **Windows app** (WinUI 3, Fluent 2) to set everything up and style the deck: theme, colours, background,
  corners, type, the menu style, your apps, pages and screen behaviour. Arrange the phone's Home by dragging its
  tiles around a live preview, and your phone changes as you drag.
- **Small PC agent** (Python) that reads the sensors and runs the controls.
- Open any app on the PC with one tap, like a Stream Deck. Copy text between phone and PC, send files from the
  phone, see the other PCs on your network and wake them. Lock, sleep, change the volume, control what's
  playing, dim the screen or end processes.
- Nothing leaves your network. The phone has to be paired with a 6-digit code before it can do anything,
  and only the app on the PC itself can change settings.

## Quick start

### 1. On the PC (Windows 10 version 2004 or later, 64-bit)

Download `StringDeck-Setup-<version>.exe` from [Releases](../../releases) and run it. It installs for your user
only (no admin prompt) and brings the agent with its own Python, so nothing else is needed. String Deck then runs
the agent in the background, and its **Overview** shows the pairing code and the PC's address.
When Windows Firewall asks, allow **private networks** so the phone can reach the PC over Wi-Fi.
Remote screen also needs [ffmpeg](https://ffmpeg.org) on the PATH (`winget install Gyan.FFmpeg`).

Without the Windows app, you can run just the agent:

```powershell
git clone https://github.com/namishkashyap/string-deck
cd string-deck\agent
.\start-agent.bat
```

**CPU temperature:** Windows doesn't give CPU temperature to normal programs. Install and run
[LibreHardwareMonitor](https://github.com/LibreHardwareMonitor/LibreHardwareMonitor) (as administrator, it can
start with Windows) and String Deck picks up the real CPU package temperature, clocks and GPU readings from it.
Without it, the dock shows CPU load instead, plus GPU temperature on NVIDIA cards.

### 2. On the phone

Install the APK from [Releases](../../releases) (or build it, below), open **String Deck**, pick your PC from the
list and choose **Yes** in the question that appears on the PC, or enter the pairing code.

**Over USB instead of Wi-Fi:** with USB debugging on, run `adb reverse tcp:8765 tcp:8765` on the PC, then tap
"Use the USB cable instead" in the app.

**Keep the phone on:** Developer options → *Stay awake* (screen stays on while charging), or
`adb shell settings put global stay_on_while_plugged_in 7`.

## The Windows app

| Page | What you set |
|---|---|
| Overview | Agent status, pairing code (copy or make a new one), addresses, connected phones, live readings, preview |
| Appearance | Theme (Bento, Fluent, Phosphor, Ice, Amber, Midnight, Paper), match the Windows accent, every colour including a second accent, solid, gradient or aurora background, corner roundness, font, fixed-width numbers, text size |
| Layout | A drag-and-drop designer for Home: drag tiles to move them, drag a corner to resize, × to remove, add tiles (big reading, CPU, GPU, memory, disk, network, battery, volume, up time, this PC, a slim strip of every reading, sound and brightness for the PC and the phone, meeting buttons, clock, apps, buttons, now playing), grid size. Also what the big reading shows, number or dial, history graph, the buttons tile, keys in a row, pages, menu style (side bar, slim side bar, floating pill, tabs along the top), menu side, clock, spacing |
| Apps | The phone's app keys as a grid: drag a key to reorder, click it to rename it or change what it opens, × to remove. Search the apps installed on this PC (Store apps too), add shortcut keys (screen record, snip, screenshot, task view, Game Bar, emoji…) or any file, folder or link. Keys you made on the phone show here too, to move, rename or remove |
| Screen and connection | Update speed (up to 4 a second), °C or °F, warm and hot limits, dim timeout, burn-in protection, clipboard to the phone, start the agent with Windows |

Every change is saved and reaches the phone at once. There is no Save button.

## What the phone shows

| Screen | Shows | Controls |
|---|---|---|
| Home | Tiles you arrange yourself (up to 6 × 4): a big reading with a 90-second graph, the other readings, this PC and your first apps; now playing, the assistant, quick keys and a clock can be added | Hold a tile to arrange: drag to move, drag the corner to resize, × to remove, Add tile |
| Page under Home | Swipe up from Home: a big clock and date over a wallpaper you pick (a glow, slow strings you can shuffle and colour, a photo from the phone or the PC's own desktop picture), with what's playing and one line of PC stats | Customise: wallpaper, string pattern, string colours and background, dim, blur, thin or bold clock, what shows. Kept on the phone |
| Assistant | Tap the string orb (top bar or Home) and talk, or type: "mute for an hour", "open VS Code and Chrome", "what's using the CPU?", "how hot is the GPU?", "set volume to 30", "take a screenshot", "play lo-fi", "lock the PC" | Says the answer aloud (turn it off in the overlay); Undo for volume, brightness, mute and restart. Runs offline on the PC: no account, no cloud, no API key |
| Apps | Your apps and keys with their real icons, plus the latest clipboard | Tap to open on the PC; hold and drag to reorder; tap a key while arranging to edit it; add any installed app, or a key you made yourself, from the phone; swipe between pages of keys; keys with a second job do it when held |
| Controls | Now playing: what any app on the PC is playing (Spotify, YouTube in a browser, VLC…) with album art and a live scrubber; volume, brightness | Play, pause, skip, ±10 s, drag to seek, switch between apps; open apps, lock, sleep, restart and shut down (hold to confirm, 10 s to cancel) |
| Focus | A timer and time log for your work: today, the last 7 days, hours and earnings per project | Pick a project and a length, start, pause, stop, break, full screen with Do Not Disturb, delete with Undo, send the log to the PC as a CSV |
| Stream | The picture viewers get with time, bitrate and dropped frames; your OBS scenes as live pictures; the sound sources and what's in the scene | Switch scenes, go live and end (hold), record, clips, OBS's virtual camera, mute, volume, show and hide sources, graphics and effects, edit their text |
| Screen (test build) | A PC monitor, live (about 50 ms behind, ~50 fps on Wi-Fi) | Tap or trackpad mouse, one-finger scroll, pinch to zoom in the PC's app, three fingers to zoom the picture, hold for right-click, hold and move to drag, typing, shortcut keys; needs ffmpeg 7.1+ on the PC. See [docs/SCREEN-TEST.md](docs/SCREEN-TEST.md) |
| Clipboard | What you copied on the PC, newest first | Copy it to the phone, send the phone's clipboard or typed text to the PC (and paste it there), send files and photos |
| More › Processes | Busiest processes | End task (hold to confirm) |
| Phone's media controls | The PC's track in the notification shade and on the lock screen, with art | Play, pause, skip and seek from there or with headphone buttons |
| More › PCs | This PC's model, Windows version, processor, graphics, memory, address, latency; other PCs on the network | Switch PC, pair a new one, Wake-on-LAN |

**Send to PC from any app:** share a file, photo or link to **String Deck** in Android's share sheet. Files land in
`Downloads\String Deck` on the PC; links open in the PC's browser.

**Clipboard and privacy:** the agent keeps the last 20 texts you copied, in memory only, and sends them to your
paired phone and nowhere else. Copies that password managers mark as private are never sent. Turn it off,
or let the phone copy each one straight away, under *Screen and connection*.

## Build it yourself

**Android** (JDK 17, Android SDK platform 35):

```powershell
cd android
.\gradlew.bat assembleDebug
adb install -r app\build\outputs\apk\debug\app-debug.apk
```

To send an update to phones: raise `versionCode` and `versionName` in `android/app/build.gradle.kts`, then publish a
GitHub release tagged `v<versionName>` with the APK attached. Sign it with the same key as the last release, or Android
won't install it over the old app. Drafts and pre-releases are not offered.

**Windows app** (.NET 10 SDK; no Visual Studio needed):

```powershell
cd windows\StringDeck
dotnet build -c Debug -p:Platform=x64
.\bin\x64\Debug\net10.0-windows10.0.22621.0\win-x64\StringDeck.exe
```

Run from the repository, it finds `agent\` by itself. `StringDeck.exe --page appearance` opens straight on a page.

**Installer:** `powershell -ExecutionPolicy Bypass -File windows\tools\make-installer.ps1` publishes the app, adds
the agent with the embeddable Python and its packages, and packs `windows\publish\StringDeck-Setup-<version>.exe`
with Inno Setup (both downloaded on the first run; needs Python 3.13 and the .NET SDK).

## Design

Both apps follow Microsoft's Fluent 2 design system: neutral surfaces, the accent only for selection and
switched-on states, 1 px strokes instead of shadows, a 4 px grid and the Fluent type ramp. The tokens and the
rules are in [docs/DESIGN.md](docs/DESIGN.md).

## Protocol

The apps and the agent speak JSON over a WebSocket on port 8765; see the top of
[agent/stringdeck/server.py](agent/stringdeck/server.py). Discovery is a UDP broadcast of `STRINGDECK_DISCOVER` on
port 8766. The dock's look and layout travel as `{"type":"dock","config":{...}}`, defined in
[agent/stringdeck/dockconfig.py](agent/stringdeck/dockconfig.py). Anything that speaks this protocol can be a client
(a tablet, an e-ink display, a web page). The assistant is the `assistant` action (`{"text": "..."}`); its
commands are matched by [agent/stringdeck/assistant.py](agent/stringdeck/assistant.py), so adding one is a few lines of Python.

## Roadmap

- Twitch and YouTube chat, alerts and markers on the Stream page
- Home-screen widget and alerts ("CPU over 90 °C")
- Per-app volume and folders of keys
- "Play on PC" for links and phone videos, and watching PC videos on the phone
- Profiles that switch keys with the app in front on the PC
- Linux and macOS agents

## License

MIT. The bundled fonts are under the SIL Open Font License: IBM Plex, DSEG7 (keshikan) and Departure Mono (Helena
Zhang); their licences are in [docs/licenses](docs/licenses).
