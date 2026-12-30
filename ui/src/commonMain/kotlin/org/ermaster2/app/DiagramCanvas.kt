package org.ermaster2.app

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.HorizontalScrollbar
import androidx.compose.foundation.VerticalScrollbar
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.v2.ScrollbarAdapter
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.skiaCanvas
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.changedToDownIgnoreConsumed
import androidx.compose.ui.input.pointer.isCtrlPressed
import androidx.compose.ui.input.pointer.isMetaPressed
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.isShiftPressed
import androidx.compose.ui.input.pointer.isTertiaryPressed
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import org.ermaster2.edit.CategoryEdits
import org.ermaster2.edit.DiagramEdits
import org.ermaster2.edit.ExistingColumnsRelationship
import org.ermaster2.model.Bounds
import org.ermaster2.model.Diagram
import org.ermaster2.model.Language
import org.ermaster2.model.Point
import org.ermaster2.model.Txt
import org.ermaster2.render.DiagramLayout
import org.ermaster2.render.DiagramRenderer
import org.ermaster2.render.Handle
import org.ermaster2.render.Snapping
import org.ermaster2.render.visibleArea
import org.jetbrains.skia.Paint
import org.jetbrains.skia.PaintMode
import org.jetbrains.skia.PathEffect
import org.jetbrains.skia.Rect
import kotlin.math.abs
import kotlin.math.roundToInt

private const val MARGIN = 20f

/** Snapping distance in screen pixels. */
private const val SNAP_DISTANCE = 6f

