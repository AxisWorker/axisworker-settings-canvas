package dev.gui.settingscanvas

import android.content.Context
import android.os.BatteryManager
import android.os.PowerManager
import android.os.SystemClock

internal class PerformanceBudget(c: Context) {
    private val power = c.getSystemService(PowerManager::class.java)
    private val battery = c.getSystemService(BatteryManager::class.java)
    private var nextRead = 0L
    private var level = 0

    fun tier(enabled: Boolean): Int {
        if (!enabled) return 0
        val now = SystemClock.uptimeMillis()
        if (now >= nextRead) {
            nextRead = now + 2000
            val temperature = power?.currentThermalStatus ?: PowerManager.THERMAL_STATUS_NONE
            val charge = battery?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) ?: -1
            level = when {
                temperature >= PowerManager.THERMAL_STATUS_SEVERE || charge in 0..8 -> 2
                temperature >= PowerManager.THERMAL_STATUS_MODERATE || charge in 9..20 -> 1
                else -> 0
            }
        }
        return level
    }
}
