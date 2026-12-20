package org.ermaster2.app

import org.ermaster2.model.Txt
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import org.ermaster2.edit.ColumnPairProblem
import org.ermaster2.edit.ExistingColumnsRelationship
import org.ermaster2.edit.ReferenceKey
import org.ermaster2.model.Column
import org.ermaster2.model.ColumnPair
import org.ermaster2.model.Diagram
import org.ermaster2.model.Table

/** Assigns existing child columns after dragging with the "relationship over columns" tool. */
@Composable
fun ExistingColumnsDialog(editor: EditorState) {
    val (parentId, childId) = editor.pendingRelationship ?: return
    Dialog(onDismissRequest = editor::cancelPendingRelationship) {
        Surface(shape = MaterialTheme.shapes.medium, tonalElevation = 6.dp, shadowElevation = 8.dp) {
            ExistingColumnsPanel(editor.diagram, parentId, childId, editor::completePendingRelationship, editor::cancelPendingRelationship)
        }
    }
}

@Composable
internal fun ExistingColumnsPanel(
    diagram: Diagram,
    parentId: String,
    childId: String,
    onCreate: (List<ColumnPair>) -> Unit,
    onCancel: () -> Unit,
) {
    val parent = diagram.table(parentId) ?: return
    val child = diagram.table(childId) ?: return
    val keys = remember(parent) { ExistingColumnsRelationship.referenceKeys(parent) }
    var key by remember(keys) { mutableStateOf(keys.first()) }
    // child column per referenced column; "" = not assigned yet
    var assigned by remember(key) {
        mutableStateOf(ExistingColumnsRelationship.suggest(diagram, parentId, childId, key.columnIds).map { it.orEmpty() })
    }
    val pairs = key.columnIds.zip(assigned) { parentColumn, childColumn -> ColumnPair(childColumn, parentColumn) }
    val problem = ExistingColumnsRelationship.problem(diagram, parentId, childId, pairs)
    val mismatches = ExistingColumnsRelationship.typeMismatches(diagram, parentId, childId, pairs).toSet()

    Column(Modifier.width(560.dp).padding(20.dp).testTag("existing-columns")) {
        Text(Txt.existingColumnsDialog.relationshipOverExistingColumns, style = MaterialTheme.typography.titleMedium)
        Text(Txt.common.parentChild(parentName = parent.name, childName = child.name), style = MaterialTheme.typography.bodyMedium)
        Spacer(Modifier.height(12.dp))
        Choice(Txt.existingColumnsDialog.references, key, keys, { keyText(parent, it) }) { key = it }
        Spacer(Modifier.height(8.dp))
        Row(Modifier.fillMaxWidth()) {
            HeaderCell(Txt.existingColumnsDialog.parentColumn(parentName = parent.name), Modifier.weight(1f))
            HeaderCell(Txt.existingColumnsDialog.childColumn(childName = child.name), Modifier.weight(1f))
        }
        pairs.forEachIndexed { i, pair ->
            val parentColumn = parent.column(pair.parentColumnId)!!
            val childColumn = child.column(pair.childColumnId)
            Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(columnText(parentColumn), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                Dropdown(
                    childColumn?.let(::columnText) ?: Txt.existingColumnsDialog.pleaseChoose,
                    child.columns,
                    ::columnText,
                    Modifier.weight(1f).testTag("fk-column-$i"),
                ) { c -> assigned = assigned.toMutableList().also { it[i] = c.id } }
            }
            if (pair in mismatches && childColumn != null) {
                Text(
                    Txt.existingColumnsDialog.typeDiffersInstead(type = childColumn.type, type2 = parentColumn.type),
                    style = MaterialTheme.typography.bodySmall, color = extraColors.warning,
                    modifier = Modifier.padding(start = 4.dp),
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(
            problemText(problem) ?: Txt.existingColumnsDialog.columnsKeptWhenRelationshipDeleted,
            style = MaterialTheme.typography.bodySmall,
            color = if (problem != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(16.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
            TextButton(onClick = onCancel) { Text(Txt.common.cancel) }
            Button(onClick = { onCreate(pairs) }, enabled = problem == null) { Text(Txt.common.create) }
        }
    }
}


private fun columnText(c: Column) = "${c.name} : ${c.type}"

private fun keyText(parent: Table, key: ReferenceKey): String {
    val columns = key.columnIds.mapNotNull { parent.column(it)?.name }.joinToString(", ")
    val kind = when (key.kind) {
        ReferenceKey.Kind.PRIMARY_KEY -> Txt.common.primaryKey
        ReferenceKey.Kind.UNIQUE_CONSTRAINT -> Txt.existingColumnsDialog.uniqueConstraint
        ReferenceKey.Kind.UNIQUE_COLUMN -> Txt.existingColumnsDialog.uniqueColumn
        ReferenceKey.Kind.UNIQUE_INDEX -> Txt.existingColumnsDialog.uniqueIndex
    }
    return listOfNotNull(kind, key.name).joinToString(" ") + " ($columns)"
}

private fun problemText(problem: ColumnPairProblem?): String? = when (problem) {
    null -> null
    ColumnPairProblem.INCOMPLETE -> Txt.existingColumnsDialog.pleaseAssignColumnChildTable
    ColumnPairProblem.UNKNOWN_COLUMN -> Txt.existingColumnsDialog.oneColumnsNoLongerExists
    ColumnPairProblem.DUPLICATE_COLUMN -> Txt.existingColumnsDialog.eachColumnChildTableMay
    ColumnPairProblem.SAME_COLUMN -> Txt.existingColumnsDialog.columnCannotReferenceItself
    ColumnPairProblem.ALREADY_EXISTS -> Txt.existingColumnsDialog.relationshipAlreadyExists
    ColumnPairProblem.VIEW -> Txt.common.viewsCannotTakePartRelationships
}
