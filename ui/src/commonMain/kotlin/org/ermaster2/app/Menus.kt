package org.ermaster2.app

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import org.ermaster2.edit.AlignEdits
import org.ermaster2.model.Language
import org.ermaster2.model.Txt
import org.ermaster2.render.AutoArrange

/** What a menu consists of. The desktop app shows it in the menu bar of its window, the web editor in [PageMenuBar]. */
interface MenuEntries {

    /** [keys] are the shortcut as text; [shortcut] is the key to be pressed with Ctrl if the window's menu bar has to act on it, else the keys are handled elsewhere. */
    @Composable
    fun Item(label: String, keys: String?, shortcut: Key?, enabled: Boolean, onClick: () -> Unit)

    /** Can be on or off, by itself or as one of several choices ([single]). */
    @Composable
    fun Choice(label: String, chosen: Boolean, single: Boolean, onClick: () -> Unit)

    @Composable
    fun Submenu(label: String, enabled: Boolean, content: @Composable MenuEntries.() -> Unit)

    @Composable
    fun Separator()
}

@Composable
fun MenuEntries.Entry(label: String, keys: String? = null, shortcut: Key? = null, enabled: Boolean = true, onClick: () -> Unit) =
    Item(label, keys, shortcut, enabled, onClick)

/** Keys as a text in the current language; written in the code with the German names. */
fun keysText(keys: String): String = keys.replace("Strg", Txt.common.ctrlKey).replace("Entf", Txt.common.deleteKey).replace("Umschalt", Txt.common.shiftKey)

/** The label of a menu entry whose keys have no place of their own. */
fun labelWithKeys(label: String, keys: String): String = Txt.appMain.withKeys(label = label, keys = keysText(keys))

/** The menu "Edit". */
@Composable
fun MenuEntries.EditEntries(editor: EditorState, onInsertTables: () -> Unit) {
    Entry(Txt.common.undo, "Strg+Z", Key.Z, editor.history.canUndo) { editor.undo() }
    Entry(Txt.common.redo, "Strg+Y", Key.Y, editor.history.canRedo) { editor.redo() }
    Separator()
    // no shortcuts of the menu, so that Ctrl+C/V keep copying text in text fields
    val selected = editor.selection.isNotEmpty()
    Entry(Txt.contextMenu.cut, "Strg+X", enabled = selected) { editor.cutSelection() }
    Entry(Txt.contextMenu.copy, "Strg+C", enabled = selected) { editor.copySelection() }
    Entry(Txt.appMain.paste, "Strg+V") { editor.clipboard.refresh { editor.paste() } }
    Entry(Txt.contextMenu.duplicate, "Strg+D", enabled = selected) { editor.duplicateSelection() }
    Separator()
    Entry(Txt.common.delete, "Entf", enabled = selected) { editor.deleteSelection() }
    Entry(Txt.contextMenu.selectAll, "Strg+A") { editor.selectAll() }
    Submenu(Txt.common.align, enabled = editor.alignableCount >= 2) { AlignEntries(editor) }
    Separator()
    if (editor.propertiesInDialogs) Entry(Txt.common.properties) { editor.openDialog(editor.selection) }
    Entry(Txt.appMain.insertTablesSpreadsheet, onClick = onInsertTables)
    Entry(Txt.appMain.arrangeAllAutomatically, enabled = editor.diagram.tables.isNotEmpty()) {
        editor.edit { AutoArrange.arrange(it, sharedRenderer.style) }
        editor.view(ViewCommand.FIT_ALL)
        editor.say { Txt.appMain.tablesArrangedAnewCtrlZ }
    }
    Entry(Txt.appMain.find, "Strg+F", Key.F) { editor.openSearch() }
}

/** What the menu "File" has after saving: other forms of the model ([export] is a submenu) and the comparison with other versions. */
@Composable
fun MenuEntries.VersionEntries(editor: EditorState, onConvert: () -> Unit, onCompare: () -> Unit, onTrack: () -> Unit, export: @Composable () -> Unit) {
    Entry(Txt.appMain.saveAnotherDatabase, enabled = editor.diagram.tables.isNotEmpty(), onClick = onConvert)
    export()
    Separator()
    Entry(Txt.appMain.compareOlder, onClick = onCompare)
    Entry(Txt.appMain.trackChanges, onClick = onTrack)
}

