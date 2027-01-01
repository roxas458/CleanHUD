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

## Phase 2 — Manual HUD masking

- [ ] Add a game profile library.
- [ ] Add a mask editor with drag/resize controls.
- [ ] Support multiple regions and normalized coordinates per resolution.
- [ ] Composite masks in a GPU shader before encoding.
- [ ] Add a clear warning/preview explaining that covered pixels are lost.

## Phase 3 — Performance hardening

- [ ] Add bounded back-pressure and explicit overload behavior.
- [ ] Profile PSS, CPU/GPU, encoder latency, thermal state, and battery.
- [ ] Test long sessions and lifecycle interruption paths.
- [ ] Add device-specific fallbacks where necessary.

## Phase 4 — Offline restoration

- [ ] Prototype temporal background reconstruction for static HUD regions.
- [ ] Process clips in bounded chunks.
- [ ] Make restoration opt-in and show artifacts/quality trade-offs.
- [ ] Keep heavy models optional and avoid bundling them in the base APK.

## Phase 5 — Engine integrations

- [ ] Define a small integration contract for open-source game ports.
- [ ] Prototype a renderer/HUD-layer bridge for one supported engine.
- [ ] Document per-game integration requirements and licensing.

## Release principle

A phase is complete only after build, runtime, permission/lifecycle, and performance checks pass on representative physical devices. Source implementation alone does not count as validation.
