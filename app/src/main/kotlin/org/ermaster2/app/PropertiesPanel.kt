package org.ermaster2.app

import org.ermaster2.model.tr
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.focus.onFocusEvent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.unit.dp
import org.ermaster2.edit.CategoryEdits
import org.ermaster2.edit.DiagramEdits
import org.ermaster2.model.Cardinality
import org.ermaster2.model.Column
import org.ermaster2.model.ColumnDefault
import org.ermaster2.model.Identity
import org.ermaster2.model.Category
import org.ermaster2.postgres.ViewAnalysis
import org.ermaster2.postgres.ViewColumns
import org.ermaster2.model.Note
import org.ermaster2.model.NoteConnection
import org.ermaster2.model.ReferentialAction
import org.ermaster2.model.Relationship
import org.ermaster2.model.Table

private val FK_COLOR = Color(0xFF2E7D32)
private val PK_COLOR = Color(0xFFC62828)

/** Properties panel on the right: shows and edits the selected element (non-modal). */
@Composable
fun PropertiesPanel(editor: EditorState, modifier: Modifier) {
    val diagram = editor.diagram
    val selection = editor.selection
    Column(modifier.verticalScroll(rememberScrollState()).padding(12.dp)) {
        val single = selection.singleOrNull()
        val table = single?.let { diagram.table(it) }
        val note = single?.let { id -> diagram.notes.firstOrNull { it.id == id } }
        val relationship = single?.let { id -> diagram.relationships.firstOrNull { it.id == id } }
        val noteConnection = single?.let { id -> diagram.noteConnections.firstOrNull { it.id == id } }
        // in a category tab, an empty selection shows the open category
        val category = (single ?: editor.activeCategoryId.takeIf { selection.isEmpty() })
            ?.let { id -> diagram.categories.firstOrNull { it.id == id } }
        // separate field states per element so that nothing carries over when the selection changes
        key(single ?: editor.activeCategoryId) { when {
            table != null && table.isView -> ViewProperties(editor, table)
            table != null -> TableProperties(editor, table)
            note != null -> NoteProperties(editor, note)
            relationship != null -> RelationshipProperties(editor, relationship)
            noteConnection != null -> NoteConnectionProperties(editor, noteConnection)
            category != null -> CategoryProperties(editor, category)
            selection.size > 1 -> {
                Title(tr("${selection.size} Elemente markiert", "${selection.size} elements selected"))
                val colorable = selection.filter { id -> diagram.table(id) != null || diagram.notes.any { it.id == id } }.toSet()
                if (colorable.isNotEmpty()) {
                    val colors = colorable.map { id -> diagram.table(id)?.let { it.color } ?: diagram.notes.firstOrNull { it.id == id }?.color }.toSet()
                    ColorRow(editor, colorable, colors.singleOrNull())
                    Spacer(Modifier.height(8.dp))
                }
                OutlinedButton(onClick = editor::deleteSelection) { Text(tr("Löschen", "Delete")) }
            }
            else -> Overview(editor)
        } }
    }
}

@Composable
private fun Overview(editor: EditorState) {
    val d = editor.diagram
    Title(tr("Diagramm", "Diagram"))
    Text(tr("Tabellen: ${d.tables.count { !it.isView }}", "Tables: ${d.tables.count { !it.isView }}"))
    if (d.tables.any { it.isView }) Text("Views: ${d.tables.count { it.isView }}")
    Text(tr("Beziehungen: ${d.relationships.size}", "Relationships: ${d.relationships.size}"))
    Text(tr("Notizen: ${d.notes.size}", "Notes: ${d.notes.size}"))
    if (d.categories.isNotEmpty()) Text(tr("Kategorien: ${d.categories.size}", "Categories: ${d.categories.size}"))
    Spacer(Modifier.height(16.dp))
    Text(
        editor.tool.hint + ".\n\n" +
            tr("Ziehen auf freier Fläche: Rahmenauswahl\nMausrad: verschieben, Strg+Mausrad: zoomen\n", "Drag on empty area: frame selection\nMouse wheel: scroll, Ctrl+mouse wheel: zoom\n") +
            tr("Mittlere Maustaste: verschieben\nEntf: löschen, Pfeiltasten: verschieben\n", "Middle mouse button: pan\nDel: delete, arrow keys: move\n") +
            tr("Strg+C/X/V: kopieren, ausschneiden, einfügen; Strg+D: duplizieren\n", "Ctrl+C/X/V: copy, cut, paste; Ctrl+D: duplicate\n") +
            tr("Anfasser markierter Elemente: Größe ändern; an Linien Knickpunkte ziehen, Doppelklick entfernt sie\n", "Handles of selected elements: resize; drag bendpoints on lines, double-click removes them\n") +
            tr("Esc: Werkzeug und Auswahl zurücksetzen", "Esc: reset tool and selection"),
        style = MaterialTheme.typography.bodySmall,
    )
}

