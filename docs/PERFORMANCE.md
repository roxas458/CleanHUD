# Performance and Benchmarking

No quantitative memory or FPS improvement is claimed until this version has been tested on physical devices.

## Scenarios

1. App installed but idle (verify no foreground service or GL thread exists).
2. Direct recording in Smooth mode at 30 FPS for 10 minutes while a game is active.
3. Direct recording with a saved profile containing masks but live masking disabled; verify there is no GL renderer.
4. Opt-in live masked recording with one region, then eight regions, at 30 FPS; compare frame pacing and thermals against direct capture.
5. Offline processing of 1-, 10-, and 30-minute clips, with both ordinary masks and Temporal reconstruction.
6. Temporal restoration with static backgrounds, camera pans, local moving objects, mask overlaps, repeated textures, hard cuts, fades and low-texture regions.
7. Original/result preview switching, looping and page-disposal cleanup.
8. Audio passthrough with supported AAC input, unsupported audio format, and no-audio source clips.
9. Profile layout selection for portrait, landscape, same-aspect different resolutions, and different aspect ratios.
10. Game switching and system-initiated projection stop.
11. A 30-minute live soak test to detect memory growth and thermal throttling.
12. Cancellation, low-storage failure, unsupported-codec failure, and app interruption during offline processing.

## Metrics

| Metric | Capture |
|---|---|
| Memory | PSS, Java heap, native heap, GL allocations |
| Frame pacing | Capture/SurfaceTexture timestamps, rendered frames, encoder timestamps |
| Latency | Capture-to-encoder delay, per-frame GL time, offline frames/second |
| Compute | CPU/GPU utilization |
| Thermal | Device thermal status and throttling events |
| Battery | Battery percentage/current over a controlled interval |
| Stability | Crashes, ANRs, projection stops, file-finalization errors |

## Compare

Use the same game, scene, resolution, FPS, brightness, and thermal starting state with and without CleanHUD. Treat direct capture as the baseline and separate it from optional live mask compositing overhead. Compare the recommended offline-cleanup workflow separately from live masking. For Temporal mode, report the cost of the 64×36 readback, local 8×5 block matching, 70%-scale three-slot history ring (two previous frames), shader sampling and scene-cut reset separately from ordinary masking. Verify audio/video synchronization with a sample containing identifiable audio cues.

Set numeric thresholds only after the first real-device baseline. A long recording must not cause memory use to grow with recording duration. For offline processing, peak memory must stay bounded as clip duration increases.
