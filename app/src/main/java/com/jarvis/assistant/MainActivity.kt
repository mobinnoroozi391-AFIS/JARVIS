package com.jarvis.assistant

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.util.Log
import android.speech.RecognizerIntent
import android.speech.tts.TextToSpeech
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.Switch
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.jarvis.assistant.ai.AiRouter
import com.jarvis.assistant.ai.ApiProviderConfig
import com.jarvis.assistant.ai.ApiProviderStore
import com.jarvis.assistant.ai.AssistantOrchestrator
import com.jarvis.assistant.ai.DeviceProfile
import com.jarvis.assistant.ai.LocalModelCatalog
import com.jarvis.assistant.ai.LocalModelManager
import com.jarvis.assistant.ai.ModelDownloadState
import com.jarvis.assistant.ai.LocalModelAdapter
import com.jarvis.assistant.memory.JarvisMemory
import com.jarvis.assistant.memory.CloudMemoryClient
import com.jarvis.assistant.memory.MemoryRepository
import com.jarvis.assistant.memory.MemorySyncCoordinator
import com.jarvis.assistant.memory.MemorySyncScheduler
import com.jarvis.assistant.memory.MemoryReviewPanel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import java.util.Locale

private data class JarvisChatMessage(val fromUser: Boolean, val text: String)

