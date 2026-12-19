# PC Dock — design

Built with the ui-deslop and ui-ux-pro-max rules. Every token below lives in
`android/app/src/main/java/dev/pcdock/ui/theme/Theme.kt`; screens use the tokens, never raw values.

## Decide first

- **Who and what for:** someone with a phone stood next to their PC. They glance at it to answer
  "is my PC OK?" and reach over to do one thing: pause music, lock, turn the volume down.
- **The one element that matters most:** CPU temperature. It is the biggest thing on the home
  screen; everything else is visibly quieter.
- **Character: instrument, calm, precise.**
  - *Instrument* → numbers in IBM Plex Mono with tabular figures; thin bars and ticks, no donut gauges.
  - *Calm* → true black OLED background, greys for almost everything; colour appears only when
    something needs attention (warm or hot), or to show where you are.
  - *Precise* → hairline 1 dp dividers instead of cards, small 8–12 dp radii, aligned edges.
- **Real content:** "62°", "Intel i7-11800H", "RTX 3050 Ti", "41.2 / 63.7 GB", "↓ 3.4 MB/s".
  Empty state: no PC found. Error state: PC went away (shows last values, greyed, "Reconnecting").

## Tokens

| Token | Value | Use |
|---|---|---|
| `bg` | `#000000` | Background. True black is deliberate: OLED pixels off = no burn-in, no power. |
| `surface` | `#0E0F10` | Rail, pressed areas |
| `surfaceHi` | `#17191B` | Tiles, slider track |
| `line` | `#24272A` | 1 dp hairlines |
| `textHi` | `#ECEDEE` | Values (not pure white: less burn-in) |
| `textMid` | `#A3A8AD` | Labels (≈8:1 on black) |
| `textLow` | `#767C82` | Units, hints (≈4.9:1) |
| `accent` | `#C6F36B` | Phosphor green-yellow: "live" dot, selected nav, slider fill. Nothing else. |
| `warm` | `#F5B942` | Temperature 70–84 °C, always with the word "Warm" |
| `hot` | `#FF6A4D` | Temperature ≥ 85 °C ("Hot") and destructive actions |

Why that accent: an instrument display's phosphor, and it can't be confused with the warm/hot scale.

**Type** (6 sizes): Plex Sans 12 / 14 / 16 / 20 for labels and text; Plex Mono 20 / 32 / 56 for numbers.
Two weights per family. Small labels are sentence case, not all caps.

**Spacing:** 4, 8, 12, 16, 24, 32. **Radius:** 4 (bars), 8 (inputs), 12 (tiles). No shadows: on black,
elevation is shown by a lighter surface.

**Icons:** Material Symbols *Outlined* only, 24 dp, always with a text label.

**Motion:** bars and numbers ease to new values in 300 ms; screens cross-fade in 200 ms;
hold-to-confirm fills over 900 ms. Nothing else moves.

## Layout (landscape, 914 × 411 dp on a Pixel 7a)

```
┌──────┬─────────────────────────────────────────────────────────────┐
│ 14:32│  CPU                          │ GPU      48°   12%  ▁▁▁▁   │
│      │  62°  Warm                    │ Memory   41.2/63.7 GB ▆▆▆▁ │
│ ◉ Hom│  ╱╲__╱╲_ (90 s temperature)   │ Disk C:  412/953 GB  ▆▆▁▁  │
│ ○ Ctl│  Load 34%   Clock 4.2 GHz     │ Network  ↓ 3.4  ↑ 0.2 MB/s │
│ ○ Prc│                               │ Battery  100% plugged in   │
│ ○ Dkr│ ───────────────────────────────────────────────────────────│
│  ⚙   │ [Lock] [Mute] [Play/pause] [Screen off]                     │
└──────┴─────────────────────────────────────────────────────────────┘
```

- **Rail** (left, 88 dp): clock on top, four destinations with icon + label, settings at the bottom.
  It is the only navigation; there is no top bar.
- **Home:** CPU hero (left), a list of secondary readouts (right, label left / value right / thin bar),
  and four quick actions along the bottom where the thumb rests.
- **Controls:** Sound (volume slider, mute, previous/play/next), Display (brightness slider, screen off),
  Apps (launch tiles from the PC's `config.json`), Power (lock, sleep, then restart and shut down
  separated and in `hot`, hold to confirm, with 10 s to cancel).
- **Processes:** top processes by CPU; tap a row, then hold "End task".
- **Docker:** containers with state; start / stop / restart.

## Always-on rules (OLED)

- Content shifts by up to 2 dp every 2 minutes so static pixels don't burn in.
- After 5 minutes without a touch the screen dims; the first touch only wakes it.
- Destructive actions are never one tap: hold to confirm, and shutdown/restart can be cancelled for 10 s.
