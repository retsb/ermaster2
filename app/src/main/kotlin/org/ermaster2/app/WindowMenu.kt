package org.ermaster2.app

import androidx.compose.runtime.Composable
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyShortcut
import androidx.compose.ui.window.MenuScope

/** Entries of the menu bar of the window, which the system draws. */
class WindowMenu(private val menu: MenuScope) : MenuEntries {

    @Composable
    override fun Item(label: String, keys: String?, shortcut: Key?, enabled: Boolean, onClick: () -> Unit) =
        // the menu shows only the shortcuts it acts on itself
        menu.Item(if (keys != null && shortcut == null) labelWithKeys(label, keys) else label, enabled = enabled, shortcut = shortcut?.let { KeyShortcut(it, ctrl = true) }, onClick = onClick)

    @Composable
    override fun Choice(label: String, chosen: Boolean, single: Boolean, onClick: () -> Unit) =
        if (single) menu.RadioButtonItem(label, selected = chosen, onClick = onClick)
        else menu.CheckboxItem(label, checked = chosen, onCheckedChange = { onClick() })

    @Composable
    override fun Submenu(label: String, enabled: Boolean, content: @Composable MenuEntries.() -> Unit) =
        menu.Menu(label, enabled = enabled) { WindowMenu(this).content() }

    @Composable
    override fun Separator() = menu.Separator()
}
