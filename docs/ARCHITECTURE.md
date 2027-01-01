# Architecture

## Product boundary

CleanHUD is a companion recorder. It does not modify a game, inject code into it, change touch input, or require root. The game continues to draw and receive its controls normally. CleanHUD processes only the image stream that the user explicitly allowed Android to capture.

## Live recording

Recommended path (default: live HUD masking disabled):

MediaProjection → VirtualDisplay → encoder input Surface → H.264 MediaCodec → MediaMuxer → MP4.

This is the lowest-overhead path in the app: capture is delivered directly to the encoder surface. The recommended workflow removes embedded controls afterward using the offline processor. The default smooth preset caps the long edge at 1280 pixels and targets 30 FPS.

Optional live-mask path (explicit user opt-in and a profile with regions):

MediaProjection → VirtualDisplay → SurfaceTexture producer Surface → OES texture → OpenGL ES mask shader → EGL encoder window Surface → H.264 MediaCodec → MediaMuxer → MP4.

The masked path uses one GL thread and a fixed shader array of up to eight rectangles. Its vertex buffer is reused, SurfaceTexture notifications are coalesced while the renderer is busy, temporal samplers are not rebound for non-temporal styles, and GL error polling is sampled. This path still adds per-frame GPU work and is not recommended on thermally constrained devices when stable gameplay is the priority.

## Profile model

Each profile stores a stable local ID, display name, optional Android package-name metadata, a persisted screenshot preview URI, and up to eight normalized rectangles with a style (BLUR, SOLID, or EDGE_RESTORE). The screenshot is loaded asynchronously and downscaled for editor display.

Coordinates are floats in [0,1] relative to the captured frame, not absolute screen pixels. This allows one profile to scale between resolutions, but it does not automatically compensate for HUD layouts that change across aspect ratios or game settings. Profiles are selected manually; no Usage Access or accessibility monitoring is used.

## GPU renderer

GlMaskRenderer owns a dedicated HandlerThread and EGL context, one external OES texture attached to SurfaceTexture, one producer Surface used by MediaProjection or a video decoder, one EGL window Surface wrapping the H.264 encoder input Surface, and a shader with a fixed maximum of eight normalized regions.

Blur is a small fixed sampling kernel. Solid fill uses a neutral dark color. Edge restore samples nearby pixels around the region boundary and blends them into the masked area. The last style is an experimental edge extrapolation, not temporal reconstruction or AI inpainting.

When the GL renderer is closed, it releases the producer Surface, SurfaceTexture, texture, program, EGL surface, EGL context, and EGL display.

## Offline video processing

OfflineMaskProcessor opens a user-selected URI with MediaExtractor, selects the video track, decodes into the renderer input Surface, and re-encodes the rendered frames into an MP4 file. It waits for the GPU to process each decoder output before releasing the next frame to the rendering stage. This provides a bounded one-frame-at-a-time path rather than an unbounded frame queue.

The 0.3.0 processor attempts to copy the first compressed source audio track without re-encoding when the device MP4 muxer accepts its MediaFormat. Audio samples use a bounded direct buffer and keep their source presentation timestamps. Unsupported audio formats are reported and omitted rather than decoded silently. Multiple audio tracks are not implemented yet. The output video is H.264 and the original source is not overwritten. HDR, variable frame rate, rotation metadata, audio/video synchronization and vendor-specific decoder behavior require further validation.

## Restoration strategy

The edge-fill shader is only a first visual experiment. It can hide high-contrast controls where neighboring pixels are similar, but it can smear textures and moving objects. The 0.4.0 Temporal style is offline-only. It analyzes a 64×36 grayscale image and estimates an 8×5 sparse local block-matched motion field. The shader interpolates local vectors and samples two preceding GPU frames independently. A three-slot ring holds two prior frames plus a write slot; each history texture is 70% of output width/height. Per-vector confidence, configured-mask overlap rejection, out-of-frame checks, candidate disagreement and a hard-cut luma heuristic prevent some stale-frame copies. When evidence is weak, the shader falls back to edge fill. This is sparse block-based optical flow, not dense per-pixel flow or learned inpainting; parallax, repeated textures, thin geometry and severe occlusion remain limitations. Heavy learned inpainting remains an optional offline feature.

## Lifecycle

- Ask for screen-capture consent for each new session.
- Start the media-projection foreground service only after user consent.
- Register the projection stop callback and release dependent resources on stop, permission revocation, errors, and shutdown.
- Never reuse a MediaProjection token for a second virtual display.
- Process only a user-selected file and keep the original unchanged.
- Do not silently resume capture or processing after the user stops it.

## Compatibility boundaries

Android may block capture for secure windows or protected content. Games can animate or reposition HUD controls dynamically. A static mask may cover scene objects when those objects move behind it. The editor uses a reference preview canvas; final placement must be checked against the actual game's output. App-window capture size changes and rotation handling still need physical-device tests.
