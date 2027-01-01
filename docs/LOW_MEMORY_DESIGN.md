# Low-Memory Design

Low overhead is a product requirement, not a last-minute optimization. CleanHUD cannot promise zero memory, CPU, GPU, or battery use. Its goal is to keep extra work small, bounded, and measurable.

## Non-negotiable rules

1. No idle capture service. No MediaProjection, polling loop, overlay, or frame worker while the user is not recording.
2. Direct path by default. Live HUD masking is opt-in; when disabled, always keep the direct MediaProjection-to-codec Surface path even if the selected game profile contains saved mask regions.
3. Hardware path first. Prefer the device encoder and avoid routing full-resolution frames through Kotlin/Java heap memory.
4. Fixed memory ceiling. Every future queue must have a documented maximum capacity. Never queue frames based on clip length.
5. No full-session buffering. Write encoded output continuously. Offline processing works one decoded frame at a time.
6. AI is offline and opt-in. No heavy reconstruction model runs during gameplay.
7. Prompt release. Release codec, muxer, EGL context, surfaces, virtual display, projection callbacks, and workers on all terminal paths.
8. Adaptive degradation. When optional processing cannot keep pace, disable it or use a safer preset instead of growing a queue.
9. No unnecessary wake locks. Use only when a specific, measured lifecycle requirement justifies one.

## Current defaults

| Preference | Default | Behavior |
|---|---|---|
| Smooth recording mode | On | Caps output long edge at 1280 pixels and targets 30 FPS |
| Standard quality mode | Off | Allows output long edge up to 1920 pixels |
| Live HUD masking | Off | Direct encoder path by default; HUD removal can run after recording |
| Frame rate | 30 FPS | Direct/live target |
| Hardware encoder preference | On | Selects a hardware H.264 encoder when Android exposes one |
| Live masks | Off by default | GL renderer is created only when user opts in and the selected profile has regions |
| Maximum masks | 8 | Fixed shader uniform arrays |
| Offline processing | User initiated | One decoded frame is handed to the GPU at a time |
| Temporal reconstruction | Off unless a Temporal mask is selected for offline processing | Three rotating 70%-scale RGBA textures for two previous frames plus the current write slot (approximately 11.6 MiB combined at 1920×1080), plus a 64×36 analysis target and three tiny luma planes |
| Editor screenshot | User supplied | Decoded off the UI thread and downscaled to a maximum 960-pixel long edge |
| AI restoration | Off | Not implemented; never runs during gameplay |
| Background scanning | Off | No Usage Access or accessibility monitoring |

## GPU costs

A normal live session uses the direct MediaProjection-to-encoder Surface path regardless of saved profile masks. Enabling live HUD removal adds a GL thread, one external texture and an EGL output Surface, plus a shader pass per frame. The live mask renderer reuses a single vertex buffer, coalesces queued frame notifications, configures temporal samplers only once, skips temporal texture binding for ordinary live masks and checks GL errors every 120 rendered frames rather than on every frame. Temporal analysis is deliberately disabled in live recording; offline Temporal mode adds three 70%-scale RGBA history textures (approximately 11.6 MiB combined at 1920×1080, smaller for Low-memory output), a 64×36 grayscale readback, three tiny luma planes and a bounded 8×5 local block-matching pass. All three history textures are released when offline processing closes. Dense per-pixel optical flow and AI are not part of live recording. The 0.4.0 local-flow prototype is sparse, runs only during offline processing and is not yet performance-validated.

## Measurement gates

Before claiming the app is lightweight, collect on representative low-, mid-, and high-tier devices: App PSS/RSS while idle, direct recording, masked recording, and offline processing; CPU/GPU utilization, GL frame time, encoder latency, and dropped frames; device temperature and battery drain over a controlled interval; memory behavior in long sessions (at least 30 minutes); offline processing speed and peak memory for short and long clips.

Publish device model, Android build, source resolution, output resolution, frame rate, codec, bitrate, and test duration with every benchmark. Do not publish a single average without describing test conditions.
