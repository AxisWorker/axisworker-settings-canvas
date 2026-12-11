package dev.gui.settingscanvas

import android.content.Context
import android.net.Uri
import android.util.Base64
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.util.zip.DeflaterOutputStream
import java.util.zip.InflaterInputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

internal object CanvasPack {
    enum class Section(val label: String) {
        COLORS("Colors and background"), EFFECTS("Effects and motion"), BANNER("Banner and avatar"),
        TEXT("Text, cards and item rules"), ICONS("Fonts and icons")
    }
    data class Archive(val options: JSONObject, val files: Map<String, File>) {
        fun close() { files.values.forEach(File::delete) }
    }
    private val assets = linkedMapOf(
        "banner.mp4" to (Section.BANNER to "videoVersion"),
        "image.original" to (Section.BANNER to "imageVersion"), "avatar.original" to (Section.BANNER to "avatarVersion"),
        "wallpaper.original" to (Section.COLORS to "wallpaperVersion"), "custom-font.original" to (Section.ICONS to "fontVersion"),
        "category-icons.zip" to (Section.ICONS to "iconsVersion")
    ).apply { RotatingBanner.names.forEach { put(it, Section.BANNER to "rotationVersion") } }
    private const val SETTINGS = "appearance.json"
    private const val MAX_SETTINGS = 262_144
    private const val MAX_IMAGE = 32 * 1024 * 1024
    private const val MAX_PACK = 176 * 1024 * 1024
    private const val QR_PREFIX = "SC18:"

    fun section(key: String): Section = when {
        key.startsWith("fx") || key.startsWith("motion") || key.startsWith("spring") || key.startsWith("transition") ||
            key.startsWith("scroll") || key.startsWith("studio") || key.startsWith("settingsPageMotion") ||
            key.startsWith("settingsScroll") || key.startsWith("idle") || key in setOf("blurIntensity", "enablePredictiveBack",
                "adaptiveEffects", "reducedMotion", "hapticSync", "hapticStrength", "transitionHaptics", "entryStagger", "entryCurve", "pressCurve", "particleTouch", "respectPowerSaver", "pressMotion", "pageMotion", "motionExclusions", "gestureTransitions") -> Section.EFFECTS
        key.startsWith("wallpaper") || key.endsWith("Color") && !key.startsWith("icon") ||
            key in setOf("useCustomColors", "followSystem", "highContrast") -> Section.COLORS
        key.startsWith("banner") || key.startsWith("avatar") || key.startsWith("rotation") || key == "videoEnabled" || key == "waveOpacity" || key == "titleMask" || key.startsWith("focus") ||
            key in setOf("height", "radius", "margin", "dim", "zoom", "imageQuality", "enabled", "animateMedia",
                "showBannerTitle", "hideAvatar") -> Section.BANNER
        key.startsWith("font") || key.startsWith("icon") || key in setOf("whiteIcons", "coloredIcons", "customIconPack") -> Section.ICONS
        else -> Section.TEXT
    }

    fun encodeOptions(c: Context) = StudioState.json(Config.snapshot(c)).put("format", "SettingsCanvas").put("version", 3)
        .apply { remove("master") }

    fun write(c: Context, uri: Uri) {
        val target = requireNotNull(c.contentResolver.openOutputStream(uri))
        ZipOutputStream(target.buffered()).use { zip ->
            zip.putNextEntry(ZipEntry(SETTINGS))
            zip.write(encodeOptions(c).toString().toByteArray(Charsets.UTF_8))
            zip.closeEntry()
            for (name in assets.keys) {
                val source = File(c.filesDir, name).takeIf { it.isFile } ?: continue
                zip.putNextEntry(ZipEntry(name))
                source.inputStream().use { it.copyTo(zip) }
                zip.closeEntry()
            }
        }
    }

