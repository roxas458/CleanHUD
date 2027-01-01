# Recording Performance Architecture — 0.5.0

## Goal

Prioritize stable game frame pacing and bounded resource use. Android screen capture and hardware encoding still consume resources; CleanHUD cannot make capture completely free or guarantee a fixed FPS on every phone.

## Recommended workflow

1. Keep **Smooth recording mode** enabled. It caps the long edge at 1280 pixels and targets 30 FPS.
2. Keep **Remove HUD while recording** disabled. Saved game masks stay in the profile but do not create a live GL renderer.
3. Record through the direct path: MediaProjection → VirtualDisplay → MediaCodec input Surface → MP4 muxer.
4. After gameplay, select the source video in Process and apply the game's mask profile. The offline processor handles restoration away from live gameplay.

The 1920-pixel Standard mode remains available for higher-detail capture on devices with sufficient headroom.

## RecordingPlan

`RecordingPlan` computes even encoder dimensions without upscaling smaller displays. Its default profile is 1280-pixel maximum long edge at 30 FPS. H.264 bitrate is proportional to output pixel count and target frame rate:

`bitrate = width × height × fps × 0.12`

The result is clamped to a 1–10 Mbps range. This changes compression/quality and output size; it is not a promise of a specific encoder performance level.

## Encoder selection

At session start, candidate encoders are inspected once. A compatible candidate must advertise H.264, Surface color input and support for the selected width, height and frame rate. Hardware encoders are preferred. If no compatible hardware encoder is advertised, the implementation logs a software/platform fallback because this may increase CPU use and heat.

## Optional live masking

When enabled and when the active profile has masks, the renderer creates an EGL/GL path. The implementation reduces avoidable app overhead:

- A read-only vertex buffer is created once per renderer and reused.
- SurfaceTexture notifications are coalesced while a render is queued, so redundant callbacks do not force redundant draw passes.
- Temporal sampler bindings are initialized once and history textures are touched only when offline Temporal mode is enabled.
- Live GL error checks are sampled every 120 rendered frames rather than polled on every frame.
- Temporal optical-flow analysis and the multi-frame history ring remain offline-only.

These optimizations reduce avoidable CPU-side and GL submission work. They do not remove the underlying GPU shader/compositing cost of live masking.

## Validation gates

Before claiming that Smooth mode is faster or lighter, measure on representative devices:

- Encoder, actual output dimensions, bitrate and timestamps.
- Frame pacing, missing/repeated frames and capture-to-encoder latency.
- PSS, Java/native heap and GL allocation.
- CPU/GPU utilisation, device thermal status and throttling.
- Battery drain over a controlled interval.

Test direct mode first, then enable live masks using identical scenes and source settings. Include a low-end and mid-range device. Record Android version, GPU, game, scene, source display size, output size and duration. No performance percentage should be published without those measurements.
