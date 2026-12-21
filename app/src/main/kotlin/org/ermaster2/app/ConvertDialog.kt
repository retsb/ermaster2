package org.ermaster2.app

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogWindow
import androidx.compose.ui.window.rememberDialogState
import org.ermaster2.dialect.DialectConfig
import org.ermaster2.edit.DatabaseConversion
import org.ermaster2.edit.DatabaseConversion.NoteKind
import org.ermaster2.model.Database
import org.ermaster2.model.Diagram
import org.ermaster2.model.Texts
import org.ermaster2.model.Txt

/**
 * "Save for another database": target, choices per rule and the report of what the conversion changes. [onSave] gets
 * the target, the choices and the converted model; saving it under a new name is the caller's job.
 */
@Composable
fun ConvertDialog(
    diagram: Diagram,
    onSave: (Database, Map<String, Int>, DatabaseConversion.Result) -> Unit,
    onClose: () -> Unit,
) {
    DialogWindow(
        onCloseRequest = onClose, title = Txt.convertDialog.saveAnotherDatabase, icon = AppIcon.painter,
        state = rememberDialogState(width = 900.dp, height = 780.dp),
    ) {
        AppTheme {
            Surface(Modifier.fillMaxSize()) {
                ConvertPanel(diagram, AppSettings.loadConvertTarget(diagram.database), AppSettings::loadConvertChoices, onSave, onClose)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ConvertPanel(
    diagram: Diagram,
    initial: Database,
    loadChoices: (Database) -> Map<String, Int>,
    onSave: (Database, Map<String, Int>, DatabaseConversion.Result) -> Unit,
    onCancel: () -> Unit,
) {
    val targets = Database.entries.filter { it != diagram.database }
    var target by remember { mutableStateOf(initial.takeIf { it in targets } ?: targets.first()) }
    var choices by remember(target) { mutableStateOf(loadChoices(target)) }
    // the report is text in the current language: recomputed when it changes
    val result = remember(diagram, target, choices, Texts.language) { DatabaseConversion.convert(diagram, target, choices) }
    val source = DialectConfig.of(diagram.database).name
    Column(Modifier.padding(20.dp).fillMaxSize().testTag("convert")) {
        Text(Txt.convertDialog.whichDatabaseShouldModelSaved, style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(4.dp))
        Text(
            Txt.convertDialog.newFileCreatedModelStays(source = source),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            targets.forEach { db ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.clickable { target = db }.testTag("convert-${db.id}"),
                ) {
                    RadioButton(target == db, onClick = { target = db })
                    Text(DialectConfig.of(db).name)
                }
            }
        }
        Column(Modifier.weight(1f).fillMaxWidth().padding(top = 8.dp).verticalScroll(rememberScrollState())) {
            if (result.rules.isNotEmpty()) {
                Heading(Txt.convertDialog.choices)
                Text(
                    Txt.convertDialog.eachAppliesAllColumnsConcerned,
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                result.rules.forEach { rule ->
                    Column(Modifier.padding(top = 6.dp).testTag("rule-${rule.key}")) {
                        Text(if (rule.columns == 1) Txt.convertDialog.ruleOneColumn(rule = rule.label) else Txt.convertDialog.ruleColumns(rule = rule.label, count = rule.columns),
                            style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                            rule.options.forEachIndexed { i, option ->
                                val choose = { choices = choices + (rule.key to i) }
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.clickable(onClick = choose).padding(end = 4.dp).testTag("rule-${rule.key}-$i"),
                                ) {
                                    RadioButton(rule.chosen == i, onClick = choose)
                                    Text(option.type, style = MaterialTheme.typography.bodyMedium)
                                    option.note?.let {
                                        Text(" – $it", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                }
                            }
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))
            }
            val errors = result.issues.filter { it.isError }.map { it.message }
            val groups = listOf(
                Triple("errors", Txt.convertDialog.errorsResult, errors),
                Triple("check", Txt.convertDialog.pleaseCheck, result.notes.filter { it.kind == NoteKind.CHECK }.map { it.message }),
                Triple("removed", Txt.convertDialog.removed, result.notes.filter { it.kind == NoteKind.REMOVED }.map { it.message }),
                Triple("changed", Txt.convertDialog.changed, result.notes.filter { it.kind == NoteKind.CHANGED }.map { it.message }),
            )
            if (groups.all { it.third.isEmpty() }) {
                Heading(Txt.convertDialog.report)
                Text(Txt.convertDialog.modelCanTakenOverWithout, modifier = Modifier.testTag("convert-clean"))
            }
            groups.filter { it.third.isNotEmpty() }.forEach { (tag, title, lines) ->
                Heading("$title (${lines.size})", if (tag == "errors") MaterialTheme.colorScheme.error else Color.Unspecified)
                Column(Modifier.testTag("report-$tag")) {
                    lines.forEach { Text("• $it", style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(start = 8.dp, top = 1.dp)) }
                }
                Spacer(Modifier.height(8.dp))
            }
        }
        HorizontalDivider()
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Button(onClick = { onSave(target, choices, result) }) { Text(Txt.common.saveAs) }
            OutlinedButton(onClick = onCancel) { Text(Txt.common.cancel) }
        }
    }
}

@Composable
private fun Heading(text: String, color: Color = Color.Unspecified) {
    Text(text, style = MaterialTheme.typography.titleSmall, color = color, modifier = Modifier.padding(top = 4.dp, bottom = 2.dp))
}
