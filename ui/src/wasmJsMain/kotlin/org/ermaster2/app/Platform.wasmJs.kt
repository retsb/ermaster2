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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.onKeyEvent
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

/** Dialogs on the page: behind them the canvas keeps the focus Compose gave it. */
internal var openDialogs = 0
    private set

@Composable
actual fun AppDialog(title: String, width: Dp, height: Dp, onClose: () -> Unit, content: @Composable (DialogOwner) -> Unit) {
    DisposableEffect(Unit) {
        openDialogs++
        onDispose { openDialogs-- }
    }
    // a click beside it must not throw the input away
    Dialog(onClose, DialogProperties(usePlatformDefaultWidth = false, dismissOnClickOutside = false)) {
        // the dialog's own Esc does not work while a text field has the focus
        Surface(Modifier.size(width, height).onKeyEvent { closeByKey(it, onClose) }) {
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

/**
 * The clipboard of the browser. What other programs copied only comes with a paste event (Ctrl+V, see [connectClipboard]) or
 * after [refresh], for which the browser may ask the user.
 */
actual object SystemClipboard : TextClipboard {
    /** Set while the browser handles Ctrl+C or Ctrl+X: takes the text without asking for permission. */
    private var take: ((String) -> Unit)? = null

    actual override var text: String? = null
        set(value) {
            field = value
            take?.invoke(value.orEmpty()) ?: writeClipboard(value.orEmpty())
        }

    override val current: Boolean get() = false

    override fun refresh(then: () -> Unit) = readClipboard { read ->
        // refused by the user or the browser: what was copied here last
        if (read != null) received(read)
        then()
    }

    /** The clipboard holds [text]; nothing is written. */
    fun received(text: String) = takingWith({}) { this.text = text }

    /** What [copy] puts into the clipboard goes to [take]. */
    fun takingWith(take: (String) -> Unit, copy: () -> Unit) {
        this.take = take
        try {
            copy()
        } finally {
            this.take = null
        }
    }
}

private fun writeClipboard(text: String): Unit = js("{ if (navigator.clipboard) navigator.clipboard.writeText(text).catch(() => {}); }")

private fun readClipboard(onText: (String?) -> Unit): Unit = js(
    """{
        if (navigator.clipboard && navigator.clipboard.readText) navigator.clipboard.readText().then(text => onText(text), () => onText(null));
        else onText(null);
    }""",
)

actual val clipboardByKeys = false

/** Browsers report CSS pixels. */
actual fun wheelDistance(delta: Offset, density: Float): Offset = delta * density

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
    private val fonts = mutableStateOf<UiFonts?>(null)
    val ui: UiFonts get() = checkNotNull(fonts.value) { "The fonts are not loaded yet" }

    /** Fonts for characters the first one lacks (symbols, Japanese), for the diagram. */
    internal var fallback: List<ByteArray> = emptyList()
        private set

    /** The fonts the user interface starts with; [symbols] are the characters it needs besides those of the first two, preloaded for Compose. */
    fun start(regular: ByteArray, bold: ByteArray, symbols: ByteArray) {
        fallback = listOf(symbols)
        fonts.value = UiFonts(regular, bold)
    }

    /**
     * Adds a font for characters the first one lacks, also while the user interface is in use: texts and diagram are laid out anew,
     * fields keep the focus. The page has to have it preloaded for Compose.
     */
    fun addFallback(font: ByteArray) {
        val now = ui
        fallback += font
        // kerning is on anyway: this changes no text, but Compose has to lay all of them out again
        fonts.value = UiFonts(now.regular, now.bold, features = "kern")
        renewRenderer()
    }
}

actual val uiFonts: UiFonts get() = PageFonts.ui

actual fun diagramStyle(): DiagramStyle = DiagramStyle(
    typeface = typeface(uiFonts.regular), boldTypeface = typeface(uiFonts.bold),
    fallbackTypefaces = PageFonts.fallback.mapNotNull(::typeface), systemFallback = false,
)

private fun typeface(bytes: ByteArray): Typeface? = FontMgr.default.makeFromData(Data.makeFromBytes(bytes))
