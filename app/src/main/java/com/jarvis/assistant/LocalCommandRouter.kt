package com.jarvis.assistant

import android.content.Context
import android.content.Intent

class LocalCommandRouter(private val context: Context) {
    fun execute(rawCommand: String): String {
        val command = rawCommand.trim().lowercase()
        if (command.isBlank()) return "لطفاً یک فرمان وارد کن."

        val targets = listOf(
            AppTarget(listOf("تلگرام", "telegram"), "org.telegram.messenger", "تلگرام"),
            AppTarget(listOf("واتساپ", "whatsapp"), "com.whatsapp", "واتساپ"),
            AppTarget(listOf("کروم", "chrome", "مرورگر"), "com.android.chrome", "مرورگر کروم"),
            AppTarget(listOf("یوتیوب", "youtube"), "com.google.android.youtube", "یوتیوب")
        )

        val target = targets.firstOrNull { item -> item.keywords.any(command::contains) }
            ?: return "فعلاً این فرمان در نسخه اولیه پشتیبانی نمی‌شود."

        val launchIntent: Intent? = context.packageManager
            .getLaunchIntentForPackage(target.packageName)

        if (launchIntent == null) {
            return "${target.label} روی این دستگاه نصب نیست یا امکان اجرای آن وجود ندارد."
        }

        launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return try {
            context.startActivity(launchIntent)
            "در حال باز کردن ${target.label}."
        } catch (_: Exception) {
            "باز کردن ${target.label} ناموفق بود."
        }
    }

    private data class AppTarget(
        val keywords: List<String>,
        val packageName: String,
        val label: String
    )
}
