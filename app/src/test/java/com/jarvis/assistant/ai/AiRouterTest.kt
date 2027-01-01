package com.jarvis.assistant.ai

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.mockito.Mockito.mock
import org.mockito.Mockito.verifyNoInteractions

class AiRouterTest {
    private class FakeLocalEngine(
        override val isReady: Boolean = true,
        private val result: Result<AiReply> = Result.success(AiReply("پاسخ محلی", "fake-local"))
    ) : LocalModelEngine {
        override val id: String = "fake-local"
        override suspend fun generate(request: AiRequest): Result<AiReply> = result
    }

    @Test
    fun localEngineAnswersWithoutReadingCloudSettings() = runBlocking {
        val providers = mock(ApiProviderStore::class.java)
        val router = AiRouter(providers) { FakeLocalEngine() }
        val result = router.answer("سلام")
        assertTrue(result.isSuccess)
        assertEquals("پاسخ محلی", result.getOrThrow().text)
        verifyNoInteractions(providers)
    }

    @Test
    fun missingEngineFailsClearlyWithoutCloudFallback() = runBlocking {
        val providers = mock(ApiProviderStore::class.java)
        val router = AiRouter(providers) { null }
        val result = router.answer("سلام")
        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull()?.message.orEmpty().contains("مدل دانلود شده است"))
        verifyNoInteractions(providers)
    }

    @Test
    fun notReadyEngineIsNotInvoked() = runBlocking {
        val providers = mock(ApiProviderStore::class.java)
        var generated = false
        val engine = object : LocalModelEngine {
            override val id = "not-ready"
            override val isReady = false
            override suspend fun generate(request: AiRequest): Result<AiReply> {
                generated = true
                return Result.success(AiReply("unexpected", id))
            }
        }
        val result = AiRouter(providers) { engine }.answer("سلام")
        assertTrue(result.isFailure)
        assertTrue(!generated)
        verifyNoInteractions(providers)
    }

    @Test
    fun blankPromptIsRejected() = runBlocking {
        val providers = mock(ApiProviderStore::class.java)
        val result = AiRouter(providers) { FakeLocalEngine() }.answer("  ")
        assertTrue(result.isFailure)
        verifyNoInteractions(providers)
    }

    @Test
    fun localFailureIsReturnedWithoutCloudFallback() = runBlocking {
        val providers = mock(ApiProviderStore::class.java)
        val router = AiRouter(providers) {
            FakeLocalEngine(result = Result.failure(IllegalStateException("runtime failed")))
        }
        val result = router.answer("سلام")
        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull()?.message.orEmpty().contains("runtime failed"))
        verifyNoInteractions(providers)
    }
}
