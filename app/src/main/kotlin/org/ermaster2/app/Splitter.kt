package org.ermaster2.app

import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.width
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** Widths of the palette and the properties panel in dp, kept in the user's preferences. */
data class PanelWidths(val palette: Float = PALETTE, val properties: Float = PROPERTIES) {

    /** Limited to what is usable in a window of [total] dp: the canvas keeps some room, the panels stay readable. */
    fun fitted(total: Float): PanelWidths {
        val p = palette.coerceIn(MIN_PALETTE, (total - MIN_PROPERTIES - MIN_CANVAS).coerceIn(MIN_PALETTE, MAX_PALETTE))
        return PanelWidths(p, properties.coerceIn(MIN_PROPERTIES, maxOf(MIN_PROPERTIES, total - p - MIN_CANVAS)))
    }

    companion object {
        const val PALETTE = 196f
        const val PROPERTIES = 400f
        private const val MIN_PALETTE = 150f
        private const val MAX_PALETTE = 360f
        private const val MIN_PROPERTIES = 320f
        private const val MIN_CANVAS = 200f

        /** All three at their narrowest, with the splitters. */
        const val NARROWEST = MIN_PALETTE + MIN_PROPERTIES + MIN_CANVAS + 10f
    }
}

/** Line between two panes that can be dragged ([onDrag] gets the way in dp); a double click restores the usual width. */
@Composable
internal fun Splitter(tag: String, onDrag: (Dp) -> Unit, onReset: () -> Unit, onDone: () -> Unit) {
    val density = LocalDensity.current
    val state = rememberDraggableState { delta -> onDrag(with(density) { delta.toDp() }) }
    Box(
        // wider than the line, so that it can be caught
        Modifier.width(5.dp).fillMaxHeight().testTag(tag)
            .pointerHoverIcon(RESIZE_ICON)
            .pointerInput(Unit) { detectTapGestures(onDoubleTap = { onReset() }) }
            .draggable(state, Orientation.Horizontal, onDragStopped = { onDone() }),
        contentAlignment = Alignment.Center,
    ) { VerticalDivider() }
}

private val RESIZE_ICON = PointerIcon(java.awt.Cursor(java.awt.Cursor.E_RESIZE_CURSOR))
