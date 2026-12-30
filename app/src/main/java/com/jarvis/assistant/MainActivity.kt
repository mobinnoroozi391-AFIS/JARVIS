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
import java.util.Locale

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    JarvisScreen()
                }
            }
        }
    }
}

@Composable
private fun JarvisScreen() {
    val context = LocalContext.current
    val router = remember(context) { LocalCommandRouter(context.applicationContext) }
    var command by remember { mutableStateOf("") }
    var response by remember {
        mutableStateOf("سلام. من JARVIS هستم. فرمانت را بنویس یا دکمه فرمان صوتی را بزن.")
    }
    var ttsReady by remember { mutableStateOf(false) }

    val tts = remember(context) {
        TextToSpeech(context) { status ->
            ttsReady = status == TextToSpeech.SUCCESS
        }
    }

    DisposableEffect(tts) {
        onDispose { tts.shutdown() }
    }

    LaunchedEffect(ttsReady) {
        if (ttsReady) {
            val result = tts.setLanguage(Locale("fa", "IR"))
            if (result == TextToSpeech.LANG_MISSING_DATA ||
                result == TextToSpeech.LANG_NOT_SUPPORTED
            ) {
                response = "صدای فارسی روی این دستگاه در دسترس نیست؛ خروجی متنی فعال است."
            }
        }
    }

    fun executeCommand(text: String) {
        val result = router.execute(text)
        response = result.message
        if (result.success && ttsReady) {
            tts.speak(
                "انجام شد. ${result.message}",
                TextToSpeech.QUEUE_FLUSH,
                null,
                "jarvis-task-complete"
            )
        }
    }

    val speechLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val spoken = result.data
            ?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
            ?.firstOrNull()
        if (!spoken.isNullOrBlank()) {
            command = spoken
            executeCommand(spoken)
        } else {
            response = "گفتار دریافت نشد. دوباره تلاش کن."
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            startSpeechInput(context) { intent -> speechLauncher.launch(intent) }
        } else {
            response = "برای ورودی صوتی باید مجوز میکروفون را فعال کنی."
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text("JARVIS", style = MaterialTheme.typography.headlineLarge)
        Text("دستیار شخصی اندروید · نسخه 0.2.0")
        OutlinedTextField(
            value = command,
            onValueChange = { command = it },
            modifier = Modifier.fillMaxWidth(),
            label = { Text("فرمانت را بنویس") },
            placeholder = { Text("مثلاً لطفاً تلگرام رو برام باز کن") },
            singleLine = true
        )
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(onClick = { executeCommand(command) }) {
                Text("اجرا")
            }
            Button(onClick = {
                val granted = ContextCompat.checkSelfPermission(
                    context, Manifest.permission.RECORD_AUDIO
                ) == PackageManager.PERMISSION_GRANTED
                if (granted) {
                    startSpeechInput(context) { intent -> speechLauncher.launch(intent) }
                } else {
                    permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                }
            }) {
                Text("فرمان صوتی")
            }
        }
        Spacer(Modifier.height(4.dp))
        Text(response, style = MaterialTheme.typography.bodyLarge)
        Text(
            "JARVIS پس از اجرای موفق فرمان، با صدای فارسی اعلام می‌کند «انجام شد». " +
                "در این نسخه فقط چند فرمان مشخص برای باز کردن برنامه‌ها پشتیبانی می‌شود. " +
                "درک آزاد و عمومی زبان، Hey JARVIS در پس‌زمینه و کنترل کامل دستگاه هنوز آماده نیست.",
            style = MaterialTheme.typography.bodyMedium
        )
    }
}

private fun startSpeechInput(
    context: android.content.Context,
    launch: (Intent) -> Unit
) {
    val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
        putExtra(
            RecognizerIntent.EXTRA_LANGUAGE_MODEL,
            RecognizerIntent.LANGUAGE_MODEL_FREE_FORM
        )
        putExtra(RecognizerIntent.EXTRA_LANGUAGE, "fa-IR")
        putExtra(RecognizerIntent.EXTRA_PROMPT, "فرمانت را بگو")
    }
    try {
        launch(intent)
    } catch (_: Exception) {
        // The device may not have a compatible speech recognition activity.
    }
}
