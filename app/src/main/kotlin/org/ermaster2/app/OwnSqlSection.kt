package org.ermaster2.app

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.ermaster2.edit.DiagramEdits
import org.ermaster2.edit.SqlBlockEdits
import org.ermaster2.model.SqlBlock
import org.ermaster2.model.SqlPosition
import org.ermaster2.model.Txt

internal fun SqlPosition.label() = when (this) {
    SqlPosition.BEFORE_TABLES -> Txt.propertiesPanel.beforeTables
    SqlPosition.BEFORE_VIEWS -> Txt.propertiesPanel.beforeViews
    SqlPosition.AT_END -> Txt.propertiesPanel.atEnd
}

private fun SqlPosition.hint() = when (this) {
    SqlPosition.BEFORE_TABLES -> Txt.propertiesPanel.beforeTablesHint
    SqlPosition.BEFORE_VIEWS -> Txt.propertiesPanel.beforeViewsHint
    SqlPosition.AT_END -> Txt.propertiesPanel.atEndHint
}

/** The model's own SQL in the overview: the blocks in the order of the export; a click opens one ([SqlBlockProperties]). */
@Composable
internal fun OwnSqlSection(editor: EditorState) {
    val blocks = editor.diagram.sqlBlocks
    if (blocks.isNotEmpty()) {
        Text(Txt.common.ownSql, Modifier.padding(top = 4.dp), style = MaterialTheme.typography.titleSmall)
        SqlPosition.entries.forEach { position ->
            val same = blocks.filter { it.position == position }
            if (same.isEmpty()) return@forEach
            Text(position.label(), Modifier.padding(top = 4.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            same.forEachIndexed { i, b ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        b.name.ifBlank { "?" },
                        Modifier.weight(1f).clickable(role = Role.Button) { editor.selection = setOf(b.id); editor.focusCanvas() }.testTag("sql-block-${b.name}").padding(horizontal = 6.dp, vertical = 3.dp),
                        color = MaterialTheme.colorScheme.primary, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                    SqlBlockOrder(editor, same, i)
                }
            }
        }
    }
    TextButton(onClick = { editor.selection = setOf(addSqlBlock(editor)) }, Modifier.testTag("add-sql-block")) { Text(Txt.propertiesPanel.addOwnSql) }
}

/** Adds a block and puts the cursor into its name; the caller shows it. */
internal fun addSqlBlock(editor: EditorState): String {
    var id = ""
    editor.edit { d -> SqlBlockEdits.add(d).also { id = it.second }.first }
    editor.focusSqlBlockName = id
    return id
}

/** Moves the block at [index] among the ones with the [same] position. */
@Composable
internal fun SqlBlockOrder(editor: EditorState, same: List<SqlBlock>, index: Int) {
    if (same.size < 2) return
    val b = same[index]
    ActionIcon(RowAction.UP, Txt.propertiesPanel.up, Modifier.testTag("sql-block-up-${b.name}"), enabled = index > 0) { editor.edit { SqlBlockEdits.move(it, b.id, -1) } }
    ActionIcon(RowAction.DOWN, Txt.propertiesPanel.down, Modifier.testTag("sql-block-down-${b.name}"), enabled = index < same.lastIndex) { editor.edit { SqlBlockEdits.move(it, b.id, 1) } }
}

/** One block of the model's own SQL in the panel, with the way back to the overview. */
@Composable
internal fun SqlBlockProperties(editor: EditorState, b: SqlBlock) {
    Column {
        SqlBlockFields(editor, b)
        Spacer(Modifier.height(16.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = editor::showOverview) { Text(Txt.propertiesPanel.backToOverview) }
            OutlinedButton(onClick = editor::deleteSelection) { Text(Txt.propertiesPanel.deleteOwnSql) }
        }
    }
}

/** Name, position in the export and text of a block. */
@Composable
internal fun SqlBlockFields(editor: EditorState, b: SqlBlock) {
    fun change(key: String, f: (SqlBlock) -> SqlBlock) = editor.edit("${b.id}.$key") { SqlBlockEdits.update(it, b.id, f) }
    val nameFocus = remember { FocusRequester() }
    LaunchedEffect(editor.focusSqlBlockName) {
        if (editor.focusSqlBlockName == b.id) {
            nameFocus.requestFocus()
            editor.focusSqlBlockName = null
        }
    }
    Column {
        Labeled(Txt.common.name) {
            CompactField(b.name, { s -> change("name") { it.copy(name = s) } }, Modifier.fillMaxWidth().leaveOnEnter(editor), selectAllOnFocus = DiagramEdits.isGeneratedName(b.name), tag = "sql-block-name", focusRequester = nameFocus)
        }
        Labeled(Txt.propertiesPanel.sqlPosition) {
            Dropdown(b.position.label(), SqlPosition.entries, { it.label() }) { p -> editor.edit { d -> SqlBlockEdits.update(d, b.id) { it.copy(position = p) } } }
        }
        Text(b.position.hint(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Labeled(Txt.propertiesPanel.sql) {
            CompactField(
                b.sql, { s -> change("sql") { it.copy(sql = s) } }, Modifier.fillMaxWidth(), singleLine = false, minLines = 16, tag = "sql-block-text",
                placeholder = "CREATE …", textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace), outputTransformation = sqlColors(editor, script = true),
            )
        }
        ElementHints(editor, editor.issues.filter { it.elementId == b.id }, emptyList())
        Text(Txt.propertiesPanel.ownSqlHint, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
