package com.jarvis.localruntime

import android.content.Context
import com.google.ai.edge.litertlm.Conversation
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

/** Conservative CPU LiteRT-LM engine for broad Android device compatibility. */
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
            // Do not initialize the GPU delegate on the chat path by default.
            // GPU delegate initialization/inference can terminate the Android
            // process on devices whose vendor drivers are incompatible; such
            // native aborts cannot be caught by Kotlin try/catch. CPU is slower
            // but avoids that unstable vendor-driver path.
            engine = Engine(
                EngineConfig(
                    modelPath = modelFile.absolutePath,
                    backend = Backend.CPU(),
                    cacheDir = context.cacheDir.absolutePath
                )
            ).also { it.initialize() }
            conversation = engine!!.createConversation()
            ready = true
        }
    }

    override suspend fun generate(prompt: String): Result<String> = withContext(Dispatchers.IO) {
        mutex.withLock {
            runCatching {
                check(ready && conversation != null) { "Local model is not loaded." }
                val output = StringBuilder()
                conversation!!.sendMessageAsync(prompt).collect { message -> output.append(message) }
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
