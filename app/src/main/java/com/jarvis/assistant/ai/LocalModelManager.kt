package com.jarvis.assistant.ai

import android.app.DownloadManager
import android.content.Context
import android.database.Cursor
import android.net.Uri
import java.io.File

enum class ModelDownloadState { NOT_DOWNLOADED, QUEUED, DOWNLOADING, PAUSED, COMPLETE, FAILED }
data class ModelDownloadStatus(
    val state: ModelDownloadState, val downloadedBytes: Long = 0, val totalBytes: Long = -1,
    val message: String = ""
) {
    val progress: Float? get() = if (totalBytes > 0) (downloadedBytes.toFloat() / totalBytes).coerceIn(0f, 1f) else null
}

class LocalModelManager(context: Context) {
    private val app = context.applicationContext
    private val downloads = app.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
    private val prefs = app.getSharedPreferences("jarvis_local_models", Context.MODE_PRIVATE)
    private val modelDir: File = app.getExternalFilesDir("models") ?: File(app.filesDir, "models")
    fun modelFile(spec: LocalModelSpec) = File(modelDir, spec.fileName)

    /** Persist selected model ID; model weights remain in app-specific files across APK updates. */
    fun setActiveModel(id: String?) {
        prefs.edit().putString("active_model_id", id).apply()
    }

    fun activeModelId(): String? = prefs.getString("active_model_id", null)
    fun isDownloaded(spec: LocalModelSpec): Boolean = status(spec).state == ModelDownloadState.COMPLETE

    fun download(spec: LocalModelSpec): Long {
        if (isDownloaded(spec)) return -1L
        modelDir.mkdirs()
        val request = DownloadManager.Request(Uri.parse(spec.downloadUrl))
            .setTitle("JARVIS · ${spec.name}")
            .setDescription("Downloading local AI model")
            .setMimeType("application/octet-stream")
            .setAllowedOverMetered(true)
            .setAllowedOverRoaming(false)
            .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE)
            .setDestinationInExternalFilesDir(app, "models", spec.fileName)
        val id = downloads.enqueue(request)
        prefs.edit().putLong(key(spec.id), id).apply()
        return id
    }

    fun status(spec: LocalModelSpec): ModelDownloadStatus {
        val file = modelFile(spec)
        val id = prefs.getLong(key(spec.id), -1L)
        if (id < 0L) {
            return if (file.isFile && file.length() >= spec.approximateDownloadMb * 900_000L)
                ModelDownloadStatus(ModelDownloadState.COMPLETE, file.length(), file.length())
            else ModelDownloadStatus(ModelDownloadState.NOT_DOWNLOADED)
        }
        var cursor: Cursor? = null
        return try {
            cursor = downloads.query(DownloadManager.Query().setFilterById(id))
            if (cursor == null || !cursor.moveToFirst()) {
                return if (file.isFile && file.length() >= spec.approximateDownloadMb * 900_000L)
                    ModelDownloadStatus(ModelDownloadState.COMPLETE, file.length(), file.length())
                else ModelDownloadStatus(ModelDownloadState.FAILED, message = "دانلود در سیستم پیدا نشد و فایل مدل قابل تأیید نیست.")
            }
            val status = cursor.getInt(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS))
            val got = cursor.getLong(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR))
            val total = cursor.getLong(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_TOTAL_SIZE_BYTES))
            when (status) {
                DownloadManager.STATUS_PENDING -> ModelDownloadStatus(ModelDownloadState.QUEUED, got, total)
                DownloadManager.STATUS_RUNNING -> ModelDownloadStatus(ModelDownloadState.DOWNLOADING, got, total)
                DownloadManager.STATUS_PAUSED -> ModelDownloadStatus(ModelDownloadState.PAUSED, got, total, "دانلود موقتاً متوقف شده است.")
                DownloadManager.STATUS_SUCCESSFUL -> if (
                    file.isFile && file.length() >= spec.approximateDownloadMb * 900_000L
                ) ModelDownloadStatus(ModelDownloadState.COMPLETE, file.length(), file.length())
                else ModelDownloadStatus(ModelDownloadState.FAILED, message = "فایل دانلود ناقص یا نامعتبر است؛ دوباره دانلود کن.")
                DownloadManager.STATUS_FAILED -> {
                    val reason = cursor.getInt(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_REASON))
                    ModelDownloadStatus(ModelDownloadState.FAILED, got, total, "خطای دانلود: $reason")
                }
                else -> ModelDownloadStatus(ModelDownloadState.NOT_DOWNLOADED)
            }
        } catch (e: Exception) {
            ModelDownloadStatus(ModelDownloadState.FAILED, message = e.message ?: "خطای بررسی دانلود")
        } finally { cursor?.close() }
    }

    fun delete(spec: LocalModelSpec): Boolean {
        val id = prefs.getLong(key(spec.id), -1L)
        if (id >= 0L) downloads.remove(id)
        prefs.edit().remove(key(spec.id)).apply()
        if (activeModelId() == spec.id) setActiveModel(null)
        val file = modelFile(spec)
        return !file.exists() || file.delete()
    }
    private fun key(id: String) = "download_$id"
}
