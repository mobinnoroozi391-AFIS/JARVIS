package com.jarvis.assistant.ai

/**
 * Cloud-first routing: try every enabled API in explicit priority order, then
 * fall back to the one local model selected by the user in the UI.
 */
class AiRouter(
    private val providerStore: ApiProviderStore,
    private val localEngines: () -> List<LocalModelEngine>
) {
    suspend fun answer(prompt: String): Result<AiReply> {
        val failures = mutableListOf<String>()

        providerStore.getAll().filter { it.enabled }.sortedBy { it.priority }.forEach { config ->
            val result = OpenAiCompatibleEngine(config).generate(AiRequest(prompt))
            if (result.isSuccess) return result
            failures += "API " + config.displayName + ": " + (result.exceptionOrNull()?.message ?: "failed")
        }

        // The UI exposes one active local model. Never silently choose another.
        val selected = localEngines().firstOrNull { it.isReady }
        if (selected != null) {
            val result = selected.generate(AiRequest(prompt))
            if (result.isSuccess) return result
            failures += "Local " + selected.id + ": " + (result.exceptionOrNull()?.message ?: "failed")
        } else {
            failures += "No local model is selected and loaded."
        }

        return Result.failure(IllegalStateException(
            if (failures.isEmpty()) "No cloud API is configured and no local model is ready."
            else "All configured AI engines failed: " + failures.joinToString(" | ")
        ))
    }
}
