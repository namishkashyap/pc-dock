# PC Dock

Turn an Android phone into a live dock for your Windows PC. Stand the phone next to your PC and see its
temperature, load, memory, disk, network and battery at a glance, and tap to lock, sleep, change the
volume, control music, dim the screen, open apps, end processes or start and stop Docker containers.

- **Windows app** (WinUI 3, Fluent 2) to set everything up and style the dock: theme, colours, background,
  corners, type, what the home screen shows, buttons, pages, shortcuts and screen behaviour. A live preview
  shows the result, and your phone changes as you click.
- **Native Android app** (Kotlin, Jetpack Compose). Full screen, landscape, always on, built for OLED,
  in the same Fluent 2 design, following your Windows accent colour.
- **Small PC agent** (Python) that reads the sensors and runs the controls.
- Works over **Wi-Fi** (the phone finds the PC by itself), over the **USB cable**, or from anywhere with
  [Tailscale](https://tailscale.com).
- Nothing leaves your network. The phone has to be paired with a 6-digit code before it can do anything,
  and only the app on the PC itself can change settings.

![The dock on a phone](docs/screenshots/home.png)
![Controls](docs/screenshots/controls.png)
![The Windows app](docs/screenshots/windows-appearance.png)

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
| Layout | The big reading (CPU or GPU temperature or load, memory, clock), history graph, which small readings and in what order, the bottom buttons, pages, menu side, clock, spacing |
| Shortcuts | The "Open on PC" buttons: apps, files, folders, links |
| Screen and connection | Update speed (up to 4 a second), °C or °F, warm and hot limits, dim timeout, burn-in protection, start the agent with Windows |

Every change is saved and reaches the phone at once. There is no Save button.

## What the phone shows

| Screen | Shows | Controls |
|---|---|---|
| Home | A big reading with a 90-second graph, up to 6 small readings | Up to 6 buttons of your choice |
| Controls | Volume, brightness | Media keys, open apps, lock, sleep, restart and shut down (hold to confirm, 10 s to cancel) |
| Processes | Busiest processes | End task (hold to confirm) |
| Docker | Containers and their state | Start, stop, restart |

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
- Linux and macOS agents
- An installer, and the agent bundled without needing Python

## License

MIT
