package org.ermaster2.app

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.ermaster2.dialect.DialectConfig
import org.ermaster2.model.Texts
import org.ermaster2.model.Txt

/** The web editor: the menu bar and below it the same user interface as in the app. */
@Composable
fun EditorPage(page: PageState, version: String, runtime: String) {
    val settings = page.settings
    val editor = page.editor
    val language = settings.language.resolve(page.host.language)
    Texts.language = language
    Appearance.dark = settings.dark
    editor.snapping = settings.snapping
    editor.propertiesInDialogs = settings.propertiesInDialogs
    // how to open a file is no longer of interest once somebody draws; the hints of the tools take its place
    val drawing = editor.tool != Tool.SELECT || editor.history.canUndo
    LaunchedEffect(drawing) { if (drawing && editor.message == Txt.webMain.openFileDropHere) editor.message = null }
    AfterFrame(page.linkedSql != null, page::importLinkedSql)
    AppTheme {
        // all texts are read during composition: a language change makes the page anew, as in the app
        key(language) {
            Surface(Modifier.fillMaxSize()) {
                Column(Modifier.fillMaxSize()) {
                    PageMenuRow(page)
                    HorizontalDivider()
                    Box(Modifier.weight(1f)) {
                        MainLayout(editor, remember { settings.panelWidths }, { settings.panelWidths = it }, page::showMigration, page::endComparison) { page.dialog = PageDialog.NOTES }
                    }
                }
            }
            PageDialogs(page, version, runtime)
        }
    }
}

