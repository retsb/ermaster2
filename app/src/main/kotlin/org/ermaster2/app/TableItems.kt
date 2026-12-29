package org.ermaster2.app

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import org.ermaster2.dialect.DialectConfig
import org.ermaster2.dialect.TypeCheck
import org.ermaster2.edit.DiagramEdits
import org.ermaster2.edit.DiagramEdits.moved
import org.ermaster2.model.CheckConstraint
import org.ermaster2.model.Diagram
import org.ermaster2.model.Index
import org.ermaster2.model.IndexColumn
import org.ermaster2.model.Policy
import org.ermaster2.model.PolicyCommand
import org.ermaster2.model.RowSecurity
import org.ermaster2.model.Table
import org.ermaster2.model.Txt
import org.ermaster2.model.UniqueConstraint

/** Indexes, unique, check and free-text constraints and table options of a table. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun TableItems(editor: EditorState, table: Table) {
    val tid = table.id
    val examples = DialectConfig.of(editor.diagram.database).examples

    // sections without content take no row of their own: their buttons share one below
    val adds = TableItemAdds(editor, table)
    val addIndex = adds::index
    val addUnique = adds::unique
    val addCheck = adds::check
    val addPolicy = adds::policy
    val policies = table.rowSecurity.policies
    val offersPolicies = DialectConfig.of(editor.diagram.database).features.rowSecurity
    val addFreeText = adds::freeText

    SectionHeader(Txt.common.indexes, table.indexes.size, Txt.tableItems.addIndex, addIndex)
    table.indexes.forEach { key(it.id) { IndexEditor(editor, table, it) } }

    SectionHeader(Txt.tableItems.uniqueConstraints, table.uniqueConstraints.size, Txt.tableItems.addUnique, addUnique)
    table.uniqueConstraints.forEach { key(it.id) { UniqueEditor(editor, table, it) } }

    SectionHeader(Txt.tableItems.checkConstraints, table.checkConstraints.size, Txt.tableItems.addCheck, addCheck)
    table.checkConstraints.forEach { key(it.id) { CheckEditor(editor, table, it) } }

    SectionHeader(Txt.tableItems.freeTextConstraints, table.rawConstraints.size, Txt.tableItems.freeText, addFreeText)
    table.rawConstraints.forEachIndexed { i, text ->
        key("raw$i") {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 2.dp)) {
                CompactField(
                    text,
                    { v -> editor.edit("$tid.raw$i") { DiagramEdits.updateTable(it, tid) { t -> t.copy(rawConstraints = t.rawConstraints.toMutableList().apply { set(i, v) }) } } },
                    Modifier.weight(1f), placeholder = examples.freeConstraint?.let { Txt.tableItems.example(example = it) }.orEmpty(), outputTransformation = sqlColors(editor),
                )
                ActionIcon(RowAction.REMOVE, Txt.propertiesPanel.remove) {
                    editor.edit { DiagramEdits.updateTable(it, tid) { t -> t.copy(rawConstraints = t.rawConstraints.filterIndexed { j, _ -> j != i }) } }
                    editor.focusCanvas()
                }
            }
        }
    }
    // the switches also without policies: row-level security alone locks everybody but the owner out
    if (table.rowSecurity != RowSecurity()) RowSecuritySection(editor, table, addPolicy)

    val empty = listOfNotNull(
        (Txt.tableItems.addIndex to addIndex).takeIf { table.indexes.isEmpty() },
        (Txt.tableItems.addUnique to addUnique).takeIf { table.uniqueConstraints.isEmpty() },
        (Txt.tableItems.addCheck to addCheck).takeIf { table.checkConstraints.isEmpty() },
        (Txt.tableItems.freeText to addFreeText).takeIf { table.rawConstraints.isEmpty() },
        (Txt.tableItems.addPolicy to addPolicy).takeIf { offersPolicies && policies.isEmpty() && table.rowSecurity == RowSecurity() },
    )
    if (empty.isNotEmpty()) FlowRow(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        empty.forEach { (label, add) -> TinyButton(label, add) }
    }
    TableOptionsField(editor, table)
}

@Composable
internal fun TableOptionsField(editor: EditorState, table: Table) {
    val tid = table.id
    val examples = DialectConfig.of(editor.diagram.database).examples
    // free-text options only where the database has some beyond the check boxes (or the table already has them)
    if (examples.tableOptions != null || table.rawOptions.isNotBlank()) Labeled(Txt.tableItems.tableOptions) {
        CompactField(
            table.rawOptions, { v -> editor.edit("$tid.options") { DiagramEdits.updateTable(it, tid) { t -> t.copy(rawOptions = v) } } },
            Modifier.fillMaxWidth(), placeholder = examples.tableOptions?.let { Txt.tableItems.example(example = it) }.orEmpty(), outputTransformation = sqlColors(editor),
        )
    }
}

/** Adds an index, a constraint or a policy to [table] and shows it; indexes and unique constraints begin with the selected column. */
internal class TableItemAdds(private val editor: EditorState, private val table: Table) {
    private val column get() = listOfNotNull(editor.focusedColumnId?.takeIf { table.column(it) != null })

