# Android Platform Requirements

The recorder follows Android's public screen-capture contract. These requirements are part of the design, not optional workarounds.

## MediaProjection

- Request user approval before every new capture session.
- Declare `FOREGROUND_SERVICE` and `FOREGROUND_SERVICE_MEDIA_PROJECTION`, plus a service with `android:foregroundServiceType="mediaProjection"`.
- Start the foreground service only after the user has granted the system capture request.
- Call `getMediaProjection()` from the foreground service and register the projection stop callback before creating the virtual display.
- Treat each MediaProjection consent result as a one-session resource. Do not reuse it to create another virtual display.
- Release the virtual display, surfaces, codec, muxer, and worker resources when the user or system stops capture.
- Handle capture size/orientation changes using the documented resize/surface-update flow rather than creating a second virtual display from the same projection. The initial prototype still needs rotation tests and surface-reconfiguration work.

## App-window vs full-display capture

Android 14 introduced app-window sharing. The system chooser may let the user choose a single app or the full display. The first prototype sizes its encoder from the physical display metrics and does not yet implement dynamic capture-resize callbacks. For reliable framing, choose the full display. Later work will add correct app-window resize handling. CleanHUD respects the system selection and never attempts to bypass protected-window rules.

## Restrictions

CleanHUD must respect secure windows, protected content, app restrictions, and Android permission prompts. It must not attempt to bypass them. Some apps also restrict playback-audio capture; audio support will be evaluated separately.

## Official documentation

- [Media projection guide](https://developer.android.com/media/grow/media-projection)
- [Foreground service types: media projection](https://developer.android.com/develop/background-work/services/fgs/service-types#media-projection)
- [Android 14 behavior changes: MediaProjection consent](https://developer.android.com/about/versions/14/behavior-changes-14#media-projection-consent)
