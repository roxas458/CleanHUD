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

## Future temporal reconstruction

A stronger offline method could keep a small fixed window of neighboring decoded frames, align them using optical flow, and select pixels that are not covered by the HUD in each frame. The window must remain fixed-size. The method should reject disocclusion mismatches and display a confidence/quality warning. It must not pretend to recreate hidden content exactly.

## User expectations

- A mask removes pixels from the output, not from the game display.
- Touch input remains unchanged because CleanHUD does not modify the game.
- Source files remain unchanged during offline processing.
- Offline processed videos are H.264 and currently have no audio track.
- AI restoration is not implemented and is not required for normal recording.
