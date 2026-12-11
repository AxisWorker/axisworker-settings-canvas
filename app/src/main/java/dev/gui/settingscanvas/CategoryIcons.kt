package dev.gui.settingscanvas

import android.content.Context
import android.graphics.BitmapFactory
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import com.caverock.androidsvg.SVG
import java.io.ByteArrayInputStream
import java.io.File
import java.io.InputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

internal object CategoryIcons {
    private const val MAX_ICON = 256 * 1024
    private const val MAX_ZIP = 8 * 1024 * 1024
    private val filename = Regex("(?:top_level_)?[a-z0-9_]{1,64}\\.(?:png|svg)")
    private var revision = -1L
    private var images: Map<String, ByteArray> = emptyMap()
    private val decoded = object : android.util.LruCache<String, android.graphics.Bitmap>(3 * 1024 * 1024) {
        override fun sizeOf(key: String, bitmap: android.graphics.Bitmap) = bitmap.allocationByteCount
    }

    private fun read(input: InputStream, max: Int): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        while (true) {
            val n = input.read(buffer)
            if (n < 0) break
            require(out.size() + n <= max)
            out.write(buffer, 0, n)
        }
        return out.toByteArray()
    }

    private fun svg(bytes: ByteArray): SVG {
        val xml = bytes.toString(Charsets.UTF_8)
        require(!xml.contains("<!", true) && !xml.contains("href", true) && !xml.contains("url(", true))
        return SVG.getFromInputStream(ByteArrayInputStream(bytes))
    }

    private fun inspect(name: String, bytes: ByteArray) {
        require(filename.matches(name) && bytes.isNotEmpty())
        if (name.endsWith(".svg")) {
            svg(bytes).renderToPicture(64, 64)
        } else {
            val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
            require(options.outMimeType == "image/png" && options.outWidth in 1..1024 && options.outHeight in 1..1024)
        }
    }

    private fun entries(input: InputStream, verify: Boolean): Map<String, ByteArray> {
        val entries = linkedMapOf<String, ByteArray>()
        var total = 0
        ZipInputStream(input.buffered()).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                require(!entry.isDirectory && filename.matches(entry.name) && entry.name !in entries && entries.size < 56)
                val data = read(zip, MAX_ICON)
                total += data.size
                require(total <= MAX_ZIP)
                if (verify) inspect(entry.name, data)
                entries[entry.name] = data
                zip.closeEntry()
            }
        }
        require(entries.isNotEmpty())
        return entries
    }

    fun validate(file: File) { file.inputStream().use { entries(it, true) } }

    fun import(c: Context, uri: Uri, folder: Boolean) {
        val staged = File.createTempFile("icons-", ".zip", c.filesDir)
        try {
            if (folder) {
                val children = requireNotNull(DocumentFile.fromTreeUri(c, uri)).listFiles().filter { it.isFile && filename.matches(it.name.orEmpty()) }
                require(children.isNotEmpty() && children.size <= 56)
                ZipOutputStream(staged.outputStream()).use { zip ->
                    for (item in children) {
                        val name = requireNotNull(item.name)
                        val bytes = requireNotNull(c.contentResolver.openInputStream(item.uri)).use { read(it, MAX_ICON) }
                        inspect(name, bytes)
                        zip.putNextEntry(ZipEntry(name))
                        zip.write(bytes)
                        zip.closeEntry()
                    }
                }
            } else {
                val bytes = requireNotNull(c.contentResolver.openInputStream(uri)).use { read(it, MAX_ZIP) }
                staged.writeBytes(bytes)
            }
            validate(staged)
            check(staged.renameTo(File(c.filesDir, "category-icons.zip")))
            Config.prefs(c).edit().putLong("iconsVersion", System.currentTimeMillis()).putBoolean("customIconPack", true).apply()
            Config.notify(c)
        } finally { staged.delete() }
    }

    fun replaceCategory(c: Context, key: String, uri: Uri) {
        require(key in ItemRules.homeKeys)
        val target = File(c.filesDir, "category-icons.zip")
        val existing = if (target.isFile) entries(target.inputStream(), false).toMutableMap() else linkedMapOf()
        val bitmap = android.graphics.ImageDecoder.decodeBitmap(android.graphics.ImageDecoder.createSource(c.contentResolver, uri)) { decoder, info, _ ->
            val ratio = minOf(1f, 192f / maxOf(info.size.width, info.size.height))
            decoder.setTargetSize((info.size.width * ratio).toInt().coerceAtLeast(1), (info.size.height * ratio).toInt().coerceAtLeast(1))
            decoder.allocator = android.graphics.ImageDecoder.ALLOCATOR_SOFTWARE
        }
        val name = "$key.png"
        val bytes = java.io.ByteArrayOutputStream().use { output ->
            check(bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, output))
            output.toByteArray()
        }
        bitmap.recycle()
        inspect(name, bytes)
        existing.remove(key + ".svg")
        existing[name] = bytes
        val staged = File.createTempFile("icons-", ".zip", c.filesDir)
        try {
            ZipOutputStream(staged.outputStream()).use { zip ->
                existing.forEach { (entry, contents) ->
                    zip.putNextEntry(ZipEntry(entry))
                    zip.write(contents)
                    zip.closeEntry()
                }
            }
            validate(staged)
            check(staged.renameTo(target))
            Config.prefs(c).edit().putLong("iconsVersion", System.currentTimeMillis()).putBoolean("customIconPack", true).apply()
            Config.notify(c)
        } finally { staged.delete() }
    }

    @Synchronized
    fun icon(c: Context, key: String, version: Long): Drawable? {
        if (version <= 0 || key.isBlank()) return null
        if (version != revision) {
            decoded.evictAll()
            images = runCatching { requireNotNull(c.contentResolver.openInputStream(Config.ICONS)).use { entries(it, false) } }
                .getOrDefault(emptyMap())
            revision = version
        }
        val name = listOf(key, key.removePrefix("top_level_")).firstNotNullOfOrNull { id ->
            listOf("$id.png", "$id.svg").firstOrNull { it in images }
        } ?: return null
        val bytes = images.getValue(name)
        val selected = decoded.get(name) ?: runCatching {
            if (name.endsWith(".svg")) {
                val picture = svg(bytes).renderToPicture(96, 96)
                android.graphics.Bitmap.createBitmap(96, 96, android.graphics.Bitmap.Config.ARGB_8888).also {
                    android.graphics.Canvas(it).drawPicture(picture)
                }
            } else {
                val limits = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, limits)
                require(limits.outWidth in 1..1024 && limits.outHeight in 1..1024)
                val decode = BitmapFactory.Options().apply {
                    val full = maxOf(limits.outWidth, limits.outHeight)
                    inSampleSize = if (full > 768) 4 else if (full > 384) 2 else 1
                }
                requireNotNull(BitmapFactory.decodeByteArray(bytes, 0, bytes.size, decode))
            }
        }.getOrNull()?.also { decoded.put(name, it) } ?: return null
        return BitmapDrawable(c.resources, selected)
    }
}
