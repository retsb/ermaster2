package org.ermaster2.app

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogWindow
import androidx.compose.ui.window.rememberDialogState
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TransformedText
import org.ermaster2.model.Texts
import org.ermaster2.edit.TsvTables
import org.ermaster2.model.Diagram
import org.ermaster2.model.Txt
import java.awt.Toolkit
import java.awt.datatransfer.DataFlavor

/** "Tables from a spreadsheet": rows copied from Excel or LibreOffice become tables and columns of the model. */
@Composable
fun TsvDialog(diagram: Diagram, defaultTable: String, onApply: (TsvTables.Plan) -> Unit, onClose: () -> Unit) {
    // copied cells are probably what is to be pasted: offer them right away
    val clipboard = remember {
        runCatching { Toolkit.getDefaultToolkit().systemClipboard.getData(DataFlavor.stringFlavor) as String }.getOrNull()
            ?.takeIf { '\t' in it }.orEmpty()
    }
    DialogWindow(
        onCloseRequest = onClose, title = Txt.tsvDialog.tablesSpreadsheet, icon = AppIcon.painter,
        state = rememberDialogState(width = 860.dp, height = 720.dp),
    ) {
        AppTheme {
            Surface(Modifier.fillMaxSize()) { TsvPanel(diagram, clipboard, defaultTable, onApply, onClose) }
        }
    }
}

@Composable
internal fun TsvPanel(diagram: Diagram, initialText: String, initialTable: String, onApply: (TsvTables.Plan) -> Unit, onCancel: () -> Unit) {
    var text by remember { mutableStateOf(initialText) }
    var defaultTable by remember { mutableStateOf(initialTable) }
    val plan = remember(text, defaultTable, diagram, Texts.language) { TsvTables.plan(text, diagram, defaultTable) }

    Column(Modifier.padding(20.dp).fillMaxSize().testTag("tsv")) {
        Text(Txt.tsvDialog.insertTablesColumnsSpreadsheet, style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(4.dp))
        Text(
            Txt.tsvDialog.copyCellsExcelLibreofficePaste(value = TsvTables.DEFAULT_ORDER.joinToString(", ") { it.label }),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(10.dp))
        OutlinedTextField(
            text, { text = it }, Modifier.fillMaxWidth().height(200.dp).testTag("tsv-text"),
            label = { Text(Txt.tsvDialog.pastedCells) },
            textStyle = MaterialTheme.typography.bodySmall.merge(TextStyle(fontFamily = FontFamily.Monospace)),
            // tabs would look like spaces: show the cell borders (one character for one, the text stays as it is)
            visualTransformation = { s -> TransformedText(AnnotatedString(s.text.replace('\t', '→')), OffsetMapping.Identity) },
        )
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            defaultTable, { defaultTable = it }, Modifier.fillMaxWidth().testTag("tsv-default-table"), singleLine = true,
            label = { Text(Txt.tsvDialog.tableRowsWithoutTableName) },
        )
        Spacer(Modifier.height(10.dp))
        HorizontalDivider()
        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(vertical = 8.dp).testTag("tsv-preview")) {
            if (plan.fields.isNotEmpty()) {
                val fields = plan.fields.joinToString(" | ") { it?.label ?: "–" }
                Text(
                    if (plan.header) Txt.tsvDialog.headerRowRecognized(fields = fields)
                    else Txt.tsvDialog.withoutHeaderRow(fields = fields),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(6.dp))
            }
            for (t in plan.tables) {
                val name = t.schema?.let { "$it.${t.name}" } ?: t.name
                val columns = t.columns.joinToString(", ") { c -> c.name + (if (c.type.isNotEmpty()) " ${c.type}" else "") + (if (c.primaryKey) " (PK)" else "") }
                Text(
                    when {
                        t.existingId == null -> Txt.tsvDialog.newTable(name = name, columns = columns)
                        t.columns.isEmpty() -> Txt.tsvDialog.nothingAdd(name = name)
                        else -> Txt.tsvDialog.add(name = name, columns = columns)
                    },
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            for (m in plan.messages) {
                Text("⚠ $m", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { onApply(plan) }, enabled = !plan.isEmpty) {
                Text(Txt.tsvDialog.insert(value = counted(plan.newTables, plan.newColumns)))
            }
            OutlinedButton(onClick = onCancel) { Text(Txt.common.cancel) }
        }
    }
}

/** "1 Tabelle, 4 Spalten" */
internal fun counted(tables: Int, columns: Int): String = Txt.tsvDialog.tablesAndColumns(
    tables = if (tables == 1) Txt.tsvDialog.oneTable else Txt.tsvDialog.tables(count = tables),
    columns = if (columns == 1) Txt.tsvDialog.oneColumn else Txt.tsvDialog.columns(count = columns),
)
