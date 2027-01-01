# Temporal Reconstruction — 0.3.0

## Current prototype

The first Temporal mask mode is intentionally modest and offline-only.

1. The video decoder sends one frame at a time to the GPU through a SurfaceTexture.
2. OpenGL renders a 32×18 analysis image into a small framebuffer.
3. A 2.3 KiB RGBA buffer is read back and converted to a 576-byte grayscale plane.
4. Block matching searches a bounded ±4-pixel neighbourhood across small image patches.
5. The median accepted displacement becomes a global scene-motion estimate.
6. The current frame is rendered through the mask shader. Inside a Temporal mask, the shader samples the previous output-resolution GPU history texture at the motion-adjusted coordinate.
7. The current frame is copied into the history texture for the next iteration.

The temporal resources are created only when the user selected a Temporal mask and the offline processor enabled temporal reconstruction. Live recording passes enableTemporalRestoration=false; Temporal masks fall back to edge-guided fill during live recording.

## Memory and performance

- One previous-frame RGBA texture at output dimensions. The offline output is capped at 1920 pixels on the long edge; at 1920×1080 the history texture is approximately 7.9 MiB before implementation overhead.
- One 32×18 RGBA analysis texture (2,304 bytes).
- One reusable 32×18 RGBA direct readback buffer.
- One 32×18 grayscale previous-frame plane.
- A fixed number of block-matching vectors and small temporary lists.
- No full-resolution CPU Bitmap copy and no recording-length frame queue.

The GL readback can stall the graphics pipeline. This mode is therefore intended for offline processing, where longer processing time is preferable to gameplay frame loss.

## Quality limits

The estimator outputs one global translation vector. It does not produce dense or per-block optical flow. The shader also rejects samples whose previous-frame source coordinate falls inside a configured mask, and uses edge fill when confidence is below the initial threshold. This avoids copying the same static button from the history frame, but also means that only pixels exposed by camera/scene motion can contribute. It cannot reliably model:
- Parallax and depth-dependent motion.
- Independent moving objects.
- Scene cuts or camera teleports.
- Occlusion/disocclusion at mask boundaries.
- Rapid motion blur or large deformation.

For these conditions, Temporal mode may produce ghosting or copy stale pixels. Use Blur, Solid or Edge Restore when temporal evidence is unreliable.

## Next implementation steps

- Replace global shift with a small local motion field and confidence score.
- Keep a fixed two- or three-frame history window, never a duration-dependent queue.
- Detect scene cuts and reset the history.
- Reject pixels that are occluded or inconsistent across frames.
- Compare each candidate frame against a confidence threshold before filling a mask.
- Add a preview and strength slider; keep AI inpainting optional and offline-only.

## Validation

Use controlled clips with known translation, parallax, independently moving subjects, scene cuts and static backgrounds. Compare against the original unmasked frame wherever ground truth exists. Publish the exact source clip, output settings and device used. Do not describe the prototype as dense optical flow or AI inpainting.
