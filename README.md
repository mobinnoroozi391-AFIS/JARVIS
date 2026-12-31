# JARVIS

## Version 0.9.0 — shared local-first memory

### Shared memory behavior
- Each device writes memories to its local Room database first; memory capture does not require internet.
- After devices are paired, WorkManager schedules one-time and periodic synchronization when Android reports a connected network. Periodic work is subject to Android's scheduling and battery policies (minimum interval 15 minutes), so it is automatic but not instantaneous.
- The same account's paired phones and tablets upload pending records and download remote records.
- Records preserve a stable ID, category, created/updated/event timestamps, source device ID and label, optional location label, importance, deletion marker, and sync state.
- Daily review presents up to 10 short-term memories recorded on the device's local calendar day. The user chooses which ones to promote to long-term memory; promoted records enter the cloud sync queue.
- Synced short-term records older than 14 days are pruned locally by the background worker. Long-term and operational memories remain until deleted.
- Tombstones propagate deletions. Local pending changes are not overwritten by an older remote version.
- API keys and cloud pairing credentials are stored locally and are not included in memory payloads.

### Cloudflare resources
- D1 database: `jarvis-memory` (EU jurisdiction).
- Worker script: `jarvis-memory-api`.
- Worker bindings: D1 binding `DB`, plain-text `ACCOUNT_ID=primary`, and secret bindings `AUTH_SECRET` and `PAIRING_CODE`.
- The D1 provenance migration is in `cloud/migrations/0002_memory_provenance.sql`. It was applied to the connected D1 database on 2026-12-31.
- Worker source is in `cloud/worker.js`; base schema is in `cloud/schema.sql`.
- The Worker requires a reachable HTTPS URL. The Cloudflare account does not yet have a workers.dev subdomain enabled; enable it once in Cloudflare Dashboard → Workers & Pages before entering the Worker URL in the app. No URL is hard-coded into the APK.

### Android build
- Room database schema version 2 migrates existing local records without wiping them.
- WorkManager uses a connected-network constraint and exponential retry.
- Build: `gradle assembleDebug`.
- This feature still requires end-to-end testing on both the Samsung phone and Redmi tablet, including device pairing, background sync, and offline/online transitions.

## Existing assistant capabilities
- Ordered OpenAI-compatible cloud provider failover followed by the selected local model.
- Device capability detection and conservative model recommendations.
- Model download and local model lifecycle UI.
- User-started foreground `Hey JARVIS` listener using Android's installed speech-recognition provider. This is not a dedicated low-power offline wake-word model; recognition, battery use, and continued operation vary by device and Android restrictions.
- Persian and English voice input/output paths.

## Security and limitations
1. Keep `AUTH_SECRET` and `PAIRING_CODE` as Cloudflare Worker secrets; never put them in source control or the APK.
2. Memory text is currently stored as readable text in the local Room database and D1. HTTPS and device tokens protect transport and access, but end-to-end encryption at rest is not implemented yet; do not save highly sensitive secrets as memories.
2. Pair only devices that should share the same memory account.
3. Location is optional and is not inferred from a device label. It is only stored when a trusted location source explicitly supplies it.
4. WorkManager and Android battery management do not guarantee immediate sync; queued records remain local and retry when eligible.
5. Do not use D1 for large files, photos, or audio; it stores compact structured memory records.


### End-to-end memory encryption (v1)

- Memory text and location labels are encrypted on each Android device with AES-256-GCM before upload; the Worker and D1 store only the encrypted payload for those fields.
- The shared AES key is derived on-device using PBKDF2-HMAC-SHA256 (210,000 iterations) from the high-entropy pairing code. The derived key is stored in Android Keystore-backed encrypted preferences and is never sent to Cloudflare.
- Every device must be configured with the same pairing code (at least 32 characters). If a device loses its derived key, it must be paired again using that same code. Losing the pairing code means the encrypted cloud payloads cannot be recovered.
- Record IDs, kind, timestamps, device provenance, importance and deletion state remain visible to the Worker for synchronization. This is payload E2EE, not metadata hiding.
- Existing cloud rows that predate E2EE are still readable as legacy plaintext. They become encrypted when a device next uploads an updated version; they are not retroactively encrypted until then.
- Room's local memory table remains plaintext within Android app-private storage; this change protects cloud-synced payloads in transit and at rest in D1, not local database contents. Do not store passwords or recovery secrets as memories.