    private fun add(edit: (Diagram) -> Pair<Diagram, String>) {
        var id: String? = null
        editor.edit { d -> edit(d).also { id = it.second }.first }
        editor.expandedItemId = id
        editor.focusCanvas()
    }

    fun index() = add { DiagramEdits.addIndex(it, table.id, column) }
    fun unique() = add { DiagramEdits.addUniqueConstraint(it, table.id, column) }
    fun check() = add { DiagramEdits.addCheckConstraint(it, table.id) }
    fun policy() = add { DiagramEdits.addPolicy(it, table.id) }

    /** The panel shows all free texts, nothing to expand there. */
    fun freeText() {
        val open = editor.expandedItemId
        add { d -> DiagramEdits.updateTable(d, table.id) { it.copy(rawConstraints = it.rawConstraints + "") } to freeTextId(table.rawConstraints.size) }
        if (editor.dialog == null) editor.expandedItemId = open
    }
}

/** Stands for a free-text constraint, which has no ID, in [EditorState.expandedItemId]. */
internal fun freeTextId(position: Int) = "raw$position"

@Composable
private fun SectionHeader(title: String, count: Int, addLabel: String, onAdd: () -> Unit) {
    if (count == 0) return
    Spacer(Modifier.height(8.dp))
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(Txt.tableItems.sectionCount(title = title, count = count), style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
        TextButton(onClick = onAdd) { Text(addLabel) }
    }
}