/** Factor of one step of zooming by key or menu. */
private const val ZOOM_STEP = 1.25f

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
    // same layout as everyone else, drawn in the colors of the theme
    val diagramColors = extraColors.diagram
    val renderer = sharedRenderer.let { shared -> remember(shared, diagramColors) { if (diagramColors == shared.colors) shared else DiagramRenderer(shared.style, diagramColors) } }
    val clicks = remember { ClickTracker() }
    // preview while dragging; only on release does it become an undo step
    var preview by remember(editor) { mutableStateOf<Diagram?>(null) }
    // a category tab shows only its members
    val shown = CategoryEdits.view(preview ?: editor.diagram, editor.activeCategoryId)
    val layout = remember(shown, renderer) { renderer.layout(shown) }
    val currentLayout by rememberUpdatedState(layout)
    val viewport = remember(editor) {
        Viewport(layout.bounds?.let { Offset(MARGIN - it.left, MARGIN - it.top) } ?: Offset(MARGIN, MARGIN))
    }
    var marquee by remember { mutableStateOf<Rect?>(null) }
    // the mouse is over the grip of a category (title strip or frame): the cursor shows that it can be moved
    var overCategoryGrip by remember { mutableStateOf(false) }
    var guides by remember { mutableStateOf(emptyList<Snapping.Guide>()) }
    var connector by remember { mutableStateOf<Pair<Offset, Offset>?>(null) }
    // first element of a click-click connection and where it was clicked (model coordinates)
    var pendingSource by remember { mutableStateOf<Pair<String, Offset>?>(null) }
    // open context menu and where it opens (canvas coordinates)
    var contextMenu by remember { mutableStateOf<Pair<ContextMenuRequest, Offset>?>(null) }
    LaunchedEffect(editor.tool) {
        // a started click-click connection ends with the tool, and so does its hint
        if (pendingSource != null) editor.message = null
        pendingSource = null
        connector = null
    }
    val density = LocalDensity.current.density
    val focus = remember { FocusRequester() }
    var focused by remember { mutableStateOf(false) }
    // another model in the same canvas: the focus does not change, so nobody would tell it
    LaunchedEffect(editor) { editor.canvasFocused = focused }
    // the keys of the canvas work right away, without a click into it, and again after a name was entered
    // behind a dialog the focus stays in the dialog; closing it asks again
    LaunchedEffect(editor, editor.canvasFocusRequests) { if (editor.dialog == null) focus.requestFocus() }
    LaunchedEffect(editor, viewport) { snapshotFlow { viewport.zoom }.collect { editor.zoom = it } }
    var canvasSize by remember { mutableStateOf(IntSize.Zero) }
    // a category tab whose content is not entirely visible opens at the start of its content
    var shownCategory by remember(editor) { mutableStateOf(editor.activeCategoryId) }
    LaunchedEffect(editor.activeCategoryId) {
        if (shownCategory == editor.activeCategoryId) return@LaunchedEffect
        shownCategory = editor.activeCategoryId
        val b = currentLayout.bounds ?: return@LaunchedEffect
        val z = viewport.zoom
        val visible = Rect.makeLTRB(-viewport.offset.x / z, -viewport.offset.y / z, (canvasSize.width - viewport.offset.x) / z, (canvasSize.height - viewport.offset.y) / z)
        val inside = b.left >= visible.left && b.top >= visible.top && b.right <= visible.right && b.bottom <= visible.bottom
        if (!inside) viewport.offset = Offset(MARGIN - b.left * z, MARGIN - b.top * z)
    }
    // menu "Ansicht": show everything, original size; a request made before the canvas had its size waits for it
    LaunchedEffect(editor.viewRequest, canvasSize == IntSize.Zero) {
        val command = editor.viewRequest?.first ?: return@LaunchedEffect
        if (canvasSize == IntSize.Zero) return@LaunchedEffect
        editor.viewRequest = null // once only: a zoom step must not repeat when the canvas gets a size again
        val center = Offset(canvasSize.width / 2f, canvasSize.height / 2f)
        when (command) {
            ViewCommand.ACTUAL_SIZE -> viewport.zoomAround(center, 1f / viewport.zoom)
            ViewCommand.ZOOM_IN -> viewport.zoomAround(center, ZOOM_STEP)
            ViewCommand.ZOOM_OUT -> viewport.zoomAround(center, 1 / ZOOM_STEP)
            ViewCommand.FIT_ALL -> {
                val b = currentLayout.bounds ?: return@LaunchedEffect
                val z = minOf((canvasSize.width - 2 * MARGIN) / b.width, (canvasSize.height - 2 * MARGIN) / b.height).coerceIn(0.1f, 1f)
                viewport.zoom = z
                viewport.offset = Offset(center.x - (b.left + b.right) / 2 * z, center.y - (b.top + b.bottom) / 2 * z)
            }
        }
    }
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

    Box(modifier) {
        Canvas(
            Modifier.fillMaxSize()
                .testTag("diagram")
                .onSizeChanged { canvasSize = it }
                .clipToBounds()
                .background(extraColors.canvas)
                .onPointerEvent(PointerEventType.Move) { e ->
                    val m = viewport.toModel(e.changes.first().position)
                    val hit = currentLayout.elementAt(m.x, m.y, tolerance = 5f / viewport.zoom)
                    overCategoryGrip = hit != null && currentLayout.categories.any { it.category.id == hit }
                }
                .onPointerEvent(PointerEventType.Exit) { overCategoryGrip = false }
                .pointerHoverIcon(
                    when {
                        editor.tool != Tool.SELECT -> PointerIcon.Crosshair
                        overCategoryGrip && !editor.readOnly -> moveIcon
                        else -> PointerIcon.Default
                    },
                )
                .focusRequester(focus)
                .onFocusChanged { focused = it.isFocused; editor.canvasFocused = focused }
                .focusable()
                .onKeyEvent { e ->
                    if (e.type != KeyEventType.KeyDown) return@onKeyEvent false
                    // the name field opens in a moment: what is typed until then is no tool and no command
                    if (editor.inlineEdit != null && e.key != Key.Escape) return@onKeyEvent true
                    val ctrl = e.isCtrlPressed || e.isMetaPressed
                    if (editor.readOnly) {
                        if (e.key == Key.Escape) editor.selection = emptySet()
                        return@onKeyEvent e.key == Key.Escape
                    }
                    val step = if (e.isShiftPressed) 10 else 1
                    fun nudge(dx: Int, dy: Int): Boolean {
                        val ids = editor.selection
                        editor.edit("verschieben:$ids") { DiagramEdits.moveNodes(it, ids, dx, dy) }
                        return true
                    }
                    when {
                        e.key == Key.Delete || e.key == Key.Backspace -> { editor.deleteSelection(); true }
                        ctrl && e.key == Key.A -> { editor.selectAll(); true }
                        clipboardByKeys && ctrl && e.key == Key.C -> { editor.copySelection(); true }
                        clipboardByKeys && ctrl && e.key == Key.X -> { editor.cutSelection(); true }
                        clipboardByKeys && ctrl && e.key == Key.V -> { editor.paste(); true }
                        ctrl && e.key == Key.D -> { editor.duplicateSelection(); true }
                        e.key == Key.Escape -> {
                            if (pendingSource != null) editor.message = null
                            // own SQL is opened from the overview
                            if (editor.diagram.sqlBlocks.any { it.id in editor.selection }) editor.showOverview()
                            editor.tool = Tool.SELECT; editor.selection = emptySet(); pendingSource = null; connector = null; true
                        }
                        editor.propertiesInDialogs && !ctrl && (e.key == Key.Enter || e.key == Key.NumPadEnter) -> { editor.openDialog(editor.selection); true }
                        e.key == Key.F2 -> { editor.selection.singleOrNull()?.let { editor.editName(it) }; true }
                        e.key == Key.DirectionLeft -> nudge(-step, 0)
                        e.key == Key.DirectionRight -> nudge(step, 0)
                        e.key == Key.DirectionUp -> nudge(0, -step)
                        e.key == Key.DirectionDown -> nudge(0, step)
                        !ctrl && !e.isAltPressed && !e.isShiftPressed -> Tool.entries.firstOrNull { it.key == e.key }?.let { editor.tool = it } != null
                        else -> false
                    }
                }
                .onPointerEvent(PointerEventType.Move) { event ->
                    // the line of a click-click connection follows the mouse
                    pendingSource?.let { (_, from) -> connector = from to viewport.toModel(event.changes.first().position) }
                }
                .onPointerEvent(PointerEventType.Scroll) { event ->
                    val change = event.changes.first()
                    val delta = change.scrollDelta
                    if (event.keyboardModifiers.isCtrlPressed || event.keyboardModifiers.isMetaPressed) {
                        viewport.zoomAround(change.position, if (delta.y < 0) 1.1f else 1 / 1.1f)
                    } else {
                        // mouse wheel/touchpad pans; Shift swaps the direction
                        val d = if (event.keyboardModifiers.isShiftPressed && delta.x == 0f) Offset(delta.y, 0f) else delta
                        viewport.offset -= wheelDistance(d, density)
                    }
                    change.consume() // or Ctrl+wheel would zoom the web page as well
                }
                .pointerInput(editor) {
                    awaitEachGesture {
                        val down = awaitAnyButtonDown()
                        val doubleClick = clicks.isDoubleClick(down.uptimeMillis, down.position)
                        focus.requestFocus()
                        val event = currentEvent
                        val additive = event.keyboardModifiers.isShiftPressed || event.keyboardModifiers.isCtrlPressed
                        val start = viewport.toModel(down.position)
                        val l = currentLayout

                        if (event.buttons.isTertiaryPressed) {
                            pan(down, viewport)
                            return@awaitEachGesture
                        }

                        if (editor.readOnly) {
                            if (event.buttons.isSecondaryPressed) follow(down) { }
                            else if (!pan(down, viewport)) editor.selection = setOfNotNull(l.elementAt(start.x, start.y, tolerance = 5f / viewport.zoom))
                            return@awaitEachGesture
                        }

                        // right click: context menu for the element under the mouse (selected first, as in file managers)
                        if (event.buttons.isSecondaryPressed) {
                            follow(down) { }
                            if (pendingSource != null) editor.message = null
                            pendingSource = null
                            connector = null
                            editor.tool = Tool.SELECT
                            val hit = l.elementAt(start.x, start.y, tolerance = 5f / viewport.zoom)
                            if (hit != null && hit !in editor.selection) {
                                editor.selection = setOf(hit)
                                editor.anchorId = hit
                            }
                            contextMenu = ContextMenuRequest(hit, start) to down.position
                            return@awaitEachGesture
                        }

                        // the click of a tool is not the first half of a double click
                        if (editor.tool != Tool.SELECT) clicks.reset()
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
                                newId?.let { editor.editName(it) }
                                editor.tool = Tool.SELECT
                            }

                            Tool.SELF_RELATIONSHIP -> {
                                follow(down) { }
                                val table = l.tableAt(start)
                                if (table == null) editor.say { Txt.diagramCanvas.pleaseClickTable }
                                else createRelationship(editor, table, table)
                            }

                            Tool.CATEGORY -> {
                                follow(down) { p ->
                                    val m = viewport.toModel(p)
                                    marquee = Rect.makeLTRB(minOf(start.x, m.x), minOf(start.y, m.y), maxOf(start.x, m.x), maxOf(start.y, m.y))
                                }
                                val area = marquee
                                marquee = null
                                if (area == null || area.width < 10f || area.height < 10f) {
                                    editor.say { Txt.diagramCanvas.dragFrameAroundTablesNotes }
                                    return@awaitEachGesture
                                }
                                val members = l.nodesIn(area)
                                var created: String? = null
                                editor.edit { d ->
                                    val bounds = Bounds(area.left.roundToInt(), area.top.roundToInt(), area.width.roundToInt(), area.height.roundToInt())
                                    CategoryEdits.add(d, members.toList(), bounds).also { created = it.second }.first
                                }
                                editor.selection = setOfNotNull(created)
                                created?.let { editor.editName(it) }
                                editor.tool = Tool.SELECT
                                editor.say { Txt.diagramCanvas.categoryElementCreated(membersCount = members.size) }
                            }

                            // connections: drag from one element to the other, or click one and then the other (as in ERMaster)
                            Tool.RELATIONSHIP, Tool.EXISTING_COLUMNS_RELATIONSHIP, Tool.MANY_TO_MANY, Tool.NOTE_CONNECTION -> {
                                val notes = editor.tool == Tool.NOTE_CONNECTION
                                fun hit(p: Offset) = if (notes) l.nodeAt(p) else l.tableAt(p)
                                fun connect(from: String, to: String) {
                                    connector = null
                                    pendingSource = null
                                    editor.message = null // the creating step sets its own message where needed
                                    when (editor.tool) {
                                        Tool.RELATIONSHIP -> createRelationship(editor, from, to)
                                        Tool.MANY_TO_MANY -> createManyToMany(editor, l, from, to)
                                        Tool.NOTE_CONNECTION -> connectNote(editor, from, to)
                                        else -> startExistingColumnsRelationship(editor, from, to)
                                    }
                                }
                                val sameElement = if (notes) Txt.diagramCanvas.pleaseClickAnotherElement
                                else Txt.diagramCanvas.pleaseClickAnotherTableSelf

                                // second click of click-click
                                pendingSource?.let { (source, _) ->
                                    follow(down) { }
                                    val target = hit(start)
                                    when (target) {
                                        null -> {
                                            pendingSource = null
                                            connector = null
                                            editor.say { Txt.diagramCanvas.cancelled }
                                        }
                                        source -> editor.message = sameElement
                                        else -> connect(source, target)
                                    }
                                    return@awaitEachGesture
                                }

                                val source = hit(start)
                                if (source == null) {
                                    follow(down) { }
                                    editor.say {
                                        if (notes) Txt.diagramCanvas.connectionStartsNoteTable
                                        else Txt.diagramCanvas.relationshipStartsParentTable
                                    }
                                    return@awaitEachGesture
                                }
                                val end = follow(down) { p -> connector = start to viewport.toModel(p) }
                                when (val target = hit(viewport.toModel(end))) {
                                    // a click (or a drag back onto the same element) starts click-click
                                    source -> {
                                        pendingSource = source to start
                                        connector = start to viewport.toModel(end)
                                        editor.say {
                                            if (notes) Txt.diagramCanvas.nowClickElementConnectEsc
                                            else Txt.diagramCanvas.nowClickChildTableEsc
                                        }
                                    }
                                    null -> {
                                        connector = null
                                        editor.say {
                                            if (notes) Txt.diagramCanvas.releaseTableNoteConnect
                                            else Txt.diagramCanvas.releaseChildTableCreateRelationship
                                        }
                                    }
                                    else -> connect(source, target)
                                }
                            }

                            Tool.SELECT -> {
                                val opens = doubleClick && !additive && l.handleAt(start.x, start.y, editor.selection, tolerance = 6f / viewport.zoom) == null
                                val hit = if (opens) l.elementAt(start.x, start.y, tolerance = 5f / viewport.zoom) else null
                                val column = if (hit != null && hit in l.tables) l.columnAt(hit, start.x, start.y)?.id else null
                                var framed = false
                                val before = editor.diagram
                                select(down, editor, l, start, additive, doubleClick, viewport, setPreview = { preview = it }, setMarquee = { marquee = it; if (it != null && maxOf(it.width, it.height) * viewport.zoom >= 3f) framed = true }, setGuides = { guides = it })
                                if (editor.diagram !== before) clicks.reset() // dragged
                                // a double click edits the name or opens the dialog, unless the second click dragged something
                                if (opens && editor.diagram === before && !framed) {
                                    if (editor.propertiesInDialogs) { clicks.reset(); editor.openDialog(setOfNotNull(hit), column) } else if (hit != null) editor.editName(hit, column)
                                }
                            }
                        }
                    }
                }
        ) {
            drawIntoCanvas { canvas ->
                val skia = canvas.skiaCanvas
                skia.save()
                skia.translate(viewport.offset.x, viewport.offset.y)
                skia.scale(viewport.zoom, viewport.zoom)
                renderer.render(layout, skia, editor.selection, handleSize = if (editor.readOnly) 0f else 8f / viewport.zoom, highlight = editor.externalChange?.diff?.highlighted.orEmpty(),
                    searchHits = editor.searchMatches.map { it.elementId }.toSet(),
                    reference = editor.alignReference.takeIf { editor.alignableCount >= 2 },
                    visible = visibleArea(viewport.offset.x, viewport.offset.y, viewport.zoom, size.width, size.height))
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
        // clipped: next to the edge the field must not cover the panel
        Box(Modifier.matchParentSize().clipToBounds()) { InlineNameField(editor, layout, viewport.offset, viewport.zoom) }
        // the scrollbars show where the visible area lies within the diagram and move it
        val bounds = { currentLayout.bounds }
        val size = { canvasSize }
        VerticalScrollbar(
            remember(viewport) { ViewportScrollbarAdapter(viewport, horizontal = false, bounds, size) },
            Modifier.align(Alignment.CenterEnd).fillMaxHeight().padding(bottom = 12.dp).testTag("scrollbar-vertical"),
        )
        HorizontalScrollbar(
            remember(viewport) { ViewportScrollbarAdapter(viewport, horizontal = true, bounds, size) },
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(end = 12.dp).testTag("scrollbar-horizontal"),
        )
        contextMenu?.let { (request, position) ->
            Box(Modifier.offset { IntOffset(position.x.roundToInt(), position.y.roundToInt()) }) {
                DiagramContextMenu(editor, request) { contextMenu = null }
            }
        }
    }
}

