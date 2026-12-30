package org.ermaster2.app

import androidx.compose.runtime.Composable
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.unit.Dp
import org.ermaster2.model.Rgb
import org.ermaster2.render.DiagramStyle

// What the desktop app and the browser do differently. Everything else in this module is the same for both.

/** Where a document is stored: a path on the desktop, only a name in the browser. */
expect interface FilePath

/** File name without folders. */
expect val FilePath.displayName: String

/** The window a dialog is shown in, for what opens on top of it. */
expect open class DialogOwner

/** A dialog, the same for all of them; Esc closes it. A window on the desktop, a layer of the page in the browser. */
@Composable
expect fun AppDialog(title: String, width: Dp, height: Dp, onClose: () -> Unit, content: @Composable (DialogOwner) -> Unit)

/** Lets the user choose any color, starting with [initial]; [onDone] gets `null` when cancelled. */
expect fun chooseColor(title: String, initial: Rgb?, onDone: (Rgb?) -> Unit)

/** The system's clipboard. */
expect object SystemClipboard : TextClipboard {
    override var text: String?
}

/** Whether the canvas acts on Ctrl+C, X and V itself. A browser sends events of its own for them, and only those give access to the clipboard without asking. */
expect val clipboardByKeys: Boolean

/** The way in pixels the mouse wheel means with [delta]. */
expect fun wheelDistance(delta: Offset, density: Float): Offset

/** Shows [text] while the mouse rests on [content]. */
@Composable
expect fun Tooltip(text: String, content: @Composable () -> Unit)

/** Something can be moved. */
expect val moveIcon: PointerIcon

/** An edge can be dragged to the left and right. */
expect val resizeIcon: PointerIcon

/** Local time as `HH:mm`. */
expect fun timeOfDay(): String

/** Noto Sans for the user interface, as font files. Other font [features] make Compose lay out every text anew, also those in another font. */
class UiFonts(val regular: ByteArray, val bold: ByteArray, val features: String? = null)

expect val uiFonts: UiFonts

/** How the canvas draws: the fonts depend on the platform. */
expect fun diagramStyle(): DiagramStyle