    private fun readBytes(input: InputStream, max: Int): ByteArray {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            require(out.size() + count <= max)
            out.write(buffer, 0, count)
        }
        return out.toByteArray()
    }

    private fun readOptions(bytes: ByteArray): JSONObject =
        JSONObject(bytes.toString(Charsets.UTF_8)).also { require(it.optString("format") == "SettingsCanvas") }

    fun open(c: Context, uri: Uri): Archive {
        val staged = linkedMapOf<String, File>()
        try {
            var options: JSONObject? = null
            var total = 0L
            ZipInputStream(requireNotNull(c.contentResolver.openInputStream(uri)).buffered()).use { zip ->
                while (true) {
                    val entry = zip.nextEntry ?: break
                    val name = entry.name
                    require(!entry.isDirectory && (name == SETTINGS || name in assets) && name !in staged)
                    if (name == SETTINGS) {
                        require(options == null)
                        options = readOptions(readBytes(zip, MAX_SETTINGS))
                    } else {
                        val target = File.createTempFile("pack-", ".asset", c.cacheDir)
                        staged[name] = target
                        target.outputStream().use { out ->
                            val buffer = ByteArray(32768)
                            var size = 0
                            while (true) {
                                val count = zip.read(buffer)
                                if (count < 0) break
                                size += count
                                total += count
                                require(size <= MAX_IMAGE && total <= MAX_PACK)
                                out.write(buffer, 0, count)
                            }
                            require(size > 0)
                        }
                        validate(name, target)
                    }
                    zip.closeEntry()
                }
            }
            return Archive(requireNotNull(options), staged)
        } catch (failure: Exception) {
            staged.values.forEach(File::delete)
            throw failure
        }
    }

    private fun validate(name: String, file: File) {
        when (name) {
            "banner.mp4" -> VideoBanner.validate(file)
            "category-icons.zip" -> CategoryIcons.validate(file)
            "custom-font.original" -> require(file.length() <= 12 * 1024 * 1024 && android.graphics.Typeface.Builder(file).build() != null)
            else -> {
                val source = android.graphics.ImageDecoder.createSource(file)
                val image = android.graphics.ImageDecoder.decodeDrawable(source) { decoder, _, _ -> decoder.setTargetSize(24, 24) }
                Images.release(image)
            }
        }
    }

    fun apply(c: Context, archive: Archive, selections: Set<Section>) {
        require(selections.isNotEmpty())
        val changes = JSONObject()
        val p = Config.prefs(c)
        val selected = archive.files.filterKeys { assets.getValue(it).first in selections }
        val originals = mutableMapOf<File, File?>()
        val version = System.currentTimeMillis()
        try {
            val versions = p.edit()
            for ((name, source) in selected) {
                val destination = File(c.filesDir, name)
                val previous = if (destination.exists()) File.createTempFile("rollback-", ".asset", c.filesDir).also {
                    try { check(destination.renameTo(it)) } catch (error: Exception) { it.delete(); throw error }
                } else null
                originals[destination] = previous
                check(source.renameTo(destination))
                versions.putLong(assets.getValue(name).second, version)
            }
            archive.options.keys().forEach { key ->
                if (key != "master" && section(key) in selections) changes.put(key, archive.options.get(key))
            }
            versions.apply()
            StudioState.apply(c, changes.put("preset", "Imported"))
        } catch (failure: Exception) {
            originals.forEach { (target, previous) -> target.delete(); previous?.renameTo(target) }
            throw failure
        } finally {
            originals.values.forEach { it?.delete() }
            archive.close()
        }
    }

    fun qr(c: Context): String {
        val out = ByteArrayOutputStream()
        DeflaterOutputStream(out).use { it.write(encodeOptions(c).toString().toByteArray(Charsets.UTF_8)) }
        return (QR_PREFIX + Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP or Base64.URL_SAFE))
            .also { require(it.length < 2100) }
    }

    fun fromQr(text: String): Archive {
        val value = text.trim()
        require(value.startsWith(QR_PREFIX) && value.length < 2500)
        val packed = Base64.decode(value.removePrefix(QR_PREFIX), Base64.URL_SAFE)
        val options = InflaterInputStream(ByteArrayInputStream(packed)).use { readOptions(readBytes(it, MAX_SETTINGS)) }
        return Archive(options, emptyMap())
    }
}