/**
 * Scrollbar adapter for the canvas, in screen pixels. The scrollable content is the diagram (with a margin) together
 * with the visible area, so that the bar also works when the view was moved beside the diagram.
 */
private class ViewportScrollbarAdapter(
    private val viewport: Viewport,
    private val horizontal: Boolean,
    private val bounds: () -> Rect?,
    private val size: () -> IntSize,
) : ScrollbarAdapter {
    private val visible: Float get() = (if (horizontal) size().width else size().height).toFloat()

    /** Start and end of the diagram on screen, including the margin. */
    private fun content(): Pair<Float, Float> {
        val b = bounds() ?: return 0f to visible
        val z = viewport.zoom
        val o = if (horizontal) viewport.offset.x else viewport.offset.y
        val start = (if (horizontal) b.left else b.top) * z + o - MARGIN
        val end = (if (horizontal) b.right else b.bottom) * z + o + MARGIN
        return start to end
    }

    override val scrollOffset: Double get() = (-minOf(0f, content().first)).toDouble()
    override val contentSize: Double get() = content().let { (start, end) -> maxOf(visible, end) - minOf(0f, start) }.toDouble()
    override val viewportSize: Double get() = visible.toDouble()

    override suspend fun scrollTo(scrollOffset: Double) {
        val delta = (scrollOffset - this.scrollOffset).toFloat()
        viewport.offset = if (horizontal) viewport.offset.copy(x = viewport.offset.x - delta) else viewport.offset.copy(y = viewport.offset.y - delta)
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
            editor.say { Txt.diagramCanvas.noteConnected }
        }
        from == to -> editor.say { Txt.diagramCanvas.pleaseDragAnotherElement }
        !isNote(from) && !isNote(to) -> editor.say { Txt.diagramCanvas.oneTwoEndsMustNote }
        else -> editor.say { Txt.diagramCanvas.connectionAlreadyExists }
    }
}

