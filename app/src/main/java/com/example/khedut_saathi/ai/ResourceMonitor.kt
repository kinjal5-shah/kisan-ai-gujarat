package com.example.khedut_saathi.ai

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Debug

enum class ThrottleLevel { NORMAL, REDUCED, PAUSED }

data class ResourceSnapshot(
    val batteryPct: Int,
    val charging: Boolean,
    val batteryTempC: Float,
    val availMemMb: Long,
    val lowMemory: Boolean,
    val appPssMb: Long,
    val level: ThrottleLevel,
    val reason: String,
)

/**
 * Resource throttling (DOM-01 / FR-005): keeps generation within memory, battery and heat limits
 * so a 30-minute session does not crash or cook the phone.
 */
class ResourceMonitor(private val context: Context) {

    fun snapshot(): ResourceSnapshot {
        val b = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level = b?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = b?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
        val pct = if (level >= 0 && scale > 0) level * 100 / scale else 100
        val status = b?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        val charging = status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL
        val temp = (b?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) ?: 0) / 10f

        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val mi = ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }
        val availMb = mi.availMem / (1024 * 1024)
        val pssMb = Debug.getPss() / 1024

        val (lvl, reason) = when {
            temp >= 45f -> ThrottleLevel.PAUSED to "Device too hot (${temp}°C)"
            mi.lowMemory || availMb < 300 -> ThrottleLevel.PAUSED to "Low memory (${availMb} MB free)"
            !charging && pct in 0..5 -> ThrottleLevel.PAUSED to "Battery critical ($pct%)"
            temp >= 41f -> ThrottleLevel.REDUCED to "Warm device (${temp}°C)"
            !charging && pct in 6..20 -> ThrottleLevel.REDUCED to "Battery low ($pct%)"
            availMb < 800 -> ThrottleLevel.REDUCED to "Memory tight (${availMb} MB free)"
            else -> ThrottleLevel.NORMAL to "OK"
        }
        return ResourceSnapshot(pct, charging, temp, availMb, mi.lowMemory, pssMb, lvl, reason)
    }
}
