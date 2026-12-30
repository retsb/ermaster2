package org.ermaster2.app

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.height
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import org.ermaster2.edit.AlignEdits
import org.ermaster2.edit.CategoryEdits
import org.ermaster2.edit.DiagramEdits
import org.ermaster2.edit.ForeignKeyIndexes
import org.ermaster2.model.Point
import org.ermaster2.model.Txt
import kotlin.math.roundToInt

// more compact than the Material default (48 dp), as usual for desktop menus
private val ENTRY_HEIGHT = 32.dp
private val ENTRY_PADDING = PaddingValues(horizontal = 14.dp)

/** A right click on the canvas: the element under the mouse (null: free area) and the point in model coordinates. */
data class ContextMenuRequest(val targetId: String?, val at: Offset)

/**
 * Context menu of the canvas. Its entries depend on what was clicked: tables, views and notes (the selection),
 * a relationship, a note connection, a category title, or the free area.
 */
@Composable
fun DiagramContextMenu(editor: EditorState, request: ContextMenuRequest, onDismiss: () -> Unit) {
    val d = editor.diagram
    val target = request.targetId
    fun run(action: () -> Unit): () -> Unit = { onDismiss(); action() }

    DropdownMenu(expanded = true, onDismissRequest = onDismiss, modifier = Modifier.testTag("context-menu")) {
        if (editor.propertiesInDialogs) {
            Entry(if (target == null) Txt.contextMenu.modelProperties else Txt.common.properties, "Enter", onClick = run { editor.openDialog(if (target == null) emptySet() else editor.selection) })
            val named = editor.selection.singleOrNull()?.takeIf { id -> target != null && (d.tables.any { it.id == id } || d.notes.any { it.id == id } || d.categories.any { it.id == id }) }
            if (named != null) Entry(Txt.contextMenu.rename, "F2", onClick = run { editor.editName(named) })
            HorizontalDivider()
        }
        when {
            target == null -> {
                val x = request.at.x.roundToInt()
                val y = request.at.y.roundToInt()
                Entry(Txt.contextMenu.pasteHere, "Strg+V", enabled = editor.canPaste, onClick = run { editor.clipboard.refresh { editor.paste(Point(x, y)) } })
                HorizontalDivider()
                Entry(Txt.contextMenu.newTableHere, onClick = run { create(editor) { DiagramEdits.addTable(it, x, y) } })
                Entry(Txt.contextMenu.newViewHere, onClick = run { create(editor) { DiagramEdits.addView(it, x, y) } })
                Entry(Txt.contextMenu.newNoteHere, onClick = run { create(editor) { DiagramEdits.addNote(it, x, y) } })
                HorizontalDivider()
                Entry(Txt.contextMenu.selectAll, "Strg+A", onClick = run { editor.selectAll() })
                Entry(Txt.common.showEverything, "Strg+0", onClick = run { editor.view(ViewCommand.FIT_ALL) })
            }

            d.relationships.any { it.id == target } -> {
                val r = d.relationships.first { it.id == target }
                Entry(Txt.common.orthogonal, enabled = r.parentTableId != r.childTableId, onClick = run { editor.orthogonalize(r.id) })
                Entry(Txt.contextMenu.resetLine, onClick = run { editor.edit { DiagramEdits.resetRoute(it, r.id) } })
                if (r in ForeignKeyIndexes.missing(d)) {
                    Entry(Txt.common.createIndex, onClick = run { editor.edit { ForeignKeyIndexes.addIndex(it, r.id)?.first ?: it } })
                }
                HorizontalDivider()
                Entry(Txt.common.delete, "Entf", onClick = run { editor.deleteSelection() })
            }

            d.tables.any { it.id == target } || d.notes.any { it.id == target } -> NodeEntries(editor, ::run)

            // note connection or category title
            else -> Entry(Txt.common.delete, "Entf", onClick = run { editor.deleteSelection() })
        }
        HorizontalDivider()
        Entry(Txt.common.undo, "Strg+Z", enabled = editor.history.canUndo, onClick = run { editor.undo() })
        Entry(Txt.common.redo, "Strg+Y", enabled = editor.history.canRedo, onClick = run { editor.redo() })
    }
}

