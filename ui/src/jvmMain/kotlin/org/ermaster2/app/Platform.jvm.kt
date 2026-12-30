package org.ermaster2.app

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.TooltipArea
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.window.DialogWindow
import androidx.compose.ui.window.rememberDialogState
import org.ermaster2.model.Rgb
import org.ermaster2.render.BundledFonts
import org.ermaster2.render.DiagramStyle
import java.awt.Color
import java.awt.Cursor
import java.awt.Toolkit
import java.awt.datatransfer.DataFlavor
import java.awt.datatransfer.StringSelection
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import javax.swing.JColorChooser
import javax.swing.SwingConstants
import javax.swing.UIManager

actual typealias FilePath = java.nio.file.Path

actual val FilePath.displayName: String get() = fileName.toString()

actual typealias DialogOwner = java.awt.Window

@Composable
actual fun AppDialog(title: String, width: Dp, height: Dp, onClose: () -> Unit, content: @Composable (DialogOwner) -> Unit) {
    DialogWindow(
        onCloseRequest = onClose, title = title, icon = AppIcon.painter, state = rememberDialogState(width = width, height = height),
        onKeyEvent = { closeByKey(it, onClose) },
    ) {
        AppTheme { Surface(Modifier.fillMaxSize()) { content(window) } }
    }
}

/** The questions of Swing (`JOptionPane`) in the same order on every system: bottom right, the first option rightmost. */
fun orderQuestionButtons() {
    UIManager.put("OptionPane.isYesLast", true)
    UIManager.put("OptionPane.buttonOrientation", SwingConstants.RIGHT)
}

actual fun chooseColor(title: String, initial: Rgb?, onDone: (Rgb?) -> Unit) {
    val color = JColorChooser.showDialog(null, title, initial?.let { Color(it.r, it.g, it.b) } ?: Color.WHITE)
    onDone(color?.let { Rgb(it.red, it.green, it.blue) })
}

/** Operating system clipboard: allows copying between two windows as well. */
actual object SystemClipboard : TextClipboard {
    actual override var text: String?
        get() = runCatching {
            val clipboard = Toolkit.getDefaultToolkit().systemClipboard
            if (clipboard.isDataFlavorAvailable(DataFlavor.stringFlavor)) clipboard.getData(DataFlavor.stringFlavor) as String else null
        }.getOrNull()
        set(value) {
            copy(value.orEmpty())
        }

    override fun copy(text: String): Boolean = try {
        Toolkit.getDefaultToolkit().systemClipboard.setContents(StringSelection(text), null)
        true
    } catch (_: IllegalStateException) {
        false // clipboard currently held by another program
    }
}

actual val clipboardByKeys = true

/** A notch is about 1. */
actual fun wheelDistance(delta: Offset, density: Float): Offset = delta * 40f

@OptIn(ExperimentalFoundationApi::class)
@Composable
actual fun Tooltip(text: String, content: @Composable () -> Unit) = TooltipArea(tooltip = { TooltipText(text) }, content = content)

actual val moveIcon: PointerIcon = PointerIcon(Cursor(Cursor.MOVE_CURSOR))

actual val resizeIcon: PointerIcon = PointerIcon(Cursor(Cursor.E_RESIZE_CURSOR))

actual fun timeOfDay(): String = LocalTime.now().format(DateTimeFormatter.ofPattern("HH:mm"))

actual val uiFonts: UiFonts by lazy { UiFonts(BundledFonts.regular, BundledFonts.bold) }

actual fun diagramStyle(): DiagramStyle = DiagramStyle(fallbackLanguages = hanLanguages(Locale.getDefault().language))
