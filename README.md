# CleanHUD

**Clean gameplay recordings. Real controls stay on screen.**

CleanHUD is an Android screen recorder for mobile games and ports whose virtual controls are drawn directly into the game image. The player keeps using the controls normally; CleanHUD processes the captured video rather than the game's touch input.

> **Current status — 0.1.0 development:** the first Direct Record path is implemented in source: user-approved MediaProjection capture, a foreground recording service, a Surface-to-MediaCodec H.264 path, MP4 muxing, MediaStore export on Android 10+, and a low-memory resolution preset. This first milestone does **not** remove HUD controls yet and does **not** record game audio. Build and real-device validation are still required before calling it a tested release.

## What works in this milestone

- Explicit Android screen-capture consent for each recording session.
- Visible foreground-service notification with a Stop action.
- Direct capture into the encoder input Surface; no per-frame Kotlin Bitmap conversion.
- H.264 MP4 output using a device-supported encoder.
- Local export to Movies/CleanHUD through MediaStore on Android 10+.
- A 1280-pixel long-edge Low-memory preset; the normal preset allows up to 1920 pixels.
- Persistent settings and Russian/English strings.
- Resource cleanup when the session is stopped or Android revokes projection.

On Android 8 and 9, recordings are placed in the app-specific Movies directory.

## First-run recording notes

1. Install the debug APK and open CleanHUD.
2. Tap **Start screen recording** and approve Android's system capture prompt.
3. For this first prototype, choose **Entire screen** when Android offers app-window vs full-display capture. Dynamic app-window resizing is not implemented yet.
4. Switch to the game and play normally. Stop from the CleanHUD notification or return to the app.
5. On Android 10+, find the MP4 in **Movies/CleanHUD**.

## Not implemented yet

- In-game HUD recognition or masking.
- AI/video-inpainting restoration.
- Game playback audio capture.
- Per-game profiles and mask editor.
- Engine integrations.

The initial version is a recorder foundation, not a finished HUD-removal product.

## Product goals

- No root required. Use public Android APIs and explicit user consent.
- Low overhead first. Prefer the device encoder and a Surface pipeline; avoid copying full-resolution frames into Kotlin or Java heap memory.
- Bounded memory. Never keep a full recording or a duration-dependent frame queue in RAM.
- No background watcher. Capture runs only after the user starts a session.
- Offline by default. No accounts, analytics, ads, cloud uploads, or network permission in the initial app.
- Honest restoration. A mask can cover controls, but it cannot reveal pixels hidden underneath them.

## Recording modes

| Mode | Purpose | Resource profile |
|---|---|---|
| Direct Record | Capture and hardware-encode the display without HUD processing. | Lowest CleanHUD processing overhead |
| Mask Mode | Apply user-defined HUD masks in a GPU path before encoding. | Bounded GPU overhead |
| Clean After Recording | Process a saved recording in small chunks after gameplay. | No processing load during gameplay |
| AI Restore (optional) | Attempt temporal/inpainting reconstruction behind masked controls. | Heavy; opt-in and off by default |
| Engine Bridge | Omit a supported game's HUD layer at render time. | Best quality where supported |

CleanHUD cannot universally remove arbitrary baked-in controls perfectly from every game. When a control covers moving scenery, masking also covers that scenery. Reconstruction may improve the result but can create visual artifacts. Engine-level separation is the preferred path for supported games.

## Performance design

1. Use a Surface-to-MediaCodec recording path.
2. Do not copy every frame into a Bitmap or keep raw frame arrays.
3. Keep all future processing queues fixed and bounded.
4. Apply simple masks in a GPU shader where practical.
5. Keep AI restoration out of the live gameplay path.
6. Release the codec, muxer, surfaces, virtual display, projection callbacks, and workers when recording ends.
7. Measure memory, frame pacing, dropped frames, temperature, and battery drain on real devices.

The Low-memory preset caps the encoded long edge at 1280 pixels; the standard preset caps it at 1920 pixels. Both use a 30 FPS target. These are conservative defaults, not a promise of zero resource use or identical behavior on all Android devices.

## Technology

- Kotlin and Jetpack Compose + Material 3
- Android Gradle Plugin 9.4.0 / Gradle 9.6.0
- Android SDK: min API 26, target API 36, compile API 37
- Android MediaProjection, MediaCodec, and MediaMuxer
- MediaStore on Android 10+

The project intentionally starts without a heavyweight computer-vision or AI dependency.

## Build

Open the project in Android Studio with JDK 17+ and Android SDK Platform 37 installed. Sync Gradle and build the app debug variant. A Gradle wrapper is not included in the initial project package; use a compatible local Gradle 9.6.0 installation or generate the wrapper:

```powershell
gradle wrapper --gradle-version 9.6.0
.\gradlew.bat :app:assembleDebug
```

GitHub Actions are intentionally not configured to build automatically. A successful build has not yet been verified in this environment because no Android SDK/Gradle installation is available here.

## Roadmap

- [x] Define product scope and low-memory principles.
- [x] Create the Android app shell and persistent performance settings.
- [x] Implement the MediaProjection consent and foreground-service flow.
- [x] Implement direct H.264 MP4 screen recording via a codec input Surface.
- [ ] Validate start/stop, rotation, app-switching, and long sessions on physical devices.
- [ ] Add audio capture with Android playback-capture compatibility checks.
- [ ] Add a manual HUD mask editor and per-game profiles.
- [ ] Add GPU-side mask compositing.
- [ ] Add offline, chunked temporal restoration as an optional experiment.
- [ ] Add a repeatable device benchmark suite.

## Privacy and permissions

The app requests only the foreground-service permissions required by MediaProjection. Each capture session requires the Android system consent dialog. Capture is not started on boot and no accessibility service is used. Video is stored locally. Some apps may block capture or playback audio; CleanHUD respects Android and app-level restrictions.

## License

MIT. See [LICENSE](LICENSE).
