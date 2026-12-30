package org.ermaster2.web

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isCtrlPressed
import androidx.compose.ui.input.pointer.isMetaPressed
import androidx.compose.ui.input.pointer.isShiftPressed
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.IntSize
import org.ermaster2.render.DiagramRenderer
import org.ermaster2.render.visibleArea
import kotlin.math.abs

private const val MARGIN = 24f

/**
 * The diagram, read only: dragging or the mouse wheel moves the view, Ctrl+mouse wheel zooms,
 * a click selects an element for the details panel.
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun ViewerCanvas(state: ViewerState, renderer: DiagramRenderer, modifier: Modifier = Modifier) {
    val layout = remember(state.shown, renderer) { renderer.layout(state.shown) }
    var zoom by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset(MARGIN, MARGIN)) }
    var size by remember { mutableStateOf(IntSize.Zero) }

    fun zoomAround(screen: Offset, factor: Float) {
        val next = (zoom * factor).coerceIn(0.1f, 5f)
        offset = screen - (screen - offset) * (next / zoom)
        zoom = next
    }

    // a new file or category tab: everything into view (at most 100 %)
    LaunchedEffect(state.fitRequests, size == IntSize.Zero) {
        val b = layout.bounds ?: return@LaunchedEffect
        if (size == IntSize.Zero) return@LaunchedEffect
        zoom = minOf((size.width - 2 * MARGIN) / b.width, (size.height - 2 * MARGIN) / b.height).coerceIn(0.1f, 1f)
        val content = Offset(b.width * zoom, b.height * zoom)
        // centered horizontally, at the top vertically when it does not fit
        offset = Offset(
            maxOf(MARGIN, (size.width - content.x) / 2) - b.left * zoom,
            maxOf(MARGIN, (size.height - content.y) / 2) - b.top * zoom,
        )
    }
    LaunchedEffect(state.actualSizeRequests) {
        if (state.actualSizeRequests > 0) zoomAround(Offset(size.width / 2f, size.height / 2f), 1f / zoom)
    }

    Canvas(
        modifier
            .testTag("viewer-canvas")
            .onSizeChanged { size = it }
            .clipToBounds()
            .background(LocalViewerExtras.current.canvas)
            .onPointerEvent(PointerEventType.Scroll) { event ->
                val change = event.changes.first()
                val delta = change.scrollDelta
                if (event.keyboardModifiers.isCtrlPressed || event.keyboardModifiers.isMetaPressed) {
                    zoomAround(change.position, if (delta.y < 0) 1.1f else 1 / 1.1f)
                } else {
                    // Shift swaps the direction
                    val d = if (event.keyboardModifiers.isShiftPressed && delta.x == 0f) Offset(delta.y, 0f) else delta
                    offset -= d * density // browsers report CSS pixels, unlike the desktop, where a notch is about 1
                }
                change.consume() // or Ctrl+wheel would zoom the page as well
            }
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    var last = down.position
                    var moved = false
                    while (true) {
                        val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                        if (!change.pressed) break
                        val p = change.position
                        if (!moved && (abs(p.x - down.position.x) > 3 || abs(p.y - down.position.y) > 3)) moved = true
                        if (moved) offset += p - last
                        last = p
                        change.consume()
                    }
                    if (!moved) {
                        val m = (down.position - offset) / zoom
                        state.selection = layout.elementAt(m.x, m.y, tolerance = 5f / zoom)
                    }
                }
            },
    ) {
        drawIntoCanvas { canvas ->
            val skia = canvas.nativeCanvas
            skia.save()
            skia.translate(offset.x, offset.y)
            skia.scale(zoom, zoom)
            renderer.render(layout, skia, selection = setOfNotNull(state.selection), visible = visibleArea(offset.x, offset.y, zoom, size.width.toFloat(), size.height.toFloat()))
            skia.restore()
        }
    }
}
