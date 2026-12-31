package com.jarvis.assistant

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import org.json.JSONObject

/** Executes only explicit, validated Android capabilities selected by the AI agent. */
class AndroidToolExecutor(private val context: Context) {
    fun execute(name: String, args: JSONObject): String = try {
        when (name) {
            "open_app" -> {
                val requested = args.optString("app").trim()
                require(requested.isNotBlank()) { "app is required" }
                val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
                val match = context.packageManager.queryIntentActivities(launcher, 0)
                    .firstOrNull { it.loadLabel(context.packageManager).toString().contains(requested, true) }
                if (match == null) {
                    "ERROR: No installed launchable app matched the requested name."
                } else {
                    val launch = context.packageManager.getLaunchIntentForPackage(match.activityInfo.packageName)
                    if (launch == null) {
                        "ERROR: Android did not provide a launch intent."
                    } else {
                        launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        context.startActivity(launch)
                        "SUCCESS: Opened " + match.loadLabel(context.packageManager).toString()
                    }
                }
            }
            "web_search" -> {
                val query = args.optString("query").trim()
                require(query.isNotBlank()) { "query is required" }
                open(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com/search?q=" + Uri.encode(query))))
                "SUCCESS: Opened web search for: " + query
            }
            "open_url" -> {
                val url = args.optString("url").trim()
                require(url.startsWith("https://") || url.startsWith("http://")) { "Only HTTP(S) URLs are allowed." }
                open(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                "SUCCESS: Asked Android to open " + url
            }
            "dial_number" -> {
                val number = args.optString("number").trim()
                require(number.isNotBlank()) { "number is required" }
                open(Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + Uri.encode(number))))
                "SUCCESS: Opened the dialer. No call was placed."
            }
            "open_settings" -> { open(Intent(Settings.ACTION_SETTINGS)); "SUCCESS: Opened Android Settings." }
            "choose_file" -> {
                val pick = Intent(Intent.ACTION_OPEN_DOCUMENT).apply { addCategory(Intent.CATEGORY_OPENABLE); type = args.optString("mime_type").ifBlank { "*/*" } }
                open(pick); "SUCCESS: Opened Android file picker."
            }
            "share_text" -> {
                val message = args.optString("text").trim()
                require(message.isNotBlank()) { "text is required" }
                val send = Intent(Intent.ACTION_SEND).apply { type = "text/plain"; putExtra(Intent.EXTRA_TEXT, message) }
                open(Intent.createChooser(send, "Share with"))
                "SUCCESS: Opened share sheet. User must choose recipient and confirm sending."
            }
            else -> "ERROR: Tool is not allow-listed."
        }
    } catch (e: Exception) { "ERROR: " + (e.message ?: e.javaClass.simpleName) }

    private fun open(intent: Intent) {
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        require(intent.resolveActivity(context.packageManager) != null) { "No compatible Android app is available." }
        context.startActivity(intent)
    }
}