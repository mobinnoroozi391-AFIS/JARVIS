package com.jarvis.assistant.ai

import kotlinx.coroutines.CancellationException

/**
 * Local-only mode.
 *
 * Cloud/API providers and their saved credentials remain in ApiProviderStore,
 * but this router intentionally never reads or invokes them while this switch
 * is false. To restore cloud routing in a future release, change the constant
 * to true; no provider settings need to be recreated.
 */
class AiRouter(
    private val providerStore: ApiProviderStore,
    private val resolveLocalEngine: suspend () -> LocalModelEngine?
) {
    companion object {
        private const val CLOUD_AI_ENABLED = false
    }

    suspend fun answer(prompt: String): Result<AiReply> {
        val failures = mutableListOf<String>()

        if (CLOUD_AI_ENABLED) {
            val providers = try {
                providerStore.getAll().filter { it.enabled }.sortedBy { it.priority }
            } catch (e: Exception) {
                failures += "API settings: " + (e.message ?: e.javaClass.simpleName)
                emptyList()
            }
            for (config in providers) {
                val result = try {
                    OpenAiCompatibleEngine(config).generate(AiRequest(prompt))
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Result.failure(e)
                }
                val reply = result.getOrNull()
                if (reply != null && reply.text.isNotBlank()) return Result.success(reply)
                failures += "API " + config.displayName + ": " +
                    (result.exceptionOrNull()?.message ?: "empty answer")
            }
        }

        val local = try {
            resolveLocalEngine()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            failures += "Local restore: " + (e.message ?: e.javaClass.simpleName)
            null
        }

        if (local == null) {
            failures += "Local model is not loaded or could not be restored. Download and load a model in Local Models."
        } else {
            val result = try {
                local.generate(AiRequest(prompt))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Result.failure(e)
            }
            val reply = result.getOrNull()
            if (reply != null && reply.text.isNotBlank()) return Result.success(reply)
            failures += "Local " + local.id + ": " +
                (result.exceptionOrNull()?.message ?: "empty answer")
        }

        return Result.failure(
            IllegalStateException(
                if (CLOUD_AI_ENABLED) "All available AI engines failed. "
                else "Cloud/API AI is disabled in this build. Local AI failed. " +
                    failures.joinToString(" | ")
            )
        )
    }
}
