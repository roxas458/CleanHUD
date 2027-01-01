# Changelog

## 0.2.0 — HUD Mask Engine

- Added local game profiles with normalized rectangular mask regions.
- Added a drag-to-create mask editor with optional downscaled screenshot backgrounds persisted per game profile.
- Added per-profile mask-style selection.
- Added OpenGL ES masking for live recording when the selected profile contains regions.
- Preserved the direct Surface-to-encoder path for profiles without masks.
- Added blur, solid fill, and experimental edge-guided fill shader modes.
- Added offline H.264 processing of selected videos using bounded decoder/GPU/encoder flow.
- Added RU/EN UI text for profiles, masks, and offline processing.
- Documented limitations: no automatic game detection, no audio passthrough in offline export, and no general-purpose AI inpainting.

## 0.1.0 — Direct Record foundation

- Added explicit MediaProjection permission flow.
- Added a mediaProjection foreground service and persistent recording notification with Stop action.
- Added direct Surface-to-MediaCodec H.264 encoding and MP4 muxing.
- Added MediaStore export to Movies/CleanHUD on Android 10+ and app-specific storage fallback on Android 8/9.
- Added low-memory and standard output-size presets.
- Added localized Russian/English recording and error states.

## 0.0.1 — Project scaffold

- Defined CleanHUD scope and low-memory architecture.
- Added the initial Compose settings screen and project documentation.
