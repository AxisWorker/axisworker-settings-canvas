package dev.gui.settingscanvas

import android.content.Context
import android.graphics.Bitmap
import android.graphics.drawable.Drawable
import android.graphics.drawable.Animatable
import android.graphics.drawable.AnimatedImageDrawable
import android.graphics.drawable.BitmapDrawable
import android.graphics.ImageDecoder
import android.graphics.Rect
import android.net.Uri
import android.os.Bundle
import java.io.File
import kotlin.math.*

object Images {
    fun import(c: Context, uri: Uri, avatar: Boolean, wallpaper: Boolean = false) {
        val name = if (wallpaper) "wallpaper" else if (avatar) "avatar" else "image"
        val pending = File(c.filesDir, "$name.pending")
        try {
            c.contentResolver.openInputStream(uri).use { input ->
                requireNotNull(input)
                pending.outputStream().use { output ->
                    val buffer = ByteArray(65536)
                    var total = 0L
                    while (true) {
                        val n = input.read(buffer)
                        if (n < 0) break
                        total += n
                        require(total <= 32L * 1024 * 1024) { "Choose an image smaller than 32 MB" }
                        output.write(buffer, 0, n)
                    }
                }
            }
            val decoded = decodeSource(ImageDecoder.createSource(pending), 128, 128, Bundle(), true)
            release(decoded)
            check(pending.renameTo(File(c.filesDir, "$name.original")))
            Config.prefs(c).edit().putLong(if (wallpaper) "wallpaperVersion" else if (avatar) "avatarVersion" else "imageVersion", System.currentTimeMillis()).apply()
            Config.notify(c)
        } finally {
            pending.delete()
        }
    }
    fun load(c: Context, avatar: Boolean, width: Int, height: Int, config: Bundle): Drawable? {
        return runCatching {
            val version = config.getLong(if (avatar) "avatarVersion" else "imageVersion")
            val rotation = if (avatar) 0 else RotatingBanner.slot(config)
            val rotationVersion = if (avatar) 0L else config.getLong("rotationVersion")
            val store = if (version > 0 || rotationVersion > 0 && rotation > 0) {
                cachedPath(c, listOf(avatar, version, rotation, rotationVersion, width, height, config.number("focusX"),
                    config.number("focusY"), config.number("zoom"), config.number("imageQuality")).joinToString(":"))
            } else null
            if (store?.isFile == true) {
                val bitmap = android.graphics.BitmapFactory.decodeFile(store.absolutePath)
                if (bitmap != null) {
                    store.setLastModified(System.currentTimeMillis())
                    bitmap.density = Bitmap.DENSITY_NONE
                    return@runCatching BitmapDrawable(c.resources, bitmap).apply { isFilterBitmap = true }
                }
                store.delete()
            }
            val image = decodeSource(ImageDecoder.createSource(c.contentResolver, if (avatar) Config.AVATAR else Config.IMAGE), width, height, config, avatar)
            if (store != null && image is BitmapDrawable) runCatching { cache(store, image.bitmap) }
            image
        }.getOrNull()
    }

    private fun cachedPath(c: Context, identity: String): File {
        val bytes = java.security.MessageDigest.getInstance("SHA-256").digest(identity.toByteArray(Charsets.UTF_8))
        val name = android.util.Base64.encodeToString(bytes, android.util.Base64.NO_WRAP or android.util.Base64.URL_SAFE).trimEnd('=')
        return File(File(c.cacheDir, "canvas-resized"), "$name.webp")
    }

    @Synchronized private fun cache(target: File, bitmap: Bitmap) {
        val parent = requireNotNull(target.parentFile)
        if (!parent.exists()) check(parent.mkdirs())
        val pending = File.createTempFile("image-", ".pending", parent)
        try {
            pending.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.WEBP_LOSSLESS, 75, it)) }
            if (pending.length() <= 4 * 1024 * 1024) check(pending.renameTo(target))
            parent.listFiles()?.filter { it.extension == "webp" }?.sortedByDescending { it.lastModified() }
                ?.drop(5)?.forEach { it.delete() }
        } finally { pending.delete() }
    }

    fun wallpaper(context: Context): Bitmap? = runCatching {
        val source = ImageDecoder.createSource(context.contentResolver, Config.WALLPAPER)
        ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
            val size = info.size
            val factor = min(1.0, 2048.0 / max(size.width, size.height))
            decoder.setTargetSize(max(1, (size.width * factor).roundToInt()), max(1, (size.height * factor).roundToInt()))
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        }
    }.getOrNull()
    fun release(drawable: Drawable?) {
        (drawable as? Animatable)?.stop()
        drawable?.callback = null
    }
    private fun decodeSource(source: ImageDecoder.Source, width: Int, height: Int, config: Bundle, avatar: Boolean): Drawable {
        return ImageDecoder.decodeDrawable(source) { decoder, info, _ ->
            val zoom = if (avatar) 1f else config.getInt("zoom", 100) / 100f
            val quality = if (avatar) 1f else config.getInt("imageQuality", 150) / 100f
            val sw = info.size.width
            val sh = info.size.height
            val desiredW = (width.coerceIn(32, 4096) * quality).toInt()
            val desiredH = (height.coerceIn(32, 2048) * quality).toInt()
            val budgetScale = sqrt(8_000_000.0 / maxOf(1L, desiredW.toLong() * desiredH)).coerceAtMost(1.0)
            val scale = min(1.0, max(desiredW.toDouble() / sw, desiredH.toDouble() / sh) * budgetScale * zoom)
            val dw = max(1, (sw * scale).roundToInt())
            val dh = max(1, (sh * scale).roundToInt())
            decoder.setTargetSize(dw, dh)
            val ratio = width.toDouble() / max(1, height)
            val cw = max(1, min(dw.toDouble(), dh * ratio).toInt().div(zoom).toInt())
            val ch = max(1, min(dh.toDouble(), dw / ratio).toInt().div(zoom).toInt())
            val fx = if (avatar) 0.5 else config.getInt("focusX", 50) / 100.0
            val fy = if (avatar) 0.5 else config.getInt("focusY", 50) / 100.0
            val x = ((dw - cw) * fx).roundToInt().coerceIn(0, dw - cw)
            val y = ((dh - ch) * fy).roundToInt().coerceIn(0, dh - ch)
            decoder.setCrop(Rect(x, y, x + cw, y + ch))
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            decoder.memorySizePolicy = ImageDecoder.MEMORY_POLICY_DEFAULT
            decoder.setTargetColorSpace(android.graphics.ColorSpace.get(android.graphics.ColorSpace.Named.SRGB))
        }.apply {
            if (this is AnimatedImageDrawable) repeatCount = AnimatedImageDrawable.REPEAT_INFINITE
            if (this is BitmapDrawable) { bitmap.density = Bitmap.DENSITY_NONE; isFilterBitmap = true; setDither(true) }
        }
    }
}
