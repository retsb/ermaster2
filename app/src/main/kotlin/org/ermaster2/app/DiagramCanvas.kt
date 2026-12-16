package org.ermaster2.app

import org.ermaster2.model.tr
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntSize
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.skiaCanvas
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.isCtrlPressed
import androidx.compose.ui.input.pointer.isMetaPressed
import androidx.compose.ui.input.pointer.isShiftPressed
import androidx.compose.ui.input.pointer.isTertiaryPressed
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import org.ermaster2.edit.CategoryEdits
import org.ermaster2.edit.DiagramEdits
import org.ermaster2.edit.ExistingColumnsRelationship
import org.ermaster2.model.Bounds
import org.ermaster2.model.Diagram
import org.ermaster2.model.Point
import org.ermaster2.render.DiagramLayout
import org.ermaster2.render.Handle
import org.ermaster2.render.DiagramRenderer
import org.jetbrains.skia.Paint
import org.jetbrains.skia.PaintMode
import org.jetbrains.skia.Rect
import org.jetbrains.skia.PathEffect
import org.ermaster2.render.Snapping
import kotlin.math.abs
import kotlin.math.roundToInt

private const val MARGIN = 20f
/** Snapping distance in screen pixels. */
private const val SNAP_DISTANCE = 6f

/** Visible area: offset (screen pixels) and zoom. */
@Stable
private class Viewport(offset: Offset) {
    var offset by mutableStateOf(offset)
    var zoom by mutableFloatStateOf(1f)

    fun toModel(p: Offset) = Offset((p.x - offset.x) / zoom, (p.y - offset.y) / zoom)

