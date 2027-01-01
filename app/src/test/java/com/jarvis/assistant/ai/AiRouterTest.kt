package com.jarvis.assistant.ai

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
    fun localEngineAnswersAndCloudProviderStoreIsNeverRead() = runBlocking {
        val providers = mock(ApiProviderStore::class.java)
        val router = AiRouter(providers) { FakeLocalEngine() }

        val result = router.answer("سلام")

        assertTrue(result.isSuccess)
        assertEquals("پاسخ محلی", result.getOrThrow().text)
        assertEquals("fake-local", result.getOrThrow().provider)
        verifyNoInteractions(providers)
    }

    @Test
    fun localFailureReturnsFailureWithoutReadingCloudSettings() = runBlocking {
        val providers = mock(ApiProviderStore::class.java)
        val router = AiRouter(providers) {
            FakeLocalEngine(result = Result.failure(IllegalStateException("runtime failed")))
        }

        val result = router.answer("سلام")

        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull()?.message.orEmpty().contains("Cloud/API AI is disabled"))
        verifyNoInteractions(providers)
    }

    @Test
    fun missingLocalEngineReturnsFailureWithoutCloudFallback() = runBlocking {
        val providers = mock(ApiProviderStore::class.java)
        val router = AiRouter(providers) { null }

        val result = router.answer("سلام")

        assertTrue(result.isFailure)
        assertTrue(result.exceptionOrNull()?.message.orEmpty().contains("Cloud/API AI is disabled"))
        verifyNoInteractions(providers)
    }

    @Test
    fun localEngineReadyFlagIsExposed() {
        assertTrue(FakeLocalEngine(isReady = true).isReady)
        assertFalse(FakeLocalEngine(isReady = false).isReady)
    }
}
