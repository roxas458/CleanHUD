# Roadmap

## Phase 0 — Project foundation

- [x] Define scope, privacy boundaries, and low-memory principles.
- [x] Create Kotlin/Compose Android app scaffold.
- [x] Add persistent performance preferences and RU/EN strings.

## Phase 1 — Direct recording foundation

- [x] Request MediaProjection consent for each session.
- [x] Declare and start the required media-projection foreground service.
- [x] Add a direct MediaCodec Surface input and MP4 muxing pipeline.
- [x] Add local MediaStore output on Android 10+.
- [ ] Validate permission, lifecycle, orientation, and stop paths on real devices.
- [ ] Verify output compatibility across vendor H.264 encoders.
- [ ] Add optional game playback audio capture where Android policy and source-app usage allow it.

## Phase 2 — HUD Mask Engine

- [x] Add local game profiles with normalized mask coordinates.
- [x] Add manual drag-to-create rectangular mask editor.
- [x] Add blur, solid-fill, and experimental edge-fill mask styles.
- [x] Add live OpenGL ES compositing when a profile contains masks.
- [x] Preserve the direct encoder path when no masks are configured.
- [x] Add offline video-only processing using a bounded GPU frame pipeline.
- [ ] Add profile import/export and package-name validation.
- [ ] Test live masked recording across aspect ratios, rotations, and refresh rates.
- [ ] Test offline processing with AVC, HEVC, HDR, and variable-frame-rate samples.
- [ ] Preserve source audio through a bounded audio-track passthrough pipeline.

## Phase 3 — Restoration and quality

- [x] Prototype edge-guided color fill at mask boundaries.
- [ ] Experiment with temporal background reconstruction for static HUD regions.
- [ ] Compare restoration quality against unmasked scene movement.
- [ ] Add side-by-side previews and a clear artifact warning.
- [ ] Keep heavy AI models optional and post-recording only.

## Phase 4 — Performance hardening

- [ ] Add bounded back-pressure and explicit overload behavior.
- [ ] Profile PSS, CPU/GPU, encoder latency, thermal state, and battery.
- [ ] Test long live sessions and long offline clips.
- [ ] Add device-specific fallbacks where necessary.

## Phase 5 — Engine integrations

- [ ] Define a small integration contract for open-source game ports.
- [ ] Prototype a renderer/HUD-layer bridge for one supported engine.
- [ ] Document per-game integration requirements and licensing.

## Release principle

A phase is complete only after build, runtime, permission/lifecycle, and performance checks pass on representative physical devices. Source implementation alone does not count as validation.
