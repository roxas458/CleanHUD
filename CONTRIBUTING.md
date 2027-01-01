# Contributing

Thanks for helping improve CleanHUD.

## Development principles

- Preserve the no-root, user-consent capture model.
- Keep the idle app free of capture services, polling, and background watchers.
- Avoid full-resolution Bitmap copies in the recording path.
- Keep every processing queue bounded and independent of recording duration.
- Do not add analytics, ads, accounts, or network dependencies without a documented product decision.
- Keep AI restoration out of the live gameplay path.

## Validation

Before submitting a change, build the debug variant and test on a physical Android device when possible. Performance changes should include the device model, Android version, resolution, FPS, codec, duration, and before/after PSS or frame-pacing results.

Do not mark a feature complete based only on source changes. Document what was built, what was tested, and what remains unverified.
