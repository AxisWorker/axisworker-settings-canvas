package dev.gui.settingscanvas

import android.content.Context
import android.graphics.Typeface
import android.net.Uri
import android.os.ParcelFileDescriptor
import java.io.File
import java.nio.ByteBuffer
import java.nio.channels.FileChannel

internal object StudioFonts {
    private var loadedVersion = -1L
    private var loaded: Typeface? = null

    @Synchronized
    fun get(c: Context, version: Long): Typeface? {
        if (version == 0L) return null
        if (loadedVersion == version && loaded != null) return loaded
        return runCatching {
            c.contentResolver.openFileDescriptor(Config.FONT, "r")?.use { descriptor ->
                ParcelFileDescriptor.AutoCloseInputStream(ParcelFileDescriptor.dup(descriptor.fileDescriptor)).use { stream ->
                    val buffer = stream.channel.map(FileChannel.MapMode.READ_ONLY, 0, descriptor.statSize)
                    Typeface.CustomFallbackBuilder(android.graphics.fonts.FontFamily.Builder(
                        android.graphics.fonts.Font.Builder(buffer).build()
                    ).build()).setSystemFallback("sans-serif").build()
                }
            }
        }.getOrNull()?.also { loadedVersion = version; loaded = it }
    }

    fun import(c: Context, uri: Uri) {
        val pending = File.createTempFile("font-", ".tmp", c.filesDir)
        try {
            requireNotNull(c.contentResolver.openInputStream(uri)).use { input ->
                pending.outputStream().use { output ->
                    val buffer = ByteArray(16_384)
                    var total = 0
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        total += count
                        require(total <= 12 * 1024 * 1024)
                        output.write(buffer, 0, count)
                    }
                }
            }
            val tag = pending.inputStream().use { it.readNBytes(4) }
            require(tag.size == 4 && ByteBuffer.wrap(tag).int in setOf(0x00010000, 0x4F54544F, 0x74727565))
            Typeface.Builder(pending).build() ?: error("Invalid font")
            check(pending.renameTo(File(c.filesDir, "custom-font.original")))
            Config.prefs(c).edit().putLong("fontVersion", System.currentTimeMillis()).putInt("font", 4).apply()
            Config.notify(c)
        } finally {
            pending.delete()
        }
    }
}
