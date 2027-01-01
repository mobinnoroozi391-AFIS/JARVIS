package com.jarvis.assistant.memory

import android.content.Context
import android.os.Build
import kotlinx.coroutines.flow.Flow
import java.util.UUID

class MemoryRepository(private val context: Context) {
    private val dao = MemoryDatabase.get(context).memoryDao()
    private val devicePrefs = context.getSharedPreferences("jarvis_memory_device", Context.MODE_PRIVATE)
    private val deviceId: String
        get() = devicePrefs.getString("device_id", null) ?: UUID.randomUUID().toString().also {
            devicePrefs.edit().putString("device_id", it).apply()
        }
    fun localDeviceId(): String = deviceId

    private val deviceLabel: String
        get() = (Build.MANUFACTURER + " " + Build.MODEL).trim().take(80)

    suspend fun remember(
        text: String,
        kind: MemoryKind = MemoryKind.SHORT_TERM,
        eventAt: Long? = System.currentTimeMillis(),
        locationLabel: String? = null,
        importance: Int = if (kind == MemoryKind.LONG_TERM) 5 else 0
    ): String? {
        val clean = text.trim()
        if (clean.isEmpty()) return null
        val now = System.currentTimeMillis()
        val existing = dao.findExact(clean)
        if (existing != null) {
            dao.upsert(existing.copy(kind = kind.name, updatedAt = now, syncState = 1, deletedAt = null,
                sourceDeviceId = deviceId, sourceDeviceLabel = deviceLabel, eventAt = eventAt,
                locationLabel = locationLabel, importance = importance.coerceIn(0, 5)))
            return existing.id
        }
        val id = UUID.randomUUID().toString()
        dao.upsert(StoredMemory(id, kind.name, clean, now, now, 1, null, deviceId, deviceLabel,
            eventAt, locationLabel, importance.coerceIn(0, 5)))
        return id
    }

    suspend fun recordEvent(text: String, importance: Int = 1): String? =
        remember(text, MemoryKind.OPERATIONAL, System.currentTimeMillis(), importance = importance)

    suspend fun promote(id: String, importance: Int = 5) {
        dao.getById(id)?.let {
            dao.upsert(it.copy(kind = MemoryKind.LONG_TERM.name, updatedAt = System.currentTimeMillis(),
                syncState = 1, importance = importance.coerceIn(1, 5)))
        }
    }

    suspend fun delete(id: String) {
        dao.getById(id)?.let {
            val now = System.currentTimeMillis()
            dao.upsert(it.copy(updatedAt = now, deletedAt = now, syncState = 1))
        }
    }

    suspend fun dailyCandidates(limit: Int = 10): List<StoredMemory> {
        val calendar = java.util.Calendar.getInstance().apply {
            set(java.util.Calendar.HOUR_OF_DAY, 0); set(java.util.Calendar.MINUTE, 0)
            set(java.util.Calendar.SECOND, 0); set(java.util.Calendar.MILLISECOND, 0)
        }
        return dao.dailyCandidates(calendar.timeInMillis, limit.coerceIn(1, 20))
    }
    suspend fun pruneOldShortTerm(days: Int = 14): Int {
        val now = System.currentTimeMillis()
        val shortTerm = dao.pruneSyncedShortTerm(now - days.coerceAtLeast(1) * 86_400_000L)
        val operational = dao.pruneSyncedOperational(now - 30L * 86_400_000L)
        return shortTerm + operational
    }

    fun observeRecent(limit: Int = 100): Flow<List<StoredMemory>> = dao.observeRecent(limit)
    suspend fun recent(limit: Int = 80): List<StoredMemory> = dao.find(null, limit.coerceIn(1, 500))
    suspend fun search(kind: MemoryKind? = null, limit: Int = 100) =
        dao.find(kind?.name, limit.coerceIn(1, 500))
    suspend fun pendingUploads(limit: Int = 100) = dao.pending(limit.coerceIn(1, 100))
    suspend fun markSynced(ids: List<String>) { if (ids.isNotEmpty()) dao.markSynced(ids) }

    suspend fun mergeRemote(items: List<StoredMemory>) {
        for (remote in items) {
            val local = dao.getById(remote.id)
            if (local == null || (local.syncState == 0 && remote.updatedAt > local.updatedAt)) {
                dao.upsert(remote.copy(syncState = 0))
            }
        }
    }

    suspend fun importLegacy(entries: List<MemoryEntry>) {
        for (entry in entries) {
            if (dao.getById(entry.id) == null) {
                dao.upsert(StoredMemory(entry.id, entry.kind.name, entry.text, entry.updatedAt, entry.updatedAt,
                    1, null, deviceId, deviceLabel, entry.updatedAt, null,
                    if (entry.kind == MemoryKind.LONG_TERM) 5 else 0))
            }
        }
    }

    suspend fun count() = dao.count()
}
