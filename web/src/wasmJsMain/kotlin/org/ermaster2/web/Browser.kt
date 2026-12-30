@file:OptIn(ExperimentalWasmJsInterop::class)

package org.ermaster2.web

import kotlin.io.encoding.Base64

/*
 * The few browser functions the page needs, as small pieces of JavaScript.
 * Files are read as text; a callback receives the file name and the content.
 */

/** Language of the browser, e.g. "de-DE". */
fun browserLanguage(): String = js("navigator.language || 'en'")

/** Opens the browser's file dialog. */
fun chooseFile(onFile: (String, String) -> Unit): Unit = js(
    """{
        const input = document.createElement('input');
        input.type = 'file';
        input.accept = '.erm2,.erm,application/json';
        input.onchange = () => {
            const file = input.files[0];
            if (file) file.text().then(text => onFile(file.name, text));
        };
        input.click();
    }""",
)

/** Files dropped anywhere onto the page. */
fun onFileDropped(onFile: (String, String) -> Unit): Unit = js(
    """{
        document.addEventListener('dragover', e => e.preventDefault());
        document.addEventListener('drop', e => {
            e.preventDefault();
            const file = e.dataTransfer && e.dataTransfer.files[0];
            if (file) file.text().then(text => onFile(file.name, text));
        });
    }""",
)

/** Value of a parameter in the page address, e.g. `?file=…`. */
fun queryParameter(name: String): String? = js("new URLSearchParams(window.location.search).get(name)")

/** Loads a file from an address (same server or one that allows it via CORS). */
fun fetchText(url: String, onText: (String) -> Unit, onError: (String) -> Unit): Unit = js(
    """{
        fetch(url)
            .then(r => { if (!r.ok) throw new Error(r.status + ' ' + r.statusText); return r.text(); })
            .then(onText)
            .catch(e => onError(String(e && e.message || e)));
    }""",
)

private fun downloadUrl(name: String, url: String): Unit = js(
    """{
        const a = document.createElement('a');
        a.href = url;
        a.download = name;
        document.body.appendChild(a);
        a.click();
        a.remove();
    }""",
)

private fun textDataUrl(text: String, type: String): String = js(
    "URL.createObjectURL(new Blob([text], { type: type }))",
)

/** Offers a text file for download. */
fun downloadText(name: String, text: String, type: String = "text/plain;charset=utf-8") = downloadUrl(name, textDataUrl(text, type))

/** Offers binary content (e.g. a PNG image) for download. */
fun downloadBytes(name: String, bytes: ByteArray, type: String) = downloadUrl(name, "data:$type;base64," + Base64.encode(bytes))

/** Calls [onText] with what is typed into a text field, also with what an input method still composes. Returns what ends it. */
fun onTextTyped(onText: (String) -> Unit): () -> Unit = js(
    """{
        const listener = e => { if (e.data) onText(e.data); };
        const types = ['beforeinput', 'input', 'compositionupdate'];
        types.forEach(t => window.addEventListener(t, listener, true));
        return () => types.forEach(t => window.removeEventListener(t, listener, true));
    }""",
)

/** Hides the loading text of the page once the user interface is there. */
fun hideLoadingText(): Unit = js("{ const e = document.getElementById('loading'); if (e) e.remove(); }")

/** Whether the browser (or the system behind it) prefers a dark appearance. */
fun browserPrefersDark(): Boolean = js("window.matchMedia('(prefers-color-scheme: dark)').matches")

/** Calls [onChange] when the browser's preference for dark changes. */
fun onBrowserThemeChanged(onChange: (Boolean) -> Unit): Unit = js(
    "window.matchMedia('(prefers-color-scheme: dark)').addEventListener('change', e => onChange(e.matches))",
)

/** A value of the page kept in the browser's local storage; `null` if missing or storage is blocked. */
fun storedValue(key: String): String? = js("{ try { return localStorage.getItem('ermaster2.' + key); } catch (e) { return null; } }")

fun storeValue(key: String, value: String): Unit = js("{ try { localStorage.setItem('ermaster2.' + key, value); } catch (e) { } }")
