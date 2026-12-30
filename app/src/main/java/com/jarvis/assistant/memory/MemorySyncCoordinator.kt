package com.jarvis.assistant.memory

import android.content.Context

class MemorySyncCoordinator(context: Context, private val repository: MemoryRepository, private val cloud: CloudMemoryClient) {
    private val prefs = context.getSharedPreferences("jarvis_cloud_sync", Context.MODE_PRIVATE)

    suspend fun sync(): Result<SyncReport> = runCatching {
        check(cloud.isPaired()) { "Pair this device first" }
        var uploaded = 0
        while (true) {
            val batch = repository.pendingUploads(100)
            if (batch.isEmpty()) break
            val accepted = cloud.upload(batch).getOrThrow()
            check(accepted == batch.size) { "Cloud accepted " + accepted + "/" + batch.size }
            repository.markSynced(batch.map { it.id })
            uploaded += accepted
            if (batch.size < 100) break
        }
        var cursor = prefs.getString("download_cursor_v2", "") ?: ""
        var downloaded = 0
        var pages = 0
        while (pages++ < 1000) {
            val page = cloud.download(cursor, 100).getOrThrow()
            if (page.items.isEmpty()) break
            repository.mergeRemote(page.items)
            downloaded += page.items.size
            if (page.nextCursor.isBlank() || page.nextCursor == cursor) break
            cursor = page.nextCursor
            prefs.edit().putString("download_cursor_v2", cursor).apply()
            if (page.items.size < 100) break
        }
        SyncReport(uploaded, downloaded)
    }

    data class SyncReport(val uploaded: Int, val downloaded: Int)
}
