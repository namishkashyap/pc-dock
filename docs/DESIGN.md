# String Deck: design

String Deck follows Microsoft's [Fluent 2](https://fluent2.microsoft.design/) design system on both sides.
The Windows app uses WinUI 3, which implements Fluent 2 natively. The phone dock uses the same tokens,
so the two look like one product.

## One config, two screens

Everything you can change lives in one object, `dock` in `agent/config.json`, defined and validated by
`agent/stringdeck/dockconfig.py`. The Windows app edits it; the agent checks it, saves it and pushes it to
every connected phone; the phone redraws at once (`android/.../ui/theme/Theme.kt` reads every colour,
size and layout choice from it). The Windows app's live preview draws the same config by the same rules
(`windows/StringDeck/Controls/PhonePreview.cs`).

```
Windows app --set_dock(patch)--> agent --validate, save--> {"type":"dock"} --> every phone
```

Edits are batched for 60 ms, so dragging a slider or a colour picker sends about 16 updates a second.

## Decide first

- **Who and what for:** someone with a phone stood next to their PC. They glance at it to answer
  "is my PC OK?" and reach over to do one thing: pause music, lock, turn the volume down.
- **The most important element:** one big reading (CPU temperature by default). Everything else is quieter.
- **Character: native, calm, precise.**
  - *Native:* Fluent 2 neutrals, the user's own Windows accent, Segoe UI Variable on the PC and the
    platform font (Roboto) on Android, as Fluent asks.
  - *Calm:* neutral surfaces carry almost everything. The accent marks only selection, graphs and
    switched-on buttons. Warm and hot colours appear only when a temperature needs attention.
  - *Precise:* 1 px strokes instead of shadows (Windows elevation), a 4 px spacing grid, tabular figures.

## Colour tokens (Fluent alias roles)

| Token | Fluent default (dark) | Used for |
|---|---|---|
| `background` | `#0A0A0A` | Behind everything |
| `surface` | `#141414` | Navigation rail |
| `tile` | `#242424` | Cards and button fills |
| `line` | `#383838` | 1 px card strokes, dividers, meter tracks |
| `text` | `#FFFFFF` | Values and headings |
| `textMuted` | `#D6D6D6` | Labels and details |
| `textFaint` | `#ADADAD` | Hints, offline readings |
| `accent` | Windows accent (Light 2), e.g. `#4CC2FF` | Selected nav item, graphs, meters, switched-on buttons |
| `onAccent` | black or white, by contrast | Text on accent fills |
| `warm` / `hot` | `#FCE100` / `#FF99A4` | Temperatures past the limits, always with the word "Warm" or "Hot" |

Fluent's rules, applied: neutrals for surfaces; the brand colour only for interactive and selected
states, never large areas; semantic colours only for status and always with text; on dark themes,
controls get lighter as you press them (pressed = tile mixed 8 % toward white).

With **Match my Windows accent colour** on, the agent reads the accent palette from
`HKCU\Software\Microsoft\Windows\CurrentVersion\Explorer\Accent` every 5 seconds and pushes changes,
so the phone follows Windows Settings › Personalization › Colors.

Presets: Fluent (default), Phosphor, Ice, Amber, Midnight, Paper (light). Any colour can be overridden.

## Type

The Fluent 2 ramp, scaled by the user's text size (80–140 %):

| Role | Size / line height | Weight |
|---|---|---|
| Caption | 12 / 16 | Regular |
| Body | 14 / 20 | Regular; Body strong is SemiBold |
| Body large | 16 / 22 | Regular |
| Title | 20 / 26 | SemiBold (readings, "Warm") |
| Large title | 34 / 40 | SemiBold |
| Display | 60 / 68 | SemiBold (the big reading) |

Font: system (Roboto) or IBM Plex Sans. Numbers use tabular figures, or IBM Plex Mono if chosen. Two places pick
their own display font on the phone: the clock on the page under Home (Customise) and the Focus timer (the Aa
button): Digital (DSEG7 Classic, drawn over its faint unlit segments, the default), Pixel (Departure Mono) or Clean
(the numbers above). Small readings on those pages stay in the clean font. Progress shows as rows of small LED blocks.
Sentence case everywhere.

## Shape and space

- Corner radius: 8 by default (Fluent "Large"), adjustable 0–24. The rail selection uses min(radius, 8).
- Strokes: 1 px on cards and buttons. The selected nav item adds a 3 × 18 accent pill, as in NavigationView.
- Spacing: 4 px grid. Page padding 24 (compact 16), gaps 12 (compact 8).
- Touch targets: at least 52 dp tall; rail items 56 dp.

## Always-on rules (phone)

- The screen stays on. After N minutes without a touch it dims to 2 % brightness, and the waking touch
  never presses anything.
- Burn-in protection moves everything by up to 2 dp every 2 minutes.
- Destructive actions (restart, shut down, end task) need a 0.9 s hold, and a shutdown can be cancelled.
- When the PC goes away, readings grey out and the PC item in the rail says "Offline".

## Speed

- WebSocket frames are small JSON messages, sent without compression.
- Volume and brightness changes push a fresh reading to every client at once instead of waiting for
  the next tick.
- The phone holds a low-latency Wi-Fi lock while the dock is on screen, so the radio doesn't doze
  between updates.
- Update speed is adjustable from 4 times a second to once every 2 seconds.
