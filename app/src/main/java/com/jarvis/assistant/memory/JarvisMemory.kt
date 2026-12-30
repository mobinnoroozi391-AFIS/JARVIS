package com.jarvis.assistant.memory

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

enum class MemoryKind { SHORT_TERM, LONG_TERM, OPERATIONAL }
data class MemoryEntry(
    val id: String,
    val kind: MemoryKind,
    val text: String,
    val updatedAt: Long
)

/**
 * Lightweight offline-first memory store. This is a local cache/store, not yet a cloud sync service.
 * API secrets are deliberately kept outside this database and must never be synchronized.
 */
class JarvisMemory(context: Context) {
    private val prefs = context.getSharedPreferences("jarvis_memory_v1", Context.MODE_PRIVATE)

    @Synchronized
    fun remember(text: String, kind: MemoryKind = MemoryKind.SHORT_TERM, maxEntries: Int = 80) {
        val clean = text.trim()
        if (clean.isEmpty()) return
        val items = read().filterNot { it.text.equals(clean, ignoreCase = true) }.toMutableList()
        items.add(MemoryEntry(java.util.UUID.randomUUID().toString(), kind, clean, System.currentTimeMillis()))
        val retained = items.sortedByDescending { it.updatedAt }.take(maxEntries)
        val array = JSONArray()
        retained.forEach { entry ->
            array.put(JSONObject().apply {
                put("id", entry.id); put("kind", entry.kind.name)
                put("text", entry.text); put("updatedAt", entry.updatedAt)
            })
        }
        prefs.edit().putString("entries", array.toString()).apply()
    }

    @Synchronized
    fun read(kind: MemoryKind? = null): List<MemoryEntry> = runCatching {
        val array = JSONArray(prefs.getString("entries", "[]"))
        (0 until array.length()).map { i ->
            val o = array.getJSONObject(i)
            MemoryEntry(o.getString("id"), MemoryKind.valueOf(o.getString("kind")),
                o.getString("text"), o.getLong("updatedAt"))
        }.filter { kind == null || it.kind == kind }.sortedByDescending { it.updatedAt }
    }.getOrDefault(emptyList())

    fun clearShortTerm() {
        val array = JSONArray()
        read().filter { it.kind != MemoryKind.SHORT_TERM }.forEach { e ->
            array.put(JSONObject().apply {
                put("id", e.id); put("kind", e.kind.name); put("text", e.text); put("updatedAt", e.updatedAt)
            })
        }
        prefs.edit().putString("entries", array.toString()).apply()
    }
}
