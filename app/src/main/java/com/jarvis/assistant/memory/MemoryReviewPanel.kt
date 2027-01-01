package com.jarvis.assistant.memory

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Date

@Composable
fun MemoryReviewPanel(repository: MemoryRepository) {
    val scope = rememberCoroutineScope()
    var candidates by remember { mutableStateOf<List<StoredMemory>>(emptyList()) }
    val selected = remember { mutableStateListOf<String>() }
    var status by remember { mutableStateOf("برای دیدن خاطرات ثبت‌شدهٔ امروز، دکمه را بزن.") }
    var busy by remember { mutableStateOf(false) }

    fun load() {
        busy = true
        scope.launch {
            candidates = repository.dailyCandidates(10)
            selected.clear()
            status = if (candidates.isEmpty()) "امروز هنوز خاطرهٔ کوتاهی ثبت نشده است."
                else "موارد مهم را انتخاب کن؛ پیشنهاد معمول ۵ تا ۶ مورد است."
            busy = false
        }
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("مرور حافظهٔ روزانه", style = MaterialTheme.typography.titleLarge)
            Text(status, style = MaterialTheme.typography.bodySmall)
            Button(onClick = { load() }, enabled = !busy) {
                Text(if (busy) "در حال بارگذاری..." else "پیشنهاد ۱۰ خاطرهٔ امروز")
            }
            candidates.forEach { item ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Checkbox(
                        checked = item.id in selected,
                        onCheckedChange = { checked ->
                            if (checked && item.id !in selected) selected.add(item.id)
                            if (!checked) selected.remove(item.id)
                        }
                    )
                    Column(Modifier.weight(1f)) {
                        Text(item.text, style = MaterialTheme.typography.bodyMedium)
                        val time = DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(item.eventAt ?: item.createdAt))
                        Text("$time · ${item.sourceDeviceLabel}", style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.secondary)
                    }
                }
            }
            if (candidates.isNotEmpty()) {
                Text("انتخاب‌شده: ${selected.size} مورد")
                Button(
                    enabled = !busy && selected.isNotEmpty(),
                    onClick = {
                        busy = true
                        scope.launch {
                            val count = selected.size
                            selected.toList().forEach { repository.promote(it, 5) }
                            status = "$count خاطره به حافظهٔ بلندمدت منتقل شد و در صف همگام‌سازی قرار گرفت."
                            selected.clear()
                            candidates = repository.dailyCandidates(10)
                            busy = false
                        }
                    }
                ) { Text("ذخیرهٔ انتخاب‌ها در حافظهٔ بلندمدت") }
            }
        }
    }
}
