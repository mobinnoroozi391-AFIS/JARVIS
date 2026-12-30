package com.jarvis.assistant

import android.content.Context
import android.content.Intent

data class CommandResult(
    val success: Boolean,
    val message: String
)

class LocalCommandRouter(private val context: Context) {
    fun execute(rawCommand: String): CommandResult {
        val command = normalize(rawCommand)
        if (command.isBlank()) {
            return CommandResult(false, "لطفاً فرمانت را بگو یا بنویس.")
        }

        val targets = listOf(
            AppTarget(listOf("تلگرام", "telegram"), "org.telegram.messenger", "تلگرام"),
            AppTarget(listOf("واتساپ", "whatsapp"), "com.whatsapp", "واتساپ"),
            AppTarget(listOf("کروم", "chrome", "مرورگر"), "com.android.chrome", "مرورگر کروم"),
            AppTarget(listOf("یوتیوب", "youtube"), "com.google.android.youtube", "یوتیوب")
        )

        val target = targets.firstOrNull { item ->
            item.keywords.any { keyword -> command.contains(normalize(keyword)) }
        } ?: return CommandResult(
            false,
            "منظورت را کامل متوجه نشدم یا این کار هنوز به من آموزش داده نشده است."
        )

        val launchIntent: Intent = context.packageManager
            .getLaunchIntentForPackage(target.packageName)
            ?: return CommandResult(
                false,
                "${target.label} نصب نیست یا امکان اجرای آن وجود ندارد."
            )

        launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return try {
            context.startActivity(launchIntent)
            CommandResult(true, "${target.label} را باز کردم.")
        } catch (_: Exception) {
            CommandResult(false, "نتوانستم ${target.label} را باز کنم.")
        }
    }

    private fun normalize(value: String): String = value
        .trim()
        .lowercase()
        .replace('ي', 'ی')
        .replace('ك', 'ک')
        .replace(Regex("[\\u064B-\\u065F\\u0670]"), "")
        .replace(Regex("[^\\p{L}\\p{N}\\s]"), " ")
        .replace(Regex("\\s+"), " ")

    private data class AppTarget(
        val keywords: List<String>,
        val packageName: String,
        val label: String
    )
}