/** Aligning the selected tables and notes, also in the context menu. */
@Composable
fun MenuEntries.AlignEntries(editor: EditorState) {
    @Composable
    fun align(label: String, alignment: AlignEdits.Alignment) = Entry(label) { editor.align(alignment) }
    align(Txt.common.left, AlignEdits.Alignment.LEFT)
    align(Txt.common.center, AlignEdits.Alignment.CENTER)
    align(Txt.common.right, AlignEdits.Alignment.RIGHT)
    Separator()
    align(Txt.common.top, AlignEdits.Alignment.TOP)
    align(Txt.common.middle, AlignEdits.Alignment.MIDDLE)
    align(Txt.common.bottom, AlignEdits.Alignment.BOTTOM)
    Separator()
    Entry(Txt.common.sameWidth) { editor.sameWidth() }
    Entry(Txt.common.distributeHorizontally, enabled = editor.alignableCount >= 3) { editor.distribute(horizontal = true) }
    Entry(Txt.common.distributeVertically, enabled = editor.alignableCount >= 3) { editor.distribute(horizontal = false) }
}

/** The menu "View". */
@Composable
fun MenuEntries.ViewEntries(editor: EditorState) {
    Entry(Txt.common.showEverything, "Strg+0", Key.Zero) { editor.view(ViewCommand.FIT_ALL) }
    Entry(Txt.appMain.actualSize100, "Strg+1", Key.One) { editor.view(ViewCommand.ACTUAL_SIZE) }
    // no shortcuts of the menu, see zoomByKey
    Entry(Txt.appMain.zoomIn, "Strg++") { editor.view(ViewCommand.ZOOM_IN) }
    Entry(Txt.appMain.zoomOut, "Strg+-") { editor.view(ViewCommand.ZOOM_OUT) }
}

/** The settings of the editor; [languageOfSystem] and [likeSystem] name what the system or the browser has. */
@Composable
fun MenuEntries.SettingsEntries(settings: EditorSettings, languageOfSystem: String, likeSystem: String) {
    Choice(Txt.appMain.snapWhileDragging, settings.snapping, single = false) { settings.snapping = !settings.snapping }
    Submenu(Txt.appMain.editPropertiesIn, enabled = true) {
        Choice(Txt.appMain.sidePanel, !settings.propertiesInDialogs, single = true) { settings.propertiesInDialogs = false }
        Choice(Txt.appMain.dialogs, settings.propertiesInDialogs, single = true) { settings.propertiesInDialogs = true }
    }
    Submenu(Txt.appMain.language, enabled = true) {
        LanguageSetting.entries.forEach { setting ->
            // language names in their own language, so that they can be found in any UI language
            Choice(setting.language?.nativeName ?: languageOfSystem, settings.language == setting, single = true) { settings.language = setting }
        }
    }
    Submenu(Txt.common.appearance, enabled = true) {
        Choice(likeSystem, settings.theme == ThemeSetting.SYSTEM, single = true) { settings.theme = ThemeSetting.SYSTEM }
        Choice(Txt.common.lightTheme, settings.theme == ThemeSetting.LIGHT, single = true) { settings.theme = ThemeSetting.LIGHT }
        Choice(Txt.common.darkTheme, settings.theme == ThemeSetting.DARK, single = true) { settings.theme = ThemeSetting.DARK }
    }
}

/** The user's language choice; [SYSTEM] follows the language of the operating system or the browser. */
enum class LanguageSetting(val key: String, val language: Language?) {
    SYSTEM("system", null),
    GERMAN("de", Language.GERMAN),
    ENGLISH("en", Language.ENGLISH),
    JAPANESE("ja", Language.JAPANESE),
    ;

    /** [system] is the language code of the system, such as "de" or "ja-JP". */
    fun resolve(system: String): Language = language ?: Language.of(system)
}

