package com.jarvis.assistant.memory

import android.content.Context
import kotlinx.coroutines.flow.Flow
import java.util.UUID

class MemoryRepository(context: Context) {
    private val dao = MemoryDatabase.get(context).memoryDao()

    suspend fun remember(text: String, kind: MemoryKind = MemoryKind.SHORT_TERM): String? {
        val clean = text.trim()
        if (clean.isEmpty()) return null
        val now = System.currentTimeMillis()
        val existing = dao.findExact(clean)
        if (existing != null) {
            dao.upsert(existing.copy(kind = kind.name, updatedAt = now, syncState = 1, deletedAt = null))
            return existing.id
        }
        val id = UUID.randomUUID().toString()
        dao.upsert(StoredMemory(id, kind.name, clean, now, now, 1))
        return id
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
                dao.upsert(StoredMemory(entry.id, entry.kind.name, entry.text, entry.updatedAt, entry.updatedAt, 1))
            }
        }
    }

    suspend fun count() = dao.count()
}
