package dev.gui.settingscanvas

object RowPolicy {
    fun empty(title: String, renderedTitle: String, selectable: Boolean, category: Boolean): Boolean = title.isBlank() && renderedTitle.isBlank() && (!selectable || category)
    fun style(title: String, renderedTitle: String, category: Boolean): Boolean = !category && (title.isNotBlank() || renderedTitle.isNotBlank())
}
