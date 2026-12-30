package com.jarvis.assistant.ai

/** Ordered cloud failover, followed by local inference. Fast deterministic tools run before this router. */
class AiRouter(
    private val providerStore: ApiProviderStore,
    private val localEngines: () -> List<LocalModelEngine>
) {
    suspend fun answer(prompt: String): Result<AiReply> {
        val failures = mutableListOf<String>()
        for (config in providerStore.getAll().filter { it.enabled }.sortedBy { it.priority }) {
            val result = OpenAiCompatibleEngine(config).generate(AiRequest(prompt))
            if (result.isSuccess) return result
            failures += "${config.displayName}: ${result.exceptionOrNull()?.message ?: "failed"}"
        }
        for (engine in localEngines().filter { it.isReady }) {
            val result = engine.generate(AiRequest(prompt))
            if (result.isSuccess) return result
            failures += "${engine.id}: ${result.exceptionOrNull()?.message ?: "failed"}"
        }
        return Result.failure(IllegalStateException(
            if (failures.isEmpty()) "No configured API provider and no downloaded local model is ready."
            else "All AI engines failed: " + failures.joinToString(" | ")
        ))
    }
}