@Composable
fun PageMenuRow(page: PageState) {
    val editor = page.editor
    Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        PageMenuBar(page.menus, editor) {
            if (page.host.ownsFiles) Menu("file", Txt.common.file) {
                Entry(Txt.appMain.new) { page.newModel() } // Ctrl+N belongs to the browser
                Entry(Txt.appMain.open, "Strg+O") { page.open() }
                Entry(Txt.editorPage.pasteSql) { page.pasteSql() }
                Separator()
                Entry(Txt.appMain.save, "Strg+S") { page.save() }
                Entry(Txt.common.saveAs, "Strg+$SHIFT+S") { page.save(choose = true) }
                VersionEntries(editor, onConvert = { page.dialog = PageDialog.CONVERT }, page::compareOlder, page::trackChanges) {
                    Submenu(Txt.common.export, page.canExport) { ExportEntries(page) }
                }
            }
            Menu("edit", Txt.appMain.edit) { EditEntries(editor) { page.dialog = PageDialog.INSERT_TABLES } }
            Menu("view", Txt.appMain.view) { ViewEntries(editor) }
            // without a menu "File" the export has one of its own
            if (!page.host.ownsFiles) Menu("export", Txt.common.export, enabled = page.canExport) { ExportEntries(page) }
            Menu("settings", Txt.appMain.settings) {
                val browser = if (page.settings.systemDark) Txt.common.darkNow else Txt.common.lightNow
                SettingsEntries(
                    page.settings,
                    languageOfSystem = Txt.editorPage.browserLanguage(language = LanguageSetting.SYSTEM.resolve(page.host.language).nativeName),
                    likeSystem = Txt.editorPage.likeBrowser(browser = browser),
                )
            }
            Menu("help", Txt.appMain.help) {
                Entry(Txt.editorPage.manual) { page.host.show(ProjectLinks.manual) }
                Separator()
                Entry(Txt.appMain.about) { page.dialog = PageDialog.ABOUT }
            }
        }
        Text(
            editor.name + if (editor.losesWork) " *" else "", Modifier.weight(1f).padding(horizontal = 12.dp).testTag("page-name"),
            style = MaterialTheme.typography.titleSmall, textAlign = TextAlign.End, maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun MenuEntries.ExportEntries(page: PageState) {
    Entry(Txt.appMain.imagePng) { page.exportPng() }
    Entry(Txt.appMain.imageSvg) { page.exportSvg() }
    Entry("SQL (${DialectConfig.of(page.editor.diagram.database).name})…", "Strg+$SHIFT+E".takeIf { page.host.ownsFiles }) { page.exportSql() }
}

private const val SHIFT = "Umschalt"

@Composable
private fun PageDialogs(page: PageState, version: String, runtime: String) {
    val editor = page.editor
    fun close() {
        page.dialog = null
        editor.focusCanvas()
    }
    when (page.dialog) {
        PageDialog.NEW_MODEL -> NewModelDialog(page.settings.database, page::create, ::close)
        PageDialog.PASTE_SQL -> SqlPasteDialog(page.settings.database, { sql, database -> page.importSql(sql, database) }, page.pastedSql, page.linkedDatabase, page.host::show, ::close)
        PageDialog.SQL_FILE -> page.sqlFile?.let { document ->
            val guess = remember(document) { page.linkedDatabase ?: guessDatabase(document.text) }
            SqlImportDialog(document.file.displayName, guess, page.settings.database, { page.importSql(document.text, it, document.file) }) {
                page.closeSqlDialog()
                editor.focusCanvas()
            }
        }
        PageDialog.INSERT_TABLES -> InsertTablesDialog(editor, ::close)
        PageDialog.SQL_EXPORT -> SqlExportDialog(editor, onSaveModel = { page.save() }, onSave = { sql, _ -> page.saveSql(sql) }, ::close)
        PageDialog.CONVERT -> ConvertDialog(editor.diagram, page.settings.convertTarget(editor.diagram.database), page.settings::convertChoices, page::saveConverted, ::close)
        PageDialog.MIGRATION -> editor.comparison?.let { older -> MigrationDialog(editor, older, onSave = { sql, _ -> page.saveMigration(older, sql) }, ::close) }
        PageDialog.NOTES -> NotesDialog(editor, ::close)
        PageDialog.ABOUT -> AppDialog(Txt.aboutDialog.title, 640.dp, 420.dp, ::close) { PageAboutPanel(version, runtime, page.host::show, ::close) }
        null -> {}
    }
    editor.dialog?.let { key(it) { PropertiesDialogWindow(editor) } }
    // last, so that it lies on top of a dialog that led to it
    page.question?.let { question ->
        key(question) {
            val height = if (question.name != null) 230 else 170 + 20 * question.text.lines().sumOf { 1 + it.length / 70 }
            AppDialog(question.title, 560.dp, height.coerceAtMost(520).dp, question::cancel) { QuestionPanel(question) }
        }
    }
}

@Composable
fun QuestionPanel(question: PageState.Question) {
    val main = remember { FocusRequester() }
    LaunchedEffect(Unit) { main.requestFocus() }
    val options = question.options
    fun focused(option: Int) = if (question.name == null && question.preselected == option) Modifier.focusRequester(main) else Modifier
    DialogBody("question", footer = {
        DialogFooter(question::cancel, options.last(), closeModifier = focused(options.lastIndex), actions = if (options.size == 1) null else {
            {
                // the main one is the rightmost
                for (i in options.lastIndex - 1 downTo 1) OutlinedButton(onClick = { question.answer(i) }, focused(i)) { Text(options[i]) }
                Button(onClick = { question.answer(0) }, focused(0)) { Text(options.first()) }
            }
        })
    }) {
        if (question.text.isNotEmpty()) SelectionContainer { Text(question.text, style = MaterialTheme.typography.bodyMedium) }
        question.name?.let { name ->
            OutlinedTextField(
                name, { question.name = it }, Modifier.fillMaxWidth().focusRequester(main).testTag("question-name").onPreviewKeyEvent { e ->
                    (e.key == Key.Enter && e.type == KeyEventType.KeyDown).also { if (it) question.answer(0) }
                },
                label = { Text(Txt.editorPage.nameOfFile) }, singleLine = true,
            )
        }
    }
}

/** What the import left out or reinterpreted, or what was repaired in the file. */
@Composable
private fun NotesDialog(editor: EditorState, onClose: () -> Unit) {
    AppDialog(if (editor.imported) Txt.appMain.notesImporting(editorName = editor.name) else Txt.appMain.notesTitle(editorName = editor.name), 720.dp, 480.dp, onClose) {
        DialogBody("notes", footer = { DialogFooter(onClose, Txt.common.close) }) {
            SelectionContainer { Text(editor.importWarnings.joinToString("\n") { "• $it" }, style = MaterialTheme.typography.bodyMedium) }
        }
    }
}
