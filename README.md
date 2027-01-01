# CleanHUD

**Clean gameplay recordings. Real controls stay on screen.**

CleanHUD is an Android companion recorder for mobile games and ports whose virtual controls are drawn directly into the game image. Players continue using the controls normally; CleanHUD processes the captured video instead of changing game input.

> **Current status — 0.2.0 development:** manual game profiles, a drag-to-create mask editor, live OpenGL ES masking, blur/solid/experimental edge-fill styles, and a video-only offline processing pipeline are implemented in source. Build and real-device validation are still pending. Source audio is not preserved by the first offline processor.

## 0.2.0 — HUD Mask Engine

- Game profiles save a screenshot preview and up to eight normalized rectangular masks per game. Profiles are selected manually; the optional package name is metadata and is not used for background app detection.
- Drag-to-create mask editor for a joystick, action buttons, or other HUD areas. Import a game screenshot as the editor background; it is downscaled to a maximum 960-pixel long edge and stored locally per profile. Regions are stored relative to the frame.
- GPU masking: when the selected profile has masks, live recording uses a MediaProjection → SurfaceTexture → OpenGL ES shader → H.264 encoder pipeline. With no masks, recording retains the direct Surface-to-codec path.
- Mask styles: lightweight blur, solid fill, and experimental edge-guided fill.
- Offline processing: choose a saved video and process decoded frames one at a time through the GPU renderer. The original is left untouched; a new MP4 is exported to Movies/CleanHUD.
- Bounded memory: no clip-sized Bitmap list or unbounded raw-frame queue is created.

### Restoration limitations

Blur hides details but does not restore the scene behind a control. Solid fill is simple. Edge-guided fill samples around the mask boundary and stretches/blends nearby colors; it is only an experiment and can smear moving objects or complex textures. It is not AI inpainting and cannot reconstruct pixels that were never visible.

The first offline processor currently exports video without the source audio track. It targets H.264 output and may not handle every HDR, variable-frame-rate, or vendor-specific codec combination. Keep CleanHUD in the foreground during offline processing.

## Previous foundation

- User-approved MediaProjection capture and a media-projection foreground service.
- Hardware-accelerated H.264 encoding when available.
- MP4 muxing and local MediaStore output.
- Low-memory recording preset (1280-pixel long edge) and standard preset (1920-pixel long edge), both targeting 30 FPS.
- Russian and English UI strings.
- No root, accessibility service, analytics, ads, accounts, or network permission.

## Performance philosophy

CleanHUD does not promise zero memory, CPU, GPU, or battery use. Screen capture, OpenGL compositing, video decode, and encoding necessarily consume resources. The design keeps the direct path when no masks are configured, creates the GL path only when required, streams frames instead of accumulating them, and keeps restoration out of the gameplay path. Real device measurements are required before making quantitative performance claims.

## Build

Open the project in Android Studio with JDK 17+ and Android SDK Platform 37 installed. Sync Gradle and build the app debug variant. Generate a wrapper from a local Gradle 9.6.0 installation if needed:

    gradle wrapper --gradle-version 9.6.0
    .\gradlew.bat :app:assembleDebug

GitHub Actions are intentionally not configured to build automatically. This source update has not yet been compiled or runtime-tested in this environment because no Android SDK/Gradle installation is available.

## Documentation

- Architecture: docs/ARCHITECTURE.md
- Low-memory design: docs/LOW_MEMORY_DESIGN.md
- Performance test plan: docs/PERFORMANCE.md
- Android platform requirements: docs/PLATFORM_REQUIREMENTS.md
- Mask formats and restoration experiments: docs/MASKS_AND_RESTORATION.md
- Roadmap: docs/ROADMAP.md

## License

MIT. See LICENSE.