private val VIEW_MESSAGE: String get() = Txt.common.viewsCannotTakePartRelationships

private fun involvesView(editor: EditorState, a: String, b: String) =
    editor.diagram.table(a)?.isView == true || editor.diagram.table(b)?.isView == true

private fun createRelationship(editor: EditorState, parent: String, child: String) {
    var created: String? = null
    var failed = false
    editor.edit {
        val result = DiagramEdits.addRelationship(it, parent, child)
        if (result == null) { failed = true; it } else { created = result.second; result.first }
    }
    if (failed) editor.say { if (involvesView(editor, parent, child)) VIEW_MESSAGE else Txt.diagramCanvas.parentTableNeedsPrimaryKey }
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
    if (created == null) editor.say { if (involvesView(editor, a, b)) VIEW_MESSAGE else Txt.diagramCanvas.bothTablesNeedPrimaryKey }
    else {
        editor.selection = setOf(created!!)
        editor.tool = Tool.SELECT
        val name = editor.diagram.table(created!!)?.name
        editor.say { Txt.diagramCanvas.junctionTableCreated(name = name) }
    }
}

/** Opens the column assignment if the parent table has a key to reference and the child table has columns. */
private fun startExistingColumnsRelationship(editor: EditorState, parent: String, child: String) {
    val d = editor.diagram
    when {
        involvesView(editor, parent, child) -> editor.say { VIEW_MESSAGE }
        ExistingColumnsRelationship.referenceKeys(d.table(parent)!!).isEmpty() ->
            editor.say { Txt.diagramCanvas.parentTableNeedsKeyOrUnique }
        d.table(child)!!.columns.isEmpty() -> editor.say { Txt.diagramCanvas.childTableHasNoColumns }
        else -> editor.pendingRelationship = parent to child
    }
}

