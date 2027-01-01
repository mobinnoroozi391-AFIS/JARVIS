package com.jarvis.assistant.ai

import kotlinx.coroutines.CancellationException

/**
 * Deterministic local-only router.
 * It never loads a model, reads API credentials, performs network requests,
 * or changes persisted provider configuration.
 */
class AiRouter(
    @Suppress("unused") private val providerStore: ApiProviderStore,
    private val resolveLocalEngine: suspend () -> LocalModelEngine?
) {
    suspend fun answer(prompt: String): Result<AiReply> {
        if (prompt.isBlank()) return Result.failure(IllegalArgumentException("درخواست خالی است."))
        return try {
            val engine = resolveLocalEngine()
                ?: return Result.failure(IllegalStateException(
                    "هیچ مدل محلی فعالی در حافظه بارگذاری نشده است. از بخش مدل‌های محلی، یک مدل دانلودشده را دستی بارگذاری کن."
                ))
            if (!engine.isReady) {
                return Result.failure(IllegalStateException("مدل محلی آماده نیست؛ دوباره آن را بارگذاری کن."))
            }
            engine.generate(AiRequest(prompt)).fold(
                onSuccess = { reply ->
                    if (reply.text.isBlank()) Result.failure(IllegalStateException("مدل پاسخ خالی برگرداند."))
                    else Result.success(reply)
                },
                onFailure = { failure -> Result.failure(failure) }
            )
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            Result.failure(failure)
        }
    }
}
