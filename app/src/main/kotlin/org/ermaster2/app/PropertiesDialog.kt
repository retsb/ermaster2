package org.ermaster2.app

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.SecondaryTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import org.ermaster2.dialect.DialectConfig
import org.ermaster2.edit.DiagramEdits
import org.ermaster2.edit.ForeignKeyIndexes
import org.ermaster2.model.RowSecurity
import org.ermaster2.model.Table
import org.ermaster2.model.Txt

/**
 * The window around [PropertiesDialogContent] on the desktop. Everything inside knows nothing of windows, so that the web
 * editor (#10) can show it in a layer of the page.
 */
@Composable
internal fun PropertiesDialogWindow(editor: EditorState) {
    val (kind, name) = propertiesTitle(editor)
    val tabs = dialogTable(editor) != null
    AppDialog(listOfNotNull(kind, name).joinToString(" "), if (tabs) 920.dp else 560.dp, if (tabs) 660.dp else 640.dp, editor::cancelDialog) { PropertiesDialogContent(editor) }
}

private fun dialogTable(editor: EditorState): Table? = editor.selection.singleOrNull()?.let { editor.diagram.table(it) }?.takeIf { !it.isView }

/** Properties of the selected element in a dialog: a table in tabs, everything else as in the panel. OK keeps the changes, Cancel takes them back. */
@Composable
internal fun PropertiesDialogContent(editor: EditorState) {
    val table = dialogTable(editor)
    DialogBody("properties-dialog", Modifier.fillMaxSize(), scroll = false, footer = {
        DialogFooter(editor::cancelDialog) { Button(onClick = editor::acceptDialog) { Text(Txt.common.ok) } }
    }) {
        if (table != null) key(table.id) { TableTabs(editor, table) }
        else {
            val (kind, name) = propertiesTitle(editor)
            PanelHeader(kind, name)
            PropertiesContent(editor, Modifier.padding(horizontal = 12.dp))
        }
    }
}

private enum class TableTab { COLUMNS, INDEXES, CONSTRAINTS, POLICIES, GENERAL }

@Composable
private fun ColumnScope.TableTabs(editor: EditorState, table: Table) = ProvideTextStyle(MaterialTheme.typography.bodyMedium) {
    var tab by remember { mutableStateOf(TableTab.COLUMNS) }
    val constraints = table.uniqueConstraints.size + table.checkConstraints.size + table.rawConstraints.size
    // as in the panel: what the database lacks shows only while the table has it
    val tabs = TableTab.entries.filter { it != TableTab.POLICIES || DialectConfig.of(editor.diagram.database).features.rowSecurity || table.rowSecurity != RowSecurity() }
    if (tab !in tabs) tab = TableTab.COLUMNS
    // a hint leads to the column, or has just created an index
    LaunchedEffect(editor.focusColumnName, editor.focusColumnType) {
        if (editor.focusColumnName != null || editor.focusColumnType != null) tab = TableTab.COLUMNS
    }
    LaunchedEffect(editor.expandedItemId) { if (table.indexes.any { it.id == editor.expandedItemId }) tab = TableTab.INDEXES }
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(Modifier.weight(1f)) { TableNameField(editor, table) }
        Column(Modifier.weight(1f)) { TableSchemaField(editor, table) }
    }
    Spacer(Modifier.height(8.dp))
    SecondaryTabRow(tabs.indexOf(tab), containerColor = Color.Transparent) {
        tabs.forEach { t ->
            val label = when (t) {
                TableTab.COLUMNS -> counted(Txt.common.columns, table.columns.size)
                TableTab.INDEXES -> counted(Txt.common.indexes, table.indexes.size)
                TableTab.CONSTRAINTS -> counted(Txt.propertiesDialog.constraints, constraints)
                TableTab.POLICIES -> counted(Txt.tableItems.policies, table.rowSecurity.policies.size)
                TableTab.GENERAL -> Txt.propertiesDialog.general
            }
            Tab(t == tab, onClick = { tab = t; editor.expandedItemId = null }, Modifier.height(40.dp).testTag("tab-${t.name.lowercase()}")) { Text(label, maxLines = 1) }
        }
    }
    Column(Modifier.weight(1f).fillMaxWidth().padding(top = 8.dp)) {
        val adds = TableItemAdds(editor, table)
        when (tab) {
            TableTab.COLUMNS -> ColumnsTab(editor, table)
            TableTab.INDEXES -> Items(
                editor, table.indexes.map { i -> Item(i.id, indexSummary(editor, table, i)) { IndexFields(editor, table, i) } },
                listOf(Txt.tableItems.addIndex to adds::index),
            )
            TableTab.CONSTRAINTS -> Items(
                editor,
                table.uniqueConstraints.map { u -> Item(u.id, uniqueSummary(table, u)) { UniqueFields(editor, table, u) } } +
                    table.checkConstraints.map { c -> Item(c.id, checkSummary(c)) { CheckFields(editor, table, c) } } +
                    table.rawConstraints.mapIndexed { i, text -> Item(freeTextId(i), text.ifBlank { "…" }) { FreeTextFields(editor, table, i) } },
                listOf(Txt.tableItems.addUnique to adds::unique, Txt.tableItems.addCheck to adds::check, Txt.tableItems.freeText to adds::freeText),
            )
            TableTab.POLICIES -> {
                RowSecuritySwitches(editor, table)
                Spacer(Modifier.height(8.dp))
                Items(
                    editor, table.rowSecurity.policies.map { p -> Item(p.id, policySummary(p)) { PolicyFields(editor, table, p) } },
                    listOf(Txt.tableItems.addPolicy to adds::policy),
                )
            }
            TableTab.GENERAL -> Column(Modifier.verticalScroll(rememberScrollState())) {
                TableGeneralFields(editor, table)
                TableOptionsField(editor, table)
                OutlinedButton(onClick = editor::deleteSelection, Modifier.padding(top = 16.dp)) { Text(Txt.propertiesPanel.deleteTable) }
            }
        }
    }
    // many unfolded hints scroll instead of pushing the tab away
    Column(Modifier.heightIn(max = 150.dp).verticalScroll(rememberScrollState())) {
        ElementHints(editor, editor.issues.filter { it.elementId == table.id }, ForeignKeyIndexes.missing(editor.diagram, table.id))
    }
}

