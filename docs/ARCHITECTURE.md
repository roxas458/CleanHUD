# Architecture

## Product boundary

CleanHUD is a companion recorder. It does not modify the game, inject code into it, change touch input, or require root. The game continues to draw and receive its controls normally. CleanHUD processes only the image stream that the user explicitly allowed Android to capture.

## Current implementation

```
MainActivity (Compose)
  └─ system MediaProjection consent
       └─ ScreenRecordService (foreground service)
            ├─ MediaProjection
            ├─ VirtualDisplay
            ├─ MediaCodec input Surface (H.264)
            ├─ MediaCodec output drain thread
            └─ MediaMuxer → MediaStore / app-specific Movies
```

The current path streams frames into the codec-owned input Surface. It does not create per-frame Kotlin Bitmap objects or retain raw frames in an application queue. Output is written continuously to an MP4 container.

The first milestone is video-only. Game playback audio is not implemented yet. Dynamic orientation/surface resizing needs device validation and follow-up work.

## Planned modules

```
app
 ├── ui/                 Compose screens, settings, game profiles
 ├── capture/            MediaProjection session and lifecycle (initial service exists)
 ├── pipeline/           Surface graph and bounded frame flow
 ├── encode/             MediaCodec encoder and muxer (initial path exists)
 ├── masks/              Manual regions and per-game layouts
 ├── processing/         Offline chunked frame processing
 ├── restore/            Optional temporal inpainting experiments
 ├── storage/            MediaStore / SAF export and history
 └── benchmark/          Frame pacing, PSS and thermal measurements
```

## Recording pipeline

### Direct Record — implemented in source, not yet device-validated

`MediaProjection` → `VirtualDisplay` → encoder input `Surface` → selected H.264 `MediaCodec` → `MediaMuxer` → MP4 destination.

The Low-memory preset caps the output long edge at 1280 pixels; the standard preset caps it at 1920 pixels. Both target 30 FPS. The service prefers a hardware encoder when requested and available, but device implementations differ and must be measured.

### Mask Mode — planned

`MediaProjection` → GPU/EGL processing surface → mask shader → encoder input `Surface` → `MediaCodec` → muxer.

Masks are normalized rectangles or polygons stored in a per-game profile. The mask editor must make clear that covered image content will be lost unless a later restoration pass reconstructs it.

### Clean After Recording — planned

Decode the saved file in bounded chunks. Process one frame or a small temporal window at a time, write each output frame, and release buffers immediately. The number of retained frames must have a fixed upper bound independent of recording duration.

### Engine Bridge — planned

Where a game port is open source and its renderer can be changed, expose a HUD visibility/render-layer hook. Prefer omitting the controls before composition over trying to reconstruct pixels afterward. This integration is per-engine/per-game and cannot be universal.

## Lifecycle

- Ask for screen-capture consent for each new session.
- Start the media-projection foreground service only after the user starts capture and grants consent.
- Register the projection stop callback and release every dependent resource on stop, permission revocation, app shutdown, and errors.
- Treat a projection token as a one-session resource; don't reuse it for another virtual display.
- A session must not silently restart after being stopped by the user or system.
- Recording metadata and masks stay local unless the user exports them.

## Compatibility boundaries

Android may block capture for secure windows or protected content. Some games may not permit capture, may render controls in unusual ways, or may change HUD positions dynamically. App-window capture and full-display capture have different system chrome behavior. These cases must be tested rather than bypassed.
