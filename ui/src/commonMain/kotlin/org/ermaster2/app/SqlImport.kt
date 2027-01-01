package org.ermaster2.app

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import org.ermaster2.dbimport.DbImportResult
import org.ermaster2.dbimport.DdlImporter
import org.ermaster2.dialect.DialectConfig
import org.ermaster2.dialect.ViewColumns
import org.ermaster2.format.NativeFormat
import org.ermaster2.model.Database
import org.ermaster2.model.Txt
import org.ermaster2.render.AutoArrange

/** Editor for a model read from a database: tables arranged, whole diagram in view, counted in the status bar. */
fun importedEditor(result: DbImportResult, name: String, source: String, file: FilePath? = null, fromSqlFile: Boolean = false): EditorState {
    val diagram = AutoArrange.arrange(ViewColumns.refresh(result.diagram), sharedRenderer.style)
    val tables = diagram.tables.count { !it.isView }
    return EditorState(diagram, importedFrom = file, importedName = name.takeIf { file == null }, importWarnings = result.warnings).apply {
        view(ViewCommand.FIT_ALL)
        say {
            val relationships = diagram.relationships.size
            if (fromSqlFile) Txt.appMain.importedFromSqlFile(source = source, tables = tables, relationships = relationships, extension = NativeFormat.EXTENSION)
            else Txt.appMain.importedFromDatabase(source = source, tables = tables, relationships = relationships, extension = NativeFormat.EXTENSION)
        }
    }
}

/** Import of pasted SQL. The database is recognized while the text is there, until the user chooses one; without a hint it is [fallback]. */
@Composable
fun SqlPasteDialog(fallback: Database, onImport: (String, Database) -> Unit, initial: String, database: Database?, onLink: (String) -> Unit, onClose: () -> Unit) {
    AppDialog(Txt.sqlImport.pasteTitle, 860.dp, 620.dp, onClose) { SqlPastePanel(fallback, onImport, initial, database, onLink, onClose) }
}

