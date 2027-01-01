# CleanHUD

**Clean gameplay recordings. Real controls stay on screen.**

CleanHUD is an Android companion recorder for mobile games and ports whose virtual controls are drawn directly into the game image. Players continue using the controls normally; CleanHUD processes the captured video instead of changing game input.

> **Current status — 0.3.0 development:** a first temporal reconstruction prototype, audio-track passthrough and per-resolution/per-orientation game-profile variants have been added to source. Compilation and physical-device validation are pending.

## 0.3.0 — Temporal HUD Reconstruction & Audio Preservation

- Temporal reconstruction: a 32×18 grayscale block-matching analysis estimates a robust median scene displacement. A single previous output-resolution frame (maximum 1920 pixels on the long edge) is retained as a GPU texture and sampled by a new Temporal mask style.
- Offline-only: temporal analysis is enabled only during post-recording processing. Live recording maps Temporal masks to edge-guided fill so the extra readback and history texture do not affect gameplay.
- Audio preservation: the first source audio track is copied in compressed form to the output MP4 when the device's MediaMuxer accepts its format. Audio is not decoded or re-encoded. A bounded direct buffer is used.
- Layout variants: game profiles can keep different mask layouts for separate resolutions, aspect ratios and orientations. The closest variant is selected for live capture or the selected source video.
- Honest limits: the motion estimator is a global translation prototype, not dense optical flow. It cannot reliably handle parallax, independently moving objects, scene cuts or severe occlusion. Audio passthrough is device/codec dependent and currently handles one audio track.

## 0.2.0 — HUD Mask Engine

- Local game profiles with up to eight normalized rectangular masks.
- Screenshot-backed editor; screenshots are downscaled off the UI thread for bounded preview memory.
- Drag-to-create mask regions.
- Blur, solid fill and experimental edge-guided fill.
- OpenGL ES SurfaceTexture → shader → encoder Surface path when live masks exist.
- Preserve the direct encoder path when the active profile has no masks.
- Offline decoder → GPU mask renderer → H.264 encoder pipeline.
- Source video remains unchanged; a new MP4 is exported.

## 0.1.0 — Direct Record Foundation

- User-approved MediaProjection capture and a media-projection foreground service.
- Hardware-accelerated H.264 encoding when available.
- MP4 muxing and local MediaStore output.
- Low-memory recording preset (1280-pixel long edge) and standard preset (1920-pixel long edge), both targeting 30 FPS.
- Russian and English UI strings.

## Performance philosophy

CleanHUD does not promise zero memory, CPU, GPU or battery use. The design keeps the direct path when no masks are configured, creates the GL path only when required, uses small bounded analysis buffers, and keeps temporal reconstruction out of gameplay. Real device measurements are required before making quantitative performance claims.

## Build

Open the project in Android Studio with JDK 17+ and Android SDK Platform 37 installed. Generate a wrapper from a local Gradle 9.6.0 installation if needed:

    gradle wrapper --gradle-version 9.6.0
    .\gradlew.bat :app:testDebugUnitTest
    .\gradlew.bat :app:assembleDebug

GitHub Actions are intentionally not configured to build automatically. This source update has not yet been compiled or runtime-tested in this environment because no Android SDK/Gradle installation is available.

## Documentation

- Root project roadmap and cross-chat handoff: ROADMAP.md
- Architecture: docs/ARCHITECTURE.md
- Low-memory design: docs/LOW_MEMORY_DESIGN.md
- Performance test plan: docs/PERFORMANCE.md
- Android platform requirements: docs/PLATFORM_REQUIREMENTS.md
- Mask formats and restoration experiments: docs/MASKS_AND_RESTORATION.md
- Temporal reconstruction: docs/TEMPORAL_RECONSTRUCTION.md

## License

MIT. See LICENSE.