/** Row with a summary; a click expands or collapses the editor. */
@Composable
private fun Expandable(editor: EditorState, id: String, summary: String, content: @Composable () -> Unit) {
    val expanded = editor.expandedItemId == id
    Column(
        Modifier.fillMaxWidth().scrollTarget(editor, id)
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

internal fun Table.columnName(id: String?) = id?.let { column(it)?.name } ?: "?"

// ------------------------------------------------------------ Index

/** Operator classes of [method] for a column of [type] (all of the method's for an expression, [type] `null`); empty without rules. */
internal fun operatorClasses(config: DialectConfig, method: String?, type: String?): List<String> {
    val types = config.indexMethods.rulesOf(method)?.types ?: return emptyList()
    val base = type?.let { (config.typeSystem.classify(it) as? TypeCheck.Known)?.base }
    return types[base]?.operatorClasses ?: types.values.flatMap { it.operatorClasses }.distinct()
}

@Composable
private fun IndexEditor(editor: EditorState, table: Table, index: Index) =
    Expandable(editor, index.id, indexSummary(editor, table, index)) { IndexFields(editor, table, index) }

internal fun indexSummary(editor: EditorState, table: Table, index: Index): String {
    val elements = index.columns.joinToString(", ") { c ->
        (c.expression?.let { "($it)" } ?: table.columnName(c.columnId)) + (c.operatorClass?.let { " $it" } ?: "") + if (c.descending) " DESC" else ""
    }
    val flags = listOfNotNull("UNIQUE".takeIf { index.unique }, index.method?.takeIf { it != DialectConfig.of(editor.diagram.database).indexMethods.default }, Txt.tableItems.partial.takeIf { !index.where.isNullOrBlank() })
    return "${index.name} (${elements.ifEmpty { Txt.tableItems.empty }})" + if (flags.isEmpty()) "" else " – " + flags.joinToString(", ")
}

@Composable
internal fun IndexFields(editor: EditorState, table: Table, index: Index) {
    val tid = table.id
    fun change(key: String, f: (Index) -> Index) = editor.edit("$tid.${index.id}.$key") { DiagramEdits.updateIndex(it, tid, index.id, f) }
    fun changeElement(i: Int, key: String, f: (IndexColumn) -> IndexColumn) =
        change("$i.$key") { it.copy(columns = it.columns.toMutableList().apply { set(i, f(get(i))) }) }

    val config = DialectConfig.of(editor.diagram.database)
    val features = config.features
    val opClasses = features.operatorClasses || index.columns.any { !it.operatorClass.isNullOrBlank() }
    Labeled(Txt.common.name) { CompactField(index.name, { v -> change("name") { it.copy(name = v) } }, Modifier.fillMaxWidth()) }
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 6.dp)) {
        SmallCheckbox(index.unique, Modifier.width(24.dp)) { v -> change("unique") { it.copy(unique = v) } }
        Text("UNIQUE", style = MaterialTheme.typography.bodySmall)
        val methods = config.indexMethods
        if (methods.all.isNotEmpty() || index.method != null) {
            Spacer(Modifier.width(16.dp))
            Text(Txt.tableItems.method, style = MaterialTheme.typography.bodySmall)
            Spacer(Modifier.width(6.dp))
            Dropdown(index.method ?: methods.default.orEmpty(), methods.all, { it }, Modifier.width(100.dp)) { m ->
                change("method") { it.copy(method = m.takeIf { m != methods.default }) }
            }
        }
    }

    Labeled(
        if (opClasses) Txt.tableItems.elementsColumnExpressionOperatorClass
        else Txt.tableItems.elementsColumnExpressionDesc,
    ) {}
    index.columns.forEachIndexed { i, c ->
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 1.dp)) {
            if (c.expression != null) {
                CompactField(c.expression.orEmpty(), { v -> changeElement(i, "expr") { it.copy(expression = v) } }, Modifier.weight(1.3f), placeholder = Txt.tableItems.expressionEGLowerName, outputTransformation = sqlColors(editor))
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
                    placeholder = Txt.tableItems.opClass,
                    suggestions = if (classes.isEmpty()) null else { input -> classes.filter { input.trim().lowercase() in it && it != input.trim() } },
                    tag = "opclass-${index.id}-$i",
                )
            }
            Tooltip(Txt.tableItems.descTooltip) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    SmallCheckbox(c.descending, Modifier.width(24.dp)) { v -> changeElement(i, "desc") { it.copy(descending = v) } }
                    Text("DESC", style = MaterialTheme.typography.bodySmall)
                }
            }
            ActionIcon(RowAction.UP, Txt.propertiesPanel.up, enabled = i > 0) { editor.edit { d -> DiagramEdits.updateIndex(d, tid, index.id) { it.copy(columns = it.columns.moved(i, -1)) } } }
            ActionIcon(RowAction.REMOVE, Txt.propertiesPanel.remove) { editor.edit { d -> DiagramEdits.updateIndex(d, tid, index.id) { it.copy(columns = it.columns.filterIndexed { j, _ -> j != i }) } }; editor.focusCanvas() }
        }
    }
    Row {
        TextButton(onClick = {
            val unused = table.columns.firstOrNull { col -> index.columns.none { it.columnId == col.id } } ?: table.columns.firstOrNull()
            if (unused != null) editor.edit { d -> DiagramEdits.updateIndex(d, tid, index.id) { it.copy(columns = it.columns + IndexColumn(unused.id)) } }
        }) { Text(Txt.common.addColumn) }
        TextButton(onClick = {
            editor.edit { d -> DiagramEdits.updateIndex(d, tid, index.id) { it.copy(columns = it.columns + IndexColumn(null, expression = "")) } }
        }) { Text(Txt.tableItems.expression) }
    }

    if (features.indexInclude || index.includeColumnIds.isNotEmpty()) Labeled(Txt.tableItems.includeAdditionallyStoredColumns) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            index.includeColumnIds.forEach { id ->
                Text(table.columnName(id), style = MaterialTheme.typography.bodySmall)
                ActionIcon(RowAction.REMOVE, Txt.propertiesPanel.remove) { change("include") { it.copy(includeColumnIds = it.includeColumnIds - id) }; editor.focusCanvas() }
            }
            val candidates = table.columns.filter { it.id !in index.includeColumnIds }
            if (candidates.isNotEmpty()) {
                Dropdown(Txt.tableItems.addInclude, candidates, { it.name }, Modifier.width(120.dp)) { col ->
                    change("include") { it.copy(includeColumnIds = it.includeColumnIds + col.id) }
                }
            }
        }
    }
    if (features.partialIndexes || !index.where.isNullOrBlank()) Labeled(Txt.tableItems.wherePartialIndex) {
        CompactField(index.where.orEmpty(), { v -> change("where") { it.copy(where = v.ifBlank { null }) } }, Modifier.fillMaxWidth(), placeholder = Txt.tableItems.noConditionWholeTable, outputTransformation = sqlColors(editor))
    }
    if (features.indexOptions || index.options.isNotBlank()) Labeled(Txt.tableItems.options) {
        val example = config.indexMethods.rulesOf(index.method)?.example ?: config.examples.indexOptions
        CompactField(index.options, { v -> change("options") { it.copy(options = v) } }, Modifier.fillMaxWidth(), placeholder = example?.let { Txt.tableItems.example(example = it) }.orEmpty(), tag = "index-options-${index.id}")
    }
    // what the model check finds in this index, e.g. a pgvector index without operator class
    val prefix = Txt.modelCheck.subjectProblem(what = Txt.common.indexOfTable(name = index.name.ifBlank { "?" }, table = table.name), text = "")
    editor.issues.filter { it.elementId == tid && it.message.startsWith(prefix) }.forEach { issue ->
        HintText(issue.isError, issue.message.removePrefix(prefix), Modifier.padding(top = 4.dp).testTag("index-issue"))
    }
    if (index.unique && (features.nullsNotDistinct || index.nullsNotDistinct)) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 4.dp)) {
            SmallCheckbox(index.nullsNotDistinct, Modifier.width(24.dp)) { v -> change("nnd") { it.copy(nullsNotDistinct = v) } }
            Text(Txt.tableItems.nullsNotDistinctNullValues, style = MaterialTheme.typography.bodySmall)
        }
    }
    Labeled(Txt.common.comment) {
        CompactField(index.comment, { v -> change("comment") { it.copy(comment = v) } }, Modifier.fillMaxWidth())
    }
    TextButton(onClick = { editor.edit { DiagramEdits.deleteTableItem(it, tid, index.id) }; editor.focusCanvas() }) { Text(Txt.tableItems.deleteIndex) }
}

