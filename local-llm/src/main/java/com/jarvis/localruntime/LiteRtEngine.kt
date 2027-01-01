package com.jarvis.localruntime

import android.app.ActivityManager
import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.collect
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

/**
 * LiteRT-LM wrapper with serialized lifecycle and conservative memory admission.
 * The UI must explicitly load a model; this class never runs during app startup.
 */
internal class LiteRtEngine(
    private val context: Context,
    private val modelId: String,
    private val modelFile: File
) : OnDeviceModelEngine {
    override val id: String = "local:$modelId"
    @Volatile private var ready = false
    override val isReady: Boolean get() = ready

    private val lifecycle = Mutex()
    private val closeRequested = AtomicBoolean(false)
    private var engine: com.google.ai.edge.litertlm.Engine? = null
    private var conversation: com.google.ai.edge.litertlm.Conversation? = null

    override suspend fun load(): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            lifecycle.withLock {
                check(!closeRequested.get()) { "درخواست بستن موتور ثبت شده است؛ نمونه جدید بساز." }
                check(modelFile.isFile && modelFile.length() > 0L) { "فایل مدل وجود ندارد یا خالی است." }
                val memory = ActivityManager.MemoryInfo()
                (context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager).getMemoryInfo(memory)
                val required = maxOf(900L * 1024L * 1024L, modelFile.length() * 2L + 450L * 1024L * 1024L)
                check(!memory.lowMemory && memory.availMem >= required) {
                    "حافظه آزاد برای بارگذاری امن این مدل کافی نیست. برنامه‌های دیگر را ببند یا مدل سبک‌تری انتخاب کن."
                }
                releaseNativeResources()
                val created = com.google.ai.edge.litertlm.Engine(
                    com.google.ai.edge.litertlm.EngineConfig(
                        modelPath = modelFile.absolutePath,
                        backend = com.google.ai.edge.litertlm.Backend.CPU(),
                        cacheDir = context.cacheDir.absolutePath
                    )
                )
                try {
                    created.initialize()
                    val session = created.createConversation()
                    engine = created
                    conversation = session
                    ready = true
                } catch (failure: Exception) {
                    runCatching { created.close() }
                    throw failure
                }
            }
            Result.success(Unit)
        } catch (failure: Exception) {
            ready = false
            Result.failure(failure)
        }
    }

    override suspend fun generate(prompt: String): Result<String> = withContext(Dispatchers.IO) {
        try {
            lifecycle.withLock {
                check(ready && conversation != null) { "مدل محلی بارگذاری نشده است." }
                check(!closeRequested.get()) { "موتور مدل در حال بسته‌شدن است." }
                val output = StringBuilder()
                conversation!!.sendMessageAsync(prompt).collect { chunk ->
                    if (output.length < 32_000) output.append(chunk)
                }
                val answer = output.toString().trim()
                check(answer.isNotBlank()) { "مدل پاسخ خالی برگرداند." }
                Result.success(answer)
            }
        } catch (failure: Exception) {
            Result.failure(failure)
        } finally {
            if (closeRequested.get() && lifecycle.tryLock()) {
                try { releaseNativeResources() } finally { lifecycle.unlock() }
            }
        }
    }

    override fun close() {
        closeRequested.set(true)
        if (lifecycle.tryLock()) {
            try { releaseNativeResources() } finally { lifecycle.unlock() }
        }
    }

    private fun releaseNativeResources() {
        ready = false
        runCatching { conversation?.close() }
        conversation = null
        runCatching { engine?.close() }
        engine = null
    }
}
