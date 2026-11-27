package io.github.ndungujan23.vplug.ui

import com.intellij.ui.SimpleListCellRenderer
import javax.swing.JList

/**
 * A text-only combo/list renderer. Subclasses SimpleListCellRenderer directly because both of its
 * `create(...)` factory overloads are scheduled for removal in 2026.x.
 */
fun <T> textRenderer(text: (T) -> String): SimpleListCellRenderer<T> = object : SimpleListCellRenderer<T>() {
    override fun customize(list: JList<out T>, value: T?, index: Int, selected: Boolean, hasFocus: Boolean) {
        this.text = value?.let(text).orEmpty()
    }
}
