package org.ermaster2.web

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.ermaster2.app.Appearance
import org.ermaster2.app.EditorState
import org.ermaster2.app.FilePath
import org.ermaster2.app.ThemeSetting
import org.ermaster2.app.ViewCommand
import org.ermaster2.dialect.ViewColumns
import org.ermaster2.edit.DiagramValidator
import org.ermaster2.erm.ErmImporter
import org.ermaster2.format.NativeFormat
import org.ermaster2.model.Txt

/** A file of the page: the browser tells only its name. */
class PageFile(override val name: String) : FilePath

/** What the page shows: one document, which is only looked at until [edit]. */
class PageState(editing: Boolean = false) {
    var editor by mutableStateOf(EditorState().apply { readOnly = !editing })
        private set

    /** Opens the content of a file in place of the current document; an unreadable one only leaves a message. */
    fun open(name: String, text: String) {
        val opened = try {
            read(PageFile(name), text)
        } catch (e: Exception) {
            editor.say { Txt.viewerState.cannotOpen(name = name, message = e.message) }
            return
        }
        opened.readOnly = editor.readOnly
        opened.view(ViewCommand.FIT_ALL)
        editor = opened
    }

    private fun read(file: PageFile, text: String): EditorState {
        // .erm is XML, .erm2 is JSON; the address of a download need not end with the file name
        if (file.name.endsWith(".erm", ignoreCase = true) || text.trimStart().startsWith("<")) {
            val result = ErmImporter.import(text)
            // while editing, the status bar leads to them
            val notes = if (editor.readOnly) result.warnings.size else 0
            return EditorState(ViewColumns.refresh(result.diagram), importedFrom = file, importWarnings = result.warnings).apply {
                say { if (notes == 0) Txt.viewerState.opened(name = file.name) else Txt.viewerState.openedWithNotes(name = file.name, count = notes) }
            }
        }
        // a file written by hand or by an AI may contain dangling references: repaired and reported, as in the app
        val stored = NativeFormat.read(text)
        val result = DiagramValidator.repair(stored)
        val problems = result.problems.size
        return EditorState(ViewColumns.refresh(result.diagram), path = file, importWarnings = result.problems.map { it.message }, fileDiagram = stored).apply {
            say { if (problems == 0) Txt.viewerState.opened(name = file.name) else Txt.appMain.problemFoundWhileLoadingSee(problemsCount = problems) }
        }
    }

    /** From looking at the document to editing it. */
    fun edit() {
        editor.readOnly = false
        editor.message = null
        editor.focusCanvas()
    }
}

/** Light, dark or like the browser (default); the choice is kept in the browser's local storage. */
class PageAppearance {
    var setting by mutableStateOf(ThemeSetting.entries.firstOrNull { it.key == storedValue("theme") } ?: ThemeSetting.SYSTEM)
        private set
    var browserDark by mutableStateOf(browserPrefersDark())
        private set

    init {
        apply()
        onBrowserThemeChanged { browserDark = it; apply() }
    }

    fun choose(theme: ThemeSetting) {
        setting = theme
        storeValue("theme", theme.key)
        apply()
    }

    private fun apply() {
        Appearance.dark = when (setting) {
            ThemeSetting.SYSTEM -> browserDark
            ThemeSetting.LIGHT -> false
            ThemeSetting.DARK -> true
        }
    }
}