// ------------------------------------------------------------ Unique and check

@Composable
private fun UniqueEditor(editor: EditorState, table: Table, u: UniqueConstraint) =
    Expandable(editor, u.id, uniqueSummary(table, u)) { UniqueFields(editor, table, u) }

internal fun uniqueSummary(table: Table, u: UniqueConstraint): String =
    (u.name?.let { "$it: " } ?: "") + "UNIQUE (" + u.columnIds.joinToString(", ") { table.columnName(it) } + ")" + (if (u.deferrable) " DEFERRABLE" else "")

@Composable
internal fun UniqueFields(editor: EditorState, table: Table, u: UniqueConstraint) {
    val tid = table.id
    fun change(key: String, f: (UniqueConstraint) -> UniqueConstraint) =
        editor.edit("$tid.${u.id}.$key") { DiagramEdits.updateUniqueConstraint(it, tid, u.id, f) }

    Labeled(Txt.common.name) {
        CompactField(u.name.orEmpty(), { v -> change("name") { it.copy(name = v.ifBlank { null }) } }, Modifier.fillMaxWidth(), placeholder = Txt.common.assignedDatabase)
    }
    Labeled(Txt.common.columns) {}
    u.columnIds.forEachIndexed { i, id ->
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 1.dp)) {
            Dropdown(table.columnName(id), table.columns, { it.name }, Modifier.weight(1f)) { col ->
                change("col$i") { it.copy(columnIds = it.columnIds.toMutableList().apply { set(i, col.id) }) }
            }
            ActionIcon(RowAction.UP, Txt.propertiesPanel.up, enabled = i > 0) { editor.edit { d -> DiagramEdits.updateUniqueConstraint(d, tid, u.id) { it.copy(columnIds = it.columnIds.moved(i, -1)) } } }
            ActionIcon(RowAction.REMOVE, Txt.propertiesPanel.remove) { editor.edit { d -> DiagramEdits.updateUniqueConstraint(d, tid, u.id) { it.copy(columnIds = it.columnIds.filterIndexed { j, _ -> j != i }) } }; editor.focusCanvas() }
        }
    }
    TextButton(onClick = {
        val unused = table.columns.firstOrNull { it.id !in u.columnIds }
        if (unused != null) editor.edit { d -> DiagramEdits.updateUniqueConstraint(d, tid, u.id) { it.copy(columnIds = it.columnIds + unused.id) } }
    }) { Text(Txt.common.addColumn) }
    val features = DialectConfig.of(editor.diagram.database).features
    if (features.nullsNotDistinct || u.nullsNotDistinct) {
        CheckRow(Txt.tableItems.nullsNotDistinctNullValues, u.nullsNotDistinct) { v -> change("nnd") { it.copy(nullsNotDistinct = v) } }
    }
    if (features.deferrableUnique || u.deferrable) {
        CheckRow("DEFERRABLE", u.deferrable) { v -> change("def") { it.copy(deferrable = v, initiallyDeferred = v && it.initiallyDeferred) } }
    }
    if (u.deferrable) CheckRow(Txt.tableItems.initiallyDeferredCheckEndTransaction, u.initiallyDeferred) { v -> change("idef") { it.copy(initiallyDeferred = v) } }
    TextButton(onClick = { editor.edit { DiagramEdits.deleteTableItem(it, tid, u.id) }; editor.focusCanvas() }) { Text(Txt.tableItems.deleteConstraint) }
}

