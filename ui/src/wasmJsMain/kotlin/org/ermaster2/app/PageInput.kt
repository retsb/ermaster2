@file:OptIn(ExperimentalWasmJsInterop::class)

package org.ermaster2.app

import kotlin.js.ExperimentalWasmJsInterop

// Keys and clipboard of the page. Both listen to the events of the browser itself: Compose learns of a key in a text field only
// in the next frame, too late to keep the browser from acting on it.

/** A dialog is open: keys mean it, not the diagram behind it. */
private val EditorState.behindDialog: Boolean get() = openDialogs > 0 || dialog != null || pendingRelationship != null

/** No dialog is open and no name field is about to open, so keys may act on the diagram. */
private val EditorState.keysFree: Boolean get() = !behindDialog && inlineEdit == null

/**
 * Copies, cuts and pastes elements of the diagram on the browser's own events while the canvas of [editor] has the focus (text fields
 * handle them themselves). Returns what ends it.
 */
fun connectClipboard(editor: () -> EditorState): () -> Unit = onClipboardEvents(
    active = { editor().let { it.canvasFocused && it.keysFree } },
    copy = { cut, take -> SystemClipboard.takingWith(take) { if (cut) editor().cutSelection() else editor().copySelection() } },
    paste = { text ->
        SystemClipboard.received(text)
        editor().paste()
    },
)

private fun onClipboardEvents(active: () -> Boolean, copy: (Boolean, (String) -> Unit) -> Unit, paste: (String) -> Unit): () -> Unit = js(
    """{
        const listener = e => {
            if (e.defaultPrevented || !e.clipboardData || !active()) return;
            e.preventDefault();
            if (e.type === 'paste') paste(e.clipboardData.getData('text/plain'));
            else copy(e.type === 'cut', text => e.clipboardData.setData('text/plain', text));
        };
        const types = ['copy', 'cut', 'paste'];
        types.forEach(t => document.addEventListener(t, listener));
        return () => types.forEach(t => document.removeEventListener(t, listener));
    }""",
)

/** Offers pasted text to [PasteTarget] before a text field gets it. Returns what ends it. */
fun connectPasteTarget(): () -> Unit = onPasteFirst({ PasteTarget.add != null }, PasteTarget::take)

private fun onPasteFirst(active: () -> Boolean, take: (String) -> Boolean): () -> Unit = js(
    """{
        const listener = e => {
            if (!e.clipboardData || !active() || !take(e.clipboardData.getData('text/plain'))) return;
            e.preventDefault();
            e.stopImmediatePropagation();
        };
        window.addEventListener('paste', listener, true);
        return () => window.removeEventListener('paste', listener, true);
    }""",
)

/**
 * The shortcuts the desktop app has in its menu and that a browser leaves to the page (it keeps Ctrl+N, Ctrl+T and Ctrl+W for itself).
 * [more] has further ones, such as those for files; it returns what the key does, `null` for nothing. A key held down does it once.
 * The browser's own function of these keys (search, zoom of the page) does not run. Returns what ends it.
 */
fun connectShortcuts(editor: () -> EditorState, more: (key: String, shift: Boolean) -> (() -> Unit)? = { _, _ -> null }): () -> Unit = onShortcut { key, shift, typing, repeated ->
    val e = editor()

    // Compose undoes in a text field itself, but the browser must not do so in its own copy of the text as well
    fun step(run: () -> Unit) = if (!typing && e.keysFree) KEY_DONE.also { run() } else KEY_FOR_COMPOSE
    fun done(run: () -> Unit) = if (!e.behindDialog) KEY_DONE.also { run() } else KEY_FOR_COMPOSE
    when {
        key == "z" && !shift -> step(e::undo)
        key == "y" || key == "z" -> step(e::redo)
        key == "f" && !shift -> done(e::openSearch)
        key == "0" -> done { e.view(ViewCommand.FIT_ALL) }
        key == "1" -> done { e.view(ViewCommand.ACTUAL_SIZE) }
        key == "+" || key == "=" -> done { e.view(ViewCommand.ZOOM_IN) }
        key == "-" -> done { e.view(ViewCommand.ZOOM_OUT) }
        else -> more(key, shift)?.let { run -> done { if (!repeated) run() } } ?: KEY_OTHER
    }
}

private const val KEY_OTHER = 0

/** Compose gets the key, the browser does nothing. */
private const val KEY_FOR_COMPOSE = 1
private const val KEY_DONE = 2

private fun onShortcut(handle: (String, Boolean, Boolean, Boolean) -> Int): () -> Unit = js(
    """{
        const listener = e => {
            if (!(e.ctrlKey || e.metaKey) || e.altKey || e.isComposing) return;
            const result = handle(e.key.toLowerCase(), e.shiftKey, !!e.composedPath()[0].isContentEditable, e.repeat);
            if (result > 0) e.preventDefault();
            if (result > 1) e.stopImmediatePropagation();
        };
        window.addEventListener('keydown', listener, true);
        return () => window.removeEventListener('keydown', listener, true);
    }""",
)

/** Gives the page's keyboard focus to the user interface in the element [containerId], so that keys work before the first click. */
fun focusPage(containerId: String): Unit = js(
    """{
        const find = root => root.querySelector('canvas') || Array.from(root.querySelectorAll('*')).filter(e => e.shadowRoot).map(e => find(e.shadowRoot)).find(c => c);
        const container = document.getElementById(containerId);
        const canvas = container && (container.shadowRoot && find(container.shadowRoot) || find(container));
        if (canvas) canvas.focus();
    }""",
)
