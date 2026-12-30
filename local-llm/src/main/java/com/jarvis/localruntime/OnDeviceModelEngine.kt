package com.jarvis.localruntime

import android.content.Context
import java.io.File

/** Small public boundary: LiteRT-LM and its Kotlin 2.4 metadata stay private to this module. */
interface OnDeviceModelEngine : AutoCloseable {
    val id: String
    val isReady: Boolean
    suspend fun load(): Result<Unit>
    suspend fun generate(prompt: String): Result<String>
}

object LocalModelRuntime {
    fun create(context: Context, modelId: String, modelFile: File): OnDeviceModelEngine =
        LiteRtEngine(context.applicationContext, modelId, modelFile)
}
