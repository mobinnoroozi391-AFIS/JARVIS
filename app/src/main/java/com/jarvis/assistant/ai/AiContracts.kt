package com.jarvis.assistant.ai

/** Provider-neutral contract: cloud APIs and on-device engines implement the same interface. */
data class AiRequest(val prompt: String, val conversationId: String? = null)
data class AiReply(val text: String, val provider: String)

interface AiEngine {
    val id: String
    suspend fun generate(request: AiRequest): Result<AiReply>
}

data class ApiProviderConfig(
    val id: String,
    val displayName: String,
    val baseUrl: String,
    val model: String,
    val apiKey: String,
    val enabled: Boolean = true,
    val priority: Int = 100,
    val timeoutMs: Int = 12_000
)

interface LocalModelEngine : AiEngine {
    /** True only after model files have been downloaded and the runtime has loaded them. */
    val isReady: Boolean
}

data class ModelOption(
    val id: String,
    val name: String,
    val family: String,
    val approximateRamMb: Int,
    val approximateDownloadMb: Int,
    val languages: List<String>,
    val notes: String
)