class MainActivity : ComponentActivity() {
    private val incomingVoiceCommand = mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        incomingVoiceCommand.value = intent?.getStringExtra(EXTRA_VOICE_COMMAND)
        setContent {
            MaterialTheme(
                colorScheme = darkColorScheme(
                    primary = Color(0xFF64D8CB),
                    onPrimary = Color(0xFF062B2A),
                    secondary = Color(0xFF8EA7FF),
                    background = Color(0xFF080D18),
                    surface = Color(0xFF111A2B),
                    surfaceVariant = Color(0xFF1B2940)
                )
            ) {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    JarvisScreen(
                        incomingVoiceCommand = incomingVoiceCommand.value,
                        onVoiceCommandConsumed = { incomingVoiceCommand.value = null }
                    )
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        incomingVoiceCommand.value = intent.getStringExtra(EXTRA_VOICE_COMMAND)
    }

    companion object {
        const val EXTRA_VOICE_COMMAND = "com.jarvis.assistant.extra.VOICE_COMMAND"
    }
}

@Composable
private fun JarvisScreen(
    incomingVoiceCommand: String?,
    onVoiceCommandConsumed: () -> Unit
) {
    val context = LocalContext.current
    val appContext = remember(context) { context.applicationContext }
    val providerStore = remember(appContext) { ApiProviderStore(appContext) }
    val preferences = remember(appContext) { JarvisPreferences(appContext) }
    val memory = remember(appContext) { JarvisMemory(appContext) }
    val cloudMemory = remember(appContext) { CloudMemoryClient(appContext) }
    val memoryRepository = remember(appContext) { MemoryRepository(appContext) }
    val syncCoordinator = remember(appContext) { MemorySyncCoordinator(appContext, memoryRepository, cloudMemory) }
    val localModelManager = remember(appContext) { LocalModelManager(appContext) }
    var activeLocalEngine by remember { mutableStateOf<LocalModelAdapter?>(null) }
    val aiRouter = remember(providerStore, localModelManager, appContext) {
        AiRouter(providerStore) {
            activeLocalEngine?.takeIf { it.isReady } ?: run {
                // Restore the previously selected model first. If no selection was
                // saved (for example after an older app version), automatically
                // try any fully downloaded catalog model instead of silently
                // disabling local fallback.
                val selectedId = localModelManager.activeModelId()
                val candidates = buildList {
                    LocalModelCatalog.find(selectedId.orEmpty())
                        ?.takeIf { localModelManager.isDownloaded(it) }
                        ?.let { add(it) }
                    LocalModelCatalog.models
                        .filter { it.id != selectedId && localModelManager.isDownloaded(it) }
                        .forEach { add(it) }
                }
                var lastFailure: String? = null
                var restoredEngine: LocalModelAdapter? = null
                for (spec in candidates) {
                    val candidate = try {
                        LocalModelAdapter(appContext, spec, localModelManager.modelFile(spec))
                    } catch (e: Exception) {
                        lastFailure = "${spec.name}: ${e.message ?: e.javaClass.simpleName}"
                        continue
                    }
                    val loaded = try { candidate.load() } catch (e: Exception) { Result.failure(e) }
                    if (loaded.isSuccess && candidate.isReady) {
                        restoredEngine = candidate
                        break
                    }
                    lastFailure = "${spec.name}: ${loaded.exceptionOrNull()?.message ?: "runtime did not become ready"}"
                    candidate.close()
                }
                if (restoredEngine != null) {
                    activeLocalEngine = restoredEngine
                    restoredEngine
                } else if (candidates.isEmpty()) {
                    throw IllegalStateException("No complete local model is available. Download a model in Local Models, then load it once.")
                } else {
                    throw IllegalStateException("Downloaded local models could not be loaded. " + (lastFailure ?: "Unknown LiteRT-LM error"))
                }
            }
        }
    }
    val androidTools = remember(appContext) { AndroidToolExecutor(appContext) }
    val orchestrator = remember(aiRouter, memoryRepository, androidTools) { AssistantOrchestrator(aiRouter, memoryRepository, androidTools) }
    val device = remember(appContext) { DeviceProfile.detect(appContext) }

    var command by remember { mutableStateOf("") }
    val chatMessages = remember { mutableStateListOf<JarvisChatMessage>() }
    var response by remember { mutableStateOf("سلام. من JARVIS هستم. فرمانت را بنویس یا بگو.") }
    var busy by remember { mutableStateOf(false) }
    var memoryReady by remember { mutableStateOf(false) }
    var showProviderSettings by remember { mutableStateOf(false) }
    var providerName by remember { mutableStateOf("Provider 1") }
    var providerId by remember { mutableStateOf("") }
    var providerRevision by remember { mutableIntStateOf(0) }
    var baseUrl by remember { mutableStateOf("") }
    var modelName by remember { mutableStateOf("") }
    var apiKey by remember { mutableStateOf("") }
    var workerUrl by remember { mutableStateOf(cloudMemory.workerUrl()) }
    var pairingCode by remember { mutableStateOf("") }
    var cloudStatus by remember { mutableStateOf(if (cloudMemory.isPaired()) "دستگاه جفت شده است." else "حافظه ابری متصل نیست.") }
    var ttsReady by remember { mutableStateOf(false) }
    var pendingSpeech by remember { mutableStateOf<String?>(null) }
    var speechLanguage by remember { mutableStateOf(preferences.inputLanguage) }
    var outputLanguage by remember { mutableStateOf(preferences.outputLanguage) }
    var assistantEnabled by remember { mutableStateOf(preferences.assistantEnabled) }
    var preferredVoiceName by remember { mutableStateOf(preferences.preferredVoiceName) }
    var voiceStatus by remember { mutableStateOf("موتور صوتی آماده‌سازی می‌شود.") }
    var wakeListening by remember { mutableStateOf(WakeWordService.isRunning) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(memory, memoryRepository) {
        memoryRepository.importLegacy(memory.read())
        MemorySyncScheduler.schedule(appContext)
        memoryReady = true
    }

    val tts = remember(context) {
        TextToSpeech(context) { status -> ttsReady = status == TextToSpeech.SUCCESS }
    }
    LaunchedEffect(ttsReady) {
        if (ttsReady) {
            preferences.speechRate = 1.75f
            val voices = tts.voices.orEmpty()
            val chosen = voices.firstOrNull { it.name == preferences.preferredVoiceName }
                ?: voices.firstOrNull { it.name.contains("female", ignoreCase = true) && it.locale.language == "fa" }
                ?: voices.firstOrNull { it.name.contains("female", ignoreCase = true) && it.locale.language == "en" }
                ?: voices.firstOrNull { it.locale.language == "fa" }
                ?: voices.firstOrNull { it.locale.language == "en" }
            if (chosen != null) {
                tts.voice = chosen
                preferredVoiceName = chosen.name
                preferences.preferredVoiceName = chosen.name
            }
            voiceStatus = "موتور گفتار آماده است؛ " + voices.size + " صدای نصب‌شده شناسایی شد."
        } else voiceStatus = "راه‌اندازی موتور گفتار ناموفق بود."
    }
    DisposableEffect(tts) { onDispose { tts.shutdown() } }
    DisposableEffect(activeLocalEngine) { onDispose { activeLocalEngine?.close() } }
    fun speakIfReady(message: String) {
        if (!ttsReady) {
            pendingSpeech = message
            voiceStatus = "پاسخ آماده است؛ منتظر آماده‌شدن موتور گفتار می‌مانم."
            return
        }
        val isPersian = when (outputLanguage) {
            "fa" -> true
            "en" -> false
            else -> message.any { it in '\u0600'..'\u06FF' }
        }
        val locale = if (isPersian) Locale("fa", "IR") else Locale.US
        if (tts.isLanguageAvailable(locale) < TextToSpeech.LANG_AVAILABLE) {
            voiceStatus = if (isPersian) "صدای فارسی روی دستگاه نصب نیست." else "صدای انگلیسی روی دستگاه نصب نیست."
            return
        }
        val selectedVoice = tts.voices.orEmpty().firstOrNull { it.name == preferredVoiceName && it.locale.language == locale.language }
            ?: tts.voices.orEmpty().firstOrNull { it.name.contains("female", ignoreCase = true) && it.locale.language == locale.language }
            ?: tts.voices.orEmpty().firstOrNull { it.locale.language == locale.language }
        if (selectedVoice != null) tts.voice = selectedVoice else tts.setLanguage(locale)
        tts.setSpeechRate(preferences.speechRate)
        tts.setPitch(preferences.speechPitch)
        val result = tts.speak(message, TextToSpeech.QUEUE_FLUSH, null, "jarvis-response")
        voiceStatus = if (result == TextToSpeech.SUCCESS) "پاسخ صوتی در حال پخش است." else "پخش پاسخ صوتی ناموفق بود."
    }

    LaunchedEffect(ttsReady, pendingSpeech) {
        val queued = pendingSpeech
        if (ttsReady && !queued.isNullOrBlank()) {
            pendingSpeech = null
            speakIfReady(queued)
        }
    }

    fun executeCommand(text: String) {
        if (!assistantEnabled) { response = "JARVIS غیرفعال است. ابتدا آن را فعال کن."; return }
        if (text.isBlank() || busy) return
        if (!memoryReady) { response = "در حال آماده‌سازی حافظه..."; return }
        busy = true
        chatMessages.add(JarvisChatMessage(true, text))
        command = ""
        response = "در حال بررسی درخواست با هوش مصنوعی..."
        scope.launch {
            try {
                val outcome = orchestrator.answerUnknownCommand(text)
                val assistantText = when (outcome) {
                    is com.jarvis.assistant.ai.AssistantOutcome.Answer -> outcome.text
                    is com.jarvis.assistant.ai.AssistantOutcome.Failed ->
                        "در حال حاضر مغز هوش مصنوعی در دسترس نیست: ${outcome.reason}\n" +
                            "برای استفاده از API، مشخصات ارائه‌دهنده را از تنظیمات اضافه کن."
                }
                response = when (outcome) {
                    is com.jarvis.assistant.ai.AssistantOutcome.Answer ->
                        "${outcome.text}\n\nمنبع پاسخ: ${outcome.source}"
                    is com.jarvis.assistant.ai.AssistantOutcome.Failed -> assistantText
                }
                chatMessages.add(JarvisChatMessage(false, assistantText))
                speakIfReady(assistantText)
            } catch (cancelled: CancellationException) {
                // A cancelled UI coroutine must not be reported as an AI failure.
                throw cancelled
            } catch (failure: Throwable) {
                // Keep unexpected runtime/linkage failures from escaping the
                // Compose event coroutine and crashing the activity when they
                // are recoverable at the Kotlin layer. Native process aborts
                // still require device logcat to diagnose.
                Log.e("JARVIS_CHAT", "Message execution failed", failure)
                val detail = failure.message?.take(240) ?: failure.javaClass.simpleName
                response = "اجرای پیام با خطا روبه‌رو شد: $detail"
                runCatching { chatMessages.add(JarvisChatMessage(false, response)) }
                runCatching { speakIfReady(response) }
            } finally {
                busy = false
            }
        }
    }

    val speechLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val spoken = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
        if (!spoken.isNullOrBlank()) { command = spoken; executeCommand(spoken) }
        else response = "گفتار دریافت نشد. دوباره تلاش کن."
    }
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) startSpeechInput(context, speechLanguage) { speechLauncher.launch(it) }
        else response = "برای ورودی صوتی باید مجوز میکروفون را فعال کنی."
    }
    fun startWakeListener() {
        val serviceIntent = Intent(context, WakeWordService::class.java).apply {
            putExtra(WakeWordService.EXTRA_COMMAND_LANGUAGE, speechLanguage)
        }
        try {
            ContextCompat.startForegroundService(context, serviceIntent)
            wakeListening = true
            response = "گوش‌دادن پس‌زمینه فعال شد. حالا بگو Hey JARVIS."
        } catch (e: Exception) {
            wakeListening = false
            response = "شروع سرویس بیدارباش ناموفق بود: ${e.message ?: "مجوز یا محدودیت سیستم"}"
        }
    }
    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { _ -> startWakeListener() }
    fun requestNotificationThenStart() {
        if (android.os.Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else startWakeListener()
    }
    val wakePermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) requestNotificationThenStart()
        else response = "برای بیدارباش دائمی باید مجوز میکروفون را بدهی."
    }

    LaunchedEffect(incomingVoiceCommand) {
        val received = incomingVoiceCommand?.trim().orEmpty()
        if (received.isNotBlank()) {
            command = received
            response = "فرمان صوتی دریافت شد: " + received
            executeCommand(received)
            onVoiceCommandConsumed()
        }
    }

    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            elevation = CardDefaults.cardElevation(defaultElevation = 4.dp)
        ) {
            Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("JARVIS", style = MaterialTheme.typography.headlineLarge, color = MaterialTheme.colorScheme.primary)
                Text("PERSONAL AI · فارسی / ENGLISH", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.secondary)
                Button(onClick = {
                    assistantEnabled = !assistantEnabled
                    preferences.assistantEnabled = assistantEnabled
                    response = if (assistantEnabled) "JARVIS فعال شد. آماده‌ام با تو صحبت کنم." else "JARVIS غیرفعال شد."
                    if (!assistantEnabled) tts.stop()
                }, modifier = Modifier.fillMaxWidth()) {
                    Text(if (assistantEnabled) "● JARVIS فعال است" else "○ فعال‌سازی JARVIS")
                }
                Button(
                    onClick = {
                        if (wakeListening) {
                            context.startService(Intent(context, WakeWordService::class.java).apply {
                                action = WakeWordService.ACTION_STOP
                            })
                            wakeListening = false
                            response = "گوش‌دادن پس‌زمینه متوقف شد."
                        } else if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
                            requestNotificationThenStart()
                        } else {
                            wakePermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(if (wakeListening) "■ توقف گوش‌دادن پس‌زمینه" else "🎙 فعال‌سازی Hey JARVIS در پس‌زمینه")
                }
                Text(
                    if (wakeListening) "سرویس میکروفون فعال است؛ اعلان دائمی JARVIS را در نوار اعلان‌ها می‌بینی."
                    else "برای گوش‌دادن پس‌زمینه، این دکمه را بزن و مجوز میکروفون را تأیید کن.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.secondary
                )
                Text("به‌روزرسانی معمولی برنامه، مدل‌های دانلودشده و تنظیمات را حفظ می‌کند.", style = MaterialTheme.typography.bodySmall)
                Text("دستگاه: ${device.manufacturer} ${device.model} · RAM: ${device.totalRamMb / 1024} GB · رده پیشنهادی: ${device.recommendedTier()}")
            }
        }
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
        ) {
        LocalModelsPanel(
            context = appContext,
            manager = localModelManager,
            profile = device,
            activeEngine = activeLocalEngine,
            onEngineChanged = { engine ->
                activeLocalEngine = engine
                localModelManager.setActiveModel(engine?.id?.removePrefix("local:"))
            },
            onBusyChanged = { busy = it },
            onMessage = { response = it }
        )
        }
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
        ) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("گفت‌وگو با JARVIS", style = MaterialTheme.typography.titleLarge)
        if (chatMessages.isEmpty()) {
            Text("پیام‌ها و پاسخ‌های JARVIS اینجا نمایش داده می‌شوند.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
        } else {
            chatMessages.forEach { message ->
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(
                        containerColor = if (message.fromUser) MaterialTheme.colorScheme.surfaceVariant else MaterialTheme.colorScheme.surface
                    )
                ) {
                    Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(if (message.fromUser) "تو" else "JARVIS", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.secondary)
                        Text(message.text, style = MaterialTheme.typography.bodyLarge)
                    }
                }
            }
        }
        OutlinedTextField(
            value = command, onValueChange = { command = it },
            modifier = Modifier.fillMaxWidth(), label = { Text("فرمانت را بنویس") },
            placeholder = { Text("مثلاً یک کار چندمرحله‌ای برایم انجام بده") }, singleLine = true
        )
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(enabled = !busy && memoryReady, onClick = { executeCommand(command) }) { Text(if (busy) "در حال اجرا..." else "اجرا") }
            Button(onClick = { speechLanguage = "fa-IR"; preferences.inputLanguage = speechLanguage; voiceStatus = "زبان ورودی: فارسی" }) { Text(if (speechLanguage == "fa-IR") "✓ ورودی فارسی" else "ورودی فارسی") }
            Button(onClick = { speechLanguage = "en-US"; preferences.inputLanguage = speechLanguage; voiceStatus = "Input: English" }) { Text(if (speechLanguage == "en-US") "✓ Input English" else "Input English") }
        }
        Button(enabled = !busy, onClick = {
            val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
            if (granted) startSpeechInput(context, speechLanguage) { speechLauncher.launch(it) }
            else permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }) { Text(if (speechLanguage == "fa-IR") "فرمان صوتی فارسی" else "English voice command") }
        Text(voiceStatus, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.secondary)
        Text("زبان پاسخ صوتی", style = MaterialTheme.typography.titleMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { outputLanguage = "auto"; preferences.outputLanguage = outputLanguage }) { Text(if (outputLanguage == "auto") "✓ خودکار" else "خودکار") }
            Button(onClick = { outputLanguage = "fa"; preferences.outputLanguage = outputLanguage }) { Text(if (outputLanguage == "fa") "✓ همیشه فارسی" else "همیشه فارسی") }
            Button(onClick = { outputLanguage = "en"; preferences.outputLanguage = outputLanguage }) { Text(if (outputLanguage == "en") "✓ English" else "English") }
        }
        }
        }
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
        ) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Button(onClick = { showProviderSettings = !showProviderSettings }, modifier = Modifier.fillMaxWidth()) {
            Text(if (showProviderSettings) "بستن تنظیمات API" else "مدیریت APIهای ابری")
        }
        Text("حافظه ابری: " + cloudStatus)
        Text("پس از جفت‌سازی، همگام‌سازی دوطرفه در پس‌زمینه و هنگام اتصال اینترنت انجام می‌شود؛ اجرای دستی هم در دسترس است.", style = MaterialTheme.typography.bodySmall)
        OutlinedTextField(value = workerUrl, onValueChange = { workerUrl = it }, modifier = Modifier.fillMaxWidth(), label = { Text("آدرس Worker حافظه") }, singleLine = true)
        OutlinedTextField(value = pairingCode, onValueChange = { pairingCode = it }, modifier = Modifier.fillMaxWidth(), label = { Text("کد جفت‌سازی") }, singleLine = true)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(enabled = !busy, onClick = {
                try {
                    cloudMemory.configure(workerUrl, pairingCode)
                    busy = true
                    scope.launch {
                        val result = cloudMemory.pair(device.manufacturer + " " + device.model, memoryRepository.localDeviceId())
                        cloudStatus = result.fold({
                            MemorySyncScheduler.schedule(appContext)
                            "جفت‌سازی انجام شد؛ همگام‌سازی خودکار هنگام اتصال اینترنت فعال شد."
                        }, { "خطای جفت‌سازی: " + (it.message ?: "نامشخص") })
                        pairingCode = ""
                        busy = false
                    }
                } catch (e: Exception) { cloudStatus = "تنظیمات نامعتبر: " + (e.message ?: "") }
            }) { Text("جفت‌سازی") }
            Button(enabled = !busy && cloudMemory.isPaired(), onClick = {
                busy = true
                scope.launch {
                    val result = syncCoordinator.sync()
                    cloudStatus = result.fold({ "همگام‌سازی: ارسال " + it.uploaded + "، دریافت " + it.downloaded }, { "خطای همگام‌سازی: " + (it.message ?: "نامشخص") })
                    busy = false
                }
            }) { Text("همگام‌سازی") }
        }
        MemoryReviewPanel(memoryRepository)
        if (showProviderSettings) {
            Text("ترتیب APIها همان ترتیب تلاش است؛ ابتدا شماره ۱ و سپس ۲، ۳ و ... .")
            providerRevision.let { Text("ارائه‌دهنده‌های ذخیره‌شده: ${providerStore.getAll().size}") }
            providerStore.getAll().forEachIndexed { index, provider ->
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
                    Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Column(Modifier.weight(1f)) {
                                Text("${index + 1}. ${provider.displayName}", style = MaterialTheme.typography.titleMedium)
                                Text("${provider.model} · ${provider.baseUrl}", style = MaterialTheme.typography.bodySmall)
                            }
                            Switch(checked = provider.enabled, onCheckedChange = {
                                providerStore.setEnabled(provider.id, it); providerRevision++
                            })
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Button(enabled = index > 0, onClick = { providerStore.move(provider.id, -1); providerRevision++ }) { Text("↑") }
                            Button(enabled = index < providerStore.getAll().lastIndex, onClick = { providerStore.move(provider.id, 1); providerRevision++ }) { Text("↓") }
                            Button(onClick = {
                                providerId = provider.id
                                providerName = provider.displayName
                                baseUrl = provider.baseUrl
                                modelName = provider.model
                                apiKey = provider.apiKey
                            }) { Text("ویرایش") }
                            Button(onClick = {
                                providerStore.remove(provider.id); providerRevision++
                                if (providerId == provider.id) providerId = ""
                            }) { Text("حذف") }
                        }
                    }
                }
            }
            Text(if (providerId.isBlank()) "افزودن API جدید (در انتهای صف)" else "ویرایش API انتخاب‌شده")
            OutlinedTextField(providerName, { providerName = it }, Modifier.fillMaxWidth(), label = { Text("نام نمایشی") }, singleLine = true)
            OutlinedTextField(baseUrl, { baseUrl = it }, Modifier.fillMaxWidth(), label = { Text("Base URL؛ بدون /chat/completions") }, singleLine = true)
            OutlinedTextField(modelName, { modelName = it }, Modifier.fillMaxWidth(), label = { Text("نام مدل") }, singleLine = true)
            OutlinedTextField(apiKey, { apiKey = it }, Modifier.fillMaxWidth(), label = { Text("API Key (رمزگذاری‌شده روی دستگاه)") }, singleLine = true)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = {
                    val id = providerId.ifBlank { "provider-" + System.currentTimeMillis() }
                    val existing = providerStore.getAll().firstOrNull { it.id == id }
                    providerStore.upsert(ApiProviderConfig(
                        id = id,
                        displayName = providerName.trim().ifBlank { id },
                        baseUrl = baseUrl.trim(),
                        model = modelName.trim(),
                        apiKey = apiKey,
                        enabled = true,
                        priority = existing?.priority ?: providerStore.getAll().size
                    ))
                    providerId = id
                    providerRevision++
                    response = "API ذخیره شد. ترتیب آن در فهرست مشخص است."
                }, enabled = baseUrl.startsWith("https://") && modelName.isNotBlank()) { Text("ذخیره API") }
                Button(onClick = {
                    providerId = ""; providerName = ""; baseUrl = ""; modelName = ""; apiKey = ""
                }) { Text("API جدید") }
            }
            Text("در این نسخه، APIهای سازگار با OpenAI Chat Completions پشتیبانی می‌شوند. کلیدها با حافظه ابری همگام نمی‌شوند.")
        }
        }
        }
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
        ) {
            Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("پاسخ JARVIS", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
                Text(response, style = MaterialTheme.typography.bodyLarge)
                Text("فرمان‌های محلیِ شناخته‌شده بدون اینترنت اجرا می‌شوند. برای پرسش‌ها، APIهای ابری به ترتیب تنظیم‌شده امتحان می‌شوند و در صورت شکست، مدل محلی انتخاب‌شده وارد عمل می‌شود.", style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

private fun startSpeechInput(context: android.content.Context, languageTag: String, launch: (Intent) -> Unit) {
    val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
        putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
        putExtra(RecognizerIntent.EXTRA_LANGUAGE, languageTag)
        putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, languageTag)
        putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 5)
        if (android.os.Build.VERSION.SDK_INT >= 34) {
            putExtra(RecognizerIntent.EXTRA_ENABLE_LANGUAGE_DETECTION, true)
            putStringArrayListExtra(RecognizerIntent.EXTRA_LANGUAGE_DETECTION_ALLOWED_LANGUAGES, arrayListOf("fa-IR", "en-US"))
        }
        putExtra(RecognizerIntent.EXTRA_PROMPT, if (languageTag == "fa-IR") "فرمانت را بگو" else "Speak your command")
    }
    try {
        if (!android.speech.SpeechRecognizer.isRecognitionAvailable(context)) throw IllegalStateException("No speech recognition service is installed")
        launch(intent)
    } catch (e: Exception) {
        android.widget.Toast.makeText(context, "Speech recognition unavailable: ${e.message ?: "unknown"}", android.widget.Toast.LENGTH_LONG).show()
    }
}


