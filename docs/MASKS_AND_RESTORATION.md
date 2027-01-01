# Masks and Restoration Experiments

## Coordinate format

Each region stores four normalized floating-point values: left and right horizontal coordinates in [0,1], and top and bottom vertical coordinates in [0,1].

The editor can display a user-selected game screenshot. The image is decoded off the UI thread and downscaled to a maximum 960-pixel long edge using RGB_565 to keep editor memory bounded. The screenshot URI is persisted with the profile. Drag coordinates map to normalized image coordinates. When no screenshot is imported, the editor falls back to a portrait/landscape grid. The same region can be applied at a different capture resolution. It does not guarantee correct placement when the game changes HUD layout, aspect ratio, or orientation.

The profile is selected manually. An optional package name is stored as descriptive metadata only; CleanHUD does not monitor which app is in the foreground. Screenshot previews are local editor references and are not embedded into video exports.

## Shader styles

### Blur

A small fixed sample kernel reads nearby pixels from the OES texture. This reduces legibility of buttons and labels but can still reveal their shapes. It is low-cost compared with learned inpainting.

### Solid

Replaces the selected region with a neutral dark color. This is predictable and fast, but visibly covers scene content.

### Edge restore (experimental)

Samples pixels just outside the selected rectangle and blends them to fill the covered area. This is a simple edge-guided extrapolation, not a true reconstruction algorithm. It can work acceptably when the background is smooth and can fail badly when objects move behind the HUD, edges cross the mask, or the background has fine detail.

## Temporal reconstruction (0.4.0)

The Temporal mask mode is available only in the offline video processor. A 64×36 grayscale analysis plane feeds an 8×5 sparse local block-matched motion field. Every grid cell searches a 5×5 patch over a bounded ±6-pixel window and receives a confidence score based on texture and match quality. The renderer independently estimates motion against each of the two previous decoded frames.

The GPU keeps a fixed three-slot ring of 70%-scale RGBA textures: two previous frames plus the current write slot. At 1920×1080 output, their combined pixel allocation is approximately 11.6 MiB before driver overhead. The shader interpolates local vectors and warps both historical candidates independently. It rejects coordinates outside the frame or inside any configured mask, compares candidates to reduce some ghosting, and falls back to edge fill when confidence is low. A hard-cut luma heuristic clears temporal history when the scene changes.

This is **sparse local block-matched optical flow**, not dense per-pixel flow and not learned inpainting. The grid cannot fully follow thin boundaries or highly deformable objects, and a ±6-pixel search window can miss fast motion. Repeated textures, motion blur, complex parallax, flashes, fades and severe occlusion still need real-video testing. Scene-cut detection and overlap rejection are heuristics, not semantic visibility analysis. Hidden pixels are not guaranteed to be recovered exactly.

Live recording deliberately maps Temporal masks to edge fill. It does not run analysis readbacks or allocate history textures during gameplay.

## Audio preservation

The offline processor attempts to copy the first compressed source audio track to the new MP4 without decoding or re-encoding it. This preserves the source audio samples where the Android MP4 muxer accepts the original format. Unsupported formats or devices may cause the audio track to be omitted; the UI reports that result. Multiple audio tracks, all codec/container combinations, HDR, variable frame rate, edit lists and exact synchronization have not been comprehensively validated.

## Comparison preview

After processing, the user can switch the preview between the selected original video and the exported CleanHUD result. Only one video is shown at a time; switching sources restarts playback. This is a review aid rather than a synchronized frame-by-frame A/B viewer.

## User expectations

- A mask removes pixels from the output, not from the game display.
- Touch input remains unchanged because CleanHUD does not modify the game.
- Source files remain unchanged during offline processing.
- Offline processed videos are H.264. The first source audio track is copied when the device muxer supports its format.
- AI restoration is not implemented and is not required for normal recording.
