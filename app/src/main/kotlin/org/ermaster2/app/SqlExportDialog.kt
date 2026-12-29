package org.ermaster2.app

import androidx.compose.foundation.HorizontalScrollbar
import androidx.compose.foundation.VerticalScrollbar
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
import androidx.compose.foundation.rememberScrollbarAdapter
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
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
import org.ermaster2.dialect.ModelCheck
import org.ermaster2.dialects.Dialects
import org.ermaster2.model.Database
import org.ermaster2.model.DdlOptions
import org.ermaster2.model.Diagram
import org.ermaster2.model.Texts
import org.ermaster2.model.Txt
import java.awt.Toolkit
import java.awt.datatransfer.StringSelection

/** "Export SQL" window with options and live preview. */
@Composable
fun SqlExportDialog(
    editor: EditorState,
    onSaveModel: () -> Unit,
    onSave: (sql: String, owner: java.awt.Window) -> Unit,
    onClose: () -> Unit,
) {
    val database = Dialects.of(editor.diagram.database).config.name
    AppDialog(Txt.sqlExportDialog.exportSql(database = database), 1100.dp, 760.dp, onClose) {
        SqlExportPanel(editor, onSaveModel, { sql -> onSave(sql, window) }, onClose)
    }
}

/**
 * The export window's content for the open model: a changed option is a change of the model, but only other unsaved
 * changes hold up the export.
 */
@Composable
internal fun SqlExportPanel(editor: EditorState, onSaveModel: () -> Unit, onSave: (String) -> Unit, onClose: () -> Unit) = SqlExportPanel(
    editor.diagram,
    onOptionsChange = { options -> editor.edit { it.copy(exportOptions = options) } },
    onSave, onClose, editor.issues,
    onShowIssue = { editor.showIssue(it); onClose() },
    unsaved = editor.unsavedContent, onSaveModel,
)

@Composable
internal fun SqlExportPanel(
    diagram: Diagram,
    /** The options are part of the model: the caller changes [Diagram.exportOptions]. */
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
    val options = diagram.exportOptions
    // the language is a key: the SQL headings are translated
    val sql = remember(diagram, Texts.language) { dialect.generate(diagram) }
    val offered = dialect.config.export.options
    var copied by remember(sql) { mutableStateOf(false) }

    DialogBody("sql-export", scroll = false, footer = {
        DialogFooter(onClose, Txt.common.close, start = {
            if (unsaved) {
                OutlinedButton(onClick = onSaveModel) { Text(Txt.sqlExportDialog.saveModel) }
                HintText(isError = false, Txt.sqlExportDialog.modelHasUnsavedChangesSave)
            }
        }) {
            OutlinedButton(onClick = {
                Toolkit.getDefaultToolkit().systemClipboard.setContents(StringSelection(sql), null)
                copied = true
            }, enabled = !blocked) { Text(if (copied) Txt.sqlExportDialog.copied else Txt.sqlExportDialog.copyClipboard) }
            Button(onClick = { onSave(sql) }, enabled = !blocked) { Text(Txt.sqlExportDialog.save) }
        }
    }) {
        Row(Modifier.fillMaxSize()) {
            Column(Modifier.width(300.dp).fillMaxHeight()) {
                Text(Txt.sqlExportDialog.options, style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(8.dp))
                // only the options the database offers, with its SQL hints (configuration file, "export")
                val hints = dialect.config.export.hints

                @Composable
                fun offer(key: String, label: String, checked: Boolean, change: (Boolean) -> DdlOptions) {
                    if (key in offered) Option(label, hints[key].orEmpty(), checked) { onOptionsChange(change(it)) }
                }
                offer("dropTables", Txt.sqlExportDialog.dropTablesFirst, options.dropTables) { options.copy(dropTables = it) }
                // only when the model uses an extension; the hint names it
                val extensions = remember(diagram) { dialect.config.extensionsUsed(diagram) }
                if ("extensions" in offered && extensions.isNotEmpty()) {
                    Option(
                        Txt.sqlExportDialog.createExtensions(list = extensions.joinToString { it.displayName }),
                        hints["extensions"].orEmpty() + " " + extensions.joinToString { it.name }, options.extensions,
                    ) { onOptionsChange(options.copy(extensions = it)) }
                }
                offer("createSchemas", Txt.sqlExportDialog.createSchemas, options.createSchemas) { options.copy(createSchemas = it) }
                offer("foreignKeys", Txt.common.foreignKeys, options.foreignKeys) { options.copy(foreignKeys = it) }
                offer("indexes", Txt.common.indexes, options.indexes) { options.copy(indexes = it) }
                offer("comments", Txt.common.comments, options.comments) { options.copy(comments = it) }
                // only when the model has some
                if (diagram.sqlBlocks.isNotEmpty()) offer("ownSql", Txt.common.ownSql, options.ownSql) { options.copy(ownSql = it) }
                offer("serialAsIdentity", Txt.sqlExportDialog.serialIdentity, options.serialAsIdentity) { options.copy(serialAsIdentity = it) }
                Spacer(Modifier.height(12.dp))
                Text(
                    Txt.sqlExportDialog.tablesViewsLines(tables = diagram.tables.count { !it.isView }, views = diagram.tables.count { it.isView }, linesCount = sql.lines().size),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                ScrollColumn(Modifier.weight(1f).padding(top = 8.dp).testTag("sql-issues")) {
                    val errors = issues.filter { it.isError }
                    val warnings = issues.filter { !it.isError }
                    if (errors.isNotEmpty()) {
                        Text(
                            Txt.sqlExportDialog.errorSqlWillFailLike(errorsCount = errors.size),
                            style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.error,
                        )
                        errors.forEach { IssueLine(it, MaterialTheme.colorScheme.error) { onShowIssue(it) } }
                    }
                    if (warnings.isNotEmpty()) {
                        Text(
                            Txt.sqlExportDialog.warning(warningsCount = warnings.size),
                            style = MaterialTheme.typography.labelMedium, color = extraColors.warning, modifier = Modifier.padding(top = 6.dp),
                        )
                        warnings.forEach { IssueLine(it, extraColors.warning) { onShowIssue(it) } }
                    }
                }
            }
            Spacer(Modifier.width(16.dp))
            SqlPreview(sql, diagram.database, Modifier.weight(1f).fillMaxHeight(), "sql-preview")
        }
    }
}

/** [sql] in color, to read and select; it scrolls in both directions. */
@Composable
internal fun SqlPreview(sql: String, database: Database, modifier: Modifier, tag: String) {
    // expand tabs only for display; saving and copying keep them
    val colors = extraColors
    val highlighted = remember(sql, colors) { SqlHighlighter.highlight(sql.replace("\t", "    "), database, colors) }
    val vertical = rememberScrollState()
    val horizontal = rememberScrollState()
    Box(modifier.background(MaterialTheme.colorScheme.surfaceContainerLowest).border(1.dp, MaterialTheme.colorScheme.outlineVariant)) {
        Box(Modifier.fillMaxSize().verticalScroll(vertical).horizontalScroll(horizontal).padding(12.dp).testTag(tag)) {
            SelectionContainer {
                Text(highlighted, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall, softWrap = false)
            }
        }
        if (vertical.maxValue in 1 until Int.MAX_VALUE) VerticalScrollbar(rememberScrollbarAdapter(vertical), Modifier.align(Alignment.CenterEnd).fillMaxHeight().padding(bottom = 12.dp))
        if (horizontal.maxValue in 1 until Int.MAX_VALUE) HorizontalScrollbar(rememberScrollbarAdapter(horizontal), Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(end = 12.dp))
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
