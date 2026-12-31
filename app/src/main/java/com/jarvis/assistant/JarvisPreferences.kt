package com.jarvis.assistant

import android.content.Context

/** Durable user preferences. Kept outside app code/version so normal APK updates preserve them. */
class JarvisPreferences(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("jarvis_user_preferences_v1", Context.MODE_PRIVATE)

    var assistantEnabled: Boolean
        get() = prefs.getBoolean("assistant_enabled", true)
        set(value) { prefs.edit().putBoolean("assistant_enabled", value).apply() }

    var inputLanguage: String
        get() = prefs.getString("input_language", "fa-IR") ?: "fa-IR"
        set(value) { prefs.edit().putString("input_language", value).apply() }

    /** auto, fa, or en */
    var outputLanguage: String
        get() = prefs.getString("output_language", "auto") ?: "auto"
        set(value) { prefs.edit().putString("output_language", value).apply() }

    var preferredVoiceName: String
        get() = prefs.getString("preferred_voice_name", "") ?: ""
        set(value) { prefs.edit().putString("preferred_voice_name", value).apply() }

    var speechRate: Float
        get() = prefs.getFloat("speech_rate", 0.95f)
        set(value) { prefs.edit().putFloat("speech_rate", value.coerceIn(0.75f, 1.25f)).apply() }

    var speechPitch: Float
        get() = prefs.getFloat("speech_pitch", 1.05f)
        set(value) { prefs.edit().putFloat("speech_pitch", value.coerceIn(0.8f, 1.2f)).apply() }
}
