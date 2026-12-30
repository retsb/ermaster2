package org.ermaster2.app

import androidx.compose.material3.DropdownMenu
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import org.ermaster2.edit.CategoryEdits
import org.ermaster2.edit.DiagramEdits
import org.ermaster2.edit.ForeignKeyIndexes
import org.ermaster2.model.Point
import org.ermaster2.model.Txt
import kotlin.math.roundToInt

/** A right click on the canvas: the element under the mouse (null: free area) and the point in model coordinates. */
data class ContextMenuRequest(val targetId: String?, val at: Offset)

/**
 * Context menu of the canvas. Its entries depend on what was clicked: tables, views and notes (the selection),
 * a relationship, a note connection, a category title, or the free area.
 */
@Composable
fun DiagramContextMenu(editor: EditorState, request: ContextMenuRequest, onDismiss: () -> Unit) =
    DropdownMenu(expanded = true, onDismissRequest = onDismiss, modifier = Modifier.testTag("context-menu")) {
        ComposeMenu { action ->
            onDismiss()
            action()
        }.DiagramEntries(editor, request)
    }

@Composable
private fun MenuEntries.DiagramEntries(editor: EditorState, request: ContextMenuRequest) {
    val d = editor.diagram
    val target = request.targetId
    if (editor.propertiesInDialogs) {
        Entry(if (target == null) Txt.contextMenu.modelProperties else Txt.common.properties, "Enter", onClick = { editor.openDialog(if (target == null) emptySet() else editor.selection) })
        val named = editor.selection.singleOrNull()?.takeIf { id -> target != null && (d.tables.any { it.id == id } || d.notes.any { it.id == id } || d.categories.any { it.id == id }) }
        if (named != null) Entry(Txt.contextMenu.rename, "F2", onClick = { editor.editName(named) })
        Separator()
    }
    when {
        target == null -> {
            val x = request.at.x.roundToInt()
            val y = request.at.y.roundToInt()
            Entry(Txt.contextMenu.pasteHere, "Strg+V", enabled = editor.canPaste, onClick = { editor.clipboard.refresh { editor.paste(Point(x, y)) } })
            Separator()
            Entry(Txt.contextMenu.newTableHere, onClick = { create(editor) { DiagramEdits.addTable(it, x, y) } })
            Entry(Txt.contextMenu.newViewHere, onClick = { create(editor) { DiagramEdits.addView(it, x, y) } })
            Entry(Txt.contextMenu.newNoteHere, onClick = { create(editor) { DiagramEdits.addNote(it, x, y) } })
            Separator()
            Entry(Txt.contextMenu.selectAll, "Strg+A", onClick = { editor.selectAll() })
            Entry(Txt.common.showEverything, "Strg+0", onClick = { editor.view(ViewCommand.FIT_ALL) })
        }

        d.relationships.any { it.id == target } -> {
            val r = d.relationships.first { it.id == target }
            Entry(Txt.common.orthogonal, enabled = r.parentTableId != r.childTableId, onClick = { editor.orthogonalize(r.id) })
            Entry(Txt.contextMenu.resetLine, onClick = { editor.edit { DiagramEdits.resetRoute(it, r.id) } })
            if (r in ForeignKeyIndexes.missing(d)) {
                Entry(Txt.common.createIndex, onClick = { editor.edit { ForeignKeyIndexes.addIndex(it, r.id)?.first ?: it } })
            }
            Separator()
            Entry(Txt.common.delete, "Entf", onClick = { editor.deleteSelection() })
        }

        d.tables.any { it.id == target } || d.notes.any { it.id == target } -> NodeEntries(editor)

        // note connection or category title
        else -> Entry(Txt.common.delete, "Entf", onClick = { editor.deleteSelection() })
    }
    Separator()
    Entry(Txt.common.undo, "Strg+Z", enabled = editor.history.canUndo, onClick = { editor.undo() })
    Entry(Txt.common.redo, "Strg+Y", enabled = editor.history.canRedo, onClick = { editor.redo() })
}

/** Entries for the selected tables, views and notes. */
@Composable
private fun MenuEntries.NodeEntries(editor: EditorState) {
    val d = editor.diagram
    val nodes = editor.selection.filter { id -> d.tables.any { it.id == id } || d.notes.any { it.id == id } }.toSet()
    Entry(Txt.contextMenu.cut, "Strg+X", onClick = { editor.cutSelection() })
    Entry(Txt.contextMenu.copy, "Strg+C", onClick = { editor.copySelection() })
    Entry(Txt.contextMenu.duplicate, "Strg+D", onClick = { editor.duplicateSelection() })
    Entry(Txt.common.delete, "Entf", onClick = { editor.deleteSelection() })
    Separator()
    if (editor.alignableCount >= 2) {
        Submenu(Txt.common.align, enabled = true) { AlignEntries(editor) }
    }
    Entry(Txt.contextMenu.fitSizeContent, onClick = { editor.edit { DiagramEdits.fitToContent(it, nodes) } })
    if (d.categories.isNotEmpty()) {
        Submenu(Txt.common.categoriesLabel, enabled = true) {
            d.categories.forEach { c ->
                // checked when all selected elements belong to the category; a click sets the membership for all of them
                val member = nodes.all { it in c.nodeIds }
                Choice(c.name, member, single = false) { editor.edit { CategoryEdits.setMembership(it, c.id, nodes, !member) } }
            }
        }
    }
    val missing = ForeignKeyIndexes.missing(d, nodes)
    if (missing.isNotEmpty()) {
        Entry(
            Txt.contextMenu.createMissingFkIndexes(missingCount = missing.size),
            onClick = { editor.edit { ForeignKeyIndexes.addAll(it, missing) } },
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
