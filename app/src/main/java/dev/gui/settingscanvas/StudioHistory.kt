package dev.gui.settingscanvas

import android.content.Context
import android.os.Bundle
import android.util.AtomicFile
import org.json.JSONObject
import java.io.File
import java.util.ArrayDeque

internal object StudioState {
    fun json(b: Bundle) = JSONObject().apply {
        Config.flags.keys.forEach { put(it, b.flag(it)) }
        Config.numbers.keys.forEach { put(it, b.number(it)) }
        Config.strings.keys.forEach { put(it, b.value(it)) }
    }

    fun apply(c: Context, values: JSONObject) {
        val editor = Config.prefs(c).edit()
        Config.flags.forEach { (key, default) -> if (values.has(key)) editor.putBoolean(key, values.optBoolean(key, default)) }
        Config.numbers.forEach { (key, spec) ->
            if (values.has(key)) editor.putInt(key, values.optInt(key, spec.default).coerceIn(spec.low, spec.high))
        }
        Config.strings.forEach { (key, default) ->
            if (values.has(key)) editor.putString(key, values.optString(key, default).take(if (key == "rowTitles") 8192 else 160))
        }
        editor.apply()
        Config.notify(c)
    }

    fun version(c: Context) = c.packageManager.getPackageInfo(c.packageName, 0)

    fun checkpoint(c: Context) = AtomicFile(File(c.filesDir, "appearance-checkpoint.json"))

    fun previous(c: Context) = AtomicFile(File(c.filesDir, "appearance-before-update.json"))

    fun read(file: AtomicFile): JSONObject? = runCatching {
        file.openRead().bufferedReader().use { JSONObject(it.readText()) }
    }.getOrNull()

    fun write(file: AtomicFile, state: JSONObject) {
        val out = file.startWrite()
        try {
            out.write(state.toString().toByteArray(Charsets.UTF_8))
            file.finishWrite(out)
        } catch (error: Exception) {
            file.failWrite(out)
            throw error
        }
    }

    fun prepare(c: Context, current: JSONObject, version: Long) {
        val last = read(checkpoint(c))
        if (last != null && last.optLong("apk", version) < version) write(previous(c), last)
        save(c, current, version)
    }

    fun save(c: Context, state: JSONObject, version: Long) {
        write(checkpoint(c), JSONObject().put("apk", version).put("appearance", state))
    }
}

internal class StudioHistory(c: Context) {
    private val undo = ArrayDeque<JSONObject>()
    private val redo = ArrayDeque<JSONObject>()
    var current = StudioState.json(Config.snapshot(c))
        private set

    fun record(next: JSONObject) {
        if (current.toString() == next.toString()) return
        undo.addLast(current)
        if (undo.size > 40) undo.removeFirst()
        current = next
        redo.clear()
    }

    fun undo(): JSONObject? = undo.pollLast()?.also { redo.addLast(current); current = it }
    fun redo(): JSONObject? = redo.pollLast()?.also { undo.addLast(current); current = it }
}