// ------------------------------------------------------------ Table

@Composable
private fun TableProperties(editor: EditorState, table: Table) {
    val id = table.id
    fun change(key: String, f: (Table) -> Table) = editor.edit("$id.$key") { DiagramEdits.updateTable(it, id, f) }
    val fkColumns = editor.diagram.relationships.filter { it.childTableId == id }.flatMap { r -> r.columns.map { it.childColumnId } }.toSet()

    Title(tr("Tabelle", "Table"))
    Labeled("Name") { CompactField(table.name, { v -> change("name") { it.copy(name = v) } }, Modifier.fillMaxWidth()) }
    Labeled(tr("Schema", "Schema")) {
        CompactField(table.schema.orEmpty(), { v -> change("schema") { it.copy(schema = v.ifBlank { null }) } }, Modifier.fillMaxWidth(), placeholder = tr("Standard (public)", "Default (public)"))
    }
    Labeled(tr("Kommentar", "Comment")) {
        CompactField(table.comment, { v -> change("comment") { it.copy(comment = v) } }, Modifier.fillMaxWidth(), singleLine = false, minLines = 2)
    }
    ColorRow(editor, setOf(id), table.color)
    Memberships(editor, id)

    Spacer(Modifier.height(12.dp))
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(tr("Spalten", "Columns"), style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
        TextButton(onClick = {
            var newId: String? = null
            editor.edit { d -> DiagramEdits.addColumn(d, id, editor.focusedColumnId).also { newId = it.second }.first }
            editor.focusedColumnId = newId
        }) { Text(tr("+ Spalte", "+ Column")) }
    }
    Row(Modifier.padding(start = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        HeaderCell("PK", Modifier.width(24.dp))
        HeaderCell("Name", Modifier.weight(1f))
        HeaderCell(tr("Typ", "Type"), Modifier.weight(1f))
        HeaderCell("NN", Modifier.width(24.dp))
        HeaderCell("U", Modifier.width(24.dp))
    }
    table.columns.forEach { key(it.id) { ColumnRow(editor, table, it, it.id in fkColumns) } }

    TableItems(editor, table)

    Spacer(Modifier.height(16.dp))
    OutlinedButton(onClick = editor::deleteSelection) { Text(tr("Tabelle löschen", "Delete table")) }
}

@Composable
private fun ColumnRow(editor: EditorState, table: Table, c: Column, foreignKey: Boolean) {
    val expanded = editor.focusedColumnId == c.id
    fun change(key: String, f: (Column) -> Column) = editor.edit("${table.id}.${c.id}.$key") { DiagramEdits.updateColumn(it, table.id, c.id, f) }

    Column(
        Modifier.fillMaxWidth()
            .background(if (expanded) MaterialTheme.colorScheme.surfaceVariant else Color.Transparent, RoundedCornerShape(4.dp))
            .onFocusEvent { if (it.hasFocus) editor.focusedColumnId = c.id }
            .clickable { editor.focusedColumnId = if (expanded) null else c.id }
            .padding(2.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            SmallCheckbox(c.primaryKey, Modifier.width(24.dp)) { v -> change("pk") { it.copy(primaryKey = v, notNull = v || it.notNull) } }
            val nameColor = when {
                c.primaryKey -> PK_COLOR
                foreignKey -> FK_COLOR
                else -> MaterialTheme.colorScheme.onSurface
            }
            CompactField(c.name, { v -> change("name") { it.copy(name = v) } }, Modifier.weight(1f), color = nameColor)
            Spacer(Modifier.width(4.dp))
            CompactField(c.type, { v -> change("type") { it.copy(type = v) } }, Modifier.weight(1f))
            SmallCheckbox(c.notNull, Modifier.width(24.dp)) { v -> change("nn") { it.copy(notNull = v) } }
            SmallCheckbox(c.unique, Modifier.width(24.dp)) { v -> change("unique") { it.copy(unique = v) } }
        }
        if (expanded) ColumnDetails(editor, table, c, foreignKey, ::change)
    }
}

@Composable
private fun ColumnDetails(editor: EditorState, table: Table, c: Column, foreignKey: Boolean, change: (String, (Column) -> Column) -> Unit) {
    Column(Modifier.padding(start = 24.dp, top = 4.dp, bottom = 4.dp)) {
        if (foreignKey) Text(tr("Fremdschlüsselspalte", "Foreign key column"), style = MaterialTheme.typography.bodySmall, color = FK_COLOR)
        val expression = c.default is ColumnDefault.Expression
        val defaultText = when (val d = c.default) {
            is ColumnDefault.Literal -> d.value
            is ColumnDefault.Expression -> d.sql
            null -> ""
        }
        fun default(text: String, asExpression: Boolean): ColumnDefault? = when {
            text.isEmpty() -> null
            asExpression -> ColumnDefault.Expression(text)
            else -> ColumnDefault.Literal(text)
        }
        Labeled("Default") {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CompactField(defaultText, { v -> change("default") { it.copy(default = default(v, expression)) } }, Modifier.weight(1f),
                    placeholder = tr("kein Default", "no default"))
                SmallCheckbox(expression, Modifier.width(24.dp)) { v -> change("defaultKind") { it.copy(default = default(defaultText, v)) } }
                Text("SQL", style = MaterialTheme.typography.bodySmall)
            }
        }
        Choice("Identity", c.identity, listOf(null) + Identity.entries, { it?.sql?.removePrefix("GENERATED ")?.removeSuffix(" AS IDENTITY") ?: tr("keine", "none") }) { v ->
            change("identity") { it.copy(identity = v, notNull = v != null || it.notNull) }
        }
        Labeled(tr("Kommentar", "Comment")) {
            CompactField(c.comment, { v -> change("comment") { it.copy(comment = v) } }, Modifier.fillMaxWidth(), singleLine = false, minLines = 2)
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = { editor.edit { DiagramEdits.moveColumn(it, table.id, c.id, -1) } }) { Text(tr("↑ nach oben", "↑ up")) }
            TextButton(onClick = { editor.edit { DiagramEdits.moveColumn(it, table.id, c.id, 1) } }) { Text(tr("↓ nach unten", "↓ down")) }
            Spacer(Modifier.weight(1f))
            TextButton(onClick = {
                editor.edit { DiagramEdits.deleteColumns(it, table.id, setOf(c.id)) }
                editor.focusedColumnId = null
            }) { Text(tr("Löschen", "Delete")) }
        }
    }
}

