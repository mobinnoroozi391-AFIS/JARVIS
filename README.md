# JARVIS

A from-scratch Android personal assistant foundation.

## Current scope (0.1.0)

- Kotlin and Jetpack Compose Android application.
- Text command input.
- Initial speech-to-text input using the Android speech recognition activity.
- Local app launching for Telegram, WhatsApp, Chrome, and YouTube when installed.
- GitHub Actions workflow to build and publish a debug APK artifact.

## Important limitations

- The always-listening "Hey JARVIS" wake phrase is **not implemented**.
- Speech recognition availability, language support, and offline behavior depend on the Android device and installed recognition provider. This version does not promise offline speech recognition.
- Sending files/messages to arbitrary Telegram contacts is not implemented. It requires a separate design using supported Android and Telegram interfaces.
- The app has not yet been validated on a physical device.

## Build

The GitHub Actions workflow installs Gradle 8.11.1 and runs:

```bash
gradle assembleDebug
```

The debug APK is uploaded as the `jarvis-debug-apk` workflow artifact when the build succeeds.
