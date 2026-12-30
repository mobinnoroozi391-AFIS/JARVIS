# JARVIS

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
| Always-on wake word | Not implemented |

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