// ------------------------------------------------------------ Note and relationship

@Composable
private fun NoteProperties(editor: EditorState, note: Note) {
    Title(tr("Notiz", "Note"))
    ColorRow(editor, setOf(note.id), note.color)
    Memberships(editor, note.id)
    CompactField(note.text, { v -> editor.edit("${note.id}.text") { DiagramEdits.updateNote(it, note.id) { n -> n.copy(text = v) } } },
        Modifier.fillMaxWidth(), singleLine = false, minLines = 6)
    Spacer(Modifier.height(16.dp))
    OutlinedButton(onClick = editor::deleteSelection) { Text(tr("Notiz löschen", "Delete note")) }
}

@Composable
private fun ViewProperties(editor: EditorState, v: Table) {
    val id = v.id
    val definition = v.view!!
    fun change(key: String, f: (Table) -> Table) = editor.edit("$id.$key") { DiagramEdits.updateTable(it, id, f) }
    fun column(c: Column, key: String, f: (Column) -> Column) = editor.edit("$id.${c.id}.$key") { DiagramEdits.updateColumn(it, id, c.id, f) }

    Title(if (definition.materialized) tr("Materialisierte View", "Materialized view") else "View")
    Labeled("Name") { CompactField(v.name, { s -> change("name") { it.copy(name = s) } }, Modifier.fillMaxWidth()) }
    Labeled(tr("Schema", "Schema")) {
        CompactField(v.schema.orEmpty(), { s -> change("schema") { it.copy(schema = s.ifBlank { null }) } }, Modifier.fillMaxWidth(), placeholder = tr("Standard (public)", "Default (public)"))
    }
    Labeled(tr("Kommentar", "Comment")) {
        CompactField(v.comment, { s -> change("comment") { it.copy(comment = s) } }, Modifier.fillMaxWidth(), singleLine = false, minLines = 2)
    }
    ColorRow(editor, setOf(id), v.color)
    Memberships(editor, id)
    Row(
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier.padding(top = 6.dp).clickable { change("mat") { it.copy(view = definition.copy(materialized = !definition.materialized)) } },
    ) {
        SmallCheckbox(definition.materialized, Modifier.width(24.dp)) { m -> change("mat") { it.copy(view = definition.copy(materialized = m)) } }
        Text(tr("Materialisiert (Ergebnis wird gespeichert)", "Materialized (result is stored)"), style = MaterialTheme.typography.bodyMedium)
    }
    Labeled(tr("Abfrage (SQL nach AS)", "Query (SQL after AS)")) {
        CompactField(
            definition.sql, { s -> change("sql") { it.copy(view = it.view!!.copy(sql = s)) } }, Modifier.fillMaxWidth().testTag("view-sql"),
            singleLine = false, minLines = 8, placeholder = "SELECT … FROM …",
        )
    }

    // columns follow the query (EditorState.edit refreshes them); by hand only if it cannot be analyzed
    val analysis = remember(editor.diagram, id) { ViewColumns.analyze(editor.diagram, v) }
    val derived = (analysis as? ViewAnalysis.Columns)?.columns
    when (analysis) {
        is ViewAnalysis.Columns -> analysis.hints.forEach { Hint(it) }
        is ViewAnalysis.Failed -> if (definition.sql.isNotBlank()) Hint(tr("${analysis.message} Spalten bitte von Hand pflegen.", "${analysis.message} Please maintain the columns by hand."))
    }

    Spacer(Modifier.height(12.dp))
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(tr("Spalten", "Columns"), style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
        if (derived == null) TextButton(onClick = { editor.edit { d -> DiagramEdits.addColumn(d, id).first } }) { Text(tr("+ Spalte", "+ Column")) }
    }
    Text(
        if (derived != null) tr("Aus der Abfrage ermittelt. Typ nur änderbar, wo er sich nicht ergibt.", "Derived from the query. The type can only be changed where it cannot be derived.")
        else tr("Von Hand gepflegt, solange sich die Abfrage nicht auswerten lässt.", "Maintained by hand as long as the query cannot be analyzed."),
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    if (v.columns.isNotEmpty()) Row(Modifier.padding(top = 4.dp)) {
        HeaderCell("Name", Modifier.weight(1f))
        HeaderCell(tr("Typ", "Type"), Modifier.weight(1f))
        HeaderCell(tr("Kommentar", "Comment"), Modifier.weight(1.3f))
        if (derived == null) Spacer(Modifier.width(44.dp))
    }
    v.columns.forEachIndexed { i, c ->
        val typeDerived = derived?.getOrNull(i)?.type != null
        Row(Modifier.padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            if (derived != null) {
                Text(c.name, Modifier.weight(1f).padding(horizontal = 6.dp), style = MaterialTheme.typography.bodyMedium)
            } else {
                CompactField(c.name, { s -> column(c, "name") { it.copy(name = s) } }, Modifier.weight(1f))
            }
            if (typeDerived) {
                Text(c.type, Modifier.weight(1f).padding(horizontal = 6.dp), style = MaterialTheme.typography.bodyMedium)
            } else {
                CompactField(c.type, { s -> column(c, "type") { it.copy(type = s) } }, Modifier.weight(1f), placeholder = "?")
            }
            CompactField(c.comment, { s -> column(c, "comment") { it.copy(comment = s) } }, Modifier.weight(1.3f).testTag("view-column-comment-$i"))
            if (derived == null) {
                TinyButton("↑") { if (i > 0) editor.edit { DiagramEdits.moveColumn(it, id, c.id, -1) } }
                TinyButton("✕") { editor.edit { DiagramEdits.deleteColumns(it, id, setOf(c.id)) } }
            }
        }
    }
    Spacer(Modifier.height(16.dp))
    OutlinedButton(onClick = editor::deleteSelection) { Text(tr("View löschen", "Delete view")) }
}

@Composable
private fun CategoryProperties(editor: EditorState, c: Category) {
    val d = editor.diagram
    fun change(key: String, f: (Category) -> Category) = editor.edit("${c.id}.$key") { CategoryEdits.update(it, c.id, f) }
    Title(tr("Kategorie", "Category"))
    Labeled("Name") { CompactField(c.name, { v -> change("name") { it.copy(name = v) } }, Modifier.fillMaxWidth()) }
    ColorRow(editor, setOf(c.id), c.color)
    Spacer(Modifier.height(8.dp))
    Text(tr("Enthält ${c.nodeIds.size} Element(e)", "Contains ${c.nodeIds.size} element(s)"), style = MaterialTheme.typography.titleSmall)
    c.nodeIds.forEach { id ->
        val label = d.table(id)?.name ?: d.notes.firstOrNull { it.id == id }?.text?.lineSequence()?.first()?.take(40)?.let { tr("Notiz „$it“", "Note “$it”") } ?: return@forEach
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
            TinyButton("✕") { editor.edit { CategoryEdits.setMembership(it, c.id, listOf(id), member = false) } }
        }
    }
    Text(
        tr("Tabellen und Notizen kommen über ihr Panel in die Kategorie, oder indem man sie im Reiter der Kategorie anlegt.", "Tables and notes join the category via their panel, or by creating them in the category's tab."),
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Spacer(Modifier.height(8.dp))
    if (c.bounds != null && c.nodeIds.isNotEmpty()) {
        TinyButton(tr("Bereich an Inhalt anpassen", "Fit area to content")) { change("bounds") { it.copy(bounds = null) } }
    }
    Spacer(Modifier.height(16.dp))
    OutlinedButton(onClick = { editor.edit { DiagramEdits.delete(it, setOf(c.id)) } }) { Text(tr("Kategorie löschen", "Delete category")) }
    Text(tr("Die Tabellen und Notizen bleiben erhalten.", "The tables and notes are kept."), style = MaterialTheme.typography.bodySmall)
}

/** Check boxes for the categories a table or note belongs to. */
@Composable
private fun Memberships(editor: EditorState, nodeId: String) {
    val categories = editor.diagram.categories
    if (categories.isEmpty()) return
    Labeled(tr("Kategorien", "Categories")) {
        categories.forEach { c ->
            val member = nodeId in c.nodeIds
            fun toggle() = editor.edit { CategoryEdits.setMembership(it, c.id, listOf(nodeId), !member) }
            Row(
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.clickable { toggle() }.padding(vertical = 2.dp),
            ) {
                SmallCheckbox(member, Modifier.width(24.dp)) { toggle() }
                Text(c.name, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

@Composable
private fun NoteConnectionProperties(editor: EditorState, c: NoteConnection) {
    val d = editor.diagram
    fun label(id: String) = d.table(id)?.let { tr("Tabelle ${it.name}", "Table ${it.name}") }
        ?: d.notes.firstOrNull { it.id == id }?.let { tr("Notiz „${it.text.lineSequence().first().take(40)}“", "Note “${it.text.lineSequence().first().take(40)}”") } ?: "?"
    Title(tr("Notiz-Verbindung", "Note connection"))
    Text("${label(c.noteId)} → ${label(c.targetId)}")
    Spacer(Modifier.height(16.dp))
    OutlinedButton(onClick = editor::deleteSelection) { Text(tr("Verbindung löschen", "Delete connection")) }
}

@Composable
private fun RelationshipProperties(editor: EditorState, r: Relationship) {
    val d = editor.diagram
    val parent = d.table(r.parentTableId)
    val child = d.table(r.childTableId)
    fun change(key: String, f: (Relationship) -> Relationship) = editor.edit("${r.id}.$key") { DiagramEdits.updateRelationship(it, r.id, f) }

    Title(tr("Beziehung", "Relationship"))
    Text(tr("${parent?.name} (Eltern) → ${child?.name} (Kind)", "${parent?.name} (parent) → ${child?.name} (child)"))
    r.columns.forEach { p ->
        Text("${child?.column(p.childColumnId)?.name} → ${parent?.column(p.parentColumnId)?.name}",
            style = MaterialTheme.typography.bodySmall, color = FK_COLOR)
    }
    Spacer(Modifier.height(8.dp))
    Labeled(tr("Constraint-Name", "Constraint name")) {
        CompactField(r.name.orEmpty(), { v -> change("name") { it.copy(name = v.ifBlank { null }) } }, Modifier.fillMaxWidth(),
            placeholder = tr("von der Datenbank vergeben", "assigned by the database"))
    }
    val actions = listOf(null) + ReferentialAction.entries
    Choice("ON UPDATE", r.onUpdate, actions, { it?.sql ?: tr("Standard (NO ACTION)", "Default (NO ACTION)") }) { v -> change("onUpdate") { it.copy(onUpdate = v) } }
    Choice("ON DELETE", r.onDelete, actions, { it?.sql ?: tr("Standard (NO ACTION)", "Default (NO ACTION)") }) { v -> change("onDelete") { it.copy(onDelete = v) } }
    Choice(tr("Eltern", "Parent"), r.parentCardinality, Cardinality.entries, { it.notation }) { v -> change("pc") { it.copy(parentCardinality = v) } }
    Choice(tr("Kind", "Child"), r.childCardinality, Cardinality.entries, { it.notation }) { v -> change("cc") { it.copy(childCardinality = v) } }
    Labeled(tr("Linie", "Line")) {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            TinyButton(tr("Rechtwinklig", "Orthogonal")) { editor.orthogonalize(r.id) }
            TinyButton(tr("Zurücksetzen", "Reset")) { editor.edit { DiagramEdits.resetRoute(it, r.id) } }
        }
    }
    Row(
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier.padding(top = 6.dp).clickable { change("owns") { it.copy(ownsColumns = !it.ownsColumns) } },
    ) {
        SmallCheckbox(r.ownsColumns, Modifier.width(24.dp)) { v -> change("owns") { it.copy(ownsColumns = v) } }
        Text(tr("FK-Spalten mit der Beziehung löschen", "Delete FK columns with the relationship"), style = MaterialTheme.typography.bodyMedium)
    }
    Spacer(Modifier.height(16.dp))
    OutlinedButton(onClick = editor::deleteSelection) { Text(tr("Beziehung löschen", "Delete relationship")) }
    Text(
        if (r.ownsColumns) tr("Entfernt auch die zugehörigen FK-Spalten.", "Also removes the related FK columns.") else tr("Die FK-Spalten bleiben erhalten.", "The FK columns are kept."),
        style = MaterialTheme.typography.bodySmall,
    )
}

// ------------------------------------------------------------ Building blocks

@Composable
internal fun Title(text: String) {
    Text(text, style = MaterialTheme.typography.titleMedium)
    HorizontalDivider(Modifier.padding(vertical = 6.dp))
}

@Composable
internal fun HeaderCell(text: String, modifier: Modifier) =
    Text(text, modifier, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

@Composable
internal fun Labeled(label: String, content: @Composable () -> Unit) {
    Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(top = 6.dp, bottom = 2.dp))
    content()
}

/**
 * Compact input field (Material text fields are too tall for a column grid).
 * The field keeps its own text state; external model changes (e.g. undo) are picked up,
 * input goes to the model via [onChange].
 */
@Composable
internal fun CompactField(
    value: String,
    onChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    singleLine: Boolean = true,
    minLines: Int = 1,
    placeholder: String = "",
    color: Color = MaterialTheme.colorScheme.onSurface,
) {
    val state = rememberTextFieldState(value)
    val currentValue by rememberUpdatedState(value)
    val currentOnChange by rememberUpdatedState(onChange)
    LaunchedEffect(value) {
        if (state.text.toString() != value) state.setTextAndPlaceCursorAtEnd(value)
    }
    LaunchedEffect(state) {
        snapshotFlow { state.text.toString() }.collect { if (it != currentValue) currentOnChange(it) }
    }
    BasicTextField(
        state = state,
        modifier = modifier
            .background(MaterialTheme.colorScheme.surface, RoundedCornerShape(4.dp))
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(4.dp))
            .padding(horizontal = 6.dp, vertical = 4.dp),
        lineLimits = if (singleLine) TextFieldLineLimits.SingleLine else TextFieldLineLimits.MultiLine(minHeightInLines = minLines),
        textStyle = MaterialTheme.typography.bodyMedium.copy(color = color),
        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
        decorator = { inner ->
            Box {
                if (state.text.isEmpty() && placeholder.isNotEmpty()) {
                    Text(placeholder, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.outline)
                }
                inner()
            }
        },
    )
}

@Composable
internal fun SmallCheckbox(checked: Boolean, modifier: Modifier = Modifier, onChange: (Boolean) -> Unit) {
    CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides 0.dp) {
        Box(modifier, contentAlignment = Alignment.Center) {
            Checkbox(checked, onChange, Modifier.size(20.dp))
        }
    }
}

@Composable
internal fun <T> Choice(label: String, value: T, options: List<T>, text: (T) -> String, onSelect: (T) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.width(96.dp))
        Box {
            TextButton(onClick = { open = true }) { Text(text(value) + " ▾") }
            DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                options.forEach { option ->
                    DropdownMenuItem(text = { Text(text(option)) }, onClick = { open = false; onSelect(option) })
                }
            }
        }
    }
}

/** Drop-down list without a label, e.g. for columns in an index. */
@Composable
internal fun <T> Dropdown(text: String, options: List<T>, optionText: (T) -> String, modifier: Modifier = Modifier, onSelect: (T) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box(modifier) {
        Text(
            "$text ▾",
            Modifier.fillMaxWidth()
                .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(4.dp))
                .clickable { open = true }
                .padding(horizontal = 6.dp, vertical = 4.dp),
            style = MaterialTheme.typography.bodyMedium,
            maxLines = 1,
        )
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            options.forEach { option -> DropdownMenuItem(text = { Text(optionText(option)) }, onClick = { open = false; onSelect(option) }) }
        }
    }
}

/** Small text button for row actions (↑, ✕ …). */
@Composable
internal fun TinyButton(label: String, onClick: () -> Unit) {
    Text(
        label,
        Modifier.clickable(onClick = onClick).padding(horizontal = 5.dp, vertical = 2.dp),
        color = MaterialTheme.colorScheme.primary,
        style = MaterialTheme.typography.bodyMedium,
    )
}

@Composable
private fun Hint(text: String) {
    Text(
        text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error,
        modifier = Modifier.padding(top = 4.dp),
    )
}
