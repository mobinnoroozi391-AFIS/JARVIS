package com.jarvis.assistant.ai

/** Prefer the explicitly loaded local model; fall back to configured cloud providers if it fails. */
class AiRouter(
    private val providerStore: ApiProviderStore,
    private val localEngines: () -> List<LocalModelEngine>
) {
    suspend fun answer(prompt: String): Result<AiReply> {
        val failures = mutableListOf<String>()
        val local = localEngines().filter { it.isReady }
        for (engine in local) {
            val result = engine.generate(AiRequest(prompt))
            if (result.isSuccess) return result
            failures += "${engine.id}: ${result.exceptionOrNull()?.message ?: "failed"}"
        }
        for (config in providerStore.getAll().filter { it.enabled }.sortedBy { it.priority }) {
            val result = OpenAiCompatibleEngine(config).generate(AiRequest(prompt))
            if (result.isSuccess) return result
            failures += "${config.displayName}: ${result.exceptionOrNull()?.message ?: "failed"}"
        }
        return Result.failure(IllegalStateException(
            if (failures.isEmpty()) "No downloaded local model is ready and no API provider is configured."
            else "All AI engines failed: " + failures.joinToString(" | ")
        ))
    }
}
