package org.ermaster2.web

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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import org.ermaster2.dialect.DialectConfig
import org.ermaster2.model.ColumnDefault
import org.ermaster2.model.Identity
import org.ermaster2.model.Diagram
import org.ermaster2.model.Table
import org.ermaster2.model.tr

private val PK_COLOR = Color(0xFFC62828)
private val FK_COLOR = Color(0xFF2E7D32)

/** Read-only details of the clicked element; without a selection an overview of the diagram. */
@Composable
fun DetailsPanel(state: ViewerState, modifier: Modifier = Modifier) {
    val d = state.diagram
    val id = state.selection
    Column(modifier.verticalScroll(rememberScrollState()).padding(12.dp).testTag("details")) {
        val table = id?.let { d.table(it) }
        val note = d.notes.firstOrNull { it.id == id }
        val relationship = d.relationships.firstOrNull { it.id == id }
        val category = d.categories.firstOrNull { it.id == id }
        when {
            table != null -> TableDetails(d, table)
            note != null -> {
                Heading(tr("Notiz", "Note"))
                Text(note.text, style = MaterialTheme.typography.bodyMedium)
            }
            relationship != null -> {
                val parent = d.table(relationship.parentTableId)
                val child = d.table(relationship.childTableId)
                Heading(tr("Beziehung", "Relationship"))
                // as in the properties panel of the app: parent → child, columns as FK column → referenced column
                Text(
                    tr("${parent?.name} (Eltern) → ${child?.name} (Kind)", "${parent?.name} (parent) → ${child?.name} (child)"),
                    style = MaterialTheme.typography.titleMedium,
                )
                relationship.name?.let { Small(tr("Constraint: $it", "Constraint: $it")) }
                Spacer(Modifier.height(8.dp))
                relationship.columns.forEach { pair ->
                    Text(
                        "${child?.column(pair.childColumnId)?.name} → ${parent?.column(pair.parentColumnId)?.name}",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
                Spacer(Modifier.height(8.dp))
                Small("${tr("Eltern", "Parent")} ${relationship.parentCardinality.notation}, ${tr("Kind", "Child")} ${relationship.childCardinality.notation}")
                relationship.onDelete?.let { Small("ON DELETE ${it.sql}") }
                relationship.onUpdate?.let { Small("ON UPDATE ${it.sql}") }
            }
            category != null -> {
                Heading(tr("Kategorie", "Category"))
                Text(category.name, style = MaterialTheme.typography.titleMedium)
                Small(tr("${category.nodeIds.size} Element(e)", "${category.nodeIds.size} element(s)"))
            }
            else -> Overview(state)
        }
    }
}

@Composable
private fun Overview(state: ViewerState) {
    val d = state.diagram
    Heading(tr("Diagramm", "Diagram"))
    if (state.fileName != null) {
        val database = org.ermaster2.dialect.DialectConfig.of(d.database).name
        Text(tr("Datenbank: $database", "Database: $database"))
        Text(tr("Tabellen: ${d.tables.count { !it.isView }}", "Tables: ${d.tables.count { !it.isView }}"))
        Text(tr("Views: ${d.tables.count { it.isView }}", "Views: ${d.tables.count { it.isView }}"))
        Text(tr("Beziehungen: ${d.relationships.size}", "Relationships: ${d.relationships.size}"))
        Text(tr("Notizen: ${d.notes.size}", "Notes: ${d.notes.size}"))
        Text(tr("Kategorien: ${d.categories.size}", "Categories: ${d.categories.size}"))
        Spacer(Modifier.height(16.dp))
    }
    Small(
        tr(
            "Nur ansehen: Änderungen sind hier nicht möglich.\n\n" +
                "Klick auf ein Element: Details\nZiehen oder Mausrad: verschieben\nStrg+Mausrad: zoomen",
            "View only: nothing can be changed here.\n\n" +
                "Click an element: details\nDrag or mouse wheel: move\nCtrl+mouse wheel: zoom",
        ),
    )
}

@Composable
private fun TableDetails(d: Diagram, table: Table) {
    Heading(if (table.isView) tr("View", "View") else tr("Tabelle", "Table"))
    Text(listOfNotNull(table.schema, table.name).joinToString("."), style = MaterialTheme.typography.titleMedium)
    if (table.comment.isNotBlank()) Small(table.comment)
    listOfNotNull("STRICT".takeIf { table.strict }, "WITHOUT ROWID".takeIf { table.withoutRowid }).takeIf { it.isNotEmpty() }?.let { Small(it.joinToString(" · ")) }
    Spacer(Modifier.height(10.dp))

    val foreignKeys = d.relationships.filter { it.childTableId == table.id }.flatMap { r -> r.columns.map { it.childColumnId } }.toSet()
    Label(tr("Spalten", "Columns"))
    table.columns.forEach { c ->
        val key = when {
            c.primaryKey -> "PK"
            c.id in foreignKeys -> "FK"
            else -> ""
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(vertical = 2.dp)) {
            Text(key, Modifier.width(24.dp), style = MaterialTheme.typography.labelSmall, color = if (c.primaryKey) PK_COLOR else FK_COLOR)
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
        Label(if (v.materialized) tr("Abfrage (materialisiert)", "Query (materialized)") else tr("Abfrage", "Query"))
        Text(v.sql, style = MaterialTheme.typography.bodySmall)
    }
    if (table.indexes.isNotEmpty()) {
        Spacer(Modifier.height(10.dp))
        Label(tr("Indizes", "Indexes"))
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
