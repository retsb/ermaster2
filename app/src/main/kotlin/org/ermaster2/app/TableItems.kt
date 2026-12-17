package org.ermaster2.app

import org.ermaster2.dialect.DialectConfig
import org.ermaster2.dialect.TypeCheck
import org.ermaster2.model.tr
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import org.ermaster2.edit.DiagramEdits
import org.ermaster2.edit.DiagramEdits.moved
import org.ermaster2.model.CheckConstraint
import org.ermaster2.model.Index
import org.ermaster2.model.IndexColumn
import org.ermaster2.model.Table
import org.ermaster2.model.UniqueConstraint


/** Indexes, unique, check and free-text constraints and table options of a table. */
@Composable
internal fun TableItems(editor: EditorState, table: Table) {
    val tid = table.id
    fun expandNew(add: (org.ermaster2.model.Diagram) -> Pair<org.ermaster2.model.Diagram, String>) {
        var id: String? = null
        editor.edit { d -> add(d).also { id = it.second }.first }
        editor.expandedItemId = id
    }
    val focusedColumn = editor.focusedColumnId?.takeIf { table.column(it) != null }
    val examples = DialectConfig.of(editor.diagram.database).examples

    SectionHeader(tr("Indizes", "Indexes"), "+ Index") { expandNew { DiagramEdits.addIndex(it, tid, listOfNotNull(focusedColumn)) } }
    table.indexes.forEach { key(it.id) { IndexEditor(editor, table, it) } }

    SectionHeader(tr("Unique-Constraints", "Unique constraints"), "+ Unique") { expandNew { DiagramEdits.addUniqueConstraint(it, tid, listOfNotNull(focusedColumn)) } }
    table.uniqueConstraints.forEach { key(it.id) { UniqueEditor(editor, table, it) } }

    SectionHeader(tr("Check-Constraints", "Check constraints"), "+ Check") { expandNew { DiagramEdits.addCheckConstraint(it, tid) } }
    table.checkConstraints.forEach { key(it.id) { CheckEditor(editor, table, it) } }

    SectionHeader(tr("Freitext-Constraints", "Free-text constraints"), tr("+ Freitext", "+ Free text")) {
        editor.edit { DiagramEdits.updateTable(it, tid) { t -> t.copy(rawConstraints = t.rawConstraints + "") } }
    }
    table.rawConstraints.forEachIndexed { i, text ->
        key("raw$i") {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 2.dp)) {
                CompactField(
                    text,
                    { v -> editor.edit("$tid.raw$i") { DiagramEdits.updateTable(it, tid) { t -> t.copy(rawConstraints = t.rawConstraints.toMutableList().apply { set(i, v) }) } } },
                    Modifier.weight(1f), placeholder = examples.freeConstraint?.let { tr("z. B. $it", "e.g. $it") }.orEmpty(),
                )
                TinyButton("✕") {
                    editor.edit { DiagramEdits.updateTable(it, tid) { t -> t.copy(rawConstraints = t.rawConstraints.filterIndexed { j, _ -> j != i }) } }
                }
            }
        }
    }
    // free-text options only where the database has some beyond the check boxes (or the table already has them)
    if (examples.tableOptions != null || table.rawOptions.isNotBlank()) Labeled(tr("Tabellenoptionen", "Table options")) {
        CompactField(
            table.rawOptions, { v -> editor.edit("$tid.options") { DiagramEdits.updateTable(it, tid) { t -> t.copy(rawOptions = v) } } },
            Modifier.fillMaxWidth(), placeholder = examples.tableOptions?.let { tr("z. B. $it", "e.g. $it") }.orEmpty(),
        )
    }
}

@Composable
private fun SectionHeader(title: String, addLabel: String, onAdd: () -> Unit) {
    Spacer(Modifier.height(8.dp))
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(title, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
        TextButton(onClick = onAdd) { Text(addLabel) }
    }
}

/** Row with a summary; a click expands or collapses the editor. */
@Composable
private fun Expandable(editor: EditorState, id: String, summary: String, content: @Composable () -> Unit) {
    val expanded = editor.expandedItemId == id
    Column(
        Modifier.fillMaxWidth()
            .background(if (expanded) MaterialTheme.colorScheme.surfaceVariant else Color.Transparent, RoundedCornerShape(4.dp))
            .padding(2.dp)
    ) {
        Text(
            (if (expanded) "▾ " else "▸ ") + summary,
            Modifier.fillMaxWidth().clickable { editor.expandedItemId = if (expanded) null else id }.padding(vertical = 3.dp),
            style = MaterialTheme.typography.bodySmall,
        )
        if (expanded) Column(Modifier.padding(start = 12.dp, bottom = 4.dp)) { content() }
    }
}