@Composable
private fun LocalModelsPanel(
    context: android.content.Context,
    manager: LocalModelManager,
    profile: DeviceProfile,
    activeEngine: LocalModelAdapter?,
    onEngineChanged: (LocalModelAdapter?) -> Unit,
    onBusyChanged: (Boolean) -> Unit,
    onMessage: (String) -> Unit
) {
    val scope = rememberCoroutineScope()
    var refresh by remember { mutableIntStateOf(0) }
    var statusMessage by remember { mutableStateOf("مدل محلی بارگذاری نشده است.") }

    LaunchedEffect(Unit) {
        val savedId = manager.activeModelId()
        val savedSpec = LocalModelCatalog.find(savedId.orEmpty())
        if (savedSpec != null && manager.isDownloaded(savedSpec)) {
            onBusyChanged(true)
            try {
                val restored = LocalModelAdapter(context, savedSpec, manager.modelFile(savedSpec))
                restored.load().fold(
                    onSuccess = {
                        onEngineChanged(restored)
                        statusMessage = "مدل قبلی " + savedSpec.name + " پس از راه‌اندازی دوباره بارگذاری شد."
                    },
                    onFailure = {
                        restored.close()
                        statusMessage = "مدل ذخیره‌شده موجود است، اما بارگذاری آن ناموفق بود: " + (it.message ?: "خطای runtime")
                    }
                )
            } finally { onBusyChanged(false) }
        }
        while (true) {
            delay(1200)
            refresh++
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("مدل‌های هوش مصنوعی محلی", style = MaterialTheme.typography.titleLarge)
        Text("مدل‌ها فقط با انتخاب خودت دانلود می‌شوند. پس از دانلود، برای استفاده آفلاین آن‌ها را بارگذاری کن.")
        Text("پیشنهاد دستگاه: ${profile.recommendedTier()} · RAM آزاد فعلی: ${profile.availableRamMb / 1024} GB")
        Text(if (activeEngine?.isReady == true) "مدل فعال: ${activeEngine.id.removePrefix("local:")}" else "مدل فعال: هیچ‌کدام")
        Text(statusMessage)

        LocalModelCatalog.models.forEach { spec ->
            val status = remember(refresh, spec.id) { manager.status(spec) }
            Column(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                Text("${spec.name} · ${spec.tier}", style = MaterialTheme.typography.titleMedium)
                Text("حجم تقریبی: ${spec.approximateDownloadMb} MB · RAM پیشنهادی: ${spec.recommendedMinRamMb / 1024} GB · مجوز: ${spec.license}")
                Text(spec.description)
                Text(if (profile.totalRamMb >= spec.recommendedMinRamMb) "حافظه: در محدوده پیشنهادی" else "هشدار حافظه: کمتر از مقدار پیشنهادی است؛ بارگذاری همچنان فعال است و ممکن است ناموفق شود.")
                Text("زبان‌های اعلام‌شده: فارسی و انگلیسی")
                when (status.state) {
                    ModelDownloadState.NOT_DOWNLOADED -> Text("وضعیت: دانلود نشده")
                    ModelDownloadState.QUEUED -> Text("وضعیت: در صف دانلود")
                    ModelDownloadState.DOWNLOADING -> {
                        val pct = status.progress?.let { "${(it * 100).toInt()}%" } ?: "در حال دانلود"
                        Text("وضعیت: دانلود $pct · ${status.downloadedBytes / 1_000_000} / ${status.totalBytes / 1_000_000} MB")
                    }
                    ModelDownloadState.PAUSED -> Text("وضعیت: متوقف · ${status.message}")
                    ModelDownloadState.COMPLETE -> Text("وضعیت: دانلود شده · ${manager.modelFile(spec).length() / 1_000_000} MB")
                    ModelDownloadState.FAILED -> Text("وضعیت: ناموفق · ${status.message}")
                }
                if (status.downloadedBytes > 0L && status.state != ModelDownloadState.COMPLETE) {
                    val totalText = if (status.totalBytes > 0L) " از ${status.totalBytes / 1_000_000} MB" else ""
                    Text("دریافت‌شده: ${status.downloadedBytes / 1_000_000} MB$totalText")
                    status.progress?.let { progress ->
                        androidx.compose.material3.LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (!manager.isDownloaded(spec)) {
                        when (status.state) {
                            ModelDownloadState.DOWNLOADING, ModelDownloadState.QUEUED -> {
                                Button(onClick = { manager.pause(spec); statusMessage = "درخواست توقف دانلود ثبت شد؛ بخش دریافت‌شده حفظ می‌شود."; refresh++ }) { Text("توقف موقت") }
                                Button(onClick = { manager.cancel(spec); statusMessage = "دانلود لغو شد و فایل ناقص پاک شد."; refresh++ }) { Text("لغو") }
                            }
                            ModelDownloadState.PAUSED, ModelDownloadState.FAILED -> {
                                Button(onClick = { manager.resume(spec); statusMessage = "ادامه دانلود از بخش ذخیره‌شده..."; refresh++ }) { Text("ادامه دانلود") }
                                Button(onClick = { manager.cancel(spec); statusMessage = "دانلود لغو شد."; refresh++ }) { Text("لغو") }
                            }
                            else -> Button(onClick = {
                                runCatching { manager.download(spec) }
                                    .onSuccess { statusMessage = "دانلود ${spec.name} شروع شد."; refresh++ }
                                    .onFailure { statusMessage = "شروع دانلود ناموفق بود: ${it.message}" }
                            }) { Text("دانلود") }
                        }
                    } else {
                        Button(enabled = activeEngine?.id != "local:${spec.id}", onClick = {
                            scope.launch {
                                onBusyChanged(true)
                                try {
                                    statusMessage = "در حال بارگذاری ${spec.name}؛ ممکن است چند ثانیه طول بکشد..."
                                    activeEngine?.close()
                                    onEngineChanged(null)
                                    val candidate = LocalModelAdapter(context, spec, manager.modelFile(spec))
                                    val result = candidate.load()
                                    result.fold(
                                        onSuccess = {
                                            onEngineChanged(candidate)
                                            statusMessage = "${spec.name} با موفقیت بارگذاری شد؛ اکنون می‌توانی آفلاین از آن استفاده کنی."
                                            onMessage("مدل محلی ${spec.name} آماده استفاده است.")
                                        },
                                        onFailure = {
                                            candidate.close()
                                            statusMessage = "بارگذاری مدل انجام نشد: ${it.message ?: "خطای runtime"}"
                                        }
                                    )
                                } catch (e: Exception) {
                                    statusMessage = "خطای بارگذاری مدل: ${e.message ?: "نامشخص"}"
                                } finally {
                                    onBusyChanged(false)
                                }
                            }
                        }) { Text(if (activeEngine?.id == "local:${spec.id}") "در حال استفاده" else "بارگذاری") }
                        Button(onClick = {
                            if (activeEngine?.id == "local:${spec.id}") {
                                activeEngine.close()
                                onEngineChanged(null)
                                statusMessage = "مدل از حافظه خارج شد."
                            }
                            val deleted = manager.delete(spec)
                            statusMessage = if (deleted) "فایل ${spec.name} حذف شد." else "حذف فایل انجام نشد."
                            refresh++
                        }) { Text("حذف") }
                    }
                }
            }
        }
        Text("نکته: محدودیت RAM فقط هشدار است و مانع تلاش برای بارگذاری نمی‌شود. اگر دستگاه حافظه کافی نداشته باشد، موتور مدل ممکن است بارگذاری را رد کند یا اندروید برنامه را ببندد.")
    }
}
