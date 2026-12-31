# JARVIS

## Version 0.8.0 — foreground Hey JARVIS listener

- User-started foreground microphone service keeps a visible ongoing notification while listening.
- Listens for the English wake phrase `Hey JARVIS`, then captures one command in the configured Persian or English language and hands it to the assistant.
- The service can be stopped from the app or its notification.
- This uses Android's installed speech-recognition provider in a restart loop; it is not a dedicated low-power offline wake-word model. Recognition availability, latency, network use, battery consumption, and behavior under vendor battery restrictions vary by device. Android may stop microphone services in some situations; this cannot be guaranteed to listen through reboot, force-stop, or system restrictions.

Android personal assistant foundation built with Kotlin and Jetpack Compose.

## Version 0.4.0 — indexed memory and cloud sync foundation

- Fast-first execution: known local Android app launches are attempted before any AI network request.
- Provider-neutral AI contracts and ordered OpenAI-compatible API failover.
- Device diagnostics and conservative model-tier recommendations.
- Indexed Room/SQLite memory database with short-term, long-term, and operational categories.
- Offline-first memory repository and bounded upload queue.
- HTTPS-only cloud memory transport with device pairing, bearer-token storage, and bounded request timeouts.
- Bidirectional sync coordinator with paged download cursor and local merge.
- Cloudflare D1 schema and Worker API source under `cloud/`.

## Architecture status

| Component | Status |
|---|---|
| Fast local app-launch path | Implemented (limited supported apps) |
| API provider chain | Implemented for OpenAI-compatible chat-completions endpoints |
| Provider configuration UI | Basic single-provider form |
| Device capability detection | Implemented |
| Indexed local memory database | Implemented in source; Room/KAPT build not yet verified |
| Cloud D1 database | Created in Cloudflare account; schema applied |
| Cloud memory Worker | Source committed; deployment not yet confirmed |
| Device pairing and cloud sync | Android client/coordinator implemented; end-to-end test pending |
| Downloadable on-device model runtime | Not yet integrated |
| Model download, integrity verification and lifecycle | Not yet implemented |
| Remote device command transport | Not yet implemented |
| General-purpose Android action tools | Not yet implemented |
| Hey JARVIS foreground wake listener | Implemented as a user-started service using Android speech recognition; device validation and dedicated offline wake-word model pending |

## Memory design

- Local SQLite is the primary offline store; cloud is a synchronization replica.
- Records have stable IDs, category, timestamps, version, deletion marker, and sync state.
- Uploads are bounded to 100 records per batch; API provider keys are excluded from memory payloads.
- Cloud requests require HTTPS and device bearer authentication.
- The Worker source expects D1 binding `DB` and secrets `PAIRING_CODE` and `AUTH_SECRET`. Do not put either secret in source control or the APK.

## Performance and security principles

1. Execute deterministic local actions before invoking an LLM.
2. Never make network calls on the Android main thread.
3. Use bounded provider timeouts and ordered failover.
4. Keep AI providers replaceable; memory and device tools must not depend on a particular model.
5. Pair devices before cloud access; keep API keys local and never sync them.
6. Do not enable remote device control without scoped authorization and execution receipts.

## Build

GitHub Actions installs JDK 17 and Gradle 8.11.1, then runs `gradle assembleDebug`. A successful workflow uploads `app-debug.apk` as the `jarvis-debug-apk` artifact.
