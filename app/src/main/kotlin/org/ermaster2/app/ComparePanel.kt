package org.ermaster2.app

import androidx.compose.foundation.VerticalScrollbar
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollbarAdapter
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.ermaster2.dialect.DialectConfig
import org.ermaster2.dialect.ViewColumns
import org.ermaster2.dialects.Dialects
import org.ermaster2.edit.DiagramValidator
import org.ermaster2.edit.SchemaDiff
import org.ermaster2.edit.SchemaElement
import org.ermaster2.edit.SchemaProperty
import org.ermaster2.format.NativeFormat
import org.ermaster2.format.read
import org.ermaster2.model.Database
import org.ermaster2.model.Diagram
import org.ermaster2.model.Texts
import org.ermaster2.model.Txt
import java.awt.Toolkit
import java.awt.datatransfer.StringSelection
import java.nio.file.Path
import java.time.LocalTime
import java.time.format.DateTimeFormatter

/** Another version of the open model, read from [file]; [repaired] counts the problems found on loading. Without a file it is the state at [since], kept in memory only. */
internal class OlderVersion(val file: Path?, val diagram: Diagram, val repaired: Int = 0, private val since: LocalTime = LocalTime.now()) {
    /** State of the model whose script was saved or copied. */
    var scriptTaken: Diagram? = null

    val title: String get() = file?.let { Txt.compare.title(older = it.fileName.toString()) } ?: Txt.compare.trackedTitle(time = time)

    fun scriptTitle(name: String): String =
        file?.let { Txt.compare.scriptTitle(older = it.fileName.toString(), name = name) } ?: Txt.compare.trackedScriptTitle(time = time, name = name)

    private val time get() = since.format(DateTimeFormatter.ofPattern("HH:mm"))

    /** Whether the way from the state in memory to [current] would be lost with it. */
    fun wouldLose(current: Diagram): Boolean {
        if (file != null || current.database != diagram.database) return false
        fun differs(from: Diagram) = !SchemaDiff.of(from, current).isEmpty
        // what does not reach the script, such as positions, does not make a saved one outdated
        val upToDate = scriptTaken?.let { it.database == current.database && it.exportOptions == current.exportOptions && !differs(it) } == true
        return !upToDate && differs(diagram)
    }

    companion object {
        /** The model as it is now, to follow what changes from here on. */
        fun now(diagram: Diagram) = OlderVersion(null, diagram)

        /** Throws with a message for the user if the file cannot be read or is for another database than [database]. */
        fun read(file: Path, database: Database): OlderVersion {
            val result = DiagramValidator.repair(NativeFormat.read(file))
            require(result.diagram.database == database) {
                Txt.compare.otherDatabase(older = DialectConfig.of(result.diagram.database).name, open = DialectConfig.of(database).name)
            }
            return OlderVersion(file, ViewColumns.refresh(result.diagram), result.problems.size)
        }
    }
}

/** The script that leads from [older] to the open model, to read, copy and save. */
@Composable
internal fun MigrationDialog(editor: EditorState, older: OlderVersion, onSave: (sql: String, owner: java.awt.Window) -> Unit, onClose: () -> Unit) {
    AppDialog(older.scriptTitle(editor.name), 900.dp, 720.dp, onClose) {
        MigrationPanel(editor, older, { onSave(it, window) }, onClose)
    }
}

@Composable
internal fun MigrationPanel(editor: EditorState, older: OlderVersion, onSave: (String) -> Unit, onClose: () -> Unit) {
    val diagram = editor.diagram
    // the language is a key: the headings and hints of the script are translated
    val sql = remember(diagram, older, Texts.language) { Dialects.migration(diagram.database)?.generate(older.diagram, diagram).orEmpty() }
    var copied by remember(sql) { mutableStateOf(false) }

    DialogBody("migration", scroll = false, footer = {
        DialogFooter(onClose, Txt.common.close, start = {
            if (editor.unsavedContent) HintText(isError = false, Txt.compare.unsaved)
        }) {
            OutlinedButton(onClick = {
                Toolkit.getDefaultToolkit().systemClipboard.setContents(StringSelection(sql), null)
                copied = true
                older.scriptTaken = diagram
            }) { Text(if (copied) Txt.sqlExportDialog.copied else Txt.sqlExportDialog.copyClipboard) }
            Button(onClick = { onSave(sql) }) { Text(Txt.sqlExportDialog.save) }
        }
    }) {
        HintText(isError = false, Txt.compare.draft)
        Spacer(Modifier.height(8.dp))
        SqlPreview(sql, diagram.database, Modifier.weight(1f).fillMaxWidth(), "migration-preview")
    }
}

/** A line of the list: a change and the table it is in, if any. */
private class ChangeLine(val change: SchemaDiff.Change, val parent: SchemaDiff.Change?)

