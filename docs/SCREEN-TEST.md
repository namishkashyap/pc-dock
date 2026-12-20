# Remote screen: test build results

The Screen page on the phone shows a PC monitor live and sends touches and keys back. This is the test build for
the remote-screen feature, measured on a laptop (Intel UHD + RTX 3050 Ti Laptop, two 1920×1080 monitors) and a
Pixel 7a on the same 5 GHz Wi-Fi 6 network.

## How it works

| Part | What it does |
|---|---|
| Capture | ffmpeg `gfxcapture` (Windows.Graphics.Capture), one monitor, up to 60 fps, cursor drawn in |
| Encode | H.264: NVENC (`p1`, `ull`, CBR 12 Mbps, no B-frames), falling back to Media Foundation, then x264 `ultrafast` |
| Video process | A child process (`screen.VideoProcess`) reads ffmpeg, splits the stream into whole frames and sends them |
| Video link | Its own TCP connection per viewer: `[4-byte length][flags][8-byte PC time µs][H.264 frame]` |
| Control link | The paired WebSocket (`role: "screen"`): monitor list, start/stop, clock sync, mouse/keyboard input |
| Decode | Android MediaCodec with `KEY_LOW_LATENCY` (Exynos decoder on the Pixel 7a), straight to a SurfaceView |
| Input | Windows `SendInput`: absolute mouse over the whole desktop, wheel, keys, shortcuts, Unicode text |

Requirements: ffmpeg 7.1 or newer with `gfxcapture` (in PATH, beside the agent, or `STRINGDECK_FFMPEG`).

## Results

| Measure | Result |
|---|---|
| Screen change → frame encoded and sent (PC) | 16–46 ms (NVENC); Media Foundation and x264 alike, 16–38 ms |
| Sent → shown on the phone (network + decode) | median 19 ms, p90 34 ms, max 43 ms over 60 s |
| Glass to glass (PC clock on screen vs. the phone's estimate of it) | about 47 ms in the clean reading; the parts add up to roughly 45–100 ms |
| Frame rate on the phone | median 49 fps, minimum 44 (frames only come when the screen changes) |
| Bitrate | median 9.8 Mbps at a 12 Mbps cap |
| Freezes / stream restarts in 60 s | none / 2 (the start and the video link connecting) |

## What was wrong on the way, and the fixes

1. **Desktop Duplication fails on this hybrid-GPU laptop** (`ddagrab`: "Selected output not supported").
   `gfxcapture` works on both GPUs.
2. **NVENC stalls on GPU frames**, and `scale_d3d11` can't make NV12 there: frames go through `hwdownload`
   (BGRA) first. It still encodes about 400 fps at 1080p.
3. **Frames waited in the WebSocket's 32 KB write buffer**: delay swung between 25 and 500 ms and the stream
   restarted 28 times. Video now has its own TCP socket and never shares the asyncio loop.
4. **Python's lock starved the frame reader**: inside the agent, sensor polling, the process list and the WebSocket
   loop delayed reading frames by up to 0.9 s. A single busy thread was enough to push 25 ms to 160 ms. Capture
   and sending moved to a child process: 16–46 ms again.
5. **The phone's Wi-Fi power save** made frames arrive in bursts, and the decoder restarted every few seconds.
   The Screen page now holds a low-latency Wi-Fi lock, and a burst is decoded without showing the stale frames.
6. **A late hello**: the first message on a new connection could go before the pairing hello and be refused.
   The hello is queued at once now.
7. **Fallback encoders could not start** (`-vf` next to `-filter_complex`); Media Foundation also wrote its own
   AUD, splitting frames in two. Both fixed: format conversion is in the graph, and only pieces with a picture
   slice count as frames.

## Not done yet

- Mouse and keyboard input were built but not tested on the PC (the test PC was in use).
- One viewer per stream; no audio; no adaptive bitrate (it drops and restarts on a keyframe when the network falls
  behind); no HEVC; no secure (TLS) video link: video goes plain on the local network, guarded by a one-time token.
- ffmpeg isn't bundled with the Windows app yet.
