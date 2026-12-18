package org.ermaster2.app

import org.ermaster2.model.Texts
import org.ermaster2.model.tr
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogWindow
import androidx.compose.ui.window.rememberDialogState
import org.ermaster2.model.Diagram
import org.ermaster2.dialect.DdlOptions
import org.ermaster2.dialect.ModelCheck
import org.ermaster2.dialects.Dialects
import java.awt.Toolkit
import java.awt.datatransfer.StringSelection

/** "Export SQL" window with options and live preview. */
@Composable
fun SqlExportDialog(
    diagram: Diagram,
    issues: List<ModelCheck.Issue>,
    onShowIssue: (ModelCheck.Issue) -> Unit,
    unsaved: Boolean,
    onSaveModel: () -> Unit,
    options: DdlOptions,
    onOptionsChange: (DdlOptions) -> Unit,
    onSave: (sql: String, owner: java.awt.Window) -> Unit,
    onClose: () -> Unit,
) {
    DialogWindow(onCloseRequest = onClose, title = Dialects.of(diagram.database).config.name.let { tr("SQL exportieren ($it)", "Export SQL ($it)") }, icon = AppIcon.painter, state = rememberDialogState(width = 1100.dp, height = 760.dp)) {
        AppTheme {
            Surface(Modifier.fillMaxSize()) {
                SqlExportPanel(diagram, options, onOptionsChange, { sql -> onSave(sql, window) }, onClose, issues, onShowIssue, unsaved, onSaveModel)
            }
        }
    }
}

