# JARVIS

An Android personal-assistant project built from scratch.

## Version 0.2.0

- Kotlin and Jetpack Compose interface.
- Persian text commands and initial speech-to-text input through the Android speech recognition activity.
- Basic Persian text normalization (Arabic/Persian character variants and punctuation).
- Local app launching for Telegram, WhatsApp, Chrome, and YouTube when installed.
- Persian text-to-speech completion feedback after a supported app launch succeeds.
- GitHub Actions workflow for building a debug APK.

## Important limitations

This is an early prototype, not a general-purpose autonomous assistant yet.

- Natural-language understanding is currently a small offline keyword/intent router for the listed app-launch actions; it does not understand arbitrary requests.
- The spoken "انجام شد" confirmation is emitted only after Android successfully accepts the app launch request. It does not verify that the user completed a later task inside the opened app.
- Speech recognition availability, Persian language support, and offline behavior depend on the Android device and installed recognition provider. Offline recognition is not guaranteed.
- The always-listening "Hey JARVIS" wake phrase, including while the screen is off, is not implemented.
- Sending files or messages to arbitrary Telegram contacts is not implemented.
- Physical-device validation and a successful APK build are still required.

## Build

GitHub Actions installs Gradle 8.11.1 and runs `gradle assembleDebug`. A successful build uploads the debug APK as the `jarvis-debug-apk` artifact.
