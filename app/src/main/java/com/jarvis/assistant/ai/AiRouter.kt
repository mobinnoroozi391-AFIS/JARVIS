package com.jarvis.assistant.ai

import kotlinx.coroutines.CancellationException

/** Local-only router. Cloud/API is intentionally not consulted. */
class AiRouter(
    @Suppress("unused") private val providerStore: ApiProviderStore,
    private val resolveLocalEngine: suspend () -> LocalModelEngine?
) {
    suspend fun answer(prompt: String): Result<AiReply> {
        if (prompt.isBlank()) return Result.failure(IllegalArgumentException("درخواست خالی است."))
        return try {
            val engine = resolveLocalEngine()
                ?: return Result.failure(IllegalStateException(
                    "مدل دانلود شده است، اما موتور آن در نشست فعال JARVIS ثبت نشده است. از بخش مدل‌های محلی دوباره بارگذاری کن."
                ))
            if (!engine.isReady) {
                return Result.failure(IllegalStateException("مدل محلی ثبت شده اما آماده پاسخ‌گویی نیست."))
            }
            engine.generate(AiRequest(prompt)).fold(
                onSuccess = { reply ->
                    if (reply.text.isBlank()) Result.failure(IllegalStateException("مدل پاسخ خالی برگرداند."))
                    else Result.success(reply)
                },
                onFailure = { Result.failure(it) }
            )
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Throwable) {
            Result.failure(failure)
        }
    }
}