/** What changed in the open model since [EditorState.comparison]; stays beside the canvas while editing goes on and follows the changes. */
@Composable
internal fun ComparePanel(editor: EditorState, older: OlderVersion, modifier: Modifier, onShowScript: () -> Unit, onClose: () -> Unit) {
    val diagram = editor.diagram
    val diff = remember(diagram, older) { SchemaDiff.of(older.diagram, diagram) }
    val lines = remember(diff) { diff.changes.flatMap { c -> listOf(ChangeLine(c, null)) + c.children.map { ChangeLine(it, c) } } }
    Column(modifier.testTag("compare").padding(start = 12.dp, top = 8.dp, bottom = 8.dp)) {
        Row(Modifier.fillMaxWidth().padding(end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(older.title, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
            ActionIcon(RowAction.REMOVE, Txt.common.close) { onClose(); editor.focusCanvas() }
        }
        Column(Modifier.padding(end = 12.dp)) {
            Text(if (diff.isEmpty) Txt.compare.none else Txt.compare.count(count = diff.count), Modifier.testTag("compare-count"), style = MaterialTheme.typography.bodyMedium)
            if (!diff.isEmpty) Text(Txt.compare.legend, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (older.file == null) Text(Txt.compare.trackedHint, Modifier.padding(top = 6.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (older.repaired > 0) HintText(isError = false, Txt.compare.repaired(count = older.repaired), Modifier.padding(top = 6.dp))
            if (diff.byNameOnly) HintText(isError = false, Txt.compare.byNameOnly, Modifier.padding(top = 6.dp))
        }
        Spacer(Modifier.height(8.dp))
        ChangeList(editor, lines, Modifier.weight(1f))
        if (!diff.isEmpty && Dialects.migration(diagram.database) != null) {
            OutlinedButton(onClick = onShowScript, Modifier.padding(top = 8.dp)) { Text(Txt.compare.showScript) }
        }
    }
}

@Composable
private fun ChangeList(editor: EditorState, lines: List<ChangeLine>, modifier: Modifier) {
    val state = rememberLazyListState()
    Box(modifier.fillMaxWidth()) {
        LazyColumn(Modifier.fillMaxSize().padding(end = 12.dp).testTag("compare-list"), state) { items(lines) { ChangeRow(editor, it) } }
        if (state.canScrollForward || state.canScrollBackward) VerticalScrollbar(rememberScrollbarAdapter(state), Modifier.align(Alignment.CenterEnd).fillMaxHeight())
    }
}

/** A click leads to the element; what was removed leads to the table it was in, if that is still there. */
@Composable
private fun ChangeRow(editor: EditorState, line: ChangeLine) {
    val change = line.change
    val show = showing(editor, line)
    Row(
        Modifier.fillMaxWidth().then(if (show == null) Modifier else Modifier.clickable(onClick = show))
            .padding(start = if (line.parent == null) 0.dp else 20.dp, top = 3.dp, bottom = 3.dp),
        Arrangement.spacedBy(6.dp),
    ) {
        Text(
            when (change.kind) { SchemaDiff.Kind.ADDED -> "+"; SchemaDiff.Kind.REMOVED -> "−"; SchemaDiff.Kind.CHANGED -> "~" },
            Modifier.width(12.dp), style = MaterialTheme.typography.bodyMedium, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold,
        )
        Column {
            Text(elementText(change), style = MaterialTheme.typography.bodyMedium, color = if (show == null) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.primary)
            change.details.flatMap { detailLines(change, it) }.forEach {
                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 3, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/** What a click does; `null` if nothing of it is in the model any more. */
private fun showing(editor: EditorState, line: ChangeLine): (() -> Unit)? {
    val (change, parent) = line.change to line.parent
    val present = change.kind != SchemaDiff.Kind.REMOVED
    return when {
        parent != null -> parent.id?.let { table -> { editor.showPart(table, change.id.takeIf { present }) } }
        change.element == SchemaElement.MODEL || change.element == SchemaElement.EXTENSION -> { { if (editor.propertiesInDialogs) editor.openDialog(emptySet()) else editor.showOverview() } }
        present -> change.id?.let { id -> { editor.showPart(id, null) } }
        else -> null
    }
}

private fun elementText(c: SchemaDiff.Change): String {
    val name = oneLine(c.name)
    val t = Txt.compare
    return when (c.element) {
        SchemaElement.MODEL -> t.model
        SchemaElement.TABLE -> t.table(name = name)
        SchemaElement.VIEW -> t.view(name = name)
        SchemaElement.COLUMN -> t.column(name = name)
        SchemaElement.PRIMARY_KEY -> t.primaryKey(name = name)
        SchemaElement.UNIQUE -> t.unique(name = name)
        SchemaElement.CHECK -> t.check(name = name)
        SchemaElement.CONSTRAINT -> t.constraint(name = name)
        SchemaElement.INDEX -> t.index(name = name)
        SchemaElement.POLICY -> t.policy(name = name)
        SchemaElement.RELATIONSHIP -> t.relationship(name = name)
        SchemaElement.EXTENSION -> t.extension(name = name)
        SchemaElement.OWN_SQL -> t.ownSql(name = name)
    }
}

private fun propertyText(p: SchemaProperty): String {
    val t = Txt.compare
    return when (p) {
        SchemaProperty.NAME -> t.propertyName
        SchemaProperty.SCHEMA -> t.propertySchema
        SchemaProperty.TYPE -> t.propertyType
        SchemaProperty.NOT_NULL -> "NOT NULL"
        SchemaProperty.DEFAULT -> t.propertyDefault
        SchemaProperty.IDENTITY -> "IDENTITY"
        SchemaProperty.COLLATION -> t.propertyCollation
        SchemaProperty.CONSTRAINT -> t.propertyConstraint
        SchemaProperty.COLUMNS -> t.propertyColumns
        SchemaProperty.COLUMN_ORDER -> t.propertyColumnOrder
        SchemaProperty.INCLUDE -> "INCLUDE"
        SchemaProperty.METHOD -> t.propertyMethod
        SchemaProperty.UNIQUE -> "UNIQUE"
        SchemaProperty.WHERE -> "WHERE"
        SchemaProperty.OPTIONS -> t.propertyOptions
        SchemaProperty.NULLS_NOT_DISTINCT -> "NULLS NOT DISTINCT"
        SchemaProperty.DEFERRABLE -> "DEFERRABLE"
        SchemaProperty.INITIALLY_DEFERRED -> "INITIALLY DEFERRED"
        SchemaProperty.EXPRESSION -> t.propertyExpression
        SchemaProperty.STRICT -> "STRICT"
        SchemaProperty.WITHOUT_ROWID -> "WITHOUT ROWID"
        SchemaProperty.ROW_SECURITY -> "ROW LEVEL SECURITY"
        SchemaProperty.ROW_SECURITY_FORCED -> "FORCE ROW LEVEL SECURITY"
        SchemaProperty.COMMAND -> t.propertyCommand
        SchemaProperty.ROLES -> t.propertyRoles
        SchemaProperty.RESTRICTIVE -> "RESTRICTIVE"
        SchemaProperty.USING -> "USING"
        SchemaProperty.WITH_CHECK -> "WITH CHECK"
        SchemaProperty.CHILD_TABLE -> t.propertyChildTable
        SchemaProperty.PARENT_TABLE -> t.propertyParentTable
        SchemaProperty.ON_UPDATE -> "ON UPDATE"
        SchemaProperty.ON_DELETE -> "ON DELETE"
        SchemaProperty.QUERY -> t.propertyQuery
        SchemaProperty.MATERIALIZED -> t.propertyMaterialized
        SchemaProperty.SECURITY_INVOKER -> "security_invoker"
        SchemaProperty.SQL -> "SQL"
        SchemaProperty.POSITION -> t.propertyPosition
        SchemaProperty.DEFAULT_SCHEMA -> t.propertyDefaultSchema
        SchemaProperty.OWN_SQL_ORDER -> t.propertyOwnSqlOrder
        SchemaProperty.COMMENT -> t.propertyComment
    }
}

/** The lines below the element; none for what its first line says already. */
private fun detailLines(c: SchemaDiff.Change, d: SchemaDiff.Detail): List<String> {
    val t = Txt.compare
    val property = propertyText(d.property)
    val long = d.property == SchemaProperty.QUERY || d.property == SchemaProperty.SQL
    fun value(text: String) = when {
        d.property.flag -> if (text.isEmpty()) t.no else t.yes
        d.property == SchemaProperty.POSITION -> when (text) {
            "before_tables" -> t.beforeTables
            "before_views" -> t.beforeViews
            "at_end" -> t.atEnd
            else -> text
        }
        text.isEmpty() -> t.nothing
        else -> oneLine(text)
    }
    if (c.kind == SchemaDiff.Kind.CHANGED) {
        val before = value(d.before)
        val after = value(d.after)
        return when {
            long -> listOf(t.changed(property = property))
            // each on its own: a long old value would push the new one out of the row
            before.length + after.length > ONE_LINE -> fromDifference(before, after).let { (a, b) -> listOf(t.changed(property = property), "− $a", "+ $b") }
            else -> listOf(t.fromTo(property = property, before = before, after = after))
        }
    }
    val text = d.before + d.after
    return when {
        long || d.property == SchemaProperty.NAME || d.property == SchemaProperty.SCHEMA -> emptyList()
        // what has no name is called after its content
        (d.property == SchemaProperty.COLUMNS || d.property == SchemaProperty.EXPRESSION) && text == c.name && c.details.none { it.property == SchemaProperty.NAME } -> emptyList()
        d.property.flag -> listOf(property)
        else -> listOf(t.value(property = property, value = value(text)))
    }
}

/** Characters of the old and the new value together that stand in one text. */
private const val ONE_LINE = 50

/** Two long values without most of the beginning they share, so that the difference is in view. */
private fun fromDifference(before: String, after: String): Pair<String, String> {
    val skipped = before.commonPrefixWith(after).length - 20
    return if (skipped < 20) before to after else "…${before.drop(skipped)}" to "…${after.drop(skipped)}"
}

private fun oneLine(text: String) = text.trim().replace(Regex("""\s*\n\s*"""), " ")
