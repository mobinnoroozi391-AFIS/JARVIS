package com.jarvis.assistant.ai

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import com.jarvis.assistant.security.SecurePreferences

/** API provider configuration and credentials encrypted with an Android Keystore key. */
class ApiProviderStore(context: Context) {
    private val secure = SecurePreferences(context, "jarvis_ai_providers_secure")

    init {
        val legacy = context.getSharedPreferences("jarvis_ai_providers", Context.MODE_PRIVATE)
        if (secure.getString("providers") == null) {
            legacy.getString("providers", null)?.let { secure.putString("providers", it) }
        }
        legacy.edit().clear().apply()
    }

    fun getAll(): List<ApiProviderConfig> = runCatching {
        val array = JSONArray(secure.getString("providers", "[]"))
        (0 until array.length()).map { i ->
            val o = array.getJSONObject(i)
            ApiProviderConfig(
                id = o.getString("id"),
                displayName = o.optString("name", o.getString("id")),
                baseUrl = o.getString("url").trimEnd('/'),
                model = o.getString("model"),
                apiKey = o.optString("key"),
                enabled = o.optBoolean("enabled", true),
                priority = o.optInt("priority", i),
                timeoutMs = o.optInt("timeout", 12_000).coerceIn(2_000, 30_000)
            )
        }.sortedBy { it.priority }
    }.getOrDefault(emptyList())

    fun replace(providers: List<ApiProviderConfig>) {
        val array = JSONArray()
        providers.forEachIndexed { index, p ->
            array.put(JSONObject().apply {
                put("id", p.id); put("name", p.displayName); put("url", p.baseUrl)
                put("model", p.model); put("key", p.apiKey); put("enabled", p.enabled)
                put("priority", index); put("timeout", p.timeoutMs)
            })
        }
        secure.putString("providers", array.toString())
    }

    /** Save a provider in its current slot, or append a new provider. */
    fun upsert(provider: ApiProviderConfig) {
        val current = getAll().toMutableList()
        val index = current.indexOfFirst { it.id == provider.id }
        if (index >= 0) current[index] = provider.copy(priority = current[index].priority)
        else current.add(provider.copy(priority = current.size))
        replace(current)
    }

    fun remove(id: String) {
        replace(getAll().filterNot { it.id == id })
    }

    fun move(id: String, delta: Int) {
        val current = getAll().toMutableList()
        val from = current.indexOfFirst { it.id == id }
        if (from < 0) return
        val to = (from + delta).coerceIn(0, current.lastIndex)
        if (from == to) return
        val item = current.removeAt(from)
        current.add(to, item)
        replace(current)
    }

    fun setEnabled(id: String, enabled: Boolean) {
        replace(getAll().map { if (it.id == id) it.copy(enabled = enabled) else it })
    }
}
