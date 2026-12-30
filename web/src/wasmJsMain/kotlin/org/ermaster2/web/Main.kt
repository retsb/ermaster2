package org.ermaster2.web

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.ComposeViewport
import androidx.compose.ui.window.ComposeViewportConfiguration
import org.ermaster2.app.AppDialog
import org.ermaster2.app.AppTheme
import org.ermaster2.app.DialogBody
import org.ermaster2.app.EditorState
import org.ermaster2.app.MainLayout
import org.ermaster2.app.ThemeSetting
import org.ermaster2.app.ViewCommand
import org.ermaster2.app.connectClipboard
import org.ermaster2.app.connectShortcuts
import org.ermaster2.app.focusPage
import org.ermaster2.app.sharedRenderer
import org.ermaster2.dialects.Dialects
import org.ermaster2.model.Language
import org.ermaster2.model.Texts
import org.ermaster2.model.Txt
import org.ermaster2.render.ImageExport

@OptIn(ExperimentalComposeUiApi::class)
fun main() {
    Texts.language = Language.of(browserLanguage())
    // ?edit begins with an empty model in the editor
    val page = PageState(editing = queryParameter("edit") != null)
    val appearance = PageAppearance()
    onFileDropped { name, text -> page.open(name, text) }
    // ?file=<address> opens a file right away, e.g. one published next to the viewer
    queryParameter("file")?.let { url ->
        fetchText(
            url,
            onText = { page.open(url.substringBefore('?').substringBefore('#').substringAfterLast('/'), it) },
            onError = { page.editor.say { Txt.webMain.cannotLoad(url = url, message = it) } },
        )
    }
    ComposeViewport("viewer", ownFontsOnly) { Page(page, appearance) }
}

/** Compose would load fonts for characters the bundled ones lack from Google's servers; the page asks no other server on its own. */
@OptIn(ExperimentalComposeUiApi::class)
private val ownFontsOnly: ComposeViewportConfiguration.() -> Unit = { fontFallbackUrl = null }

/** Viewer and editor in one: the same user interface as the app's, read only until "Edit". */
@Composable
fun Page(page: PageState, appearance: PageAppearance) {
    if (!baseFontsLoaded()) return
    DisposableEffect(Unit) {
        hideLoadingText()
        val clipboard = connectClipboard { page.editor }
        val shortcuts = connectShortcuts { page.editor }
        focusPage("viewer")
        onDispose { clipboard(); shortcuts() }
    }
    val editor = page.editor
    var showNotes by remember { mutableStateOf(false) }
    JapaneseFontOnDemand(editor)
    AppTheme {
        Surface(Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize()) {
                Toolbar(page, appearance)
                HorizontalDivider()
                Box(Modifier.weight(1f)) {
                    // while reading, the overview lists the notes
                    MainLayout(editor) { if (editor.readOnly) editor.showOverview() else showNotes = true }
                }
            }
        }
        if (showNotes) NotesDialog(editor) { showNotes = false }
    }
}

/** What the import left out or reinterpreted, or what was repaired in the file. */
@Composable
private fun NotesDialog(editor: EditorState, onClose: () -> Unit) {
    AppDialog(if (editor.imported) Txt.appMain.notesImporting(editorName = editor.name) else Txt.appMain.notesTitle(editorName = editor.name), 720.dp, 480.dp, onClose) {
        DialogBody("notes", footer = { Button(onClose) { Text(Txt.common.close) } }) {
            SelectionContainer { Text(editor.importWarnings.joinToString("\n") { "• $it" }, style = MaterialTheme.typography.bodyMedium) }
        }
    }
}

@Composable
private fun Toolbar(page: PageState, appearance: PageAppearance) {
    val editor = page.editor
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Button(onClick = { chooseFile { name, text -> page.open(name, text) } }) { Text(Txt.webMain.open) }
        if (editor.readOnly) OutlinedButton(onClick = page::edit, enabled = editor.opened, modifier = Modifier.testTag("edit")) { Text(Txt.appMain.edit) }
        Spacer(Modifier.width(8.dp))
        Text(
            if (editor.opened || !editor.readOnly) editor.name else Txt.webMain.ermaster2Viewer,
            Modifier.weight(1f),
            style = MaterialTheme.typography.titleMedium,
        )
        val content = editor.opened || editor.history.canUndo
        val baseName = editor.name.substringBeforeLast('.').ifBlank { "diagram" }

        @Composable
        fun action(label: String, run: () -> Unit) = TextButton(onClick = { run(); editor.focusCanvas() }, enabled = content) { Text(label) }
        action(Txt.common.showEverything) { editor.view(ViewCommand.FIT_ALL) }
        action(Txt.webMain.actualSize) { editor.view(ViewCommand.ACTUAL_SIZE) }
        // the shared renderer is the light one, also in the dark theme
        action(Txt.webMain.imagePng) { downloadBytes("$baseName.png", ImageExport.png(editor.visibleDiagram, scale = 2f, renderer = sharedRenderer), "image/png") }
        val dialect = Dialects.of(editor.diagram.database)
        action("SQL (${dialect.config.name})") { downloadText("$baseName.sql", dialect.generate(editor.diagram)) }
        AppearanceMenu(appearance, editor::focusCanvas)
    }
}

/** Light, dark or like the browser. */
@Composable
private fun AppearanceMenu(appearance: PageAppearance, onClosed: () -> Unit) {
    var open by remember { mutableStateOf(false) }
    fun close() {
        open = false
        onClosed()
    }
    Box {
        TextButton(onClick = { open = true }, Modifier.testTag("appearance")) { Text(Txt.common.appearance) }
        DropdownMenu(open, onDismissRequest = ::close) {
            val browser = if (appearance.browserDark) Txt.common.darkNow else Txt.common.lightNow
            listOf(
                ThemeSetting.SYSTEM to Txt.webMain.likeBrowser(browser = browser),
                ThemeSetting.LIGHT to Txt.common.lightTheme,
                ThemeSetting.DARK to Txt.common.darkTheme,
            ).forEach { (theme, label) ->
                DropdownMenuItem(
                    text = { Text(label) },
                    leadingIcon = { RadioButton(appearance.setting == theme, onClick = null) },
                    onClick = { appearance.choose(theme); close() },
                    modifier = Modifier.testTag("appearance-${theme.key}"),
                )
            }
        }
    }
}