private fun Table.columnName(id: String?) = id?.let { column(it)?.name } ?: "?"

// ------------------------------------------------------------ Index

/** Operator classes of [method] for a column of [type] (all of the method's for an expression, [type] `null`); empty without rules. */
internal fun operatorClasses(config: DialectConfig, method: String?, type: String?): List<String> {
    val types = config.indexMethods.rulesOf(method)?.types ?: return emptyList()
    val base = type?.let { (config.typeSystem.classify(it) as? TypeCheck.Known)?.base }
    return types[base]?.operatorClasses ?: types.values.flatMap { it.operatorClasses }.distinct()
}

@Composable
private fun IndexEditor(editor: EditorState, table: Table, index: Index) {
    val tid = table.id
    fun change(key: String, f: (Index) -> Index) = editor.edit("$tid.${index.id}.$key") { DiagramEdits.updateIndex(it, tid, index.id, f) }
    fun changeElement(i: Int, key: String, f: (IndexColumn) -> IndexColumn) =
        change("$i.$key") { it.copy(columns = it.columns.toMutableList().apply { set(i, f(get(i))) }) }

    val config = DialectConfig.of(editor.diagram.database)
    val features = config.features
    val opClasses = features.operatorClasses || index.columns.any { !it.operatorClass.isNullOrBlank() }
    val elements = index.columns.joinToString(", ") { c ->
        (c.expression?.let { "($it)" } ?: table.columnName(c.columnId)) + (c.operatorClass?.let { " $it" } ?: "") + if (c.descending) " DESC" else ""
    }
    val flags = listOfNotNull("UNIQUE".takeIf { index.unique }, index.method?.takeIf { it != DialectConfig.of(editor.diagram.database).indexMethods.default }, tr("partiell", "partial").takeIf { !index.where.isNullOrBlank() })
    Expandable(editor, index.id, "${index.name} (${elements.ifEmpty { tr("leer", "empty") }})" + if (flags.isEmpty()) "" else " – " + flags.joinToString(", ")) {
        Labeled("Name") { CompactField(index.name, { v -> change("name") { it.copy(name = v) } }, Modifier.fillMaxWidth()) }
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 6.dp)) {
            SmallCheckbox(index.unique, Modifier.width(24.dp)) { v -> change("unique") { it.copy(unique = v) } }
            Text("UNIQUE", style = MaterialTheme.typography.bodySmall)
            val methods = config.indexMethods
            if (methods.all.isNotEmpty() || index.method != null) {
                Spacer(Modifier.width(16.dp))
                Text(tr("Methode", "Method"), style = MaterialTheme.typography.labelSmall)
                Spacer(Modifier.width(6.dp))
                Dropdown(index.method ?: methods.default.orEmpty(), methods.all, { it }, Modifier.width(100.dp)) { m ->
                    change("method") { it.copy(method = m.takeIf { m != methods.default }) }
                }
            }
        }

        Labeled(
            if (opClasses) tr("Elemente (Spalte oder Ausdruck, Operator-Klasse, DESC)", "Elements (column or expression, operator class, DESC)")
            else tr("Elemente (Spalte oder Ausdruck, DESC)", "Elements (column or expression, DESC)"),
        ) {}
        index.columns.forEachIndexed { i, c ->
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 1.dp)) {
                if (c.expression != null) {
                    CompactField(c.expression.orEmpty(), { v -> changeElement(i, "expr") { it.copy(expression = v) } }, Modifier.weight(1.3f), placeholder = tr("Ausdruck, z. B. lower(name)", "Expression, e.g. lower(name)"))
                } else {
                    Dropdown(table.columnName(c.columnId), table.columns, { it.name }, Modifier.weight(1.3f)) { col ->
                        changeElement(i, "col") { it.copy(columnId = col.id) }
                    }
                }
                Spacer(Modifier.width(4.dp))
                if (opClasses) {
                    // operator classes the method offers for the column's type (pgvector: vector_l2_ops …)
                    val classes = operatorClasses(config, index.method, table.column(c.columnId ?: "")?.type?.takeIf { c.expression == null })
                    CompactField(
                        c.operatorClass.orEmpty(), { v -> changeElement(i, "opclass") { it.copy(operatorClass = v.ifBlank { null }) } }, Modifier.weight(1f),
                        placeholder = tr("Op.-Klasse", "Op. class"),
                        suggestions = if (classes.isEmpty()) null else { input -> classes.filter { input.trim().lowercase() in it && it != input.trim() } },
                        tag = "opclass-${index.id}-$i",
                    )
                }
                SmallCheckbox(c.descending, Modifier.width(24.dp)) { v -> changeElement(i, "desc") { it.copy(descending = v) } }
                TinyButton("↑") { editor.edit { d -> DiagramEdits.updateIndex(d, tid, index.id) { it.copy(columns = it.columns.moved(i, -1)) } } }
                TinyButton("✕") { editor.edit { d -> DiagramEdits.updateIndex(d, tid, index.id) { it.copy(columns = it.columns.filterIndexed { j, _ -> j != i }) } } }
            }
        }
        Row {
            TextButton(onClick = {
                val unused = table.columns.firstOrNull { col -> index.columns.none { it.columnId == col.id } } ?: table.columns.firstOrNull()
                if (unused != null) editor.edit { d -> DiagramEdits.updateIndex(d, tid, index.id) { it.copy(columns = it.columns + IndexColumn(unused.id)) } }
            }) { Text(tr("+ Spalte", "+ Column")) }
            TextButton(onClick = {
                editor.edit { d -> DiagramEdits.updateIndex(d, tid, index.id) { it.copy(columns = it.columns + IndexColumn(null, expression = "")) } }
            }) { Text(tr("+ Ausdruck", "+ Expression")) }
        }

        if (features.indexInclude || index.includeColumnIds.isNotEmpty()) Labeled(tr("INCLUDE (zusätzlich gespeicherte Spalten)", "INCLUDE (additionally stored columns)")) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                index.includeColumnIds.forEach { id ->
                    Text(table.columnName(id), style = MaterialTheme.typography.bodySmall)
                    TinyButton("✕") { change("include") { it.copy(includeColumnIds = it.includeColumnIds - id) } }
                }
                val candidates = table.columns.filter { it.id !in index.includeColumnIds }
                if (candidates.isNotEmpty()) {
                    Dropdown(tr("hinzufügen", "add"), candidates, { it.name }, Modifier.width(120.dp)) { col ->
                        change("include") { it.copy(includeColumnIds = it.includeColumnIds + col.id) }
                    }
                }
            }
        }
        if (features.partialIndexes || !index.where.isNullOrBlank()) Labeled(tr("WHERE (partieller Index)", "WHERE (partial index)")) {
            CompactField(index.where.orEmpty(), { v -> change("where") { it.copy(where = v.ifBlank { null }) } }, Modifier.fillMaxWidth(), placeholder = tr("keine Bedingung: ganze Tabelle", "no condition: whole table"))
        }
        if (features.indexOptions || index.options.isNotBlank()) Labeled(tr("Optionen (WITH)", "Options (WITH)")) {
            val example = config.indexMethods.rulesOf(index.method)?.example ?: config.examples.indexOptions
            CompactField(index.options, { v -> change("options") { it.copy(options = v) } }, Modifier.fillMaxWidth(), placeholder = example?.let { tr("z. B. $it", "e.g. $it") }.orEmpty(), tag = "index-options-${index.id}")
        }
        // what the model check finds in this index, e.g. a pgvector index without operator class
        val prefix = "Index ${index.name.ifBlank { "?" }} (${table.name}): "
        editor.issues.filter { it.elementId == tid && it.message.startsWith(prefix) }.forEach { issue ->
            Text(
                (if (issue.isError) "✖ " else "⚠ ") + issue.message.removePrefix(prefix), style = MaterialTheme.typography.bodySmall,
                color = if (issue.isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp).testTag("index-issue"),
            )
        }
        if (index.unique && (features.nullsNotDistinct || index.nullsNotDistinct)) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 4.dp)) {
                SmallCheckbox(index.nullsNotDistinct, Modifier.width(24.dp)) { v -> change("nnd") { it.copy(nullsNotDistinct = v) } }
                Text(tr("NULLS NOT DISTINCT (NULL-Werte gelten als gleich)", "NULLS NOT DISTINCT (NULL values count as equal)"), style = MaterialTheme.typography.bodySmall)
            }
        }
        Labeled(tr("Kommentar", "Comment")) {
            CompactField(index.comment, { v -> change("comment") { it.copy(comment = v) } }, Modifier.fillMaxWidth())
        }
        TextButton(onClick = { editor.edit { DiagramEdits.deleteTableItem(it, tid, index.id) } }) { Text(tr("Index löschen", "Delete index")) }
    }
}

