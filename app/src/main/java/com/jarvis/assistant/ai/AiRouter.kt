package com.jarvis.assistant.ai

/** Cloud-first failover: ordered APIs first, selected ready local engine last. */
class AiRouter(
    private val providerStore: ApiProviderStore,
    private val localEngines: () -> List<LocalModelEngine>
) {
    suspend fun answer(prompt: String): Result<AiReply> {
        val failures = mutableListOf<String>()
        val providers = try {
            providerStore.getAll().filter { it.enabled }.sortedBy { it.priority }
        } catch (e: Throwable) {
            failures += "API settings could not be read: " + (e.message ?: e.javaClass.simpleName)
            emptyList()
        }

        for (config in providers) {
            val result = try { OpenAiCompatibleEngine(config).generate(AiRequest(prompt)) }
            catch (e: Throwable) { Result.failure(e) }
            val reply = result.getOrNull()
            if (reply != null && reply.text.isNotBlank()) return Result.success(reply)
            val error = result.exceptionOrNull()?.message ?: "provider returned an empty answer"
            failures += "API " + config.displayName + ": " + error
        }

        val engines = try { localEngines() } catch (e: Throwable) {
            failures += "Local model lookup failed: " + (e.message ?: e.javaClass.simpleName)
            emptyList()
        }
        val selected = engines.firstOrNull { engine ->
            try { engine.isReady } catch (_: Throwable) { false }
        }
        if (selected != null) {
            val result = try { selected.generate(AiRequest(prompt)) }
            catch (e: Throwable) { Result.failure(e) }
            val reply = result.getOrNull()
            if (reply != null && reply.text.isNotBlank()) return Result.success(reply)
            failures += "Local " + selected.id + ": " +
                (result.exceptionOrNull()?.message ?: "local model returned an empty answer")
        } else {
            failures += if (engines.isEmpty())
                "No local model engine is registered. Download and load a local model in JARVIS."
            else "The selected local model is not ready. Load it before sending a request."
        }
        return Result.failure(IllegalStateException("All AI engines failed. " + failures.joinToString(" | ")))
    }
}