    fun zoomAround(screen: Offset, factor: Float) {
        val newZoom = (zoom * factor).coerceIn(0.1f, 5f)
        offset = screen - (screen - offset) * (newZoom / zoom)
        zoom = newZoom
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun DiagramCanvas(editor: EditorState, modifier: Modifier) {
    val renderer = sharedRenderer
    val clicks = remember { ClickTracker() }
    // preview while dragging; only on release does it become an undo step
    var preview by remember(editor) { mutableStateOf<Diagram?>(null) }
    // a category tab shows only its members
    val shown = CategoryEdits.view(preview ?: editor.diagram, editor.activeCategoryId)
    val layout = remember(shown) { renderer.layout(shown) }
    val currentLayout by rememberUpdatedState(layout)
    val viewport = remember(editor) {
        Viewport(layout.bounds?.let { Offset(MARGIN - it.left, MARGIN - it.top) } ?: Offset(MARGIN, MARGIN))
    }
    var marquee by remember { mutableStateOf<Rect?>(null) }
    var guides by remember { mutableStateOf(emptyList<Snapping.Guide>()) }
    var connector by remember { mutableStateOf<Pair<Offset, Offset>?>(null) }
    val focus = remember { FocusRequester() }
    var canvasSize by remember { mutableStateOf(IntSize.Zero) }
    // scrolls a found or chosen element into view (centered) unless it is visible already
    LaunchedEffect(editor.revealRequest) {
        val id = editor.revealRequest?.first ?: return@LaunchedEffect
        val l = currentLayout
        val rect = l.tables[id]?.rect ?: l.notes.firstOrNull { it.note.id == id }?.rect
            ?: l.relationships.firstOrNull { it.relationship.id == id }?.points?.takeIf { it.isNotEmpty() }?.let { ps ->
                Rect.makeLTRB(ps.minOf { it.x }.toFloat(), ps.minOf { it.y }.toFloat(), ps.maxOf { it.x }.toFloat(), ps.maxOf { it.y }.toFloat())
            }
            ?: return@LaunchedEffect
        val z = viewport.zoom
        val visible = Rect.makeLTRB(-viewport.offset.x / z, -viewport.offset.y / z, (canvasSize.width - viewport.offset.x) / z, (canvasSize.height - viewport.offset.y) / z)
        val inside = rect.left >= visible.left && rect.top >= visible.top && rect.right <= visible.right && rect.bottom <= visible.bottom
        if (!inside && canvasSize != IntSize.Zero) {
            viewport.offset = Offset(canvasSize.width / 2f - (rect.left + rect.right) / 2f * z, canvasSize.height / 2f - (rect.top + rect.bottom) / 2f * z)
        }
    }

    Canvas(
        modifier
            .testTag("diagram")
            .onSizeChanged { canvasSize = it }
            .clipToBounds()
            .background(Color(0xFFF7F8FC))
            .pointerHoverIcon(if (editor.tool == Tool.SELECT) PointerIcon.Default else PointerIcon.Crosshair)
            .focusRequester(focus)
            .focusable()
            .onKeyEvent { e ->
                if (e.type != KeyEventType.KeyDown) return@onKeyEvent false
                val ctrl = e.isCtrlPressed || e.isMetaPressed
                val step = if (e.isShiftPressed) 10 else 1
                fun nudge(dx: Int, dy: Int): Boolean {
                    val ids = editor.selection
                    editor.edit("verschieben:$ids") { DiagramEdits.moveNodes(it, ids, dx, dy) }
                    return true
                }
                when {
                    e.key == Key.Delete || e.key == Key.Backspace -> { editor.deleteSelection(); true }
                    ctrl && e.key == Key.A -> { editor.selectAll(); true }
                    ctrl && e.key == Key.C -> { editor.copySelection(); true }
                    ctrl && e.key == Key.X -> { editor.cutSelection(); true }
                    ctrl && e.key == Key.V -> { editor.paste(); true }
                    ctrl && e.key == Key.D -> { editor.duplicateSelection(); true }
                    e.key == Key.Escape -> { editor.tool = Tool.SELECT; editor.selection = emptySet(); true }
                    e.key == Key.DirectionLeft -> nudge(-step, 0)
                    e.key == Key.DirectionRight -> nudge(step, 0)
                    e.key == Key.DirectionUp -> nudge(0, -step)
                    e.key == Key.DirectionDown -> nudge(0, step)
                    else -> false
                }
            }
            .onPointerEvent(PointerEventType.Scroll) { event ->
                val change = event.changes.first()
                val delta = change.scrollDelta
                if (event.keyboardModifiers.isCtrlPressed || event.keyboardModifiers.isMetaPressed) {
                    viewport.zoomAround(change.position, if (delta.y < 0) 1.1f else 1 / 1.1f)
                } else {
                    // mouse wheel/touchpad pans; Shift swaps the direction
                    val d = if (event.keyboardModifiers.isShiftPressed && delta.x == 0f) Offset(delta.y, 0f) else delta
                    viewport.offset -= d * 40f
                }
            }
            .pointerInput(editor) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val doubleClick = clicks.isDoubleClick(down.uptimeMillis, down.position)
                    focus.requestFocus()
                    val event = currentEvent
                    val additive = event.keyboardModifiers.isShiftPressed || event.keyboardModifiers.isCtrlPressed
                    val start = viewport.toModel(down.position)
                    val l = currentLayout

                    if (event.buttons.isTertiaryPressed) {
                        var previous = down.position
                        follow(down) { p -> viewport.offset += p - previous; previous = p }
                        return@awaitEachGesture
                    }

                    when (editor.tool) {
                        Tool.TABLE, Tool.VIEW, Tool.NOTE -> {
                            follow(down) { }
                            val x = start.x.roundToInt()
                            val y = start.y.roundToInt()
                            var newId: String? = null
                            editor.edit {
                                val (d, id) = when (editor.tool) {
                                    Tool.TABLE -> DiagramEdits.addTable(it, x, y)
                                    Tool.VIEW -> DiagramEdits.addView(it, x, y)
                                    else -> DiagramEdits.addNote(it, x, y)
                                }
                                newId = id
                                d
                            }
                            editor.selection = setOfNotNull(newId)
                            editor.tool = Tool.SELECT
                        }

                        Tool.SELF_RELATIONSHIP -> {
                            follow(down) { }
                            val table = l.tableAt(start)
                            if (table == null) editor.message = tr("Bitte auf eine Tabelle klicken.", "Please click on a table.")
                            else createRelationship(editor, table, table)
                        }

                        Tool.RELATIONSHIP, Tool.EXISTING_COLUMNS_RELATIONSHIP, Tool.MANY_TO_MANY -> {
                            val parent = l.tableAt(start)
                            if (parent == null) {
                                follow(down) { }
                                editor.message = tr("Die Beziehung beginnt an der Elterntabelle: von dort zur Kindtabelle ziehen.", "The relationship starts at the parent table: drag from there to the child table.")
                                return@awaitEachGesture
                            }
                            val end = follow(down) { p -> connector = start to viewport.toModel(p) }
                            connector = null
                            val child = l.tableAt(viewport.toModel(end))
                            if (child == null) editor.message = tr("Zum Anlegen der Beziehung auf der Kindtabelle loslassen.", "Release on the child table to create the relationship.")
                            else when (editor.tool) {
                                Tool.RELATIONSHIP -> createRelationship(editor, parent, child)
                                Tool.MANY_TO_MANY -> createManyToMany(editor, l, parent, child)
                                else -> startExistingColumnsRelationship(editor, parent, child)
                            }
                        }

                        Tool.CATEGORY -> {
                            follow(down) { p ->
                                val m = viewport.toModel(p)
                                marquee = Rect.makeLTRB(minOf(start.x, m.x), minOf(start.y, m.y), maxOf(start.x, m.x), maxOf(start.y, m.y))
                            }
                            val area = marquee
                            marquee = null
                            if (area == null || area.width < 10f || area.height < 10f) {
                                editor.message = tr("Einen Rahmen um die Tabellen und Notizen der neuen Kategorie ziehen.", "Drag a frame around the tables and notes of the new category.")
                                return@awaitEachGesture
                            }
                            val members = l.nodesIn(area)
                            var created: String? = null
                            editor.edit { d ->
                                val bounds = Bounds(area.left.roundToInt(), area.top.roundToInt(), area.width.roundToInt(), area.height.roundToInt())
                                CategoryEdits.add(d, members.toList(), bounds).also { created = it.second }.first
                            }
                            editor.selection = setOfNotNull(created)
                            editor.tool = Tool.SELECT
                            editor.message = tr("Kategorie mit ${members.size} Element(en) angelegt", "Category with ${members.size} element(s) created")
                        }

                        Tool.NOTE_CONNECTION -> {
                            val from = l.nodeAt(start)
                            if (from == null) {
                                follow(down) { }
                                editor.message = tr("Die Verbindung beginnt an einer Notiz oder Tabelle: von dort zum anderen Element ziehen.", "The connection starts at a note or table: drag from there to the other element.")
                                return@awaitEachGesture
                            }
                            val end = follow(down) { p -> connector = start to viewport.toModel(p) }
                            connector = null
                            val to = l.nodeAt(viewport.toModel(end))
                            if (to == null) editor.message = tr("Zum Verbinden auf einer Tabelle oder Notiz loslassen.", "Release on a table or note to connect.")
                            else connectNote(editor, from, to)
                        }

                        Tool.SELECT -> select(down, editor, l, start, additive, doubleClick, viewport, setPreview = { preview = it }, setMarquee = { marquee = it }, setGuides = { guides = it })
                    }
                }
            }
    ) {
        drawIntoCanvas { canvas ->
            val skia = canvas.skiaCanvas
            skia.save()
            skia.translate(viewport.offset.x, viewport.offset.y)
            skia.scale(viewport.zoom, viewport.zoom)
            renderer.render(layout, skia, editor.selection, handleSize = 8f / viewport.zoom, highlight = editor.externalChange?.diff?.highlighted.orEmpty(),
                searchHits = editor.searchMatches.map { it.elementId }.toSet(),
                reference = editor.alignReference.takeIf { editor.alignableCount >= 2 })
            marquee?.let { r ->
                skia.drawRect(r, Paint().apply { color = 0x221E88E5 })
                skia.drawRect(r, Paint().apply { color = 0xFF1E88E5.toInt(); mode = PaintMode.STROKE; strokeWidth = 1f / viewport.zoom })
            }
            if (guides.isNotEmpty()) {
                val paint = Paint().apply {
                    color = 0xFFE91E63.toInt(); strokeWidth = 1f / viewport.zoom; isAntiAlias = true
                    pathEffect = PathEffect.makeDash(floatArrayOf(4f / viewport.zoom, 3f / viewport.zoom), 0f)
                }
                guides.forEach { g -> skia.drawLine(g.x1, g.y1, g.x2, g.y2, paint) }
            }
            connector?.let { (a, b) ->
                skia.drawLine(a.x, a.y, b.x, b.y, Paint().apply { color = 0xFF1E88E5.toInt(); strokeWidth = 2f / viewport.zoom; isAntiAlias = true })
            }
            skia.restore()
        }
    }
}

