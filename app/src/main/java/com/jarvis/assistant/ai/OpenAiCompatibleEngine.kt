package com.jarvis.assistant.ai

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/** OpenAI-compatible chat-completions transport. Uses bounded timeouts and no main-thread I/O. */
class OpenAiCompatibleEngine(private val config: ApiProviderConfig) : AiEngine {
    override val id: String = config.id

    override suspend fun generate(request: AiRequest): Result<AiReply> = withContext(Dispatchers.IO) {
        runCatching {
            require(config.baseUrl.startsWith("https://")) { "Provider URL must use HTTPS." }
            require(config.model.isNotBlank()) { "Provider model is missing." }
            val endpoint = config.baseUrl.trimEnd('/') + "/chat/completions"
            val connection = (URL(endpoint).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = config.timeoutMs
                readTimeout = config.timeoutMs
                doOutput = true
                setRequestProperty("Content-Type", "application/json")
                if (config.apiKey.isNotBlank()) setRequestProperty("Authorization", "Bearer ${config.apiKey}")
            }
            try {
                val body = JSONObject().apply {
                    put("model", config.model)
                    put("messages", JSONArray().put(JSONObject().put("role", "system").put(
                        "content",
                        "You are JARVIS. Reply in the user's language. Never claim an action was performed unless a tool confirms it. For device actions, describe a safe structured plan; do not invent capabilities."
                    )).put(JSONObject().put("role", "user").put("content", request.prompt)))
                    put("temperature", 0.2)
                }.toString()
                connection.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
                val code = connection.responseCode
                val stream = if (code in 200..299) connection.inputStream else connection.errorStream
                val response = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
                check(code in 200..299) { "HTTP $code: ${response.take(300)}" }
                val text = JSONObject(response).getJSONArray("choices")
                    .getJSONObject(0).getJSONObject("message").getString("content")
                check(text.isNotBlank()) { "Provider returned an empty response." }
                AiReply(text, config.displayName)
            } finally {
                connection.disconnect()
            }
        }
    }
}