@Composable
internal fun SqlExportPanel(
    diagram: Diagram,
    options: DdlOptions,
    onOptionsChange: (DdlOptions) -> Unit,
    onSave: (String) -> Unit,
    onClose: () -> Unit,
    issues: List<ModelCheck.Issue> = emptyList(),
    onShowIssue: (ModelCheck.Issue) -> Unit = {},
    /** The model has changed since it was saved (the window stays open while editing goes on). */
    unsaved: Boolean = false,
    onSaveModel: () -> Unit = {},
) {
    // errors were confirmed when the export was started (or when saving); unsaved changes block: the export must match the saved model
    val blocked = unsaved
    val dialect = Dialects.of(diagram.database)
    // the language is a key: the SQL headings are translated
    val sql = remember(diagram, options, Texts.language) { dialect.generate(diagram, options) }
    // expand tabs only for display; saving and copying keep them
    val colors = extraColors
    val highlighted = remember(sql, colors) { SqlHighlighter.highlight(sql.replace("\t", "    "), dialect.config.keywords, colors) }
    val offered = dialect.config.export.options
    var copied by remember(sql) { mutableStateOf(false) }

    Row(Modifier.fillMaxSize().padding(16.dp)) {
        Column(Modifier.width(300.dp).fillMaxHeight()) {
            Text(tr("Optionen", "Options"), style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(8.dp))
            // only the options the database offers, with its SQL hints (configuration file, "export")
            val hints = dialect.config.export.hints
            @Composable
            fun offer(key: String, label: String, checked: Boolean, change: (Boolean) -> DdlOptions) {
                if (key in offered) Option(label, hints[key].orEmpty(), checked) { onOptionsChange(change(it)) }
            }
            offer("dropTables", tr("Tabellen vorher löschen", "Drop tables first"), options.dropTables) { options.copy(dropTables = it) }
            // only when the model uses an extension; the hint names it
            val extensions = remember(diagram) { dialect.config.extensionsUsed(diagram) }
            if ("extensions" in offered && extensions.isNotEmpty()) {
                Option(
                    tr("Erweiterungen anlegen", "Create extensions") + " (" + extensions.joinToString { it.displayName } + ")",
                    hints["extensions"].orEmpty() + " " + extensions.joinToString { it.name }, options.extensions,
                ) { onOptionsChange(options.copy(extensions = it)) }
            }
            offer("createSchemas", tr("Schemas anlegen", "Create schemas"), options.createSchemas) { options.copy(createSchemas = it) }
            offer("foreignKeys", tr("Fremdschlüssel", "Foreign keys"), options.foreignKeys) { options.copy(foreignKeys = it) }
            offer("indexes", tr("Indizes", "Indexes"), options.indexes) { options.copy(indexes = it) }
            offer("comments", tr("Kommentare", "Comments"), options.comments) { options.copy(comments = it) }
            offer("serialAsIdentity", tr("serial als IDENTITY", "serial as IDENTITY"), options.serialAsIdentity) { options.copy(serialAsIdentity = it) }
            Spacer(Modifier.height(12.dp))
            Text(
                tr("${diagram.tables.count { !it.isView }} Tabellen, ${diagram.tables.count { it.isView }} Views, ${sql.lines().size} Zeilen", "${diagram.tables.count { !it.isView }} tables, ${diagram.tables.count { it.isView }} views, ${sql.lines().size} lines"),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Column(Modifier.weight(1f).padding(top = 8.dp).verticalScroll(rememberScrollState()).testTag("sql-issues")) {
                val errors = issues.filter { it.isError }
                val warnings = issues.filter { !it.isError }
                if (errors.isNotEmpty()) {
                    Text(
                        tr("${errors.size} Fehler – das SQL wird so nicht durchlaufen. Klick zeigt die Stelle.", "${errors.size} error(s) – the SQL will fail like this. Click to show the place."),
                        style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.error,
                    )
                    errors.forEach { IssueLine(it, MaterialTheme.colorScheme.error) { onShowIssue(it) } }
                }
                if (warnings.isNotEmpty()) {
                    Text(
                        tr("${warnings.size} Warnung(en)", "${warnings.size} warning(s)"),
                        style = MaterialTheme.typography.labelMedium, color = extraColors.warning, modifier = Modifier.padding(top = 6.dp),
                    )
                    warnings.forEach { IssueLine(it, extraColors.warning) { onShowIssue(it) } }
                }
            }
            if (unsaved) {
                Text(
                    tr("Das Modell hat ungespeicherte Änderungen. Vor dem Exportieren speichern.", "The model has unsaved changes. Save before exporting."),
                    style = MaterialTheme.typography.bodySmall, color = extraColors.warning,
                )
                OutlinedButton(onClick = onSaveModel, Modifier.fillMaxWidth().padding(top = 4.dp)) { Text(tr("Modell speichern", "Save model")) }
            }
            Spacer(Modifier.height(8.dp))
            Button(onClick = { onSave(sql) }, Modifier.fillMaxWidth(), enabled = !blocked) { Text(tr("Speichern…", "Save…")) }
            Spacer(Modifier.height(6.dp))
            OutlinedButton(onClick = {
                Toolkit.getDefaultToolkit().systemClipboard.setContents(StringSelection(sql), null)
                copied = true
            }, Modifier.fillMaxWidth(), enabled = !blocked) { Text(if (copied) tr("Kopiert ✓", "Copied ✓") else tr("In die Zwischenablage kopieren", "Copy to clipboard")) }
            Spacer(Modifier.height(6.dp))
            TextButton(onClick = onClose, Modifier.fillMaxWidth()) { Text(tr("Schließen", "Close")) }
        }
        Spacer(Modifier.width(16.dp))
        Box(
            Modifier.weight(1f).fillMaxHeight()
                .background(MaterialTheme.colorScheme.surfaceContainerLowest)
                .border(1.dp, MaterialTheme.colorScheme.outlineVariant)
                .verticalScroll(rememberScrollState())
                .horizontalScroll(rememberScrollState())
                .padding(12.dp)
                .testTag("sql-preview")
        ) {
            SelectionContainer {
                Text(highlighted, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall, softWrap = false)
            }
        }
    }
}

@Composable
private fun IssueLine(issue: ModelCheck.Issue, color: androidx.compose.ui.graphics.Color, onClick: () -> Unit) {
    Text(
        "• " + issue.message, Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 2.dp),
        style = MaterialTheme.typography.bodySmall, color = color,
    )
}

@Composable
private fun Option(label: String, sql: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    // the whole row toggles, not just the checkbox
    Row(
        verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier.fillMaxWidth().clickable { onChange(!checked) }.padding(vertical = 4.dp),
    ) {
        SmallCheckbox(checked, Modifier.width(24.dp), onChange)
        Column {
            Text(label, style = MaterialTheme.typography.bodyMedium)
            Text(sql, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