private fun DiagramLayout.tableAt(p: Offset): String? = elementAt(p.x, p.y)?.takeIf { it in tables }

/** Table or note at the point (lines are ignored). */
private fun DiagramLayout.nodeAt(p: Offset): String? =
    tableAt(p) ?: notes.lastOrNull { p.x in it.rect.left..it.rect.right && p.y in it.rect.top..it.rect.bottom }?.note?.id

private fun connectNote(editor: EditorState, from: String, to: String) {
    val d = editor.diagram
    val isNote = { id: String -> d.notes.any { it.id == id } }
    var created: String? = null
    editor.edit { DiagramEdits.addNoteConnection(it, from, to)?.also { r -> created = r.second }?.first ?: it }
    when {
        created != null -> {
            editor.selection = setOf(created!!)
            editor.tool = Tool.SELECT
            editor.message = tr("Notiz verbunden", "Note connected")
        }
        from == to -> editor.message = tr("Bitte zu einem anderen Element ziehen.", "Please drag to another element.")
        !isNote(from) && !isNote(to) -> editor.message = tr("Eine der beiden Seiten muss eine Notiz sein.", "One of the two ends must be a note.")
        else -> editor.message = tr("Diese Verbindung gibt es bereits.", "This connection already exists.")
    }
}

private val VIEW_MESSAGE: String get() = tr("Views können nicht an Beziehungen teilnehmen.", "Views cannot take part in relationships.")

