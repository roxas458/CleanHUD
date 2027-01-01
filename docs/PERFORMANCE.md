# Performance and Benchmarking

The first direct recording path is implemented, but no performance claim is made until it has been measured on physical devices.

## Test matrix

Use at least one lower-tier, one mid-tier, and one higher-tier Android device. Record the exact device model, SoC, RAM, Android version/build, screen resolution, and refresh rate.

## Scenarios

1. App installed but idle (verify no foreground service or capture resources exist).
2. Direct recording in Low-memory mode at 30 FPS for 10 minutes.
3. Direct recording in Standard mode at 30 FPS for 10 minutes.
4. Game switching and system-initiated projection stop.
5. A 30-minute soak test to detect memory growth and thermal throttling.
6. Future Mask Mode with one region and then multiple regions.
7. Future post-processing of a 10-minute clip.

## Metrics

| Metric | What to capture |
|---|---|
| Memory | PSS and Java/native heap snapshots |
| Frame pacing | Encoder output timestamps, dropped/duplicated frames |
| Latency | Capture-to-encoder delay and processing time |
| Compute | CPU/GPU utilization |
| Thermal | Device thermal status and throttling events |
| Battery | Battery percentage/current over a controlled interval |
| Stability | Crashes, ANRs, projection stops, file finalization errors |

## Acceptance criteria

Set numeric thresholds only after the first real-device baseline. For each device class, define an allowed overhead budget and a maximum memory-growth slope. A long recording must not cause memory use to grow with recording duration.

Compare the same game, scene, resolution, FPS, brightness, and thermal starting state with and without CleanHUD. Separate the cost of capture from the cost of optional masking/restoration. Do not report the project as low-overhead until these comparisons exist.
