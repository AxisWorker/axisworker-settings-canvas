package dev.gui.settingscanvas

import android.content.ClipData
import android.content.Context
import android.view.DragEvent
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import com.google.android.material.dialog.MaterialAlertDialogBuilder

internal object OrderDialog {
    fun show(c: Context, title: String, initial: List<String>, defaults: List<String>, save: (List<String>) -> Unit) {
        val order = initial.toMutableList()
        val list = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
        val scroller = ScrollView(c).apply { addView(list) }
        val body = LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(c.dp(12), 0, c.dp(12), 0)
            addView(scroller, LinearLayout.LayoutParams(-1, c.dp(350)))
        }
        fun render() {
            list.removeAllViews()
            order.forEachIndexed { index, value ->
                val row = LinearLayout(c)
                val label = Button(c).apply {
                    text = ItemRules.friendly(value)
                    isAllCaps = false
                    contentDescription = "${text}, hold to drag"
                    setOnLongClickListener {
                        it.startDragAndDrop(ClipData.newPlainText(null, ""), View.DragShadowBuilder(it), value, 0)
                    }
                }
                row.addView(label, LinearLayout.LayoutParams(0, -2, 1f))
                fun move(delta: Int) {
                    if (index + delta !in order.indices) return
                    order.add(index + delta, order.removeAt(index))
                    render()
                }
                row.addView(Button(c).apply { text = "↑"; contentDescription = "Move up"; setOnClickListener { move(-1) } },
                    LinearLayout.LayoutParams(c.dp(46), -2))
                row.addView(Button(c).apply { text = "↓"; contentDescription = "Move down"; setOnClickListener { move(1) } },
                    LinearLayout.LayoutParams(c.dp(46), -2))
                row.setOnDragListener { _, event ->
                    val dragged = event.localState as? String ?: return@setOnDragListener false
                    if (dragged !in order) return@setOnDragListener false
                    if (event.action == DragEvent.ACTION_DROP && dragged != value) {
                        order.remove(dragged)
                        order.add(index.coerceAtMost(order.size), dragged)
                        list.post { render() }
                    }
                    true
                }
                list.addView(row)
            }
        }
        render()
        val dialog = MaterialAlertDialogBuilder(c).setTitle(title).setView(body).setNegativeButton("Cancel", null)
            .setNeutralButton("Reset", null).setPositiveButton("Save") { _, _ -> save(order.toList()) }.create()
        dialog.setOnShowListener {
            dialog.getButton(android.content.DialogInterface.BUTTON_NEUTRAL).setOnClickListener {
                order.clear()
                order.addAll(defaults)
                render()
            }
        }
        dialog.show()
    }
}
