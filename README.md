# PC Dock

Turn an Android phone into a live dock for your Windows PC. Stand the phone next to your PC and see its
temperature, load, memory, disk, network and battery at a glance, and tap to lock, sleep, change the
volume, control music, dim the screen, open apps, end processes or start and stop Docker containers.

- **Native Android app** (Kotlin, Jetpack Compose). Full screen, landscape, always on, built for OLED.
- **Small PC agent** (Python) that reads the sensors and runs the controls.
- Works over **Wi-Fi** (the phone finds the PC by itself), over the **USB cable**, or from anywhere with
  [Tailscale](https://tailscale.com).
- Nothing leaves your network. The phone has to be paired with a 6-digit code before it can do anything.

![Home](docs/screenshots/home.png)
![Controls](docs/screenshots/controls.png)

## Quick start

### 1. On the PC (Windows 10/11, Python 3.10+)

```powershell
git clone https://github.com/<you>/pc-dock
cd pc-dock\agent
.\start-agent.bat
```

The window shows the **pairing code** and the PC's address. When Windows Firewall asks, allow
**private networks** so the phone can reach it over Wi-Fi.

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

## What you can do

| Screen | Shows | Controls |
|---|---|---|
| Home | CPU temperature (or load) with a 90-second graph, GPU, memory, disk, network, battery | Lock, mute, play/pause, screen off |
| Controls | Volume, brightness | Media keys, open apps, lock, sleep, restart and shut down (hold to confirm, 10 s to cancel) |
| Processes | Busiest processes | End task (hold to confirm) |
| Docker | Containers and their state | Start, stop, restart |

## Configure the agent

`agent/config.json` is created on first run:

```json
{
  "name": "My PC",
  "port": 8765,
  "discovery_port": 8766,
  "pair_code": "123456",
  "gpu_polling": true,
  "apps": [
    { "name": "File Explorer", "run": "explorer.exe" },
    { "name": "Spotify", "run": "spotify:" },
    { "name": "Projects", "run": "D:\\Projects" }
  ]
}
```

`run` can be a program, a folder, a file or a URL/protocol link. Restart the agent after editing.
Set `gpu_polling` to `false` on laptops if you don't want the NVIDIA GPU woken for readings.

## Build the Android app

Needs JDK 17 and the Android SDK (platform 35).

```powershell
cd android
.\gradlew.bat assembleDebug
adb install -r app\build\outputs\apk\debug\app-debug.apk
```

## Design

The look follows a written design system in [docs/DESIGN.md](docs/DESIGN.md): true-black OLED background,
IBM Plex Sans and Mono, one phosphor accent used only for "live" and "selected", and warm/hot colours that
always come with a word. Screens use the tokens in `android/app/src/main/java/dev/pcdock/ui/theme/Theme.kt`;
change them there to make your own theme.

## Protocol

The app and the agent speak JSON over a WebSocket on port 8765; see the top of
[agent/pcdock/server.py](agent/pcdock/server.py). Discovery is a UDP broadcast of `PCDOCK_DISCOVER` on
port 8766. Anything that speaks this protocol can be a client (a tablet, an e-ink display, a web page).

## Roadmap

- Home-screen widget and alerts ("CPU over 90 °C")
- Linux and macOS agents
- Tray icon and install-as-service for the agent
- Themes you can switch in the app

## License

MIT
