# CleanHUD Roadmap

> Living project handoff. Update this file whenever a milestone changes so work can continue in another chat without losing scope or implementation status.

**Repository:** https://github.com/roxas458/CleanHUD  
**Platform:** Android 8.0+ (API 26), Kotlin, Jetpack Compose, Android MediaProjection / MediaCodec / MediaMuxer, OpenGL ES 2.0  
**Current development target:** 0.3.0 — Temporal HUD Reconstruction & Audio Preservation  
**Release status:** Source implementation in progress; compilation and physical-device validation are not yet confirmed.  
**Build policy:** No automatic GitHub Actions builds unless explicitly requested.

## Product goal

CleanHUD is a low-overhead Android companion recorder for mobile games and ports whose virtual controls are rendered into the game image. Players continue using the controls normally. CleanHUD edits only the captured recording and must never intercept game touch input or modify the game process.

The product aims to produce clean gameplay footage by masking embedded touch controls, preserving game audio, and gradually improving covered areas using information from adjacent video frames.

## Non-negotiable engineering rules

1. Do not promise zero resource use. Screen capture, graphics processing, decoding and encoding necessarily consume memory, GPU/CPU time and battery.
2. No idle background capture. No MediaProjection, polling, Usage Access, accessibility monitoring, overlay watcher or frame-processing worker while the user is not recording or processing.
3. Direct path when possible. With no masks, preserve the direct Surface-to-MediaCodec recording pipeline.
4. No root and no game injection. Use public Android APIs and explicit user consent.
5. Bounded memory. No full-session Bitmap arrays, no duration-sized frame queues and no unbounded worker queues.
6. Temporal/AI work is offline by default. Do not run optical analysis or reconstruction during live gameplay unless a future explicit opt-in feature is separately benchmarked.
7. Preserve source media. Offline processing writes a new file and never overwrites the original.
8. Be transparent about reconstruction. Hidden pixels cannot be recovered exactly from a single frame; restoration is best-effort and can produce artifacts.
9. Validate before release claims. A checked source task means code exists, not that it has passed a build or device test.
10. Keep the roadmap current. Update root ROADMAP.md, docs/ROADMAP.md, README and CHANGELOG at each milestone.

## Milestone 0.1.0 — Direct Record Foundation

- [x] Kotlin / Jetpack Compose Android application scaffold.
- [x] Russian and English UI strings.
- [x] Persisted low-memory and encoder preferences.
- [x] Per-session MediaProjection user consent.
- [x] MediaProjection foreground service and persistent Stop notification.
- [x] Direct MediaProjection → encoder Surface → H.264 MediaCodec → MP4 path.
- [x] MediaStore output on Android 10+; app-specific Movies fallback on Android 8/9.
- [ ] Compile and install debug APK.
- [ ] Validate start/stop, process death, projection revocation and long sessions on physical devices.
- [ ] Measure baseline PSS, FPS impact, temperature and battery drain.

## Milestone 0.2.0 — HUD Mask Engine

### Source implementation

- [x] Local game profiles with up to eight normalized rectangular masks.
- [x] Screenshot-backed editor; screenshots are downscaled off the UI thread for bounded preview memory.
- [x] Drag-to-create mask regions.
- [x] Blur, solid fill and experimental edge-guided fill.
- [x] OpenGL ES SurfaceTexture → shader → encoder Surface path when live masks exist.
- [x] Preserve the direct encoder path when the active profile has no masks.
- [x] Offline decoder → GPU mask renderer → H.264 encoder pipeline.
- [x] Keep source video unchanged and export a new MP4.
- [ ] Validate masked live recording on different GPUs, aspect ratios and refresh rates.
- [ ] Validate offline codec compatibility and cancellation behavior on physical devices.
- [ ] Profile GL memory and frame times on low- and mid-range phones.

### Known limitations carried forward

- Blur and solid fill cover the underlying scene instead of recovering it.
- Edge fill is a simple boundary extrapolation and can smear moving objects.
- Package names are profile metadata only; CleanHUD does not automatically monitor foreground apps.
- App-window capture resize/orientation behavior still needs device testing.
- Offline audio preservation was not available in 0.2.0.

## Milestone 0.3.0 — Temporal HUD Reconstruction & Audio Preservation

**Goal:** Improve masked video after recording by using adjacent frames, retain the original compressed audio track where the Android MP4 muxer supports it, and save layouts for different screen geometries.

### A. Temporal reconstruction and motion analysis

- [x] Add a small-resolution grayscale motion-analysis input (32×18 pixels).
- [x] Add bounded block matching with a robust median global displacement estimate.
- [x] Add one previous-frame GPU history texture for the experimental temporal mask.
- [x] Add a temporal shader style that warps the previous image by the estimated global displacement.
- [x] Enable temporal analysis only for offline processing and profiles that select the Temporal style.
- [x] Fall back to edge-guided fill for Temporal masks during live recording to avoid gameplay overhead.
- [ ] Replace global translation with a local motion field / denser optical-flow estimate.
- [ ] Upgrade the one-frame history to a fixed two- or three-frame window with explicit memory limits.
- [ ] Detect occlusion, scene cuts, disocclusion and low-confidence motion; avoid copying stale pixels.
- [ ] Add temporal confidence thresholds and safe fallback to blur/edge-fill.
- [ ] Compare restored output against reference frames and document failure cases.
- [ ] Add side-by-side preview and per-mask restoration quality controls.

