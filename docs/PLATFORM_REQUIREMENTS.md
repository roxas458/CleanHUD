# Android Platform Requirements

## MediaProjection

- Request user approval before every new capture session.
- Declare FOREGROUND_SERVICE and FOREGROUND_SERVICE_MEDIA_PROJECTION, plus a service with android:foregroundServiceType="mediaProjection".
- Start the foreground service only after the user grants capture consent.
- Register the projection stop callback before creating the virtual display.
- Treat each MediaProjection consent result as a one-session resource. Do not reuse it to create another virtual display.
- Release the virtual display, surfaces, codec, muxer, GL renderer, and worker resources when the user or system stops capture.
- Handle capture size/orientation changes using the documented resize/surface-update flow. The current prototype still needs rotation tests and dynamic surface reconfiguration.

## GPU path

The masked live path uses Android SurfaceTexture as a producer/consumer bridge and OpenGL ES 2.0 external textures. EGL operations run on a dedicated GL thread, not the UI thread. The EGL output surface wraps the encoder input Surface. Devices without a compatible recordable EGL configuration or external-texture support may fail to start masked recording; a later fallback should offer direct recording with masks disabled.

The offline path uses a MediaCodec decoder output Surface connected to SurfaceTexture and the same GPU renderer. It re-encodes video to H.264; it currently drops audio.

## App-window capture

Android 14 introduced app-window sharing. The system chooser may let the user choose a single app or the full display. The first prototype sizes its encoder from display metrics and does not yet implement dynamic capture-resize callbacks. For reliable framing, choose the full display. CleanHUD respects the system selection and protected-window rules.

## Restrictions

CleanHUD must respect secure windows, protected media restrictions, and Android permission prompts. It does not use accessibility services or attempt to bypass restrictions.

## Official documentation

- Media projection guide: https://developer.android.com/media/grow/media-projection
- SurfaceTexture API: https://developer.android.com/reference/android/graphics/SurfaceTexture
- OpenGL ES environment: https://developer.android.com/develop/ui/views/graphics/opengl/environment
- Foreground service types: https://developer.android.com/develop/background-work/services/fgs/service-types#media-projection
