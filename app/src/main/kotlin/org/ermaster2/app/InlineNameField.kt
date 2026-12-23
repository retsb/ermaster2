package org.ermaster2.app

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.onFocusEvent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.ermaster2.edit.CategoryEdits
import org.ermaster2.edit.DiagramEdits
import org.ermaster2.model.Txt
import org.ermaster2.render.DiagramLayout
import org.jetbrains.skia.Rect
import kotlin.math.roundToInt

/** The name (of a note: the text) being edited on the canvas: of an element, or of the table's column [columnId]. */
data class InlineEdit(val elementId: String, val columnId: String? = null)

/** What the field shows and where: [area] in model coordinates, [change] writes to the model. */
private class Target(val text: String, val area: Rect, val mergeKey: String, val multiLine: Boolean = false, val change: (org.ermaster2.model.Diagram, String) -> org.ermaster2.model.Diagram)

private fun target(editor: EditorState, layout: DiagramLayout, edit: InlineEdit): Target? {
    val id = edit.elementId
    val style = sharedRenderer.style
    layout.tables[id]?.let { box ->
        // the same merge keys as in the properties panel: typing here and there is one undo step
        val column = edit.columnId ?: return Target(box.table.name, box.header, "$id.name") { d, v -> DiagramEdits.updateTable(d, id) { it.copy(name = v) } }
        val row = box.rows.firstOrNull { it.column.id == column } ?: return null
        val area = Rect.makeLTRB(row.rect.left + style.rowIndent - style.padding, row.rect.top, row.rect.right, row.rect.bottom)
        return Target(row.column.name, area, "$id.$column.name") { d, v -> DiagramEdits.updateColumn(d, id, column) { it.copy(name = v) } }
    }
    layout.notes.firstOrNull { it.note.id == id }?.let { box ->
        return Target(box.note.text, box.rect, "$id.text", multiLine = true) { d, v -> DiagramEdits.updateNote(d, id) { it.copy(text = v) } }
    }
    layout.categories.firstOrNull { it.category.id == id }?.let { box ->
        // around the centered name only: the rest of the title strip moves the category
        val half = maxOf(style.font.textWidth(box.category.name) / 2 + 2 * style.padding, 70f)
        val center = (box.title.left + box.title.right) / 2
        return Target(box.category.name, Rect.makeLTRB(center - half, box.title.top, center + half, box.title.bottom), "$id.name") { d, v -> CategoryEdits.update(d, id) { it.copy(name = v) } }
    }
    return null
}

/**
 * Field with a frame on top of the diagram, right where the name is drawn. Every keystroke goes to the model, as in the
 * properties panel. Enter (not in notes), Esc or a click elsewhere end it.
 */
@Composable
internal fun InlineNameField(editor: EditorState, layout: DiagramLayout, offset: Offset, zoom: Float) {
    val edit = editor.inlineEdit ?: return
    val named = target(editor, layout, edit)
    val target = named?.takeIf { edit.elementId in editor.selection }
    if (target == null) {
        LaunchedEffect(edit) {
            editor.inlineEdit = null
            // undone or deleted: the focus went with the field. When something else was selected, it is there already
            if (named == null) editor.focusCanvas()
        }
        return
    }
    fun finish() {
        editor.inlineEdit = null
        editor.focusCanvas()
    }
    key(edit) {
        val focus = remember { FocusRequester() }
        var focused by remember { mutableStateOf(false) }
        LaunchedEffect(Unit) { focus.requestFocus() }
        val density = LocalDensity.current
        val area = target.area
        // as large as the name in the diagram, but readable in a small zoom too
        val fontPx = maxOf(13f * zoom, with(density) { 12.dp.toPx() })
        val linePx = fontPx * 1.4f
        val font = with(density) { fontPx.toSp() }
        val style = MaterialTheme.typography.bodyMedium.copy(fontSize = font, lineHeight = with(density) { linePx.toSp() }, letterSpacing = 0.sp)
        val width = with(density) { maxOf(area.width * zoom, 140.dp.toPx()).toDp() }
        val heightPx = linePx + with(density) { 8.dp.toPx() }
        val top = offset.y + area.top * zoom + if (target.multiLine) 0f else (area.height * zoom - heightPx) / 2
        Box(
            Modifier.offset { IntOffset((offset.x + area.left * zoom).roundToInt(), top.roundToInt()) }
                .width(width)
                .shadow(4.dp)
                .onFocusEvent {
                    if (it.hasFocus) focused = true
                    else if (focused && editor.inlineEdit == edit) editor.inlineEdit = null
                }
                .onPreviewKeyEvent { e ->
                    // the field would keep these for itself; here they mean the model, also right after creating the element
                    if (e.isCtrlPressed || e.isMetaPressed) {
                        val step: (() -> Unit)? = when {
                            e.key == Key.Y || (e.key == Key.Z && e.isShiftPressed) -> editor::redo
                            e.key == Key.Z -> editor::undo
                            else -> null
                        }
                        if (step != null) {
                            if (e.type == KeyEventType.KeyDown) step()
                            return@onPreviewKeyEvent true
                        }
                    }
                    val ends = e.key == Key.Escape || (!target.multiLine && (e.key == Key.Enter || e.key == Key.NumPadEnter))
                    (e.type == KeyEventType.KeyDown && ends).also { if (it) finish() }
                },
        ) {
            CompactField(
                target.text, { v -> editor.edit(target.mergeKey) { target.change(it, v) } }, Modifier.width(width),
                singleLine = !target.multiLine, minLines = if (target.multiLine) 2 else 1,
                selectAllOnFocus = !target.multiLine || target.text == Txt.common.note,
                focusRequester = focus, tag = "inline-name", textStyle = style,
            )
        }
    }
}