private fun involvesView(editor: EditorState, a: String, b: String) =
    editor.diagram.table(a)?.isView == true || editor.diagram.table(b)?.isView == true

private fun createRelationship(editor: EditorState, parent: String, child: String) {
    var created: String? = null
    var failed = false
    editor.edit {
        val result = DiagramEdits.addRelationship(it, parent, child)
        if (result == null) { failed = true; it } else { created = result.second; result.first }
    }
    if (failed) editor.message = if (involvesView(editor, parent, child)) VIEW_MESSAGE else tr("Die Elterntabelle braucht einen Primärschlüssel.", "The parent table needs a primary key.")
    else {
        editor.selection = setOfNotNull(created)
        editor.tool = Tool.SELECT
    }
}

/** N:M: the junction table is centered between the two tables (for one table: to its right). */
private fun createManyToMany(editor: EditorState, layout: DiagramLayout, a: String, b: String) {
    val ra = layout.tables.getValue(a).rect
    val rb = layout.tables.getValue(b).rect
    val center = if (a == b) Offset(ra.right + 150f, (ra.top + ra.bottom) / 2)
    else Offset((ra.left + ra.right + rb.left + rb.right) / 4, (ra.top + ra.bottom + rb.top + rb.bottom) / 4)
    var created: String? = null
    editor.edit { d ->
        val (added, id) = DiagramEdits.addManyToMany(d, a, b, 0, 0) ?: return@edit d
        created = id
        // place by the junction table's real size
        val r = sharedRenderer.layout(added).tables.getValue(id).rect
        DiagramEdits.moveNodes(added, setOf(id), (center.x - r.width / 2).roundToInt(), (center.y - r.height / 2).roundToInt())
    }
    if (created == null) editor.message = if (involvesView(editor, a, b)) VIEW_MESSAGE else tr("Beide Tabellen brauchen einen Primärschlüssel.", "Both tables need a primary key.")
    else {
        editor.selection = setOf(created!!)
        editor.tool = Tool.SELECT
        editor.message = tr("Verbindungstabelle „${editor.diagram.table(created!!)?.name}“ angelegt", "Junction table “${editor.diagram.table(created!!)?.name}” created")
    }
}