**Current algorithm boundary:** the first prototype is low-resolution block matching that estimates one median scene displacement. It is not dense optical flow, does not independently track every object, and can fail on parallax, cuts, independent object motion or major occlusion. Temporal restoration is experimental.

### B. Audio preservation

- [x] Find the first source audio track using MediaExtractor.
- [x] Add the compressed source audio format to the MP4 muxer before writing samples.
- [x] Copy audio samples without decoding or re-encoding when the muxer accepts the source format.
- [x] Keep audio samples in source presentation-timestamp order.
- [x] Use a fixed-capacity direct audio buffer (64 KiB–8 MiB bound).
- [x] Report when there is no audio track or the source format cannot be added to the MP4 muxer.
- [ ] Validate audio/video synchronization with AAC and other device-supported inputs.
- [ ] Handle multiple audio tracks and language/metadata selection.
- [ ] Test edit lists, non-zero start timestamps, variable frame rate and unusual timestamp patterns.
- [ ] Decide whether unsupported source audio should be copied via a compatible transcode fallback or explicitly omitted.

**Current audio boundary:** the prototype attempts to preserve the first compressed audio track. It does not yet support multiple tracks or guarantee passthrough for every codec/container/device combination. If the device muxer rejects the track format, video processing continues without that audio track and the UI reports the limitation.

### C. Resolution and orientation profiles

- [x] Store up to eight layout variants per game profile.
- [x] Store mask regions with each variant's width, height and orientation.
- [x] Resolve the closest matching variant by orientation, aspect ratio and pixel count.
- [x] Save/update the current layout when the user saves a profile.
- [x] Use display dimensions for live recording and source-video dimensions for offline processing.
- [ ] Add an explicit layout manager to list, rename, duplicate and delete variants.
- [ ] Validate variants for rotated videos and Android display cutouts/system insets.
- [ ] Add profile import/export with schema versioning.

### D. GPU latency and memory

- [x] Keep temporal motion analysis at 32×18 grayscale.
- [x] Reuse a direct readback buffer for analysis.
- [x] Keep a single previous full-resolution GPU frame in the initial temporal mode.
- [x] Keep temporal analysis out of live gameplay.
- [ ] Benchmark glReadPixels stalls on representative mobile GPUs.
- [ ] Add frame-time and GL error diagnostics.
- [ ] Avoid allocations in per-frame code paths.
- [ ] Add explicit cleanup and cancellation tests for EGL, SurfaceTexture, codec and muxer.
- [ ] Establish PSS, GL memory, CPU/GPU, thermal and battery baselines.
- [ ] Tune downscale, bitrate and output resolution based on device capabilities.

### E. Release validation

- [ ] :app:testDebugUnitTest passes.
- [ ] :app:assembleDebug passes.
- [ ] Install and test on at least one lower-tier and one mid-tier Android phone.
- [ ] Verify ordinary direct recording still works without masks.
- [ ] Verify live masks do not change game touch input.
- [ ] Verify offline Temporal processing on a controlled sample with known camera motion.
- [ ] Verify source audio stays synchronized after re-encoding.
- [ ] Verify unsupported audio is reported and the output MP4 remains valid.
- [ ] Verify long offline clips do not cause duration-dependent memory growth.
- [ ] Record benchmark methodology and real measurements before claiming performance improvements.

## Milestone 0.4.0 — Advanced Restoration Quality (planned)

- [ ] Local motion vectors and optical-flow refinement.
- [ ] Multi-frame reconstruction with confidence and occlusion masks.
- [ ] Scene-cut detection and automatic restoration reset.
- [ ] Better sampling from frames before/after a HUD overlap.
- [ ] Temporal deghosting and artifact reduction.
- [ ] Optional AI inpainting model as an offline add-on only; never bundle a large model in the base app by default.
- [ ] Restoration preview with before/after comparison and adjustable strength.

## Milestone 0.5.0 — Profiles, Compatibility & UX (planned)

- [ ] Layout variant manager for landscape/portrait and common aspect ratios.
- [ ] Profile import/export and shareable JSON format.
- [ ] Package-name validation via user-provided app selection; no silent app monitoring.
- [ ] Better screenshot preview alignment, crop and rotation controls.
- [ ] Per-profile mask groups and enable/disable toggles.
- [ ] Processing queue with explicit cancellation and bounded concurrency.
- [ ] Audio track selection and optional audio transcoding fallback.

## Milestone 0.6.0 — Performance & Release Hardening (planned)

- [ ] Device capability detection and conservative encoder fallback.
- [ ] Direct path fallback when recordable EGL configuration is unavailable.
- [ ] Rotation and app-window resize reconfiguration.
- [ ] Memory/thermal benchmark suite.
- [ ] Long-session tests and leak checks.
- [ ] Accessibility, localization and privacy review.
- [ ] Signed release build and reproducible release notes.

## Next-chat handoff

When continuing this project in another chat:

1. Read this root ROADMAP.md first, then README.md and docs/ARCHITECTURE.md.
2. Treat 0.3.0 as the current development milestone.
3. Confirm the latest main commit before editing; do not assume earlier chat SHAs are current.
4. Keep GitHub Actions disabled unless the user explicitly asks for a build workflow.
5. Do not mark a feature tested merely because source code was committed.
6. Prioritize compilation and physical-device validation before expanding the temporal algorithm.
7. Keep this roadmap and docs/ROADMAP.md synchronized after every substantial milestone.

## Release principle

A milestone is complete only after code review, successful compilation, runtime tests, permission/lifecycle checks and representative device measurements. Source implementation alone does not count as a validated release.
