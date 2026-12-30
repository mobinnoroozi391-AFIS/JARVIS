package com.jarvis.assistant.ai

import android.content.Context
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import com.google.ai.edge.litertlm.Conversation
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

/** One active on-device model. GPU is attempted first; CPU is the compatibility fallback. */
class LiteRtLocalModelEngine(
    private val context: Context, private val spec: LocalModelSpec, private val modelFile: File
) : LocalModelEngine, AutoCloseable {
    override val id = "local:${spec.id}"
    @Volatile private var ready = false
    override val isReady: Boolean get() = ready
    private val mutex = Mutex()
    private var engine: Engine? = null
    private var conversation: Conversation? = null

    suspend fun load(): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            require(modelFile.isFile && modelFile.length() > 0L) { "فایل مدل دانلود نشده یا خالی است." }
            closeInternal()
            val gpu = Engine(EngineConfig(modelPath = modelFile.absolutePath, backend = Backend.GPU(), cacheDir = context.cacheDir.absolutePath))
            try {
                gpu.initialize()
                engine = gpu
            } catch (_: Throwable) {
                gpu.close()
                val cpu = Engine(EngineConfig(modelPath = modelFile.absolutePath, backend = Backend.CPU(), cacheDir = context.cacheDir.absolutePath))
                cpu.initialize()
                engine = cpu
            }
            conversation = engine!!.createConversation()
            ready = true
        }
    }

    override suspend fun generate(request: AiRequest): Result<AiReply> = withContext(Dispatchers.IO) {
        mutex.withLock {
            runCatching {
                check(ready && conversation != null) { "مدل محلی بارگذاری نشده است." }
                val output = StringBuilder()
                conversation!!.sendMessageAsync(request.prompt).collect { message -> output.append(message.text) }
                val answer = output.toString().trim()
                check(answer.isNotBlank()) { "مدل محلی پاسخ خالی برگرداند." }
                AiReply(answer, spec.name)
            }
        }
    }

    override fun close() {
        ready = false
        runCatching { conversation?.close() }
        conversation = null
        runCatching { engine?.close() }
        engine = null
    }
    private fun closeInternal() = close()
}