/** Opens the column assignment if the parent table has a key to reference and the child table has columns. */
private fun startExistingColumnsRelationship(editor: EditorState, parent: String, child: String) {
    val d = editor.diagram
    when {
        involvesView(editor, parent, child) -> editor.message = VIEW_MESSAGE
        ExistingColumnsRelationship.referenceKeys(d.table(parent)!!).isEmpty() ->
            editor.message = tr("Die Elterntabelle braucht einen Primärschlüssel oder eine eindeutige Spalte.", "The parent table needs a primary key or a unique column.")
        d.table(child)!!.columns.isEmpty() -> editor.message = tr("Die Kindtabelle hat noch keine Spalten.", "The child table has no columns yet.")
        else -> editor.pendingRelationship = parent to child
    }
}

/** Follows the pressed pointer until release; returns the last position. */
private suspend fun AwaitPointerEventScope.follow(down: PointerInputChange, onMove: (Offset) -> Unit): Offset {
    var last = down.position
    while (true) {
        val ev = awaitPointerEvent()
        val ch = ev.changes.firstOrNull { it.id == down.id } ?: return last
        if (!ch.pressed) return ch.position
        last = ch.position
        onMove(ch.position)
        ch.consume()
    }
}

/** Selection tool: click, shift-click, move, marquee selection. */
private suspend fun AwaitPointerEventScope.select(
    down: PointerInputChange,
    editor: EditorState,
    layout: DiagramLayout,
    start: Offset,
    additive: Boolean,
    doubleClick: Boolean,
    viewport: Viewport,
    setPreview: (Diagram?) -> Unit,
    setMarquee: (Rect?) -> Unit,
    setGuides: (List<Snapping.Guide>) -> Unit,
) {
    // handles of selected elements take precedence
    val handle = if (additive) null else layout.handleAt(start.x, start.y, editor.selection, tolerance = 6f / viewport.zoom)
    if (handle != null) {
        dragHandle(down, editor, layout, handle, doubleClick, viewport, setPreview)
        return
    }

    val hit = layout.elementAt(start.x, start.y, tolerance = 5f / viewport.zoom)

    if (hit == null) {
        val before = if (additive) editor.selection else emptySet()
        editor.selection = before
        if (!additive) editor.anchorId = null
        follow(down) { p ->
            val m = viewport.toModel(p)
            val r = Rect.makeLTRB(minOf(start.x, m.x), minOf(start.y, m.y), maxOf(start.x, m.x), maxOf(start.y, m.y))
            setMarquee(r)
            editor.selection = before + layout.nodesIn(r)
        }
        setMarquee(null)
        return
    }

    if (additive) {
        val removed = hit in editor.selection
        editor.selection = if (removed) editor.selection - hit else editor.selection + hit
        editor.anchorId = if (removed) editor.anchorId.takeIf { it != hit } else hit
        follow(down) { }
        return
    }
    if (hit !in editor.selection) editor.selection = setOf(hit)
    editor.anchorId = hit
    if (hit in layout.tables) layout.columnAt(hit, start.x, start.y)?.let { editor.focusedColumnId = it.id }

    // the title strip of a category drags the category with its members
    if (layout.categories.any { it.category.id == hit }) {
        val base = editor.diagram
        var delta: Pair<Int, Int>? = null
        follow(down) { p ->
            val m = viewport.toModel(p)
            val dx = (m.x - start.x).roundToInt()
            val dy = (m.y - start.y).roundToInt()
            if (delta == null && abs(dx) + abs(dy) < 3) return@follow
            delta = dx to dy
            setPreview(CategoryEdits.move(base, hit, dx, dy))
        }
        setPreview(null)
        delta?.let { (dx, dy) -> editor.edit { CategoryEdits.move(it, hit, dx, dy) } }
        return
    }

    // move all selected tables and notes
    val movable = editor.selection.filter { layout.nodeRect(it) != null }.toSet()
    val base = editor.diagram
    // snapping: bounding box of the moved elements against the other tables and views (not notes: decision 2026-12-16,
    // small notes next to tables made it snap too often)
    val movingBox = movable.mapNotNull { layout.nodeRect(it) }.reduceOrNull { a, b ->
        Rect.makeLTRB(minOf(a.left, b.left), minOf(a.top, b.top), maxOf(a.right, b.right), maxOf(a.bottom, b.bottom))
    }
    val others = layout.tables.values.filter { it.table.id !in movable }.map { it.rect }
    var dx = 0
    var dy = 0
    var dragging = false
    follow(down) { p ->
        val m = viewport.toModel(p)
        dx = (m.x - start.x).roundToInt()
        dy = (m.y - start.y).roundToInt()
        // small jitter while clicking is not a move
        if (!dragging && abs(dx) + abs(dy) < 3) return@follow
        dragging = true
        // Ctrl while dragging suspends snapping (Alt is often taken by the window manager on Linux)
        val suspended = currentEvent.keyboardModifiers.let { it.isCtrlPressed || it.isMetaPressed }
        if (editor.snapping && !suspended && movingBox != null) {
            val moved = Rect.makeLTRB(movingBox.left + dx, movingBox.top + dy, movingBox.right + dx, movingBox.bottom + dy)
            val snap = Snapping.snap(moved, others, tolerance = SNAP_DISTANCE / viewport.zoom)
            dx += snap.dx.roundToInt()
            dy += snap.dy.roundToInt()
            setGuides(snap.guides)
        } else {
            setGuides(emptyList())
        }
        setPreview(DiagramEdits.moveNodes(base, movable, dx, dy))
    }
    setGuides(emptyList())
    setPreview(null)
    if (dragging && movable.isNotEmpty()) editor.edit { DiagramEdits.moveNodes(it, movable, dx, dy) }
}

