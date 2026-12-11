package dev.gui.settingscanvas

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.net.Uri
import android.os.Binder
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.os.Process
import java.io.File
import java.io.FileNotFoundException

class ConfigProvider : ContentProvider() {
    override fun onCreate(): Boolean { Config.initialize(requireNotNull(context)); return true }
    private fun checkCaller() {
        val c = requireNotNull(context)
        val uid = Binder.getCallingUid()
        if (uid != Process.myUid() && c.packageManager.getPackagesForUid(uid)?.contains("com.android.settings") != true) {
            throw SecurityException("Only Settings can read this provider")
        }
    }
    override fun call(method: String, arg: String?, extras: Bundle?): Bundle {
        checkCaller()
        val c = requireNotNull(context)
        if (method == "recovery" && Binder.getCallingUid() != Process.myUid()) {
            val p = Config.prefs(c)
            synchronized(this) {
                val since = p.getLong("recoverySince", 0)
                val now = System.currentTimeMillis()
                if (since == 0L) p.edit().putLong("recoverySince", now).apply()
                else if (p.getBoolean("master", true)) {
                    val crash = extras?.getLong("oldestCrash") ?: 0L
                    if (crash > since && now - crash in 0..600_000L) {
                        p.edit().putBoolean("master", false).putBoolean("recoveryActive", true).apply()
                        Config.notify(c)
                    }
                }
            }
        } else require(method == "snapshot")
        return Config.snapshot(c)
    }
    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        checkCaller()
        if (mode != "r") throw FileNotFoundException("Read only")
        val c = requireNotNull(context)
        val file = when (uri) {
            Config.IMAGE -> File(c.filesDir, "image.original").takeIf { it.exists() } ?: File(c.filesDir, "header.png")
            Config.WALLPAPER -> File(c.filesDir, "wallpaper.original")
            Config.FONT -> File(c.filesDir, "custom-font.original")
            Config.AVATAR -> File(c.filesDir, "avatar.original")
            else -> throw FileNotFoundException("Unknown endpoint")
        }
        return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
    }
    override fun getType(uri: Uri): String? { checkCaller(); return if (uri == Config.IMAGE || uri == Config.AVATAR || uri == Config.WALLPAPER) "image/*" else null }
    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor? { checkCaller(); return null }
    override fun insert(uri: Uri, values: ContentValues?): Uri? = throw SecurityException("Read only")
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = throw SecurityException("Read only")
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = throw SecurityException("Read only")
}