// ------------------------------------------------------------ Unique and check

@Composable
private fun UniqueEditor(editor: EditorState, table: Table, u: UniqueConstraint) {
    val tid = table.id
    fun change(key: String, f: (UniqueConstraint) -> UniqueConstraint) =
        editor.edit("$tid.${u.id}.$key") { DiagramEdits.updateUniqueConstraint(it, tid, u.id, f) }

    val summary = (u.name?.let { "$it: " } ?: "") + "UNIQUE (" + u.columnIds.joinToString(", ") { table.columnName(it) } + ")" +
        (if (u.deferrable) " DEFERRABLE" else "")
    Expandable(editor, u.id, summary) {
        Labeled("Name") {
            CompactField(u.name.orEmpty(), { v -> change("name") { it.copy(name = v.ifBlank { null }) } }, Modifier.fillMaxWidth(), placeholder = tr("von der Datenbank vergeben", "assigned by the database"))
        }
        Labeled(tr("Spalten", "Columns")) {}
        u.columnIds.forEachIndexed { i, id ->
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 1.dp)) {
                Dropdown(table.columnName(id), table.columns, { it.name }, Modifier.weight(1f)) { col ->
                    change("col$i") { it.copy(columnIds = it.columnIds.toMutableList().apply { set(i, col.id) }) }
                }
                TinyButton("↑") { editor.edit { d -> DiagramEdits.updateUniqueConstraint(d, tid, u.id) { it.copy(columnIds = it.columnIds.moved(i, -1)) } } }
                TinyButton("✕") { editor.edit { d -> DiagramEdits.updateUniqueConstraint(d, tid, u.id) { it.copy(columnIds = it.columnIds.filterIndexed { j, _ -> j != i }) } } }
            }
        }
        TextButton(onClick = {
            val unused = table.columns.firstOrNull { it.id !in u.columnIds }
            if (unused != null) editor.edit { d -> DiagramEdits.updateUniqueConstraint(d, tid, u.id) { it.copy(columnIds = it.columnIds + unused.id) } }
        }) { Text(tr("+ Spalte", "+ Column")) }
        val features = DialectConfig.of(editor.diagram.database).features
        if (features.nullsNotDistinct || u.nullsNotDistinct) {
            CheckRow(tr("NULLS NOT DISTINCT (NULL-Werte gelten als gleich)", "NULLS NOT DISTINCT (NULL values count as equal)"), u.nullsNotDistinct) { v -> change("nnd") { it.copy(nullsNotDistinct = v) } }
        }
        if (features.deferrableUnique || u.deferrable) {
            CheckRow("DEFERRABLE", u.deferrable) { v -> change("def") { it.copy(deferrable = v, initiallyDeferred = v && it.initiallyDeferred) } }
        }
        if (u.deferrable) CheckRow(tr("INITIALLY DEFERRED (erst am Ende der Transaktion prüfen)", "INITIALLY DEFERRED (check at the end of the transaction)"), u.initiallyDeferred) { v -> change("idef") { it.copy(initiallyDeferred = v) } }
        TextButton(onClick = { editor.edit { DiagramEdits.deleteTableItem(it, tid, u.id) } }) { Text(tr("Constraint löschen", "Delete constraint")) }
    }
}