private fun counted(title: String, count: Int) = if (count == 0) title else Txt.tableItems.sectionCount(title = title, count = count)

/** The grid at the left, the other properties of the selected column at the right. */
@Composable
private fun ColumnsTab(editor: EditorState, table: Table) {
    val selected = table.columns.firstOrNull { it.id == editor.focusedColumnId }
    val foreignKeys = foreignKeyColumns(editor, table)
    ListAndDetails(
        list = {
            ColumnHeader()
            table.columns.forEach { c -> key(c.id) { ColumnRow(editor, table, c, c.id in foreignKeys, details = false) } }
        },
        buttons = { AddColumnButton(editor, table) },
        details = {
            if (selected == null) Text(Txt.propertiesDialog.selectColumn, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            else key(selected.id) {
                Text(selected.name, style = MaterialTheme.typography.titleSmall)
                ColumnDetails(editor, table, selected, selected.id in foreignKeys)
            }
        },
    )
}

private class Item(val id: String, val summary: String, val fields: @Composable () -> Unit)

/** [items] at the left, the fields of the selected one (at first the topmost) at the right. */
@Composable
private fun Items(editor: EditorState, items: List<Item>, adds: List<Pair<String, () -> Unit>>) {
    val selected = items.firstOrNull { it.id == editor.expandedItemId } ?: items.firstOrNull()
    ListAndDetails(
        list = {
            items.forEach { item ->
                Text(
                    item.summary,
                    Modifier.fillMaxWidth()
                        .background(if (item === selected) MaterialTheme.colorScheme.surfaceVariant else Color.Transparent, RoundedCornerShape(4.dp))
                        .selectable(item === selected, role = Role.Tab) { editor.expandedItemId = item.id }
                        .testTag("item-${item.id}").padding(horizontal = 6.dp, vertical = 5.dp),
                )
            }
        },
        buttons = { adds.forEach { (label, add) -> TextButton(onClick = add) { Text(label) } } },
        details = { if (selected != null) key(selected.id) { selected.fields() } },
    )
}

@Composable
private fun ListAndDetails(list: @Composable ColumnScope.() -> Unit, buttons: @Composable RowScope.() -> Unit, details: @Composable ColumnScope.() -> Unit) {
    Row(Modifier.fillMaxSize()) {
        Column(Modifier.weight(1.2f).fillMaxHeight()) {
            Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()), content = list)
            Row(verticalAlignment = Alignment.CenterVertically, content = buttons)
        }
        VerticalDivider(Modifier.padding(horizontal = 12.dp))
        Column(Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState()), content = details)
    }
}

/** A free-text constraint: only its text. */
@Composable
private fun FreeTextFields(editor: EditorState, table: Table, position: Int) {
    val example = DialectConfig.of(editor.diagram.database).examples.freeConstraint
    Labeled(Txt.tableItems.freeTextConstraints) {
        CompactField(
            table.rawConstraints[position],
            { v -> editor.edit("${table.id}.raw$position") { DiagramEdits.updateTable(it, table.id) { t -> t.copy(rawConstraints = t.rawConstraints.toMutableList().apply { set(position, v) }) } } },
            Modifier.fillMaxWidth(), singleLine = false, minLines = 4, placeholder = example?.let { Txt.tableItems.example(example = it) }.orEmpty(), tag = "free-text",
        )
    }
    TextButton(onClick = {
        editor.edit { DiagramEdits.updateTable(it, table.id) { t -> t.copy(rawConstraints = t.rawConstraints.filterIndexed { i, _ -> i != position }) } }
    }) { Text(Txt.tableItems.deleteConstraint) }
}
