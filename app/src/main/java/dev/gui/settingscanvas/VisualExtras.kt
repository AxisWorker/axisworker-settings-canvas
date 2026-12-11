package dev.gui.settingscanvas

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.HapticFeedbackConstants
import android.view.SoundEffectConstants
import android.view.View
import java.time.LocalTime
import java.time.ZonedDateTime
import kotlin.math.*

internal object VisualExtras {
    val palettes = linkedMapOf(
        "Nord" to listOf("#2E3440", "#3B4252", "#88C0D0", "#ECEFF4", "#D8DEE9", "#434C5E"),
        "Dracula" to listOf("#171820", "#282A36", "#BD93F9", "#F8F8F2", "#D3CCEB", "#333546"),
        "Gruvbox" to listOf("#1D2021", "#282828", "#FABD2F", "#FBF1C7", "#D5C4A1", "#3C3836"),
        "Catppuccin" to listOf("#181825", "#242437", "#CBA6F7", "#CDD6F4", "#BAC2DE", "#313244"),
        "Solarized" to listOf("#002B36", "#073642", "#2AA198", "#FDF6E3", "#AAB8BA", "#083845"),
        "Tritan-safe" to listOf("#141B1F", "#222C32", "#F4A261", "#FFFFFF", "#DBE2E5", "#293740"),
        "Red-green safe" to listOf("#161C25", "#253243", "#56B4E9", "#FFFFFF", "#D5DEEF", "#31445C")
    )
    val colorKeys = listOf("pageColor", "cardColor", "accentColor", "titleColor", "summaryColor", "searchColor",
        "borderColor", "bannerTextColor", "iconBadgeColor", "iconGlyphColor", "bannerStartColor", "bannerEndColor")

    private data class City(val latitude: Double, val longitude: Double, val zone: String)
    private val cities = linkedMapOf(
        "São Paulo" to City(-23.55, -46.63, "America/Sao_Paulo"),
        "Rio de Janeiro" to City(-22.91, -43.17, "America/Sao_Paulo"),
        "Brasília" to City(-15.79, -47.88, "America/Sao_Paulo"),
        "Recife" to City(-8.05, -34.88, "America/Recife"),
        "Manaus" to City(-3.12, -60.02, "America/Manaus"),
        "Porto Alegre" to City(-30.03, -51.23, "America/Sao_Paulo"),
        "Lisbon" to City(38.72, -9.14, "Europe/Lisbon")
    )
    val cityNames get() = cities.keys.toTypedArray()

    fun sunlight(cityName: String): Boolean? {
        val city = cities[cityName] ?: cityName.split(',').let {
            if (it.size != 2) return@let null
            val lat = it[0].trim().toDoubleOrNull() ?: return@let null
            val lon = it[1].trim().toDoubleOrNull() ?: return@let null
            if (lat !in -90.0..90.0 || lon !in -180.0..180.0) return@let null
            City(lat, lon, java.time.ZoneId.systemDefault().id)
        } ?: return null
        val now = ZonedDateTime.now(java.time.ZoneId.of(city.zone))
        val yearAngle = (2 * Math.PI / now.toLocalDate().lengthOfYear()) * (now.dayOfYear - 1 + (now.hour - 12) / 24.0)
        val declination = 0.006918 - 0.399912 * cos(yearAngle) + 0.070257 * sin(yearAngle) -
            0.006758 * cos(2 * yearAngle) + 0.000907 * sin(2 * yearAngle) -
            0.002697 * cos(3 * yearAngle) + 0.00148 * sin(3 * yearAngle)
        val equation = 229.18 * (0.000075 + 0.001868 * cos(yearAngle) - 0.032077 * sin(yearAngle) -
            0.014615 * cos(2 * yearAngle) - 0.040849 * sin(2 * yearAngle))
        val solar = now.hour * 60 + now.minute + equation + city.longitude * 4 - now.offset.totalSeconds / 60.0
        val angle = Math.toRadians(solar / 4 - 180)
        val latitude = Math.toRadians(city.latitude)
        val altitude = sin(latitude) * sin(declination) + cos(latitude) * cos(declination) * cos(angle)
        return altitude > sin(Math.toRadians(-0.833))
    }

    fun color(b: Bundle, key: String, default: Int): Int = runCatching { Color.parseColor(b.value(key)) }.getOrDefault(default)

    fun banner(b: Bundle, palette: Palette): android.graphics.drawable.Drawable {
        val a = color(b, "bannerStartColor", palette.accent)
        val z = color(b, "bannerEndColor", 0xFF052354.toInt())
        return when (b.number("bannerStyle")) {
            2 -> android.graphics.drawable.ColorDrawable(a)
            3 -> GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(a, z))
            1 -> Waves(palette.accent, color(b, "bannerWaveColor", a), b.number("waveOpacity"), a, z)
            else -> Waves(palette.accent)
        }
    }

    fun haptic(view: View, b: Bundle) {
        val kind = when (b.number("hapticStrength")) {
            0 -> HapticFeedbackConstants.CLOCK_TICK
            2 -> HapticFeedbackConstants.LONG_PRESS
            else -> HapticFeedbackConstants.VIRTUAL_KEY
        }
        view.performHapticFeedback(kind)
    }

    fun sound(view: View, b: Bundle) {
        if (b.flag("interactionSound")) view.playSoundEffect(SoundEffectConstants.CLICK)
    }

    fun textScale(b: Bundle, size: Int) = size * b.number("fontScale") / 100f
}
