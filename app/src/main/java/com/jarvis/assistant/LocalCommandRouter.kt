package com.jarvis.assistant

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings

data class CommandResult(val success: Boolean, val message: String, val handled: Boolean = false)

class LocalCommandRouter(private val context: Context) {
    fun execute(rawCommand: String): CommandResult {
        val command = normalize(rawCommand)
        if (command.isBlank()) return CommandResult(false, "لطفاً فرمانت را بگو یا بنویس.", handled = true)

        // YouTube search: open the official results page with the requested query.
        val youtubeSearch = Regex("^(?:در\u200c?یوتیوب|توی یوتیوب|youtube)\\s*(?:دنبال|جستجو(?:ی)?|search)\\s+(.+)$", RegexOption.IGNORE_CASE)
            .find(command)
        if (youtubeSearch != null) {
            val query = youtubeSearch.groupValues[1].trim()
            if (query.isNotBlank()) {
                val uri = Uri.parse("https://www.youtube.com/results?search_query=" + Uri.encode(query))
                return launchIntent(Intent(Intent.ACTION_VIEW, uri).apply {
                    setPackage("com.google.android.youtube")
                }, "نتایج جست‌وجوی یوتیوب برای $query")
            }
        }
        // Telegram share sheet lets the user select the recipient and confirm sending.
        val telegramMessage = Regex("^(?:به\\s+(.+?)\\s+)?(?:در\\s+)?(?:تلگرام\\s+)?(?:پیام|متن)\\s+بفرست\\s+(.+)$", RegexOption.IGNORE_CASE)
            .find(command)
        if (telegramMessage != null) {
            val recipient = telegramMessage.groupValues[1].trim()
            val message = telegramMessage.groupValues[2].trim()
            if (message.isNotBlank()) {
                val send = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_TEXT, message)
                    setPackage("org.telegram.messenger")
                }
                return launchIntent(send, if (recipient.isBlank()) "ارسال پیام در تلگرام؛ مخاطب را انتخاب کن" else "ارسال پیام به $recipient؛ مخاطب را در تلگرام انتخاب و ارسال را تأیید کن")
            }
        }

        if (containsAny(command, "تنظیمات", "settings")) {
            return launchIntent(Intent(Settings.ACTION_SETTINGS), "تنظیمات دستگاه")
        }
        if (containsAny(command, "شماره گیر", "تماس", "dialer", "phone")) {
            return launchIntent(Intent(Intent.ACTION_DIAL), "شماره‌گیر")
        }
        if (containsAny(command, "دوربین", "camera")) {
            return launchIntent(Intent("android.media.action.IMAGE_CAPTURE"), "دوربین")
        }
        if (containsAny(command, "فایل منیجر", "مدیریت فایل", "فایل ها", "files", "file manager")) {
            val intent = Intent(Intent.ACTION_GET_CONTENT).apply {
                type = "*/*"
                addCategory(Intent.CATEGORY_OPENABLE)
            }
            return launchIntent(intent, "انتخاب‌گر فایل اندروید")
        }
        if (containsAny(command, "مخاطبین", "contacts")) {
            return launchIntent(Intent(Intent.ACTION_VIEW, Uri.parse("content://contacts/people/")), "مخاطبین")
        }

        val targets = listOf(
            AppTarget(listOf("تلگرام", "telegram"), "org.telegram.messenger", "تلگرام"),
            AppTarget(listOf("واتساپ", "whatsapp"), "com.whatsapp", "واتساپ"),
            AppTarget(listOf("کروم", "chrome", "مرورگر"), "com.android.chrome", "مرورگر کروم"),
            AppTarget(listOf("یوتیوب", "youtube"), "com.google.android.youtube", "یوتیوب"),
            AppTarget(listOf("جیمیل", "gmail"), "com.google.android.gm", "جیمیل"),
            AppTarget(listOf("گوگل مپس", "نقشه", "maps"), "com.google.android.apps.maps", "نقشه"),
            AppTarget(listOf("گالری", "photos", "تصاویر"), "com.google.android.apps.photos", "تصاویر"),
            AppTarget(listOf("فروشگاه", "play store", "گوگل پلی"), "com.android.vending", "گوگل پلی")
        )
        val target = targets.firstOrNull { item -> item.keywords.any { command.contains(normalize(it)) } }
            ?: return CommandResult(false, "این فرمان هنوز به ابزار اجرایی متصل نیست؛ هیچ اقدامی انجام نشد.", handled = false)

        val launchIntent = context.packageManager.getLaunchIntentForPackage(target.packageName)
            ?: return CommandResult(false, "${target.label} نصب نیست یا امکان اجرای آن وجود ندارد.", handled = true)
        return launchIntent(launchIntent, target.label)
    }

    private fun launchIntent(intent: Intent, label: String): CommandResult = try {
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (intent.resolveActivity(context.packageManager) == null) {
            CommandResult(false, "برای بازکردن $label برنامه سازگار پیدا نشد.", handled = true)
        } else {
            context.startActivity(intent)
            CommandResult(true, "$label را باز کردم.", handled = true)
        }
    } catch (e: Exception) {
        CommandResult(false, "بازکردن $label ناموفق بود: ${e.message ?: "خطای اندروید"}", handled = true)
    }

    private fun containsAny(command: String, vararg words: String) =
        words.any { command.contains(normalize(it)) }

    private fun normalize(value: String): String = value.trim().lowercase()
        .replace('ي', 'ی').replace('ك', 'ک')
        .replace(Regex("[\\u064B-\\u065F\\u0670]"), "")
        .replace(Regex("[^\\p{L}\\p{N}\\s]"), " ")
        .replace(Regex("\\s+"), " ")

    private data class AppTarget(val keywords: List<String>, val packageName: String, val label: String)
}
