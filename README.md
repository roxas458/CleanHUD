# CleanHUD

**Clean gameplay recordings. Real controls stay on screen.**

CleanHUD is an Android companion recorder for mobile games and ports whose virtual controls are drawn directly into the game image. Players continue using the controls normally; CleanHUD processes the captured video instead of changing game input.

> **Current status — 0.5.0 development:** performance-first direct capture is now the default, live HUD processing is opt-in, encoder selection checks supported size/frame rate, and the live GL path reuses buffers and coalesces frame notifications. Android compilation and device benchmarks are pending.

## 0.5.0 — Performance-first Smooth Capture

- Direct capture by default: live HUD masking is disabled unless explicitly enabled. MediaProjection feeds the hardware encoder Surface directly; users can remove HUD after gameplay through the offline processor.
- Smooth preset: default 1280-pixel long-edge cap at 30 FPS, with an output bitrate scaled to pixel count and frame rate. The 1920-pixel quality option remains available.
- Encoder compatibility: candidates are filtered by surface-input support and whether they advertise the selected dimensions and frame rate. Hardware encoders are preferred; a software/platform fallback is logged when needed.
- Live GL path: reusable vertex buffer, coalesced SurfaceTexture notifications, sampler bindings initialized once, no temporal-texture work when Temporal mode is disabled, and sampled rather than per-frame GL error polling.
- No false promises: this does not make screen capture free. Resolution, live masking, encoder availability, thermals and vendor drivers still affect smoothness. Real-device FPS, drop-frame, heat and battery measurements are required.

## 0.4.0 — Local Optical Flow & Multi-frame Restoration

- Local motion field: an 8×5 grid independently matches 5×5 grayscale patches in a 64×36 analysis image, with bounded ±6-pixel search and per-block confidence.
- Two previous-frame candidates: local motion is estimated independently against the newest and second-newest frame. The shader interpolates vectors and can follow different motion in separate image regions.
- Occlusion and scene protection: projected samples inside a configured HUD mask or outside the image are rejected; a hard-cut luma heuristic resets temporal history; inconsistent history candidates are not blindly blended.
- Bounded GPU history: three rotating 70%-scale RGBA textures hold the current frame and two previous frames. At 1920×1080 output, their combined pixel allocation is approximately 11.6 MiB before driver overhead.
- Safe fallback: when motion confidence or historical visibility is insufficient, the shader falls back to edge-guided fill.
- Comparison preview: after export, switch between the original selected video and the CleanHUD result in the processing screen.
- Honest limits: this is sparse local block-matched optical flow, not dense per-pixel flow or learned inpainting. Fast motion, severe occlusion, repeated textures and complex parallax still need real-device testing.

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

CleanHUD does not promise zero memory, CPU, GPU or battery use. The recommended workflow keeps live masks disabled, records directly into the encoder and performs HUD cleanup afterward. The default smooth preset limits output to 1280 pixels on the long edge at 30 FPS. Live masking remains an explicit opt-in. Real-device measurements are required before making quantitative performance claims.

## Build

Open the project in Android Studio with JDK 17+ and Android SDK Platform 37 installed. Generate a wrapper from a local Gradle 9.6.0 installation if needed:

    gradle wrapper --gradle-version 9.6.0
    .\gradlew.bat :app:testDebugUnitTest
    .\gradlew.bat :app:assembleDebug

GitHub Actions includes a **manual-only Android Build** workflow. It runs `:app:testDebugUnitTest` and `:app:assembleDebug` with Gradle 9.6.0 and Android SDK Platform 37, then uploads the Debug APK as a workflow artifact. Open [Android Build](https://github.com/roxas458/CleanHUD/actions/workflows/android-build.yml) and select **Run workflow**. Ordinary pushes do not start builds. The source update has not yet been compiled or runtime-tested; verify the workflow result before installing the APK.

## Documentation

- Root project roadmap and cross-chat handoff: ROADMAP.md
- Architecture: docs/ARCHITECTURE.md
- Low-memory design: docs/LOW_MEMORY_DESIGN.md
- Performance test plan: docs/PERFORMANCE.md
- Performance-first capture architecture: docs/RECORDING_PERFORMANCE.md
- Android platform requirements: docs/PLATFORM_REQUIREMENTS.md
- Mask formats and restoration experiments: docs/MASKS_AND_RESTORATION.md
- Temporal reconstruction: docs/TEMPORAL_RECONSTRUCTION.md

## License

MIT. See LICENSE.