@Composable
fun SqlPastePanel(fallback: Database, onImport: (String, Database) -> Unit, initial: String = "", database: Database? = null, onLink: (String) -> Unit = {}, onCancel: () -> Unit) {
    var typed by remember { mutableStateOf(initial.takeIf { it.length <= LONG_TEXT }.orEmpty()) }
    // too long for a text field, which takes 10 seconds for 100 KB in a browser: only its beginning is shown
    var block by remember { mutableStateOf(initial.takeIf { it.length > LONG_TEXT }) }
    val text = block ?: typed
    var guess by remember { mutableStateOf<Database?>(null) }
    var guessedText by remember { mutableStateOf("") }
    var chosen by remember { mutableStateOf(database) }
    var reading by remember { mutableStateOf(false) }
    val focus = LocalFocusManager.current
    val field = remember { FocusRequester() }
    LaunchedEffect(block == null) { if (block == null) field.requestFocus() }
    DisposableEffect(Unit) {
        PasteTarget.add = { more ->
            val before = block ?: typed
            block = if (before.isBlank()) more else before + "\n" + more
            typed = ""
        }
        onDispose { PasteTarget.close() }
    }
    LaunchedEffect(typed, block) { PasteTarget.shown = block?.take(SHOWN_TEXT) ?: typed; PasteTarget.long = block != null || typed.length > LONG_TEXT }
    LaunchedEffect(text) {
        delay(GUESS_DELAY)
        guess = guessDatabase(text)
        guessedText = text
    }
    AfterFrame(reading) {
        // typed just now: the guess may not have followed yet
        onImport(text, chosen ?: (if (guessedText == text) guess else guessDatabase(text)) ?: fallback)
        reading = false
    }
    DialogBody("sql-paste", scroll = false, footer = {
        DialogFooter(onCancel, start = { if (reading) Text(Txt.sqlImport.reading, style = MaterialTheme.typography.bodyMedium) }) {
            Button(onClick = { reading = true }, enabled = text.isNotBlank() && !reading) { Text(Txt.common.import) }
        }
    }) {
        Text(Txt.sqlImport.pasteHint, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(
            Txt.sqlImport.queries,
            Modifier.clickable(role = Role.Button) { onLink(ProjectLinks.queries) }.testTag("sql-queries"),
            style = MaterialTheme.typography.bodySmall.copy(textDecoration = TextDecoration.Underline), color = MaterialTheme.colorScheme.primary,
        )
        Spacer(Modifier.height(10.dp))
        block?.let { LongText(it, Modifier.fillMaxWidth().weight(1f)) { block = null } } ?: OutlinedTextField(
            typed, { typed = it },
            // Tab leads to the buttons, as in the other fields
            Modifier.fillMaxWidth().weight(1f).focusRequester(field).testTag("sql-text").onPreviewKeyEvent { e ->
                (e.key == Key.Tab).also { if (it && e.type == KeyEventType.KeyDown) focus.moveFocus(if (e.isShiftPressed) FocusDirection.Previous else FocusDirection.Next) }
            },
            placeholder = { Text("CREATE TABLE …") },
            textStyle = MaterialTheme.typography.bodySmall.merge(TextStyle(fontFamily = FontFamily.Monospace)),
        )
        Spacer(Modifier.height(10.dp))
        Text(
            when {
                chosen != null || guessedText.isBlank() -> Txt.sqlImport.database
                guess != null -> Txt.sqlImport.databaseRecognized
                else -> Txt.sqlImport.databaseUnknown
            },
            Modifier.testTag("sql-paste-guess"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Database.entries.forEach { db ->
                val selected = db == (chosen ?: guess ?: fallback)
                Row(
                    Modifier.selectable(selected, role = Role.RadioButton) { chosen = db }.padding(end = 4.dp).testTag("database-${db.id}"),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RadioButton(selected, onClick = null, Modifier.padding(6.dp))
                    Text(DialectConfig.of(db).name, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
    }
}

/** The beginning of a [text] too long for a text field, and how long it is. */
@Composable
private fun LongText(text: String, modifier: Modifier, onClear: () -> Unit) {
    val lines = remember(text) { text.count { it == '\n' } + 1 }
    Column(modifier) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(Txt.sqlImport.longText(lines = lines), Modifier.weight(1f).testTag("sql-long"), style = MaterialTheme.typography.bodyMedium)
            OutlinedButton(onClear) { Text(Txt.sqlImport.clear) }
        }
        ScrollColumn(Modifier.weight(1f).fillMaxWidth()) {
            Text(remember(text) { text.take(SHOWN_TEXT) + "\n…" }, style = MaterialTheme.typography.bodySmall.merge(TextStyle(fontFamily = FontFamily.Monospace)))
        }
    }
}

/** The dialog for pasted SQL, while it is open, for what the web editor knows and the dialog does not: pasted text before a text field gets it, dropped files. */
object PasteTarget {
    /** Adds a text to what is there; `null` = the dialog is not open. */
    var add: ((String) -> Unit)? = null

    /** The text on the screen, for the choice of fonts. */
    var shown by mutableStateOf("")
    internal var long = false

    /** Takes [text] if it is too much for the text field; `false` = the field gets it. */
    fun take(text: String): Boolean {
        val add = add ?: return false
        if (!long && text.length <= LONG_TEXT) return false
        add(text)
        return true
    }

    fun close() {
        add = null
        shown = ""
        long = false
    }
}

/** [DdlImporter.guessDatabase]; a guess that fails must not stop the import. */
fun guessDatabase(sql: String): Database? = runCatching { DdlImporter.guessDatabase(sql) }.getOrNull()

/** Runs [action] once what [active] changed is on the screen: a browser shows nothing new while it computes. */
@Composable
fun AfterFrame(active: Boolean, action: () -> Unit) {
    LaunchedEffect(active) {
        if (!active) return@LaunchedEffect
        repeat(2) { withFrameNanos { } }
        action()
    }
}

private const val GUESS_DELAY = 200L
private const val LONG_TEXT = 10_000
private const val SHOWN_TEXT = 3_000
