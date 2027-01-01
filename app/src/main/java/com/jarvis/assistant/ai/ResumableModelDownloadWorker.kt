package com.jarvis.assistant.ai

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.os.Build
import android.content.pm.ServiceInfo
import androidx.core.app.NotificationCompat
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import java.io.RandomAccessFile
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.CancellationException

class ResumableModelDownloadWorker(appContext: Context, params: WorkerParameters) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result {
        val id = inputData.getString(KEY_ID) ?: return Result.failure()
        val url = inputData.getString(KEY_URL) ?: return Result.failure()
        val name = inputData.getString(KEY_NAME) ?: "JARVIS model"
        val finalFile = File(inputData.getString(KEY_PATH) ?: return Result.failure())
        val partFile = File(finalFile.parentFile, finalFile.name + ".part")
        val prefs = applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val key = "download_" + id
        finalFile.parentFile?.mkdirs()
        createChannel()
        var connection: HttpURLConnection? = null
        try {
            // Set state before starting foreground work so a foreground-service
            // startup failure is recorded as FAILED instead of leaving the UI at 0 MB.
            prefs.edit().putString("$key.state", "DOWNLOADING")
                .putString("$key.error", "").apply()
            setForeground(foreground(name, 0, "در حال آماده‌سازی دانلود"))
            if (prefs.getBoolean("$key.cancel", false)) {
                partFile.delete()
                prefs.edit().putString("$key.state", "CANCELLED").apply()
                return Result.success()
            }
            var offset = if (partFile.exists()) partFile.length() else 0L
            connection = (URL(url).openConnection() as HttpURLConnection).apply {
                connectTimeout = 120_000
                readTimeout = 120_000
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", "JARVIS-Android/1.0")
                if (offset > 0) setRequestProperty("Range", "bytes=$offset-")
            }
            connection.connect()
            val code = connection.responseCode
            if (offset > 0 && code == HttpURLConnection.HTTP_OK) {
                // Server ignored Range; restart from byte zero rather than append a full body.
                partFile.delete()
                offset = 0L
            } else if (offset > 0 && code == 206) {
                val contentRange = connection.getHeaderField("Content-Range").orEmpty()
                val rangeStart = contentRange.removePrefix("bytes ").substringBefore("-").toLongOrNull()
                if (rangeStart != offset) throw java.io.IOException("پاسخ Range با محل ادامه دانلود سازگار نیست.")
            } else if (offset > 0) {
                throw java.io.IOException("سرور ادامه دانلود را نپذیرفت (HTTP $code)")
            } else if (offset == 0L && code !in 200..299) {
                throw java.io.IOException("پاسخ سرور HTTP $code")
            }
            val responseLength = connection.contentLengthLong
            val total = if (code == 206) connection.getHeaderField("Content-Range")?.substringAfterLast("/")?.toLongOrNull() ?: (offset + responseLength) else responseLength
            prefs.edit().putString("$key.state", "DOWNLOADING").putLong("$key.total", total).putString("$key.error", "").apply()
            connection.inputStream.use { input ->
                RandomAccessFile(partFile, "rw").use { output ->
                    if (offset == 0L) output.setLength(0L) else output.seek(offset)
                    val buffer = ByteArray(256 * 1024)
                    var downloaded = offset
                    var lastNotify = 0L
                    while (true) {
                        if (prefs.getBoolean("$key.cancel", false)) {
                            partFile.delete()
                            prefs.edit().putString("$key.state", "CANCELLED").apply()
                            return Result.success()
                        }
                        if (isStopped) {
                            prefs.edit().putString("$key.state", "PAUSED").putLong("$key.bytes", downloaded).apply()
                            return Result.success()
                        }
                        if (prefs.getBoolean("$key.pause", false)) {
                            prefs.edit().putString("$key.state", "PAUSED").putLong("$key.bytes", downloaded).apply()
                            return Result.success()
                        }
                        val count = input.read(buffer)
                        if (count < 0) break
                        if (count == 0) continue
                        output.write(buffer, 0, count)
                        downloaded += count
                        // Persist progress frequently so the UI and diagnostics
                        // never appear frozen at 0 MB during a slow connection.
                        prefs.edit().putLong("$key.bytes", downloaded).apply()
                        if (downloaded - lastNotify >= 128 * 1024 || (total > 0 && downloaded >= total)) {
                            val pct = if (total > 0) (downloaded * 100 / total).toInt() else 0
                            setProgress(androidx.work.workDataOf("bytes" to downloaded, "total" to total))
                            setForeground(foreground(name, pct, "$downloaded bytes received"))
                            lastNotify = downloaded
                        }
                    }
                    output.fd.sync()
                }
            }
            val actual = partFile.length()
            if (total <= 0L) throw java.io.IOException("سرور اندازه نهایی فایل را اعلام نکرد؛ برای جلوگیری از پذیرش فایل ناقص، دانلود تأیید نشد.")
            if (actual != total) throw java.io.IOException("دانلود ناقص ماند: $actual از $total بایت")
            if (finalFile.exists()) finalFile.delete()
            if (!partFile.renameTo(finalFile)) throw java.io.IOException("ذخیره فایل نهایی ناموفق بود")
            prefs.edit().putString("$key.state", "COMPLETE").putLong("$key.bytes", finalFile.length()).putLong("$key.total", finalFile.length()).putString("$key.error", "").putBoolean("$key.pause", false).apply()
            setForeground(foreground(name, 100, "دانلود کامل شد"))
            return Result.success()
        } catch (cancelled: CancellationException) {
            // WorkManager cancellation is control flow, not a network failure.
            // Preserve the partial file and let WorkManager record cancellation.
            prefs.edit().putString("$key.state", "PAUSED")
                .putLong("$key.bytes", if (partFile.exists()) partFile.length() else 0L).apply()
            throw cancelled
        } catch (e: Exception) {
            if (prefs.getBoolean("$key.cancel", false)) {
                partFile.delete()
                prefs.edit().putString("$key.state", "CANCELLED").apply()
                return Result.success()
            }
            val reason = e.javaClass.simpleName + ": " + (e.message ?: "خطای ناشناخته")
            val received = if (partFile.exists()) partFile.length() else 0L
            // Network timeouts and transient I/O failures must be retried. Keep
            // the partial file so the next attempt can resume with HTTP Range.
            val transientNetworkError = e is java.net.SocketTimeoutException ||
                e is java.net.UnknownHostException || e is java.net.ConnectException ||
                e is java.io.InterruptedIOException || e is java.io.IOException
            if (transientNetworkError && runAttemptCount < 5) {
                prefs.edit().putString("$key.state", "QUEUED")
                    .putString("$key.error", reason)
                    .putLong("$key.bytes", received).apply()
                return Result.retry()
            }
            prefs.edit().putString("$key.state", "FAILED").putString("$key.error", reason)
                .putLong("$key.bytes", received).apply()
            return Result.failure(androidx.work.workDataOf("error" to reason))
        } finally {
            connection?.disconnect()
        }
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            val manager = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            manager.createNotificationChannel(NotificationChannel(CHANNEL, "JARVIS model downloads", NotificationManager.IMPORTANCE_LOW))
        }
    }

    private fun foreground(name: String, progress: Int, text: String): ForegroundInfo {
        val notification = NotificationCompat.Builder(applicationContext, CHANNEL)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle("JARVIS · $name")
            .setContentText(text)
            .setOngoing(progress < 100)
            .setOnlyAlertOnce(true)
            .setProgress(100, progress.coerceIn(0, 100), progress <= 0)
            .build()
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            ForegroundInfo(NOTIFICATION_ID, notification)
        }
    }

    companion object {
        const val KEY_ID = "model_id"
        const val KEY_URL = "url"
        const val KEY_NAME = "name"
        const val KEY_PATH = "path"
        const val PREFS = "jarvis_resumable_downloads"
        const val CHANNEL = "jarvis_model_downloads"
        const val NOTIFICATION_ID = 7319
    }
}
