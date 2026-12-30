package com.jarvis.assistant.ai

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** Stores provider order locally. API keys stay on this device and are never synced as memory. */
class ApiProviderStore(context: Context) {
    private val prefs = context.getSharedPreferences("jarvis_ai_providers", Context.MODE_PRIVATE)

    fun getAll(): List<ApiProviderConfig> = runCatching {
        val array = JSONArray(prefs.getString("providers", "[]"))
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
        providers.forEach { p ->
            array.put(JSONObject().apply {
                put("id", p.id); put("name", p.displayName); put("url", p.baseUrl)
                put("model", p.model); put("key", p.apiKey); put("enabled", p.enabled)
                put("priority", p.priority); put("timeout", p.timeoutMs)
            })
        }
        prefs.edit().putString("providers", array.toString()).apply()
    }
}