@Composable
private fun CheckEditor(editor: EditorState, table: Table, c: CheckConstraint) =
    Expandable(editor, c.id, checkSummary(c)) { CheckFields(editor, table, c) }

internal fun checkSummary(c: CheckConstraint): String = (c.name?.let { "$it: " } ?: "") + "CHECK (${c.expression.ifBlank { "…" }})"

@Composable
internal fun CheckFields(editor: EditorState, table: Table, c: CheckConstraint) {
    val tid = table.id
    fun change(key: String, f: (CheckConstraint) -> CheckConstraint) =
        editor.edit("$tid.${c.id}.$key") { DiagramEdits.updateCheckConstraint(it, tid, c.id, f) }

    Labeled(Txt.common.name) {
        CompactField(c.name.orEmpty(), { v -> change("name") { it.copy(name = v.ifBlank { null }) } }, Modifier.fillMaxWidth(), placeholder = Txt.common.assignedDatabase)
    }
    Labeled(Txt.tableItems.condition) {
        CompactField(c.expression, { v -> change("expr") { it.copy(expression = v) } }, Modifier.fillMaxWidth(), singleLine = false, minLines = 2, placeholder = Txt.tableItems.conditionExample, outputTransformation = sqlColors(editor))
    }
    TextButton(onClick = { editor.edit { DiagramEdits.deleteTableItem(it, tid, c.id) }; editor.focusCanvas() }) { Text(Txt.tableItems.deleteConstraint) }
}

// ------------------------------------------------------------ Row-level security

@Composable
private fun RowSecuritySection(editor: EditorState, table: Table, addPolicy: () -> Unit) {
    val security = table.rowSecurity
    Spacer(Modifier.height(8.dp))
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(Txt.tableItems.sectionCount(title = Txt.tableItems.policies, count = security.policies.size), style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
        TextButton(onClick = addPolicy) { Text(Txt.tableItems.addPolicy) }
    }
    RowSecuritySwitches(editor, table)
    security.policies.forEach { key(it.id) { PolicyEditor(editor, table, it) } }
}

