package dev.gui.settingscanvas

import android.content.Context
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Bundle
import java.io.File

internal object RotatingBanner {
    val names = (1..3).map { "rotation-$it.original" }

    fun slot(b: Bundle): Int {
        val mask = b.getInt("rotationAssets")
        val files = (1..3).filter { mask and (1 shl it) != 0 }
        if (files.isEmpty()) return 0
        val tick = when (b.number("bannerRotation")) {
            1 -> System.currentTimeMillis() / (b.number("rotationHours") * 3_600_000L)
            2 -> b.getLong("unlockSequence")
            else -> return 0
        }
        val index = Math.floorMod(tick, (files.size + 1).toLong()).toInt()
        return if (index == 0) 0 else files[index - 1]
    }

    fun import(c: Context, sources: List<Uri>) {
        val files = sources.take(3).map { File.createTempFile("rotation-", ".image", c.filesDir) }
        require(files.isNotEmpty())
        try {
            files.zip(sources).forEach { (file, uri) ->
                copyBounded(c, uri, file, 12 * 1024 * 1024)
                val image = ImageDecoder.decodeDrawable(ImageDecoder.createSource(file)) { decoder, _, _ -> decoder.setTargetSize(24, 24) }
                Images.release(image)
            }
            files.forEachIndexed { i, file -> check(file.renameTo(File(c.filesDir, names[i]))) }
            for (index in files.size until names.size) File(c.filesDir, names[index]).delete()
            Config.prefs(c).edit().putLong("rotationVersion", System.currentTimeMillis()).apply()
            Config.notify(c)
        } finally { files.forEach(File::delete) }
    }
}
