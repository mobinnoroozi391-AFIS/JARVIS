package com.jarvis.assistant.ai

import android.content.Context
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import java.io.File
import java.util.concurrent.TimeUnit

enum class ModelDownloadState { NOT_DOWNLOADED, QUEUED, DOWNLOADING, PAUSED, COMPLETE, FAILED }
data class ModelDownloadStatus(
    val state: ModelDownloadState,
    val downloadedBytes: Long = 0,
    val totalBytes: Long = -1,
    val message: String = ""
) {
    val progress: Float? get() = if (totalBytes > 0) (downloadedBytes.toFloat() / totalBytes).coerceIn(0f, 1f) else null
}

class LocalModelManager(context: Context) {
    private val app = context.applicationContext
    private val work = WorkManager.getInstance(app)
    private val prefs = app.getSharedPreferences(ResumableModelDownloadWorker.PREFS, Context.MODE_PRIVATE)
    private val modelDir: File = app.getExternalFilesDir("models") ?: File(app.filesDir, "models")
    fun modelFile(spec: LocalModelSpec) = File(modelDir, spec.fileName)
    private fun partFile(spec: LocalModelSpec) = File(modelDir, spec.fileName + ".part")
    private fun key(id: String) = "download_" + id
    private fun workName(id: String) = "jarvis-model-" + id

    fun setActiveModel(id: String?) {
        app.getSharedPreferences("jarvis_local_models", Context.MODE_PRIVATE).edit().putString("active_model_id", id).apply()
    }
    fun activeModelId(): String? = app.getSharedPreferences("jarvis_local_models", Context.MODE_PRIVATE).getString("active_model_id", null)

    fun isDownloaded(spec: LocalModelSpec): Boolean = status(spec).state == ModelDownloadState.COMPLETE

    fun download(spec: LocalModelSpec) {
        val file = modelFile(spec)
        if (status(spec).state == ModelDownloadState.COMPLETE) return
        if (file.exists() && !file.delete()) throw IllegalStateException("فایل مدل ناقص یا نامعتبر است و حذف آن ممکن نشد.")
        prefs.edit().putBoolean(key(spec.id) + ".pause", false).putBoolean(key(spec.id) + ".cancel", false)
            .putString(key(spec.id) + ".state", "QUEUED").putString(key(spec.id) + ".error", "").apply()
        enqueue(spec)
    }

    fun resume(spec: LocalModelSpec) {
        prefs.edit().putBoolean(key(spec.id) + ".pause", false).putBoolean(key(spec.id) + ".cancel", false)
            .putString(key(spec.id) + ".state", "QUEUED").putString(key(spec.id) + ".error", "").apply()
        enqueue(spec)
    }

    private fun enqueue(spec: LocalModelSpec) {
        modelDir.mkdirs()
        val data = Data.Builder()
            .putString(ResumableModelDownloadWorker.KEY_ID, spec.id)
            .putString(ResumableModelDownloadWorker.KEY_URL, spec.downloadUrl)
            .putString(ResumableModelDownloadWorker.KEY_NAME, spec.name)
            .putString(ResumableModelDownloadWorker.KEY_PATH, modelFile(spec).absolutePath)
            .build()
        val request = OneTimeWorkRequestBuilder<ResumableModelDownloadWorker>()
            .setInputData(data)
            .setBackoffCriteria(androidx.work.BackoffPolicy.EXPONENTIAL, 20, TimeUnit.SECONDS)
            .build()
        work.enqueueUniqueWork(workName(spec.id), ExistingWorkPolicy.REPLACE, request)
    }

    fun pause(spec: LocalModelSpec) {
        prefs.edit().putBoolean(key(spec.id) + ".pause", true).putString(key(spec.id) + ".state", "PAUSED").apply()
    }

    fun cancel(spec: LocalModelSpec) {
        prefs.edit().putBoolean(key(spec.id) + ".cancel", true).putBoolean(key(spec.id) + ".pause", false)
            .putString(key(spec.id) + ".state", "CANCELLED").apply()
        work.cancelUniqueWork(workName(spec.id))
        partFile(spec).delete()
    }

    fun status(spec: LocalModelSpec): ModelDownloadStatus {
        val file = modelFile(spec)
        val part = partFile(spec)
        val k = key(spec.id)
        val savedTotal = prefs.getLong("${key(spec.id)}.total", -1L)
        val savedState = prefs.getString("${key(spec.id)}.state", null)
        if (file.isFile && savedState == "COMPLETE" && savedTotal > 0L && file.length() == savedTotal) {
            return ModelDownloadStatus(ModelDownloadState.COMPLETE, file.length(), savedTotal)
        }
        if (file.exists() && (savedState == "COMPLETE" || (savedTotal > 0L && file.length() != savedTotal))) file.delete()
        val state = prefs.getString("$k.state", null)
        val bytes = maxOf(prefs.getLong("$k.bytes", 0L), if (part.exists()) part.length() else 0L)
        val total = prefs.getLong("$k.total", -1L)
        val message = prefs.getString("$k.error", "") ?: ""
        return when (state) {
            "QUEUED" -> ModelDownloadStatus(ModelDownloadState.QUEUED, bytes, total)
            "DOWNLOADING" -> ModelDownloadStatus(ModelDownloadState.DOWNLOADING, bytes, total)
            "PAUSED" -> ModelDownloadStatus(ModelDownloadState.PAUSED, bytes, total, "دانلود متوقف شده؛ فایل ناقص حفظ شده است.")
            "FAILED" -> ModelDownloadStatus(ModelDownloadState.FAILED, bytes, total, message)
            "CANCELLED" -> ModelDownloadStatus(ModelDownloadState.NOT_DOWNLOADED)
            else -> if (part.exists() && part.length() > 0L)
                ModelDownloadStatus(ModelDownloadState.PAUSED, part.length(), total, "بخش قبلی دانلود حفظ شده است؛ ادامه بده.")
            else ModelDownloadStatus(ModelDownloadState.NOT_DOWNLOADED)
        }
    }

    fun delete(spec: LocalModelSpec): Boolean {
        cancel(spec)
        if (activeModelId() == spec.id) setActiveModel(null)
        val final = modelFile(spec)
        val removed = !final.exists() || final.delete()
        return removed && (!partFile(spec).exists() || partFile(spec).delete())
    }
}