/** The user's settings of the editor, kept by the desktop app and by the browser each in their own way; a change is stored at once. */
interface EditorSettings {
    var snapping: Boolean
    var propertiesInDialogs: Boolean
    var language: LanguageSetting
    var theme: ThemeSetting
}

// ------------------------------------------------------------ Menus drawn by Compose

private const val DISABLED = 0.38f

/** The menu bar of a page: which menu is open. */
class PageMenus {
    var open by mutableStateOf<String?>(null)
    val titles = mutableMapOf<String, Rect>()

    /** With a menu open, the mouse opens the one whose title it moves over; the open menu gets its movements, so the page tells them. */
    fun mouseAt(position: Offset) {
        if (open == null) return
        titles.entries.firstOrNull { position in it.value }?.let { open = it.key }
    }
}

/** A title of the menu bar with its menu; [tag] names it. */
@Composable
fun PageMenuBarScope.Menu(tag: String, title: String, enabled: Boolean = true, content: @Composable MenuEntries.() -> Unit) {
    fun close() {
        menus.open = null
        editor.focusCanvas()
    }

    fun run(action: () -> Unit) {
        menus.open = null
        val searches = editor.searchFocusRequests
        action()
        // the search wants the focus itself
        if (editor.searchFocusRequests == searches) editor.focusCanvas()
    }
    Box(Modifier.onGloballyPositioned { if (enabled) menus.titles[tag] = it.boundsInWindow() else menus.titles -= tag }) {
        Text(
            title, Modifier.clickable(enabled) { menus.open = tag }.padding(horizontal = 10.dp, vertical = 8.dp).testTag("menu-$tag"),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = if (enabled) 1f else DISABLED),
        )
        DropdownMenu(menus.open == tag, onDismissRequest = ::close) { ComposeMenu(::run).content() }
    }
}

class PageMenuBarScope(internal val menus: PageMenus, internal val editor: EditorState)

@Composable
fun PageMenuBar(menus: PageMenus, editor: EditorState, content: @Composable PageMenuBarScope.() -> Unit) = Row { PageMenuBarScope(menus, editor).content() }

/** Entries of a menu drawn by Compose; a click hands its action to [run], which also closes the menu. */
class ComposeMenu(private val run: (action: () -> Unit) -> Unit) : MenuEntries {

    @Composable
    override fun Item(label: String, keys: String?, shortcut: Key?, enabled: Boolean, onClick: () -> Unit) = Line(label, keys?.let(::keysText), enabled) { run(onClick) }

    /** As wide as its text: Material's entry breaks a long one at 280 dp. */
    @Composable
    private fun Line(label: String, end: String?, enabled: Boolean, onClick: () -> Unit) = Row(
        Modifier.fillMaxWidth().clickable(enabled, role = Role.Button, onClick = onClick).height(32.dp).padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        val color = MaterialTheme.colorScheme.onSurface.copy(alpha = if (enabled) 1f else DISABLED)
        Text(label, Modifier.weight(1f), color, style = MaterialTheme.typography.labelLarge, maxLines = 1, softWrap = false)
        if (end != null) Text(end, Modifier.padding(start = 24.dp), color, style = MaterialTheme.typography.bodySmall)
    }

    @Composable
    override fun Choice(label: String, chosen: Boolean, single: Boolean, onClick: () -> Unit) =
        Item((if (chosen) "✓ " else "    ") + label, null, null, true, onClick)

    /** An entry that opens further entries to its right. */
    @Composable
    override fun Submenu(label: String, enabled: Boolean, content: @Composable MenuEntries.() -> Unit) {
        var open by remember { mutableStateOf(false) }
        var size by remember { mutableStateOf(IntSize.Zero) }
        val density = LocalDensity.current
        Box(Modifier.onSizeChanged { size = it }) {
            Line(label, "▸", enabled) { open = !open }
            DropdownMenu(
                expanded = open,
                onDismissRequest = { open = false },
                offset = with(density) { DpOffset(size.width.toDp(), -size.height.toDp()) },
            ) {
                ComposeMenu { action ->
                    open = false
                    run(action)
                }.content()
            }
        }
    }

    @Composable
    override fun Separator() = HorizontalDivider()
}
