# Temporal Reconstruction — 0.4.0

## Current pipeline

Temporal restoration runs only after a user selects a source video and a profile containing at least one Temporal mask. Live recording does not perform optical-flow readback or keep temporal history.

1. MediaCodec decodes one source frame to the renderer's SurfaceTexture.
2. OpenGL creates a small 64×36 analysis image; a reusable 9,216-byte RGBA readback buffer is converted into one of three reusable 2,304-byte grayscale planes.
3. The estimator independently matches an 8×5 grid of local 5×5 image patches. Each block searches a bounded ±6-pixel displacement window.
4. Every local vector receives a confidence score based on photometric error, texture variance and best/second-best match separation. Flat or ambiguous patches contribute no reliable vector.
5. The current frame is compared with the latest and second-latest grayscale frames. The renderer creates two independent motion fields rather than multiplying a single vector by two.
6. The shader interpolates local vectors across the mask and warps samples from the two previous GPU frames. A sample is rejected when its mapped coordinate is outside the frame, falls inside any configured HUD mask, or its motion confidence is too low.
7. When both candidate samples are valid and visually consistent, the shader blends them with greater weight on the nearer frame. When they disagree, it selects the stronger local match rather than blending a likely ghost.
8. If no temporal sample passes the guards, the renderer uses the existing edge-guided fallback.
9. A hard-cut heuristic compares downsampled luma change and resets all history references before the new scene is used for reconstruction.

The GPU history uses a three-slot texture ring: the current frame is written into a free slot after output rendering, while the other two slots retain the preceding frames. This avoids copying old history textures between slots and never allocates memory based on clip duration.

## Local motion model: what it is and is not

The 8×5 field is **sparse local block-matched optical flow**. It is materially different from the 0.3.0 global median shift: a moving object and the background can receive different displacement estimates. The shader interpolates those grid vectors for masked pixels.

It is not dense per-pixel optical flow, a semantic occlusion network, or a learned video-inpainting model. Each vector describes a small patch, and the 64×36 analysis scale limits the smallest detail that can be tracked. The bounded search window can miss fast motion. Repeated textures, very low-texture scenes, thin object boundaries, severe occlusion, motion blur, deformation and complex parallax can still produce incorrect or unavailable vectors.

The scene-cut detector is a conservative luma heuristic: it samples the analysis plane and declares a cut only when mean absolute luma change is high and the fraction of nearly unchanged samples is low. It is not a semantic classifier; flashes, fades and unusual effects require real-clip testing.

The mask-overlap guard checks whether a projected historical coordinate falls inside a configured mask. The two-frame disagreement test helps reject some stale or occluded candidates, but it does not prove geometric visibility. Restoration remains best-effort: pixels hidden by the HUD are not guaranteed to be recovered exactly.

## Memory and GPU work

For the maximum offline output size of 1920×1080:

- Three RGBA history textures are each allocated at 70% width and height: 1344×756.
- Combined history allocation is approximately 12,192,768 bytes (11.6 MiB), excluding driver/framebuffer overhead.
- The analysis target is 64×36 RGBA (9,216 bytes).
- The reusable CPU readback is 9,216 bytes.
- Three luma planes use 6,912 bytes total.
- Local-flow uniforms contain two 8×5 grids of vec4 values; their CPU-side arrays are reused.
- No full-resolution CPU Bitmap is created and no frame queue grows with video duration.

At smaller output resolutions, history texture memory falls with the square of the output scale. The 70% scale is a compromise: it bounds memory while retaining more detail than a half-resolution history. Sampling history at output size uses GPU linear filtering, so some softness is expected.

The per-frame glReadPixels remains a synchronization point and may stall the GPU. Temporal mode therefore stays offline-only. The ring avoids full-frame history copies between textures, but no latency or battery improvement is claimed until it is benchmarked on actual phones.

## Comparison preview

After a successful export, the processing page can switch one VideoView between the original selected source and the cleaned result. Only one preview is active at a time; it loops for visual comparison and stops when the processing page is disposed. This is a review aid, not a frame-accurate synchronized A/B comparator.

## Validation matrix

Use source clips with:

- Static scenes and a moving camera.
- Independent moving characters, vehicles and background animation.
- Objects entering and leaving behind a masked control.
- HUD elements over detailed textures and over low-texture skies/walls.
- Repeated patterns, foliage, thin geometry and particle effects.
- Hard scene cuts, flashes, fades and camera teleports.
- Fast pans, motion blur and frame-rate variation.

Where an original unmasked reference exists, compare the reconstructed region against the actual frame. Inspect ghost trails, soft edges, incorrect object motion and stale HUD pixels. Record phone model, Android version, GPU, source/output resolution, codec and processing speed. Do not equate unit tests or synthetic translations with proof of visual quality on game footage.
