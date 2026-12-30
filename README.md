# JARVIS

Android personal assistant foundation built with Kotlin and Jetpack Compose.

## Version 0.3.0 — modular AI foundation

- Fast-first execution: known local Android app launches are attempted before any AI network request.
- Provider-neutral AI contracts so cloud providers and local inference engines can be swapped without coupling memory to a model.
- Ordered OpenAI-compatible API failover with bounded connection/read timeouts and HTTPS-only endpoints.
- On-device provider configuration; API keys are stored locally and are not part of shared memory.
- Device diagnostics (Android version, available/total RAM, low-RAM classification) and conservative model-tier recommendations.
- Offline-first local memory store with short-term, long-term, and operational memory categories.
- Async orchestration so AI network requests do not block the UI.
- Android Internet permission and Persian speech/text interface.

## Architecture status

| Component | Status |
|---|---|
| Fast local app-launch path | Implemented (limited supported apps) |
| API provider chain | Implemented for OpenAI-compatible chat-completions endpoints |
| Provider configuration UI | Basic single-provider form; multiple providers can be stored through the provider store |
| Device capability detection | Implemented |
| Memory model and local persistence | Implemented as a local prototype |
| Downloadable on-device model runtime | Not yet integrated |
| Model download, integrity verification and lifecycle | Not yet implemented |
| Shared cloud memory backend and conflict resolution | Not yet implemented |
| Device pairing and remote command transport | Not yet implemented |
| General-purpose Android action tools | Not yet implemented |
| Always-on wake word | Not implemented |

## Performance principles

1. Execute deterministic local actions before invoking an LLM.
2. Never make network calls on the Android main thread.
3. Use bounded provider timeouts and ordered failover.
4. Do not load a local model unless its runtime, weights, and available-memory requirements have been checked.
5. Keep AI providers replaceable; memory and device tools must not depend on a particular model.

## Security notes

- Provider endpoints must use HTTPS.
- API keys are stored only in the app's local preferences in this prototype. This is not a hardened secret vault; do not use a shared or compromised device.
- API keys must never be copied into cloud memory synchronization.
- Remote device control must require explicit device pairing, authenticated encrypted transport, scoped permissions, and execution receipts before it is enabled.

## Build

GitHub Actions installs JDK 17 and Gradle 8.11.1, then runs `gradle assembleDebug`. A successful workflow uploads `app-debug.apk` as the `jarvis-debug-apk` artifact.
