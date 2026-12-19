# PC Dock

Turn an Android phone into a live dock for your Windows PC. Stand the phone next to your PC and see its
temperature, load, memory, disk, network and battery at a glance. Open any app on the PC with one tap, like a
Stream Deck with the apps' real icons. Copy text between phone and PC, send files from the phone, see the
other PCs on your network and wake them. And tap to lock, sleep, change the volume, control music, dim the
screen, end processes or start and stop Docker containers.

- **Windows app** (WinUI 3, Fluent 2) to set everything up and style the dock: theme, colours, background,
  corners, type, what the home screen shows, the menu style, your apps, pages and screen behaviour. A live preview
  shows the result, and your phone changes as you click.
- **Native Android app** (Kotlin, Jetpack Compose). Full screen, landscape, always on, built for OLED,
  in the same Fluent 2 design, following your Windows accent colour.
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
| Appearance | Theme (Fluent, Phosphor, Ice, Amber, Midnight, Paper), match the Windows accent, every colour, solid or gradient background, corner roundness, font, fixed-width numbers, text size |
| Layout | The big reading (CPU or GPU temperature or load, memory, clock) as a number or a dial, history graph, which small readings and in what order, apps or buttons along the bottom, keys in a row, tiles or plain keys, pages, menu style (side bar, slim side bar, floating pill, tabs along the top), menu side, clock, spacing |
| Apps | The phone's app keys: search the apps installed on this PC (Store apps too), add shortcut keys (screen record, snip, screenshot, task view, Game Bar, emoji…) or any file, folder or link; rename, reorder, remove |
| Screen and connection | Update speed (up to 4 a second), °C or °F, warm and hot limits, dim timeout, burn-in protection, clipboard to the phone, start the agent with Windows |

Every change is saved and reaches the phone at once. There is no Save button.

## What the phone shows

| Screen | Shows | Controls |
|---|---|---|
| Home | A big reading (number or dial) with a 90-second graph, up to 6 small readings | Your first apps, or up to 6 buttons of your choice |
| Apps | Your apps and keys with their real icons, plus the latest clipboard | Tap to open on the PC; hold to move or remove; add any installed app from the phone |
| Controls | Volume, brightness | Media keys, open apps, lock, sleep, restart and shut down (hold to confirm, 10 s to cancel) |
| Clipboard | What you copied on the PC, newest first | Copy it to the phone, send the phone's clipboard or typed text to the PC (and paste it there), send files and photos |
| Processes | Busiest processes | End task (hold to confirm) |
| Docker | Containers and their state | Start, stop, restart |
| PCs | This PC's model, Windows version, processor, graphics, memory, address, latency; other PCs on the network | Switch PC, pair a new one, Wake-on-LAN |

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
(a tablet, an e-ink display, a web page).

## Roadmap

- Home-screen widget and alerts ("CPU over 90 °C")
- Per-app volume, now playing, a touchpad mode and folders of keys
- Profiles that switch keys with the app in front on the PC
- Linux and macOS agents
- An installer, and the agent bundled without needing Python

## License

MIT
