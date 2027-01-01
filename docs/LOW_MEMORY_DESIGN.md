# Low-Memory Design

Low overhead is a product requirement, not a last-minute optimization. CleanHUD must not promise zero resource use: screen capture and video encoding require memory, compute, and power. The engineering goal is to keep the extra cost small, predictable, measurable, and visible to the user.

## Non-negotiable rules

1. **No idle capture service.** No MediaProjection, polling loop, overlay, or frame worker while the user is not recording.
2. **Hardware path first.** Prefer a device encoder and `Surface` input. Avoid routing every full-resolution frame through Kotlin or Java heap memory.
3. **Fixed memory ceiling.** Every future queue has a documented maximum capacity. Never queue frames based on recording length.
4. **No full-session buffering.** Write encoded output continuously. For post-processing, stream from disk in bounded chunks.
5. **No AI in live gameplay by default.** AI restoration is an explicit, optional post-processing task.
6. **Prompt release.** Release codec, muxer, EGL context, surfaces, virtual display, projection callbacks, and workers on every terminal path.
7. **Adaptive degradation.** When optional processing cannot keep pace, disable it or switch to a safer recording profile; do not allow an unbounded queue to grow.
8. **No unnecessary wake locks.** Use only when a specific, measured lifecycle requirement justifies one.

## Current capture defaults

| Preference | Default | Current behavior |
|---|---|---|
| Low-memory mode | On | Caps output long edge at 1280 pixels |
| Standard mode | Off | Allows output long edge up to 1920 pixels |
| Frame rate | 30 FPS | Fixed target for the initial recorder |
| Hardware encoder preference | On | Selects a hardware H.264 encoder when Android exposes one |
| Game audio | Not implemented | No microphone permission or audio processing |
| Live HUD processing | Off | Direct recording only; masks are a later phase |
| AI restoration | Off | Not implemented; never runs during gameplay |
| Background scanning | Off | No continuous app/package or screen monitoring |

## Buffer policy

- Encoded output is streamed to a muxer; never retained as a recording-sized byte array.
- The current Direct Record path uses the codec-owned input surface and an encoder output-drain thread.
- Future intermediate frame queues must have a fixed capacity. Any overflow behavior must be explicit and tested.
- Offline restoration may use a small temporal window, but its maximum frame count must be fixed and independent of video duration.
- Resolution changes and orientation changes must resize/reconfigure surfaces without leaking the previous allocation.

## Quality vs. performance controls

Future presets may expand to:

- **Battery Saver:** 30 FPS, 1280-pixel long edge, hardware encoding, no live effects.
- **Balanced:** 30 FPS, up to 1920-pixel long edge, masks only when needed.
- **Quality:** higher resolution/bitrate when supported; show a warning that thermals and battery use can increase.

The initial presets are conservative. Device-level resource use must be measured before publishing any performance claim.

## Measurement gates

Before claiming that a release is lightweight, collect on representative low-, mid-, and high-tier devices:

- App PSS/RSS while idle, recording, and post-processing.
- CPU/GPU utilization and frame-processing time.
- Dropped/duplicated frames and encoder input/output timestamps.
- Device temperature and battery drain over a controlled interval.
- Memory behavior in long sessions (at least 30 minutes) to detect growth/leaks.

Publish device model, Android build, resolution, frame rate, codec, bitrate, and test duration with every benchmark. Do not publish a single average without describing test conditions.
