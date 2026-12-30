package org.ermaster2.app

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import org.ermaster2.dialect.DialectConfig
import org.ermaster2.model.ColumnDefault
import org.ermaster2.model.Diagram
import org.ermaster2.model.Identity
import org.ermaster2.model.Table
import org.ermaster2.model.Txt

/** While the model is only looked at: details of the clicked element; without a selection an overview of the diagram. */
@Composable
fun DetailsPanel(editor: EditorState, modifier: Modifier = Modifier) {
    val d = editor.diagram
    val id = editor.selection.singleOrNull()
    Column(modifier.verticalScroll(rememberScrollState()).padding(12.dp).testTag("details")) {
        val table = id?.let { d.table(it) }
        val note = d.notes.firstOrNull { it.id == id }
        val relationship = d.relationships.firstOrNull { it.id == id }
        val category = d.categories.firstOrNull { it.id == id }
        val block = d.sqlBlocks.firstOrNull { it.id == id }
        when {
            table != null -> TableDetails(d, table)
            note != null -> {
                Heading(Txt.common.note)
                Text(note.text, style = MaterialTheme.typography.bodyMedium)
            }
            relationship != null -> {
                val parent = d.table(relationship.parentTableId)
                val child = d.table(relationship.childTableId)
                Heading(Txt.common.relationship)
                // as in the properties panel of the app: parent → child, columns as FK column → referenced column
                Text(
                    Txt.common.parentChild(parentName = parent?.name, childName = child?.name),
                    style = MaterialTheme.typography.titleMedium,
                )
                relationship.name?.let { Small(Txt.detailsPanel.constraint(text = it)) }
                Spacer(Modifier.height(8.dp))
                relationship.columns.forEach { pair ->
                    Text(
                        "${child?.column(pair.childColumnId)?.name} → ${parent?.column(pair.parentColumnId)?.name}",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
                Spacer(Modifier.height(8.dp))
                Small(Txt.detailsPanel.cardinalities(parent = relationship.parentCardinality.notation, child = relationship.childCardinality.notation))
                relationship.onDelete?.let { Small("ON DELETE ${it.sql}") }
                relationship.onUpdate?.let { Small("ON UPDATE ${it.sql}") }
            }
            category != null -> {
                Heading(Txt.common.category)
                Text(category.name, style = MaterialTheme.typography.titleMedium)
                Small(Txt.detailsPanel.element(nodeIdsCount = category.nodeIds.size))
            }
            // only the search leads here
            block != null -> {
                Heading(Txt.common.ownSql)
                Text(block.name, style = MaterialTheme.typography.titleMedium)
                Text(block.sql, style = MaterialTheme.typography.bodySmall)
            }
            else -> Overview(editor)
        }
    }
}

@Composable
private fun Overview(editor: EditorState) {
    val d = editor.diagram
    Heading(Txt.common.diagram)
    if (editor.opened) {
        val database = DialectConfig.of(d.database).name
        Text(Txt.detailsPanel.database(database = database))
        Text(Txt.common.tablesCount(count = d.tables.count { !it.isView }))
        Text(Txt.detailsPanel.views(count = d.tables.count { it.isView }))
        Text(Txt.common.relationshipsCount(relationshipsCount = d.relationships.size))
        Text(Txt.common.notesCount(notesCount = d.notes.size))
        Text(Txt.common.categoriesCount(categoriesCount = d.categories.size))
        Spacer(Modifier.height(16.dp))
    }
    Small(
        Txt.detailsPanel.viewOnly,
    )
    // last, since there may be hundreds; one text for the same reason
    if (editor.importWarnings.isNotEmpty()) {
        Spacer(Modifier.height(16.dp))
        Label(if (editor.imported) Txt.detailsPanel.importNotes(count = editor.importWarnings.size) else Txt.appMain.notesCount(importWarningsCount = editor.importWarnings.size))
        Small(editor.importWarnings.joinToString("\n") { "• $it" })
    }
}

@Composable
private fun TableDetails(d: Diagram, table: Table) {
    Heading(if (table.isView) Txt.common.view else Txt.common.table)
    Text(listOfNotNull(table.schema, table.name).joinToString("."), style = MaterialTheme.typography.titleMedium)
    if (table.comment.isNotBlank()) Small(table.comment)
    listOfNotNull("STRICT".takeIf { table.strict }, "WITHOUT ROWID".takeIf { table.withoutRowid }).takeIf { it.isNotEmpty() }?.let { Small(it.joinToString(" · ")) }
    Spacer(Modifier.height(10.dp))

    val foreignKeys = d.relationships.filter { it.childTableId == table.id }.flatMap { r -> r.columns.map { it.childColumnId } }.toSet()
    Label(Txt.common.columns)
    table.columns.forEach { c ->
        val key = when {
            c.primaryKey -> "PK"
            c.id in foreignKeys -> "FK"
            else -> ""
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(vertical = 2.dp)) {
            Text(key, Modifier.width(24.dp), style = MaterialTheme.typography.labelSmall, color = if (c.primaryKey) extraColors.primaryKey else extraColors.foreignKey)
            Column {
                Text(
                    c.name,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = if (c.primaryKey) FontWeight.Bold else FontWeight.Normal,
                )
                val details = listOfNotNull(
                    c.type,
                    "NOT NULL".takeIf { c.notNull && !c.primaryKey },
                    "UNIQUE".takeIf { c.unique },
                    c.identity?.let { if (it == Identity.AUTOINCREMENT) DialectConfig.of(d.database).autoIncrementKeyword else it.sql },
                    c.default?.let { "DEFAULT " + (if (it is ColumnDefault.Literal) "'${it.value}'" else (it as ColumnDefault.Expression).sql) },
                )
                Small(details.joinToString(" · "))
                if (c.comment.isNotBlank()) Small(c.comment)
            }
        }
    }
    table.view?.let { v ->
        Spacer(Modifier.height(10.dp))
        Label(if (v.materialized) Txt.detailsPanel.queryMaterialized else Txt.detailsPanel.query)
        Text(v.sql, style = MaterialTheme.typography.bodySmall)
    }
    if (table.indexes.isNotEmpty()) {
        Spacer(Modifier.height(10.dp))
        Label(Txt.common.indexes)
        table.indexes.forEach { i ->
            val columns = i.columns.joinToString(", ") { ic ->
                (ic.expression ?: ic.columnId?.let { table.column(it)?.name }.orEmpty()) + (ic.operatorClass?.let { " $it" } ?: "") + if (ic.descending) " DESC" else ""
            }
            Small(
                (if (i.unique) "UNIQUE " else "") + i.name + (i.method?.let { " USING $it" } ?: "") + " ($columns)" +
                    (i.options.trim().takeIf { it.isNotEmpty() }?.let { " WITH ($it)" } ?: ""),
            )
        }
    }
}

@Composable
private fun Heading(text: String) {
    Text(text, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    HorizontalDivider(Modifier.padding(top = 4.dp, bottom = 8.dp))
}

@Composable
private fun Label(text: String) {
    Text(text, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Spacer(Modifier.height(4.dp))
}

@Composable
private fun Small(text: String) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}
