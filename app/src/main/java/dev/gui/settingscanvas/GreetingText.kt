package dev.gui.settingscanvas

import android.content.Context
import android.os.BatteryManager
import android.os.Bundle
import android.text.format.DateFormat
import java.text.SimpleDateFormat
import java.time.LocalDate
import java.time.MonthDay
import java.util.Calendar
import java.util.Date

internal object GreetingText {
    fun expand(c: Context, b: Bundle, template: String): String {
        if ('{' !in template) return template
        val locale = c.resources.configuration.locales[0]
        val now = Date()
        val battery = c.getSystemService(BatteryManager::class.java)?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
        val values = mapOf(
            "name" to b.value("name").trim(), "nome" to b.value("name").trim(),
            "time" to DateFormat.getTimeFormat(c).format(now), "hora" to DateFormat.getTimeFormat(c).format(now),
            "date" to DateFormat.getMediumDateFormat(c).format(now), "data" to DateFormat.getMediumDateFormat(c).format(now),
            "day" to SimpleDateFormat("EEEE", locale).format(now),
            "battery" to (battery?.takeIf { it in 0..100 }?.toString() ?: "—"),
            "bateria" to (battery?.takeIf { it in 0..100 }?.toString() ?: "—"),
            "device" to android.os.Build.MODEL
        )
        return Regex("\\{([a-zA-Z]+)}").replace(template) { match -> values[match.groupValues[1].lowercase()] ?: match.value }
    }

    fun event(b: Bundle): String? {
        val today = MonthDay.from(LocalDate.now())
        return b.value("greetingEvents").lineSequence().firstNotNullOfOrNull { line ->
            val separator = line.indexOf('=')
            if (separator <= 0) return@firstNotNullOfOrNull null
            val date = runCatching { MonthDay.parse("--" + line.substring(0, separator).trim()) }.getOrNull()
            line.substring(separator + 1).trim().takeIf { date == today && it.isNotEmpty() }
        }
    }

    fun quote(b: Bundle, opened: Long): String? {
        val mode = b.number("quoteMode")
        if (mode == 0) return null
        val quotes = b.value("greetingQuotes").lineSequence().map(String::trim).filter(String::isNotEmpty).take(300).toList()
        if (quotes.isEmpty()) return null
        val index = if (mode == 1) LocalDate.now().toEpochDay() else opened / 1000
        return quotes[Math.floorMod(index, quotes.size.toLong()).toInt()]
    }

    fun clock(c: Context, mode: Int): String {
        val now = Calendar.getInstance().time
        return when (mode) {
            1 -> DateFormat.getMediumDateFormat(c).format(now)
            2 -> DateFormat.getTimeFormat(c).format(now)
            3 -> SimpleDateFormat("EEEE", c.resources.configuration.locales[0]).format(now) + " · " + DateFormat.getTimeFormat(c).format(now)
            else -> ""
        }
    }
}
