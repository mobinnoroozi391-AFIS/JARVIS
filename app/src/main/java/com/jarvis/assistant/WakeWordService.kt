package com.jarvis.assistant

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import java.util.Locale

/**
 * User-started foreground microphone service.
 *
 * Uses Android's installed speech-recognition provider to listen for the
 * English wake phrase, then captures one command in the configured language.
 * This is a practical compatibility implementation, not an embedded low-power
 * neural wake-word detector; availability and offline behavior depend on the
 * device's recognition provider.
 */
class WakeWordService : Service(), RecognitionListener {
    private val handler = Handler(Looper.getMainLooper())
    private var recognizer: SpeechRecognizer? = null
    private var listeningForCommand = false
    private var stopped = false
    private var commandLanguage = "fa-IR"

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopListening()
            stopSelf()
            return START_NOT_STICKY
        }
        commandLanguage = intent?.getStringExtra(EXTRA_COMMAND_LANGUAGE) ?: commandLanguage
        stopped = false
        isRunning = true
        startForegroundCompat()
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            updateNotification("سرویس تشخیص گفتار روی این دستگاه نصب یا فعال نیست.")
            isRunning = false
            stopSelf()
            return START_NOT_STICKY
        }
        if (recognizer == null) {
            recognizer = SpeechRecognizer.createSpeechRecognizer(this).also {
                it.setRecognitionListener(this)
            }
        }
        listeningForCommand = false
        startRecognition()
        return START_STICKY
    }

    private fun startForegroundCompat() {
        val stopIntent = Intent(this, WakeWordService::class.java).apply { action = ACTION_STOP }
        val stopPending = PendingIntent.getService(
            this, 71, stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle("JARVIS فعال است")
            .setContentText("منتظر شنیدن Hey JARVIS")
            .setOngoing(true)
            .addAction(Notification.Action.Builder(null, "توقف گوش‌دادن", stopPending).build())
            .build()
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            val manager = getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "JARVIS voice assistant", NotificationManager.IMPORTANCE_LOW)
            )
        }
    }

    private fun updateNotification(message: String) {
        val notification = Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle("JARVIS فعال است")
            .setContentText(message)
            .setOngoing(true)
            .build()
        getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, notification)
    }

    private fun startRecognition() {
        if (stopped) return
        val language = if (listeningForCommand) commandLanguage else "en-US"
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, language)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, language)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false)
            putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, false)
        }
        try {
            recognizer?.startListening(intent)
        } catch (_: Exception) {
            scheduleRestart()
        }
    }

    override fun onResults(results: Bundle?) {
        val spoken = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
            ?.firstOrNull().orEmpty().trim()
        if (spoken.isBlank()) {
            scheduleRestart()
            return
        }

        if (!listeningForCommand) {
            val normalized = spoken.lowercase(Locale.US)
                .replace(Regex("[^a-z0-9 ]"), " ")
                .replace(Regex("\\s+"), " ")
                .trim()
            val wake = Regex("\\bhey\\s+jarvis\\b")
            val match = wake.find(normalized)
            if (match == null) {
                scheduleRestart()
                return
            }
            val trailing = normalized.substring(match.range.last + 1).trim()
            if (trailing.isNotBlank()) {
                deliverCommand(trailing)
            } else {
                listeningForCommand = true
                updateNotification("JARVIS بیدار شد؛ فرمانت را بگو.")
                handler.postDelayed({ startRecognition() }, 250)
            }
        } else {
            deliverCommand(spoken)
        }
    }

    private fun deliverCommand(command: String) {
        listeningForCommand = false
        val launch = Intent(this, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            putExtra(MainActivity.EXTRA_VOICE_COMMAND, command)
        }
        startActivity(launch)
        updateNotification("فرمان دریافت شد؛ دوباره منتظر Hey JARVIS هستم.")
        scheduleRestart()
    }

    private fun scheduleRestart() {
        if (!stopped) handler.postDelayed({ startRecognition() }, 900)
    }

    override fun onError(error: Int) {
        if (!stopped) {
            val message = when (error) {
                SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "مجوز میکروفون لازم است."
                SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "تشخیص گفتار به شبکه دسترسی ندارد."
                SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED -> "زبان انتخاب‌شده پشتیبانی نمی‌شود."
                SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE -> "بسته زبان گفتار نصب نیست."
                else -> "در حال تلاش دوباره برای شنیدن..."
            }
            updateNotification(message)
            scheduleRestart()
        }
    }

    override fun onReadyForSpeech(params: Bundle?) = Unit
    override fun onBeginningOfSpeech() = Unit
    override fun onRmsChanged(rmsdB: Float) = Unit
    override fun onBufferReceived(buffer: ByteArray?) = Unit
    override fun onEndOfSpeech() = Unit
    override fun onPartialResults(partialResults: Bundle?) = Unit
    override fun onEvent(eventType: Int, params: Bundle?) = Unit

    private fun stopListening() {
        stopped = true
        isRunning = false
        handler.removeCallbacksAndMessages(null)
        runCatching { recognizer?.cancel() }
        runCatching { recognizer?.destroy() }
        recognizer = null
        stopForeground(STOP_FOREGROUND_REMOVE)
    }

    override fun onDestroy() {
        stopListening()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        @Volatile var isRunning: Boolean = false
            private set

        const val ACTION_STOP = "com.jarvis.assistant.action.STOP_WAKE_LISTENING"
        const val EXTRA_COMMAND_LANGUAGE = "command_language"
        private const val CHANNEL_ID = "jarvis_wake_listener"
        private const val NOTIFICATION_ID = 7301
    }
}
