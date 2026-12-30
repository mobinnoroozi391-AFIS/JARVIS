package com.jarvis.localruntime

import android.content.Context
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Conversation
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

/** GPU-first LiteRT-LM engine with CPU fallback and deterministic resource cleanup. */
internal class LiteRtEngine(
    private val context: Context,
    private val modelId: String,
    private val modelFile: File
) : OnDeviceModelEngine {
    override val id: String = "local:$modelId"
    @Volatile private var ready = false
    override val isReady: Boolean get() = ready
    private val mutex = Mutex()
    private var engine: Engine? = null
    private var conversation: Conversation? = null

    override suspend fun load(): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            require(modelFile.isFile && modelFile.length() > 0L) { "Model file is missing or empty." }
            closeResources()
            engine = try {
                Engine(EngineConfig(modelPath = modelFile.absolutePath, backend = Backend.GPU(), cacheDir = context.cacheDir.absolutePath))
                    .also { it.initialize() }
            } catch (_: Throwable) {
                Engine(EngineConfig(modelPath = modelFile.absolutePath, backend = Backend.CPU(), cacheDir = context.cacheDir.absolutePath))
                    .also { it.initialize() }
            }
            conversation = engine!!.createConversation()
            ready = true
        }
    }

    override suspend fun generate(prompt: String): Result<String> = withContext(Dispatchers.IO) {
        mutex.withLock {
            runCatching {
                check(ready && conversation != null) { "Local model is not loaded." }
                val output = StringBuilder()
                conversation!!.sendMessageAsync(prompt).collect { message -> output.append(message.text) }
                output.toString().trim().also { check(it.isNotBlank()) { "The local model returned an empty response." } }
            }
        }
    }

    override fun close() { closeResources() }

    private fun closeResources() {
        ready = false
        runCatching { conversation?.close() }
        conversation = null
        runCatching { engine?.close() }
        engine = null
    }
}
