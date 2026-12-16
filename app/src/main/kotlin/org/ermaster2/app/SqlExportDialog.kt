package org.ermaster2.app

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
    val sql = remember(diagram, options) { dialect.generate(diagram, options) }
    // expand tabs only for display; saving and copying keep them
    val highlighted = remember(sql) { SqlHighlighter.highlight(sql.replace("\t", "    "), dialect.config.keywords) }
    val offered = dialect.config.export.options
    var copied by remember(sql) { mutableStateOf(false) }

    Row(Modifier.fillMaxSize().padding(16.dp)) {
        Column(Modifier.width(300.dp).fillMaxHeight()) {
            Text(tr("Optionen", "Options"), style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(8.dp))
            // only the options the database offers (configuration file, "export")
            if ("dropTables" in offered) Option(tr("Tabellen vorher löschen", "Drop tables first"), "DROP TABLE IF EXISTS … CASCADE", options.dropTables) { onOptionsChange(options.copy(dropTables = it)) }
            if ("createSchemas" in offered) Option(tr("Schemas anlegen", "Create schemas"), "CREATE SCHEMA IF NOT EXISTS", options.createSchemas) { onOptionsChange(options.copy(createSchemas = it)) }
            if ("foreignKeys" in offered) Option(tr("Fremdschlüssel", "Foreign keys"), "ALTER TABLE … FOREIGN KEY", options.foreignKeys) { onOptionsChange(options.copy(foreignKeys = it)) }
            if ("indexes" in offered) Option(tr("Indizes", "Indexes"), "CREATE INDEX", options.indexes) { onOptionsChange(options.copy(indexes = it)) }
            if ("comments" in offered) Option(tr("Kommentare", "Comments"), "COMMENT ON", options.comments) { onOptionsChange(options.copy(comments = it)) }
            if ("serialAsIdentity" in offered) Option(
                tr("serial als IDENTITY", "serial as IDENTITY"), "bigserial → bigint GENERATED BY DEFAULT AS IDENTITY", options.serialAsIdentity,
            ) { onOptionsChange(options.copy(serialAsIdentity = it)) }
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
                        style = MaterialTheme.typography.labelMedium, color = WARNING_COLOR, modifier = Modifier.padding(top = 6.dp),
                    )
                    warnings.forEach { IssueLine(it, WARNING_COLOR) { onShowIssue(it) } }
                }
            }
            if (unsaved) {
                Text(
                    tr("Das Modell hat ungespeicherte Änderungen. Vor dem Exportieren speichern.", "The model has unsaved changes. Save before exporting."),
                    style = MaterialTheme.typography.bodySmall, color = WARNING_COLOR,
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
