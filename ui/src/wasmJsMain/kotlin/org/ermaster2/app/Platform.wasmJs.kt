@file:OptIn(ExperimentalWasmJsInterop::class)

package org.ermaster2.app

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TooltipAnchorPosition
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.rememberTooltipState
import androidx.compose.runtime.Composable
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import org.ermaster2.model.Rgb
import org.ermaster2.render.DiagramStyle
import org.jetbrains.skia.Data
import org.jetbrains.skia.FontMgr
import org.jetbrains.skia.Typeface
import kotlin.js.ExperimentalWasmJsInterop

actual interface FilePath {
    val name: String
}

actual val FilePath.displayName: String get() = name

/** The page: there is only one. */
actual open class DialogOwner

private val page = DialogOwner()

@Composable
actual fun AppDialog(title: String, width: Dp, height: Dp, onClose: () -> Unit, content: @Composable (DialogOwner) -> Unit) {
    // a click beside it must not throw the input away
    Dialog(onClose, DialogProperties(usePlatformDefaultWidth = false, dismissOnClickOutside = false)) {
        Surface(Modifier.size(width, height)) {
            Column {
                Text(title, Modifier.padding(start = 20.dp, top = 16.dp, end = 20.dp), style = MaterialTheme.typography.titleLarge)
                Box(Modifier.weight(1f)) { content(page) }
            }
        }
    }
}

actual fun chooseColor(title: String, initial: Rgb?, onDone: (Rgb?) -> Unit) = pickColor(initial?.hex ?: "#ffffff") { hex ->
    onDone(hex?.let { Rgb(it.substring(1, 3).toInt(16), it.substring(3, 5).toInt(16), it.substring(5, 7).toInt(16)) })
}

private fun pickColor(initial: String, onDone: (String?) -> Unit): Unit = js(
    """{
        const input = document.createElement('input');
        input.type = 'color';
        input.value = initial;
        input.addEventListener('change', () => onDone(input.value));
        input.addEventListener('cancel', () => onDone(null));
        input.click();
    }""",
)

/** Copies to the system's clipboard; what other programs copied is not read (the browser only gives it on a paste event, #225). */
actual object SystemClipboard : TextClipboard {
    actual override var text: String? = null
        set(value) {
            field = value
            writeClipboard(value.orEmpty())
        }
}

private fun writeClipboard(text: String): Unit = js("{ if (navigator.clipboard) navigator.clipboard.writeText(text).catch(() => {}); }")

@OptIn(ExperimentalMaterial3Api::class)
@Composable
actual fun Tooltip(text: String, content: @Composable () -> Unit) = TooltipBox(
    TooltipDefaults.rememberTooltipPositionProvider(TooltipAnchorPosition.Below), { TooltipText(text) }, rememberTooltipState(isPersistent = true), content = content,
)

@OptIn(ExperimentalComposeUiApi::class)
actual val moveIcon: PointerIcon = PointerIcon("move")

@OptIn(ExperimentalComposeUiApi::class)
actual val resizeIcon: PointerIcon = PointerIcon("ew-resize")

actual fun timeOfDay(): String = js("new Date().toTimeString().slice(0, 5)")

/** The fonts of the page, which has to load them before it shows the user interface. */
object PageFonts {
    lateinit var ui: UiFonts

    /** Fonts for characters the first one lacks (Japanese), for the diagram; for the user interface the page has to preload them as well. */
    var fallback: List<ByteArray> = emptyList()
}

actual val uiFonts: UiFonts get() = PageFonts.ui

actual fun diagramStyle(): DiagramStyle = DiagramStyle(
    typeface = typeface(uiFonts.regular), boldTypeface = typeface(uiFonts.bold),
    fallbackTypefaces = PageFonts.fallback.mapNotNull(::typeface), systemFallback = false,
)

private fun typeface(bytes: ByteArray): Typeface? = FontMgr.default.makeFromData(Data.makeFromBytes(bytes))
