package com.jarvis.assistant.ai

import android.app.ActivityManager
import android.content.Context
import android.os.Build

data class DeviceProfile(
    val manufacturer: String,
    val model: String,
    val androidSdk: Int,
    val totalRamMb: Long,
    val availableRamMb: Long,
    val lowRamDevice: Boolean
) {
    companion object {
        fun detect(context: Context): DeviceProfile {
            val manager = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
            val info = ActivityManager.MemoryInfo().also(manager::getMemoryInfo)
            return DeviceProfile(
                Build.MANUFACTURER.orEmpty(),
                Build.MODEL.orEmpty(),
                Build.VERSION.SDK_INT,
                info.totalMem / (1024 * 1024),
                info.availMem / (1024 * 1024),
                manager.isLowRamDevice
            )
        }
    }

    /** Conservative recommendation; never loads a model automatically or risks exhausting RAM. */
    fun recommendedTier(): String = when {
        lowRamDevice || totalRamMb < 4_500 -> "tiny"
        totalRamMb < 7_000 -> "small"
        totalRamMb < 10_000 -> "medium"
        else -> "large"
    }
}
