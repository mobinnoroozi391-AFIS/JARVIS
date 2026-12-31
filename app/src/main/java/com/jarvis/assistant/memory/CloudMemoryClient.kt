package com.jarvis.assistant.memory

import android.content.Context
import com.jarvis.assistant.security.SecurePreferences
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class PairingResult(val deviceId: String, val token: String, val expiresAt: Long)
data class MemoryPage(val items: List<StoredMemory>, val nextCursor: String)

class CloudMemoryClient(context: Context) {
    private val prefs = SecurePreferences(context, "jarvis_cloud_memory_secure")

    init {
        val legacy = context.getSharedPreferences("jarvis_cloud_memory", Context.MODE_PRIVATE)
        listOf("base_url", "pairing_code", "token", "device_id").forEach { key ->
            if (prefs.getString(key) == null) legacy.getString(key, null)?.let { prefs.putString(key, it) }
        }
        legacy.edit().clear().apply()
    }

    fun configure(workerBaseUrl: String, pairingCode: String) {
        val base = workerBaseUrl.trim().trimEnd('/')
        require(base.startsWith("https://")) { "HTTPS required" }
        require(pairingCode.trim().length >= 32) { "Pairing code must contain at least 32 characters" }
        prefs.putString("base_url", base)
        prefs.putString("pairing_code", pairingCode.trim())
        prefs.putString("memory_e2ee_key", MemoryPayloadCrypto.deriveKey(pairingCode.trim()))
    }

    fun isPaired(): Boolean = !prefs.getString("token").isNullOrBlank()
    fun workerUrl(): String = prefs.getString("base_url", "") ?: ""
    fun clearPairing() {
        prefs.remove("token"); prefs.remove("device_id"); prefs.remove("pairing_code")
    }

    suspend fun pair(deviceLabel: String, stableDeviceId: String? = null): Result<PairingResult> = withContext(Dispatchers.IO) {
        runCatching {
            val base = requireNotNull(prefs.getString("base_url")) { "Worker URL not configured" }
            val code = requireNotNull(prefs.getString("pairing_code")) { "Pairing code not configured" }
            val deviceId = stableDeviceId ?: prefs.getString("device_id") ?: java.util.UUID.randomUUID().toString()
            val response = request("$base/v1/pair", "POST",
                JSONObject().put("pairingCode", code).put("deviceId", deviceId).put("label", deviceLabel).toString(), null)
            val result = PairingResult(response.getString("deviceId"), response.getString("token"), response.getLong("expiresAt"))
            prefs.putString("device_id", result.deviceId)
            prefs.putString("token", result.token)
            prefs.remove("pairing_code")
            result
        }
    }

    suspend fun upload(items: List<StoredMemory>): Result<Int> = withContext(Dispatchers.IO) {
        runCatching {
            require(items.size <= 100) { "Maximum batch is 100" }
            val base = requireNotNull(prefs.getString("base_url"))
            val token = requireNotNull(prefs.getString("token"))
            val array = JSONArray()
            items.forEach { item ->
                val value = JSONObject()
                    .put("id", item.id).put("kind", item.kind).put("text", MemoryPayloadCrypto.encrypt(item.text, requireNotNull(prefs.getString("memory_e2ee_key")) { "E2EE key missing; pair this device again" }))
                    .put("createdAt", item.createdAt).put("updatedAt", item.updatedAt)
                    .put("sourceDeviceLabel", item.sourceDeviceLabel).put("importance", item.importance)
                if (item.deletedAt != null) value.put("deletedAt", item.deletedAt)
                if (item.eventAt != null) value.put("eventAt", item.eventAt)
                if (item.locationLabel != null) value.put("locationLabel", MemoryPayloadCrypto.encrypt(item.locationLabel, requireNotNull(prefs.getString("memory_e2ee_key")) { "E2EE key missing; pair this device again" }))
                array.put(value)
            }
            request("$base/v1/memories", "POST", JSONObject().put("items", array).toString(), token).optInt("accepted")
        }
    }

    suspend fun download(cursor: String, limit: Int = 100): Result<MemoryPage> = withContext(Dispatchers.IO) {
        runCatching {
            val base = requireNotNull(prefs.getString("base_url"))
            val token = requireNotNull(prefs.getString("token"))
            val encoded = java.net.URLEncoder.encode(cursor, Charsets.UTF_8.name())
            val response = request("$base/v1/memories?cursor=$encoded&limit=$limit", "GET", null, token)
            val array = response.optJSONArray("items") ?: JSONArray()
            val items = (0 until array.length()).map { index ->
                val item = array.getJSONObject(index)
                StoredMemory(
                    id = item.getString("id"), kind = item.getString("kind"), text = MemoryPayloadCrypto.decrypt(item.getString("text"), requireNotNull(prefs.getString("memory_e2ee_key")) { "E2EE key missing; pair this device again" }),
                    createdAt = item.getLong("createdAt"), updatedAt = item.getLong("updatedAt"),
                    syncState = 0, deletedAt = if (item.isNull("deletedAt")) null else item.getLong("deletedAt"),
                    sourceDeviceId = item.optString("sourceDeviceId", ""),
                    sourceDeviceLabel = item.optString("sourceDeviceLabel", "Unknown device"),
                    eventAt = if (item.isNull("eventAt")) null else item.optLong("eventAt"),
                    locationLabel = if (item.isNull("locationLabel")) null else MemoryPayloadCrypto.decrypt(item.optString("locationLabel"), requireNotNull(prefs.getString("memory_e2ee_key")) { "E2EE key missing; pair this device again" }),
                    importance = item.optInt("importance", 0)
                )
            }
            MemoryPage(items, response.optString("nextCursor", cursor))
        }
    }

    private fun request(url: String, method: String, body: String?, token: String?): JSONObject {
        require(url.startsWith("https://")) { "HTTPS required" }
        val connection = URL(url).openConnection() as HttpURLConnection
        try {
            connection.requestMethod = method
            connection.connectTimeout = 8000
            connection.readTimeout = 12000
            connection.setRequestProperty("Accept", "application/json")
            if (token != null) connection.setRequestProperty("Authorization", "Bearer $token")
            if (body != null) {
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                connection.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            }
            val status = connection.responseCode
            val stream = if (status in 200..299) connection.inputStream else connection.errorStream
            val text = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
            check(status in 200..299) { "Cloud HTTP $status: " + text.take(200) }
            return JSONObject(text)
        } finally { connection.disconnect() }
    }
}
