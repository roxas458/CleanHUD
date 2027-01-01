# Changelog

## 0.5.0 — Performance-first Smooth Capture (development)

- Made direct MediaProjection-to-encoder capture the default by adding an opt-in preference for live HUD masking. Offline HUD cleanup remains available after recording.
- Added a pure RecordingPlan that caps the default smooth preset at 1280 pixels on the long edge and 30 FPS, with a resolution/FPS-scaled H.264 bitrate.
- Filtered advertised encoder candidates by Surface input, supported output dimensions and target frame rate; prefer compatible hardware encoders and log software fallback.
- Reused the GL vertex buffer instead of allocating a read-only buffer view per rendered frame.
- Coalesced queued SurfaceTexture notifications so a busy GL thread renders the newest available image instead of building a redundant callback backlog.
- Configured temporal sampler uniforms once, skipped temporal texture binding work for non-temporal live masks, and sampled GL error polling rather than checking every frame.
- Added unit tests for capture-plan scaling and dimension alignment.
- Android APK build, real-device FPS/drop-frame, thermal and battery validation remain pending; no zero-overhead or performance percentage is claimed.

## 0.4.0 — Local Optical Flow & Multi-frame Restoration (development)

- Replaced the global scene-shift estimate with an 8×5 sparse local block-matched motion field and per-vector confidence.
- Increased the analysis plane to 64×36 and reused bounded readback/luma buffers.
- Added a three-slot GPU texture ring for two previous frames plus the current write slot, with 70%-scale history textures and a documented memory ceiling.
- Estimated motion independently against both retained frames and added confidence-based candidate selection / temporal deghosting.
- Added projected-mask overlap rejection, out-of-frame rejection and hard scene-cut history reset.
- Retained edge-guided fallback when temporal evidence is weak or inconsistent.
- Added a switchable original-vs-cleaned video preview after processing.
- Added unit tests for local motion differences, low-texture rejection, scene cuts and shader vector packing.
- Android compilation, APK packaging and physical-device visual/performance validation remain pending.

## 0.3.0 — Temporal HUD Reconstruction & Audio Preservation (development)

- Added a low-resolution grayscale block-matching motion estimator with robust median global displacement.
- Added a single previous-frame GPU history texture and a temporal mask shader mode.
- Kept temporal analysis offline-only; live recording falls back to edge-guided fill for Temporal masks.
- Added compressed source-audio passthrough to the MP4 output when the device muxer accepts the source audio format.
- Added bounded direct audio-sample buffering and UI feedback for audio preservation availability.
- Added per-game layout variants keyed by resolution, aspect ratio and orientation.
- Added root ROADMAP.md as the persistent cross-chat project handoff.
- Validation and build are still pending; the initial motion model is not dense optical flow and audio compatibility is device-dependent.

## 0.2.0 — HUD Mask Engine

- Added local game profiles with normalized rectangular mask regions.
- Added a drag-to-create mask editor with optional downscaled screenshot backgrounds persisted per game profile.
- Added per-profile mask-style selection.
- Added OpenGL ES masking for live recording when the selected profile contains regions.
- Preserved the direct Surface-to-encoder path for profiles without masks.
- Added blur, solid fill, and experimental edge-guided fill shader modes.
- Added offline H.264 processing of selected videos using bounded decoder/GPU/encoder flow.
- Added RU/EN UI text for profiles, masks, and offline processing.
- Documented limitations: no automatic game detection, no audio passthrough in offline export, and no general-purpose AI inpainting.

## 0.1.0 — Direct Record foundation

- Added explicit MediaProjection permission flow.
- Added a mediaProjection foreground service and persistent recording notification with Stop action.
- Added direct Surface-to-MediaCodec H.264 encoding and MP4 muxing.
- Added MediaStore export to Movies/CleanHUD on Android 10+ and app-specific storage fallback on Android 8/9.
- Added low-memory and standard output-size presets.
- Added localized Russian/English recording and error states.

## 0.0.1 — Project scaffold

- Defined CleanHUD scope and low-memory architecture.
- Added the initial Compose settings screen and project documentation.
