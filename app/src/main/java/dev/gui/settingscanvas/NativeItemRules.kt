package dev.gui.settingscanvas

import android.app.Activity
import android.os.Bundle
import de.robv.android.xposed.XposedHelpers
import org.json.JSONArray
import java.util.WeakHashMap

internal object NativeItemRules {
    private data class Original(val title: CharSequence?, val visible: Boolean, val order: Int,
        val setTitle: String?, val hidden: Boolean, val setOrder: Int?)
    private val modified = WeakHashMap<Any, Original>()
    private val screens = WeakHashMap<Activity, MutableList<java.lang.ref.WeakReference<Any>>>()
    private val catalog = WeakHashMap<Activity, HashMap<String, String>>()

    fun register(page: Activity, fragment: Any) {
        if (!fragment.javaClass.name.startsWith("com.android.settings.") || page.javaClass.name.contains("Homepage")) return
        val body = screens.getOrPut(page) { ArrayList() }
        body.removeAll { it.get() == null }
        if (body.none { it.get() === fragment }) body.add(java.lang.ref.WeakReference(fragment))
    }

    fun update(page: Activity, options: Bundle): Map<String, String> {
        val changed = linkedMapOf<String, String>()
        val fragments = screens[page] ?: return changed
        val settings = ItemRules.json(options, "itemRules")
        for (ref in fragments) {
            val fragment = ref.get() ?: continue
            if (XposedHelpers.callMethod(fragment, "isAdded") != true) continue
            val root = XposedHelpers.callMethod(fragment, "getPreferenceScreen") ?: continue
            val name = fragment.javaClass.name
            if (!name.matches(Regex("[A-Za-z0-9_.$]{1,170}"))) continue
            val keys = LinkedHashSet<String>()
            val pageRules = settings.optJSONObject(name)
            val orderRules = pageRules?.optJSONArray("order")
            val order = if (orderRules == null) emptyList() else (0 until orderRules.length()).map { orderRules.optString(it) }
            fun walk(group: Any, depth: Int) {
                if (depth > 8 || keys.size >= 180) return
                val count = XposedHelpers.callMethod(group, "getPreferenceCount") as Int
                val children = (0 until minOf(count, 180)).mapNotNull { XposedHelpers.callMethod(group, "getPreference", it) }
                val reordered = if (order.isEmpty()) emptyMap() else children.mapNotNull {
                    val key = XposedHelpers.callMethod(it, "getKey") as? String ?: return@mapNotNull null
                    val place = order.indexOf(key)
                    if (place < 0) null else key to (-20000 + place * 10)
                }.toMap()
                for (pref in children) {
                    val isGroup = generateSequence(pref.javaClass as Class<*>?) { it.superclass }
                        .any { it.name == "androidx.preference.PreferenceGroup" }
                    restore(pref)
                    val key = XposedHelpers.callMethod(pref, "getKey") as? String
                    if (!isGroup && key != null && key.matches(Regex("[A-Za-z0-9_./:-]{1,100}"))) {
                        keys.add(key)
                        val rule = pageRules?.optJSONObject(key)
                        val title = rule?.optString("title").orEmpty().take(80).ifBlank { null }
                        val hide = rule?.optBoolean("hide") == true
                        val position = reordered[key]
                        if (options.flag("master") && (title != null || hide || position != null)) {
                            val old = Original(XposedHelpers.callMethod(pref, "getTitle") as? CharSequence,
                                XposedHelpers.callMethod(pref, "isVisible") as Boolean,
                                XposedHelpers.callMethod(pref, "getOrder") as Int, title, hide, position)
                            if (title != null) XposedHelpers.callMethod(pref, "setTitle", title)
                            if (hide && old.visible) XposedHelpers.callMethod(pref, "setVisible", false)
                            if (position != null) XposedHelpers.callMethod(pref, "setOrder", position)
                            modified[pref] = old
                        }
                    }
                    if (isGroup) walk(pref, depth + 1)
                }
            }
            walk(root, 0)
            val payload = JSONArray(keys).toString()
            val previous = catalog.getOrPut(page) { HashMap() }.put(name, payload)
            if (payload != previous && keys.isNotEmpty()) changed[name] = payload
        }
        return changed
    }

    private fun restore(pref: Any) {
        val old = modified.remove(pref) ?: return
        if (old.setTitle != null && XposedHelpers.callMethod(pref, "getTitle")?.toString() == old.setTitle) {
            XposedHelpers.callMethod(pref, "setTitle", old.title)
        }
        if (old.hidden && old.visible) XposedHelpers.callMethod(pref, "setVisible", true)
        if (old.setOrder != null && XposedHelpers.callMethod(pref, "getOrder") == old.setOrder) {
            XposedHelpers.callMethod(pref, "setOrder", old.order)
        }
    }
}
