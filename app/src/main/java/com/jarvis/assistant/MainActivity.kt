package com.jarvis.assistant

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.speech.RecognizerIntent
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
    var response by remember { mutableStateOf("سلام. من JARVIS هستم. یک فرمان متنی وارد کن یا از ورودی صوتی استفاده کن.") }

    val speechLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val spoken = result.data
            ?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
            ?.firstOrNull()
        if (!spoken.isNullOrBlank()) {
            command = spoken
            response = router.execute(spoken)
        } else if (result.resultCode != 0) {
            response = "گفتار دریافت نشد. دوباره تلاش کن."
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) startSpeechInput(context) { intent -> speechLauncher.launch(intent) }
        else response = "برای ورودی صوتی باید مجوز میکروفون را فعال کنی."
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text("JARVIS", style = MaterialTheme.typography.headlineLarge)
        Text("دستیار شخصی اندروید · نسخه آزمایشی 0.1.0")
        OutlinedTextField(
            value = command,
            onValueChange = { command = it },
            modifier = Modifier.fillMaxWidth(),
            label = { Text("فرمانت را بنویس") },
            placeholder = { Text("مثلاً تلگرام را باز کن") },
            singleLine = true
        )
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(onClick = { response = router.execute(command) }) {
                Text("اجرا")
            }
            Button(onClick = {
                val granted = ContextCompat.checkSelfPermission(
                    context, Manifest.permission.RECORD_AUDIO
                ) == PackageManager.PERMISSION_GRANTED
                if (granted) startSpeechInput(context) { intent -> speechLauncher.launch(intent) }
                else permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
            }) {
                Text("فرمان صوتی")
            }
        }
        Spacer(Modifier.height(4.dp))
        Text(response, style = MaterialTheme.typography.bodyLarge)
        Text(
            "وضعیت قابلیت‌ها: اجرای چند فرمان محلی و ورودی صوتی اولیه در حال پیاده‌سازی است. " +
                "عبارت بیدارباش Hey JARVIS در پس‌زمینه و هنگام خاموش بودن صفحه هنوز پیاده‌سازی نشده است.",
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
