package com.jarvis.assistant.ai

import android.content.Context
import com.jarvis.localruntime.LocalModelRuntime
import java.io.File

/** App-facing adapter. The LiteRT-LM implementation and its transitive dependencies stay isolated. */
class LocalModelAdapter(
    context: Context,
    private val spec: LocalModelSpec,
    modelFile: File
) : LocalModelEngine, AutoCloseable {
    private val runtime = LocalModelRuntime.create(context.applicationContext, spec.id, modelFile)
    override val id: String get() = runtime.id
    override val isReady: Boolean get() = runtime.isReady

    suspend fun load(): Result<Unit> = runtime.load()

    override suspend fun generate(request: AiRequest): Result<AiReply> =
        runtime.generate(request.prompt).map { AiReply(it, spec.name) }

    override fun close() = runtime.close()
}
