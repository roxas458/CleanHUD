# Compatibility Notes

## Android

- Minimum SDK: API 26 (Android 8.0).
- Compile SDK: API 37.
- Target SDK: API 36.
- Each new recording requires a fresh MediaProjection user-consent result.
- Android 10+ exports MP4 files to Movies/CleanHUD through MediaStore.
- Android 8/9 use the app-specific Movies directory.
- The first prototype uses a fixed 30 FPS target and needs testing across vendor H.264 encoders.
- Dynamic capture resizing and display rotation still need validation.

## Game behavior

CleanHUD is not a universal game-HUD detector yet. The initial strategy is direct recording; later versions will add user-defined masks and per-game profiles. Games can:

- Draw controls directly into the game frame.
- Move or animate controls based on orientation, aspect ratio, or gameplay state.
- Use anti-capture/secure-window flags or protected video surfaces.
- Draw HUD elements with unusual shaders, transparency, or overlapping effects.

A manually masked region will hide everything beneath that region. Reconstruction is best-effort and may create artifacts. Clean removal is expected only when the game/engine exposes a separate HUD layer or an integration hook.
