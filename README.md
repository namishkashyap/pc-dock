# PC Dock

Turn an Android phone into a live dock for your Windows PC. Stand the phone next to your PC and see its
temperature, load, memory, disk, network and battery at a glance. Open any app on the PC with one tap, like a
Stream Deck with the apps' real icons. Copy text between phone and PC, send files from the phone, see the
other PCs on your network and wake them. And tap to lock, sleep, change the volume, control music, dim the
screen or end processes.

- **Windows app** (WinUI 3, Fluent 2) to set everything up and style the dock: theme, colours, background,
  corners, type, the menu style, your apps, pages and screen behaviour. Arrange the phone's Home by dragging its
  tiles around a live preview, and your phone changes as you drag.
- **Native Android app** (Kotlin, Jetpack Compose). Full screen, landscape, always on, built for OLED.
  Home is a bento grid of tiles: hold one and drag it somewhere else, or drag its corner to make it bigger.
- **Small PC agent** (Python) that reads the sensors and runs the controls.
- Works over **Wi-Fi** (the phone finds the PC by itself), over the **USB cable**, or from anywhere with
  [Tailscale](https://tailscale.com).
- Nothing leaves your network. The phone has to be paired with a 6-digit code before it can do anything,
  and only the app on the PC itself can change settings.

![The dock on a phone](docs/screenshots/home.png)
![Your apps, one tap each](docs/screenshots/apps.png)
![Floating menu and a dial for the big reading](docs/screenshots/floating-dial.png)
![Controls](docs/screenshots/controls.png)
![The Windows app: pick the phone's apps](docs/screenshots/windows-apps.png)
![The Windows app: appearance](docs/screenshots/windows-appearance.png)

## Quick start

### 1. On the PC (Windows 10 version 2004 or later, Python 3.10+ on PATH)

Download `PCDock-windows-x64.zip` from [Releases](../../releases), unzip it anywhere and run **PCDock.exe**.
The first time, it sets up the agent's Python environment in a window (a minute or so). After that the
agent runs in the background, and the app's **Overview** shows the pairing code and the PC's address.
When Windows Firewall asks, allow **private networks** so the phone can reach the PC over Wi-Fi.

Without the Windows app, you can run just the agent:

```powershell
git clone https://github.com/namishkashyap/pc-dock
cd pc-dock\agent
.\start-agent.bat
```

**CPU temperature:** Windows doesn't give CPU temperature to normal programs. Install and run
[LibreHardwareMonitor](https://github.com/LibreHardwareMonitor/LibreHardwareMonitor) (as administrator, it can
start with Windows) and PC Dock picks up the real CPU package temperature, clocks and GPU readings from it.
Without it, the dock shows CPU load instead, plus GPU temperature on NVIDIA cards.

### 2. On the phone

Install the APK from [Releases](../../releases) (or build it, below), open **PC Dock**, pick your PC from the
list and enter the pairing code.

**Over USB instead of Wi-Fi:** with USB debugging on, run `adb reverse tcp:8765 tcp:8765` on the PC, then tap
"Use the USB cable instead" in the app.

**Keep the phone on:** Developer options → *Stay awake* (screen stays on while charging), or
`adb shell settings put global stay_on_while_plugged_in 7`.

## The Windows app

| Page | What you set |
|---|---|
| Overview | Agent status, pairing code (copy or make a new one), addresses, connected phones, live readings, preview |
| Appearance | Theme (Bento, Fluent, Phosphor, Ice, Amber, Midnight, Paper), match the Windows accent, every colour including a second accent, solid, gradient or aurora background, corner roundness, font, fixed-width numbers, text size |
| Layout | A drag-and-drop designer for Home: drag tiles to move them, drag a corner to resize, × to remove, add tiles (big reading, CPU, GPU, memory, disk, network, battery, volume, up time, this PC, clock, apps, buttons, now playing), grid size. Also what the big reading shows, number or dial, history graph, the buttons tile, keys in a row, pages, menu style (side bar, slim side bar, floating pill, tabs along the top), menu side, clock, spacing |
| Apps | The phone's app keys as a grid: drag a key to reorder, click it to rename it or change what it opens, × to remove. Search the apps installed on this PC (Store apps too), add shortcut keys (screen record, snip, screenshot, task view, Game Bar, emoji…) or any file, folder or link |
| Screen and connection | Update speed (up to 4 a second), °C or °F, warm and hot limits, dim timeout, burn-in protection, clipboard to the phone, start the agent with Windows |

Every change is saved and reaches the phone at once. There is no Save button.

## What the phone shows

| Screen | Shows | Controls |
|---|---|---|
| Home | Tiles you arrange yourself (up to 6 × 4): a big reading with a 90-second graph, the other readings, this PC and your first apps; now playing, the assistant, quick keys and a clock can be added | Hold a tile to arrange: drag to move, drag the corner to resize, × to remove, Add tile |
| Page under Home | Swipe up from Home: a big clock and date over a wallpaper you pick (a glow, slow strings, a photo from the phone or the PC's own desktop picture), with what's playing and one line of PC stats | Customise: wallpaper, dim, blur, thin or bold clock, what shows. Kept on the phone |
| Assistant | Tap the string orb (top bar or Home) and talk, or type: "mute for an hour", "open VS Code and Chrome", "what's using the CPU?", "how hot is the GPU?", "set volume to 30", "take a screenshot", "play lo-fi", "lock the PC" | Says the answer aloud (turn it off in the overlay); Undo for volume, brightness, mute and restart. Runs offline on the PC: no account, no cloud, no API key |
| Apps | Your apps and keys with their real icons, plus the latest clipboard | Tap to open on the PC; hold and drag to reorder; tap a key while arranging to edit it; add any installed app from the phone |
| Controls | Now playing: what any app on the PC is playing (Spotify, YouTube in a browser, VLC…) with album art and a live scrubber; volume, brightness | Play, pause, skip, ±10 s, drag to seek, switch between apps; open apps, lock, sleep, restart and shut down (hold to confirm, 10 s to cancel) |
| Screen (test build) | A PC monitor, live (about 50 ms behind, ~50 fps on Wi-Fi) | Tap or trackpad mouse, scroll, pinch to zoom, typing, shortcut keys; needs ffmpeg 7.1+ on the PC. See [docs/SCREEN-TEST.md](docs/SCREEN-TEST.md) |
| Clipboard | What you copied on the PC, newest first | Copy it to the phone, send the phone's clipboard or typed text to the PC (and paste it there), send files and photos |
| More › Processes | Busiest processes | End task (hold to confirm) |
| Phone's media controls | The PC's track in the notification shade and on the lock screen, with art | Play, pause, skip and seek from there or with headphone buttons |
| More › PCs | This PC's model, Windows version, processor, graphics, memory, address, latency; other PCs on the network | Switch PC, pair a new one, Wake-on-LAN |

**Send to PC from any app:** share a file, photo or link to **PC Dock** in Android's share sheet. Files land in
`Downloads\PC Dock` on the PC; links open in the PC's browser.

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

**Windows app** (.NET 10 SDK; no Visual Studio needed):

```powershell
cd windows\PcDock
dotnet build -c Debug -p:Platform=x64
.\bin\x64\Debug\net10.0-windows10.0.22621.0\win-x64\PCDock.exe
```

Run from the repository, it finds `agent\` by itself. `PCDock.exe --page appearance` opens straight on a page.

## Design

Both apps follow Microsoft's Fluent 2 design system: neutral surfaces, the accent only for selection and
switched-on states, 1 px strokes instead of shadows, a 4 px grid and the Fluent type ramp. The tokens and the
rules are in [docs/DESIGN.md](docs/DESIGN.md).

## Protocol

The apps and the agent speak JSON over a WebSocket on port 8765; see the top of
[agent/pcdock/server.py](agent/pcdock/server.py). Discovery is a UDP broadcast of `PCDOCK_DISCOVER` on
port 8766. The dock's look and layout travel as `{"type":"dock","config":{...}}`, defined in
[agent/pcdock/dockconfig.py](agent/pcdock/dockconfig.py). Anything that speaks this protocol can be a client
(a tablet, an e-ink display, a web page). The assistant is the `assistant` action (`{"text": "..."}`); its
commands are matched by [agent/pcdock/assistant.py](agent/pcdock/assistant.py), so adding one is a few lines of Python.

## Roadmap

- Home-screen widget and alerts ("CPU over 90 °C")
- Per-app volume and folders of keys
- "Play on PC" for links and phone videos, and watching PC videos on the phone
- Profiles that switch keys with the app in front on the PC
- Linux and macOS agents
- An installer, and the agent bundled without needing Python

## License

MIT
