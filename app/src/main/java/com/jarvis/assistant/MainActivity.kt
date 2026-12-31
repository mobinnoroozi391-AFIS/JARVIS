package com.jarvis.assistant

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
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
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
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
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import java.util.Locale

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    JarvisScreen()
                }
            }
        }
    }
}

@Composable
private fun JarvisScreen() {
    val context = LocalContext.current
    val appContext = remember(context) { context.applicationContext }
    val fastRouter = remember(appContext) { LocalCommandRouter(appContext) }
    val providerStore = remember(appContext) { ApiProviderStore(appContext) }
    val preferences = remember(appContext) { JarvisPreferences(appContext) }
    val memory = remember(appContext) { JarvisMemory(appContext) }
    val cloudMemory = remember(appContext) { CloudMemoryClient(appContext) }
    val memoryRepository = remember(appContext) { MemoryRepository(appContext) }
    val syncCoordinator = remember(appContext) { MemorySyncCoordinator(appContext, memoryRepository, cloudMemory) }
    val localModelManager = remember(appContext) { LocalModelManager(appContext) }
    var activeLocalEngine by remember { mutableStateOf<LocalModelAdapter?>(null) }
    val aiRouter = remember(providerStore) { AiRouter(providerStore) { activeLocalEngine?.let { listOf(it) } ?: emptyList() } }
    val orchestrator = remember(aiRouter, memoryRepository) { AssistantOrchestrator(aiRouter, memoryRepository) }
    val device = remember(appContext) { DeviceProfile.detect(appContext) }

    var command by remember { mutableStateOf("") }
    var response by remember { mutableStateOf("سلام. من JARVIS هستم. فرمانت را بنویس یا بگو.") }
    var busy by remember { mutableStateOf(false) }
    var memoryReady by remember { mutableStateOf(false) }
    var showProviderSettings by remember { mutableStateOf(false) }
    var providerName by remember { mutableStateOf("Provider 1") }
    var baseUrl by remember { mutableStateOf("") }
    var modelName by remember { mutableStateOf("") }
    var apiKey by remember { mutableStateOf("") }
    var workerUrl by remember { mutableStateOf(cloudMemory.workerUrl()) }
    var pairingCode by remember { mutableStateOf("") }
    var cloudStatus by remember { mutableStateOf(if (cloudMemory.isPaired()) "دستگاه جفت شده است." else "حافظه ابری متصل نیست.") }
    var ttsReady by remember { mutableStateOf(false) }
    var speechLanguage by remember { mutableStateOf(preferences.inputLanguage) }
    var outputLanguage by remember { mutableStateOf(preferences.outputLanguage) }
    var assistantEnabled by remember { mutableStateOf(preferences.assistantEnabled) }
    var preferredVoiceName by remember { mutableStateOf(preferences.preferredVoiceName) }
    var voiceStatus by remember { mutableStateOf("موتور صوتی آماده‌سازی می‌شود.") }
    val scope = rememberCoroutineScope()

    LaunchedEffect(memory, memoryRepository) {
        memoryRepository.importLegacy(memory.read())
        memoryReady = true
    }

    val tts = remember(context) {
        TextToSpeech(context) { status ->
            ttsReady = status == TextToSpeech.SUCCESS
            if (status == TextToSpeech.SUCCESS) {
                val voices = tts.voices.orEmpty()
                val saved = preferences.preferredVoiceName
                val voice = voices.firstOrNull { it.name == saved }
                    ?: voices.firstOrNull { it.name.contains("female", ignoreCase = true) && it.locale.language == "fa" }
                    ?: voices.firstOrNull { it.name.contains("female", ignoreCase = true) && it.locale.language == "en" }
                    ?: voices.firstOrNull { it.locale.language == "fa" }
                    ?: voices.firstOrNull { it.locale.language == "en" }
                if (voice != null) {
                    tts.voice = voice
                    preferredVoiceName = voice.name
                    preferences.preferredVoiceName = voice.name
                }
                voiceStatus = "موتور گفتار آماده است؛ " + voices.size + " صدای نصب‌شده شناسایی شد."
            } else voiceStatus = "راه‌اندازی موتور گفتار ناموفق بود."
        }
    }
    DisposableEffect(tts) { onDispose { tts.shutdown() } }
    DisposableEffect(activeLocalEngine) { onDispose { activeLocalEngine?.close() } }
    fun speakIfReady(message: String) {
        if (!ttsReady) { voiceStatus = "موتور تبدیل متن به گفتار آماده نیست."; return }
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

    fun executeCommand(text: String) {
        if (!assistantEnabled) { response = "JARVIS غیرفعال است. ابتدا آن را فعال کن."; return }
        if (text.isBlank() || busy) return
        if (!memoryReady) { response = "در حال آماده‌سازی حافظه..."; return }
        // Fast path first: deterministic local Android actions never wait for an AI network call.
        val local = fastRouter.execute(text)
        if (local.handled) {
            response = local.message
            if (local.success) speakIfReady(local.message)
            return
        }
        busy = true
        response = "در حال بررسی درخواست با هوش مصنوعی..."
        scope.launch {
            try {
                val outcome = orchestrator.answerUnknownCommand(text)
                response = when (outcome) {
                    is com.jarvis.assistant.ai.AssistantOutcome.Answer ->
                        "${outcome.text}\n\nمنبع پاسخ: ${outcome.source}"
                    is com.jarvis.assistant.ai.AssistantOutcome.Failed ->
                        "در حال حاضر مغز هوش مصنوعی در دسترس نیست: ${outcome.reason}\n" +
                            "برای استفاده از API، مشخصات ارائه‌دهنده را از تنظیمات اضافه کن."
                }
                if (outcome is com.jarvis.assistant.ai.AssistantOutcome.Answer) speakIfReady(outcome.text)
            } catch (e: Exception) {
                response = "خطای اجرای درخواست: ${e.message ?: "خطای نامشخص"}"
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

    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("JARVIS", style = MaterialTheme.typography.headlineLarge, color = MaterialTheme.colorScheme.primary)
        Text("Your personal AI companion · فارسی / English")
        Button(onClick = {
            assistantEnabled = !assistantEnabled
            preferences.assistantEnabled = assistantEnabled
            response = if (assistantEnabled) "JARVIS فعال شد. آماده‌ام با تو صحبت کنم." else "JARVIS غیرفعال شد."
            if (!assistantEnabled) tts.stop()
        }) { Text(if (assistantEnabled) "● JARVIS فعال است" else "○ فعال‌سازی JARVIS") }
        Text("تنظیمات و مدل‌های دانلودشده در به‌روزرسانی عادی برنامه حفظ می‌شوند.", style = MaterialTheme.typography.bodySmall)
        Text("دستگاه: ${device.manufacturer} ${device.model} · RAM: ${device.totalRamMb / 1024} GB · رده پیشنهادی: ${device.recommendedTier()}")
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
        Text(voiceStatus, style = MaterialTheme.typography.bodySmall)
        Text("زبان پاسخ صوتی", style = MaterialTheme.typography.titleMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { outputLanguage = "auto"; preferences.outputLanguage = outputLanguage }) { Text(if (outputLanguage == "auto") "✓ خودکار" else "خودکار") }
            Button(onClick = { outputLanguage = "fa"; preferences.outputLanguage = outputLanguage }) { Text(if (outputLanguage == "fa") "✓ همیشه فارسی" else "همیشه فارسی") }
            Button(onClick = { outputLanguage = "en"; preferences.outputLanguage = outputLanguage }) { Text(if (outputLanguage == "en") "✓ English" else "English") }
        }
        Button(onClick = { showProviderSettings = !showProviderSettings }) {
            Text(if (showProviderSettings) "بستن تنظیمات API" else "تنظیم API هوش مصنوعی")
        }
        Text("حافظه ابری: " + cloudStatus)
        OutlinedTextField(value = workerUrl, onValueChange = { workerUrl = it }, modifier = Modifier.fillMaxWidth(), label = { Text("آدرس Worker حافظه") }, singleLine = true)
        OutlinedTextField(value = pairingCode, onValueChange = { pairingCode = it }, modifier = Modifier.fillMaxWidth(), label = { Text("کد جفت‌سازی") }, singleLine = true)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(enabled = !busy, onClick = {
                try {
                    cloudMemory.configure(workerUrl, pairingCode)
                    busy = true
                    scope.launch {
                        val result = cloudMemory.pair(device.manufacturer + " " + device.model)
                        cloudStatus = result.fold({ "جفت‌سازی انجام شد." }, { "خطای جفت‌سازی: " + (it.message ?: "نامشخص") })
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
        if (showProviderSettings) {
            Text("ارائه‌دهنده OpenAI-compatible؛ آدرس پایه باید HTTPS باشد.")
            OutlinedTextField(providerName, { providerName = it }, Modifier.fillMaxWidth(), label = { Text("نام ارائه‌دهنده") }, singleLine = true)
            OutlinedTextField(baseUrl, { baseUrl = it }, Modifier.fillMaxWidth(), label = { Text("Base URL") }, singleLine = true)
            OutlinedTextField(modelName, { modelName = it }, Modifier.fillMaxWidth(), label = { Text("نام مدل") }, singleLine = true)
            OutlinedTextField(apiKey, { apiKey = it }, Modifier.fillMaxWidth(), label = { Text("API Key (فقط روی همین دستگاه)") }, singleLine = true)
            Button(onClick = {
                val current = providerStore.getAll().toMutableList()
                current.removeAll { it.id == providerName.trim() }
                current.add(ApiProviderConfig(
                    id = providerName.trim().ifBlank { "provider-${System.currentTimeMillis()}" },
                    displayName = providerName.trim().ifBlank { "Provider" },
                    baseUrl = baseUrl.trim(), model = modelName.trim(), apiKey = apiKey,
                    priority = current.size, enabled = true
                ))
                providerStore.replace(current)
                response = "تنظیم API روی همین دستگاه ذخیره شد. برای فعال‌شدن، آدرس و مدل معتبر لازم است."
            }) { Text("ذخیره API") }
            Text("توجه: در این نسخه فقط اتصال OpenAI-compatible آماده است؛ کلیدها با حافظه مشترک همگام نمی‌شوند.")
        }
        Spacer(Modifier.height(4.dp))
        Text(response, style = MaterialTheme.typography.bodyLarge)
        Text(
            "فرمان‌های قطعی ابتدا بدون اینترنت اجرا می‌شوند. درخواست‌های ناشناخته به APIهای فعال می‌روند. " +
                "مدل محلی انتخاب‌شده در اولویت است و پس از آن APIهای ابری فعال بررسی می‌شوند.",
            style = MaterialTheme.typography.bodyMedium
        )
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
        if (savedSpec != null && manager.isDownloaded(savedSpec) && profile.totalRamMb >= savedSpec.recommendedMinRamMb) {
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
                Text(if (profile.totalRamMb >= spec.recommendedMinRamMb) "سازگاری حافظه: مناسب بر اساس حداقل پیشنهادی" else "سازگاری حافظه: کمتر از حداقل پیشنهادی؛ دانلود ممکن است، اما بارگذاری غیرفعال است.")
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
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (!manager.isDownloaded(spec)) {
                        Button(enabled = status.state != ModelDownloadState.QUEUED && status.state != ModelDownloadState.DOWNLOADING,
                            onClick = {
                                runCatching { manager.download(spec) }
                                    .onSuccess { statusMessage = "دانلود ${spec.name} به سیستم دانلود اندروید سپرده شد."; refresh++ }
                                    .onFailure { statusMessage = "شروع دانلود ناموفق بود: ${it.message}" }
                            }) { Text(if (status.state == ModelDownloadState.FAILED) "تلاش دوباره" else "دانلود") }
                    } else {
                        Button(enabled = profile.totalRamMb >= spec.recommendedMinRamMb && activeEngine?.id != "local:${spec.id}", onClick = {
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
        Text("نکته: حجم دانلود با مصرف RAM زمان اجرا یکی نیست. انتخاب مدل بزرگ‌تر از توان دستگاه می‌تواند باعث بسته‌شدن برنامه شود؛ به همین دلیل مدل‌ها خودکار بارگذاری نمی‌شوند.")
    }
}