/** First press of any mouse button; `awaitFirstDown` on the desktop only reports the primary button. */
private suspend fun AwaitPointerEventScope.awaitAnyButtonDown(): PointerInputChange {
    while (true) {
        val change = awaitPointerEvent().changes.firstOrNull { it.changedToDownIgnoreConsumed() }
        if (change != null) return change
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

/** Moves the view with the pressed pointer; `false` if it was only a click (small jitter does not count). */
private suspend fun AwaitPointerEventScope.pan(down: PointerInputChange, viewport: Viewport): Boolean {
    var previous = down.position
    var moved = false
    follow(down) { p ->
        if (!moved && maxOf(abs(p.x - down.position.x), abs(p.y - down.position.y)) <= 3) return@follow
        moved = true
        viewport.offset += p - previous
        previous = p
    }
    return moved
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

    /** The next click is a first one. */
    fun reset() {
        lastTime = -1000L
    }
}

// observable: the page gets a font later and everything drawn or measured with the old ones has to follow
private val rendererState = mutableStateOf(lazy { DiagramRenderer(diagramStyle()) })

/** One renderer for the canvas and for calculations in the properties panel (fonts are loaded only once). */
val sharedRenderer: DiagramRenderer get() = rendererState.value.value

/** Makes [sharedRenderer] anew after the fonts of [diagramStyle] changed. */
internal fun renewRenderer() {
    rendererState.value = lazy { DiagramRenderer(diagramStyle()) }
}

/**
 * Which language's glyphs Han characters take in the diagram: Japanese, Chinese and Korean fonts draw some of them
 * differently. The system's language first; then Japanese (ERMaster came from Japan), unless the system is Chinese or
 * Korean. Fixed for the session, independent of the UI language, so that a language switch neither changes how a
 * diagram looks nor the width of its tables.
 */
fun hanLanguages(systemLanguage: String): List<String> =
    if (systemLanguage in setOf("zh", "ko", "ja")) listOf(systemLanguage) else listOf(systemLanguage, Language.JAPANESE.code)
