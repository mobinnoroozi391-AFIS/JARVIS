package com.jarvis.assistant.ai

import kotlinx.coroutines.CancellationException

/** Cloud-first API failover followed by lazy restoration of the selected local model. */
class AiRouter(
    private val providerStore: ApiProviderStore,
    private val resolveLocalEngine: suspend () -> LocalModelEngine?
) {
    suspend fun answer(prompt: String): Result<AiReply> {
        val failures = mutableListOf<String>()
        val providers = try { providerStore.getAll().filter { it.enabled }.sortedBy { it.priority } }
        catch (e: Exception) { failures += "API settings: " + (e.message ?: e.javaClass.simpleName); emptyList() }
        for (config in providers) {
            val result = try { OpenAiCompatibleEngine(config).generate(AiRequest(prompt)) }
            catch (e: CancellationException) { throw e }
            catch (e: Exception) { Result.failure(e) }
            val reply = result.getOrNull()
            if (reply != null && reply.text.isNotBlank()) return Result.success(reply)
            failures += "API " + config.displayName + ": " + (result.exceptionOrNull()?.message ?: "empty answer")
        }
        val local = try { resolveLocalEngine() }
        catch (e: CancellationException) { throw e }
        catch (e: Exception) { failures += "Local restore: " + (e.message ?: e.javaClass.simpleName); null }
        if (local == null) failures += "Selected local model is not loaded or could not be restored. Download and load a model once in Local Models."
        else {
            val result = try { local.generate(AiRequest(prompt)) }
            catch (e: CancellationException) { throw e }
            catch (e: Exception) { Result.failure(e) }
            val reply = result.getOrNull()
            if (reply != null && reply.text.isNotBlank()) return Result.success(reply)
            failures += "Local " + local.id + ": " + (result.exceptionOrNull()?.message ?: "empty answer")
        }
        return Result.failure(IllegalStateException("All available AI engines failed. " + failures.joinToString(" | ")))
    }
}