/** Resize or drag a bendpoint; double-clicking a bendpoint removes it. */
private suspend fun AwaitPointerEventScope.dragHandle(
    down: PointerInputChange,
    editor: EditorState,
    layout: DiagramLayout,
    handle: Handle,
    doubleClick: Boolean,
    viewport: Viewport,
    setPreview: (Diagram?) -> Unit,
) {
    if (handle is Handle.Bendpoint && doubleClick) {
        follow(down) { }
        editor.edit { DiagramEdits.removeBendpoint(it, handle.relationshipId, handle.index) }
        return
    }
    val base = editor.diagram
    fun apply(m: Offset): Diagram {
        val p = Point(m.x.roundToInt(), m.y.roundToInt())
        return when (handle) {
            is Handle.TableWidth -> {
                val r = layout.tables.getValue(handle.tableId).rect
                DiagramEdits.resize(base, handle.tableId, (m.x - r.left).roundToInt(), 0)
            }
            is Handle.NoteSize -> {
                val r = layout.nodeRect(handle.noteId) ?: return base
                DiagramEdits.resize(base, handle.noteId, (m.x - r.left).roundToInt(), (m.y - r.top).roundToInt())
            }
            is Handle.Bendpoint -> DiagramEdits.moveBendpoint(base, handle.relationshipId, handle.index, p)
            is Handle.NewBendpoint -> DiagramEdits.insertBendpoint(base, handle.relationshipId, handle.index, p)
        }
    }
    var last: Offset? = null
    follow(down) { pos ->
        val m = viewport.toModel(pos)
        last = m
        setPreview(apply(m))
    }
    setPreview(null)
    last?.let { m -> editor.edit { apply(m) } }
}

/** Detects double clicks across separate gestures. */
private class ClickTracker {
    private var lastTime = -1000L
    private var lastPos = Offset.Zero

    fun isDoubleClick(time: Long, pos: Offset): Boolean {
        val result = time - lastTime < 400 && (pos - lastPos).getDistance() < 6f
        lastTime = if (result) -1000L else time
        lastPos = pos
        return result
    }
}

/** One renderer for the canvas and for calculations in the properties panel (fonts are loaded only once). */
internal val sharedRenderer by lazy { DiagramRenderer() }