@Composable
private fun CheckEditor(editor: EditorState, table: Table, c: CheckConstraint) {
    val tid = table.id
    fun change(key: String, f: (CheckConstraint) -> CheckConstraint) =
        editor.edit("$tid.${c.id}.$key") { DiagramEdits.updateCheckConstraint(it, tid, c.id, f) }

    Expandable(editor, c.id, (c.name?.let { "$it: " } ?: "") + "CHECK (${c.expression.ifBlank { "…" }})") {
        Labeled("Name") {
            CompactField(c.name.orEmpty(), { v -> change("name") { it.copy(name = v.ifBlank { null }) } }, Modifier.fillMaxWidth(), placeholder = tr("von der Datenbank vergeben", "assigned by the database"))
        }
        Labeled(tr("Bedingung", "Condition")) {
            CompactField(c.expression, { v -> change("expr") { it.copy(expression = v) } }, Modifier.fillMaxWidth(), singleLine = false, minLines = 2, placeholder = tr("z. B. price >= 0", "e.g. price >= 0"))
        }
        TextButton(onClick = { editor.edit { DiagramEdits.deleteTableItem(it, tid, c.id) } }) { Text(tr("Constraint löschen", "Delete constraint")) }
    }
}

@Composable
private fun CheckRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 4.dp)) {
        SmallCheckbox(checked, Modifier.width(24.dp), onChange)
        Text(label, style = MaterialTheme.typography.bodySmall)
    }
}