@Composable
internal fun RowSecuritySwitches(editor: EditorState, table: Table) {
    val tid = table.id
    fun change(key: String, f: (RowSecurity) -> RowSecurity) = editor.edit("$tid.$key") { DiagramEdits.updateTable(it, tid) { t -> t.copy(rowSecurity = f(t.rowSecurity)) } }
    CheckRow(Txt.tableItems.rowSecurityEnabled, table.rowSecurity.enabled, "row-security") { v -> change("rls") { it.copy(enabled = v) } }
    CheckRow(Txt.tableItems.rowSecurityForced, table.rowSecurity.forced, "row-security-forced") { v -> change("rlsForced") { it.copy(forced = v) } }
}

@Composable
private fun PolicyEditor(editor: EditorState, table: Table, p: Policy) =
    Expandable(editor, p.id, policySummary(p)) { PolicyFields(editor, table, p) }

internal fun policySummary(p: Policy): String =
    "${p.name.ifBlank { "?" }}: ${p.command.name}${if (p.restrictive) " RESTRICTIVE" else ""}${if (p.roles.isEmpty()) "" else " → " + p.roles.joinToString(", ")}"

@Composable
internal fun PolicyFields(editor: EditorState, table: Table, p: Policy) {
    val tid = table.id
    fun change(key: String, f: (Policy) -> Policy) = editor.edit("$tid.${p.id}.$key") { DiagramEdits.updatePolicy(it, tid, p.id, f) }

    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Column(Modifier.weight(1.6f)) {
            Labeled(Txt.common.name) {
                CompactField(p.name, { v -> change("name") { it.copy(name = v) } }, Modifier.fillMaxWidth(), tag = "policy-name")
            }
        }
        Column(Modifier.weight(1f)) {
            Labeled(Txt.tableItems.policyCommand) {
                Dropdown(p.command.name, PolicyCommand.entries, { it.name }, Modifier.fillMaxWidth()) { v -> change("command") { it.copy(command = v) } }
            }
        }
    }
    Labeled(Txt.tableItems.policyRoles) {
        // the text stays as typed while it means these roles: "app, app" on the way to "app, app_admin"
        var typed by remember(p.id) { mutableStateOf("") }
        CompactField(
            typed.takeIf { roleNames(it) == p.roles } ?: p.roles.joinToString(", "),
            { v ->
                typed = v
                if (roleNames(v) != p.roles) change("roles") { it.copy(roles = roleNames(v)) }
            },
            Modifier.fillMaxWidth(), placeholder = Txt.tableItems.policyRolesAll, tag = "policy-roles",
        )
    }
    // a condition the command does not have stays visible only while there is one
    if (p.command.using || p.using.isNotBlank()) Labeled(Txt.tableItems.policyUsing) {
        CompactField(p.using, { v -> change("using") { it.copy(using = v) } }, Modifier.fillMaxWidth(), singleLine = false, minLines = 2, placeholder = Txt.tableItems.policyExample, tag = "policy-using", outputTransformation = sqlColors(editor))
    }
    if (p.command.check || p.check.isNotBlank()) Labeled(Txt.tableItems.policyCheck) {
        CompactField(
            p.check, { v -> change("check") { it.copy(check = v) } }, Modifier.fillMaxWidth(), singleLine = false, minLines = 2,
            placeholder = if (p.command.using && p.using.isNotBlank()) Txt.tableItems.policyCheckSame else Txt.tableItems.policyExample, tag = "policy-check", outputTransformation = sqlColors(editor),
        )
    }
    CheckRow(Txt.tableItems.policyRestrictive, p.restrictive) { v -> change("restrictive") { it.copy(restrictive = v) } }
    Labeled(Txt.common.comment) {
        CompactField(p.comment, { v -> change("comment") { it.copy(comment = v) } }, Modifier.fillMaxWidth())
    }
    TextButton(onClick = { editor.edit { DiagramEdits.deleteTableItem(it, tid, p.id) }; editor.focusCanvas() }) { Text(Txt.tableItems.deletePolicy) }
}

private fun roleNames(text: String): List<String> = text.split(',').map { it.trim() }.filter { it.isNotEmpty() }.distinct()

@Composable
private fun CheckRow(label: String, checked: Boolean, tag: String? = null, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 4.dp)) {
        SmallCheckbox(checked, Modifier.width(24.dp).then(if (tag == null) Modifier else Modifier.testTag(tag)), onChange)
        Text(label, style = MaterialTheme.typography.bodySmall)
    }
}