/** Entries for the selected tables, views and notes. */
@Composable
private fun NodeEntries(editor: EditorState, run: (() -> Unit) -> () -> Unit) {
    val d = editor.diagram
    val nodes = editor.selection.filter { id -> d.tables.any { it.id == id } || d.notes.any { it.id == id } }.toSet()
    Entry(Txt.contextMenu.cut, "Strg+X", onClick = run { editor.cutSelection() })
    Entry(Txt.contextMenu.copy, "Strg+C", onClick = run { editor.copySelection() })
    Entry(Txt.contextMenu.duplicate, "Strg+D", onClick = run { editor.duplicateSelection() })
    Entry(Txt.common.delete, "Entf", onClick = run { editor.deleteSelection() })
    HorizontalDivider()
    if (editor.alignableCount >= 2) {
        SubMenu(Txt.common.align) { close ->
            fun align(a: AlignEdits.Alignment): () -> Unit = run { close(); editor.align(a) }
            Entry(Txt.common.left, onClick = align(AlignEdits.Alignment.LEFT))
            Entry(Txt.common.center, onClick = align(AlignEdits.Alignment.CENTER))
            Entry(Txt.common.right, onClick = align(AlignEdits.Alignment.RIGHT))
            HorizontalDivider()
            Entry(Txt.common.top, onClick = align(AlignEdits.Alignment.TOP))
            Entry(Txt.common.middle, onClick = align(AlignEdits.Alignment.MIDDLE))
            Entry(Txt.common.bottom, onClick = align(AlignEdits.Alignment.BOTTOM))
            HorizontalDivider()
            Entry(Txt.common.sameWidth, onClick = run { close(); editor.sameWidth() })
            Entry(Txt.common.distributeHorizontally, enabled = editor.alignableCount >= 3, onClick = run { close(); editor.distribute(horizontal = true) })
            Entry(Txt.common.distributeVertically, enabled = editor.alignableCount >= 3, onClick = run { close(); editor.distribute(horizontal = false) })
        }
    }
    Entry(Txt.contextMenu.fitSizeContent, onClick = run { editor.edit { DiagramEdits.fitToContent(it, nodes) } })
    if (d.categories.isNotEmpty()) {
        SubMenu(Txt.common.categoriesLabel) { close ->
            d.categories.forEach { c ->
                // checked when all selected elements belong to the category; a click sets the membership for all of them
                val member = nodes.all { it in c.nodeIds }
                Entry((if (member) "✓ " else "    ") + c.name, onClick = run { close(); editor.edit { CategoryEdits.setMembership(it, c.id, nodes, !member) } })
            }
        }
    }
    val missing = ForeignKeyIndexes.missing(d, nodes)
    if (missing.isNotEmpty()) {
        Entry(
            Txt.contextMenu.createMissingFkIndexes(missingCount = missing.size),
            onClick = run { editor.edit { ForeignKeyIndexes.addAll(it, missing) } },
        )
    }
}

private fun create(editor: EditorState, add: (org.ermaster2.model.Diagram) -> Pair<org.ermaster2.model.Diagram, String>) {
    var id: String? = null
    editor.edit { d -> add(d).also { id = it.second }.first }
    editor.selection = setOfNotNull(id)
    id?.let { editor.editName(it) }
    editor.tool = Tool.SELECT
}

@Composable
private fun Entry(label: String, shortcut: String? = null, enabled: Boolean = true, onClick: () -> Unit) {
    DropdownMenuItem(
        text = { Text(label) },
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier.height(ENTRY_HEIGHT),
        contentPadding = ENTRY_PADDING,
        trailingIcon = shortcut?.let {
            { Text(it.replace("Strg", Txt.common.ctrlKey).replace("Entf", Txt.common.deleteKey), style = MaterialTheme.typography.bodySmall) }
        },
    )
}

/** An entry that opens further entries to its right. */
@Composable
private fun SubMenu(label: String, content: @Composable (close: () -> Unit) -> Unit) {
    var open by remember { mutableStateOf(false) }
    var size by remember { mutableStateOf(IntSize.Zero) }
    val density = LocalDensity.current
    Box(Modifier.onSizeChanged { size = it }) {
        DropdownMenuItem(
            text = { Text(label) }, onClick = { open = !open }, trailingIcon = { Text("▸") },
            modifier = Modifier.height(ENTRY_HEIGHT), contentPadding = ENTRY_PADDING,
        )
        DropdownMenu(
            expanded = open,
            onDismissRequest = { open = false },
            offset = with(density) { DpOffset(size.width.toDp(), -size.height.toDp()) },
        ) {
            content { open = false }
        }
    }
}
