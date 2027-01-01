@file:OptIn(ExperimentalWasmJsInterop::class)

package org.ermaster2.web

import kotlin.io.encoding.Base64

/*
 * The few browser functions the page needs, as small pieces of JavaScript.
 * Files are read as text ([READ_TEXT]).
 */

/** Language of the browser, e.g. "de-DE". */
fun browserLanguage(): String = js("navigator.language || 'en'")

/** Whether the page may write to files the user chose (File System Access API: Chromium, not in a frame of another page). */
fun writesFiles(): Boolean = js("typeof window.showSaveFilePicker === 'function' && window.self === window.top")

/** The text of a file, as the app reads it: UTF-16 with a byte order mark (SQL Server Management Studio), UTF-8, or Windows-1252 if it is not valid UTF-8. */
private const val READ_TEXT = """
        const readText = file => file.arrayBuffer().then(buffer => {
            const start = new Uint8Array(buffer, 0, Math.min(2, buffer.byteLength));
            if (start[0] === 0xFF && start[1] === 0xFE) return new TextDecoder('utf-16le').decode(buffer);
            if (start[0] === 0xFE && start[1] === 0xFF) return new TextDecoder('utf-16be').decode(buffer);
            try { return new TextDecoder('utf-8', { fatal: true }).decode(buffer); } catch (e) { return new TextDecoder('windows-1252').decode(buffer); }
        });
"""

/** Shows the browser's dialog for opening, with [onlyModels] only for `.erm2`; [onFile] gets the handle of the file, `null` if the browser has none, its name, content and time. */
fun chooseFile(onlyModels: Boolean, onFile: (JsAny?, String, String, Double) -> Unit, onCancel: () -> Unit, onError: (String) -> Unit): Unit = js(
    "{" + READ_TEXT + """
        const read = (handle, file) => readText(file).then(text => onFile(handle, file.name, text, file.lastModified));
        const failed = e => e && e.name === 'AbortError' ? onCancel() : onError(String(e && e.message || e));
        if (typeof window.showOpenFilePicker === 'function' && window.self === window.top) {
            window.showOpenFilePicker({ types: [onlyModels ? { description: 'ERMaster2', accept: { 'application/json': ['.erm2'] } } : { description: 'ERMaster2, ERMaster, SQL', accept: { 'application/json': ['.erm2'], 'application/xml': ['.erm'], 'application/sql': ['.sql', '.ddl'] } }] })
                .then(handles => handles[0].getFile().then(file => read(handles[0], file))).catch(failed);
            return;
        }
        const input = document.createElement('input');
        input.type = 'file';
        input.accept = onlyModels ? '.erm2,application/json' : '.erm2,.erm,.sql,.ddl,application/json';
        input.addEventListener('change', () => { if (input.files[0]) read(null, input.files[0]).catch(failed); else onCancel(); });
        input.addEventListener('cancel', () => onCancel());
        input.click();
    }""",
)

/** Files dropped anywhere onto the page, as in [chooseFile]. */
fun onFileDropped(onFile: (JsAny?, String, String, Double) -> Unit, onError: (String) -> Unit): Unit = js(
    "{" + READ_TEXT + """
        document.addEventListener('dragover', e => e.preventDefault());
        document.addEventListener('drop', e => {
            e.preventDefault();
            const item = e.dataTransfer && Array.from(e.dataTransfer.items).find(i => i.kind === 'file');
            const file = item && item.getAsFile();
            if (!file) return;
            // both have to be asked for before the event ends
            const handle = item.getAsFileSystemHandle && window.showSaveFilePicker ? item.getAsFileSystemHandle().catch(() => null) : Promise.resolve(null);
            Promise.all([handle, readText(file)])
                .then(([h, text]) => onFile(h && h.kind === 'file' ? h : null, file.name, text, file.lastModified))
                .catch(e => onError(String(e && e.message || e)));
        });
    }""",
)

/**
 * Asks for a place to save at; [onHandle] gets the handle of the file and its name. If it is the file [not], which the browser may have
 * emptied by then, its content is written back, and [onExcluded] gets its time before and now (0: that failed).
 */
fun choosePlace(name: String, not: JsAny?, onHandle: (JsAny, String) -> Unit, onExcluded: (Double, Double) -> Unit, onCancel: () -> Unit, onError: (String) -> Unit): Unit = js(
    """{
        (async () => {
            // read before, and not from what the page knows: another program may have changed it
            const before = not && await not.getFile().then(async file => ({ time: file.lastModified, content: await file.arrayBuffer() })).catch(() => null);
            const handle = await window.showSaveFilePicker({ suggestedName: name, excludeAcceptAllOption: true, types: [{ description: 'ERMaster2', accept: { 'application/json': ['.erm2'] } }] });
            if (!not || !await handle.isSameEntry(not)) return onHandle(handle, handle.name);
            try {
                const out = await handle.createWritable();
                await out.write(before.content);
                await out.close();
                onExcluded(before.time, (await handle.getFile()).lastModified);
            } catch (e) { onExcluded(0, 0); }
        })().catch(e => e && e.name === 'AbortError' ? onCancel() : onError(String(e && e.message || e)));
    }""",
)

/**
 * Writes [text] to the file of [handle] and calls [onDone] with its new time. If its time is no longer [known] (0: do not look), calls
 * [onChanged] instead. The browser asks the user for permission the first time.
 */
fun writeFile(handle: JsAny, text: String, known: Double, onDone: (Double) -> Unit, onChanged: () -> Unit, onRefused: () -> Unit, onError: (String) -> Unit): Unit = js(
    """{
        (async () => {
            if (handle.requestPermission && await handle.requestPermission({ mode: 'readwrite' }) !== 'granted') return onRefused();
            if (known > 0 && (await handle.getFile()).lastModified !== known) return onChanged();
            // written to a copy, which takes the place of the file on closing
            const out = await handle.createWritable();
            await out.write(text);
            await out.close();
            onDone((await handle.getFile()).lastModified);
        })().catch(e => e && e.name === 'NotAllowedError' ? onRefused() : onError(String(e && e.message || e)));
    }""",
)

/** The browser asks its own question before it leaves the page while [unsaved] says so; its text cannot be chosen. */
fun onLeaving(unsaved: () -> Boolean): Unit = js("window.addEventListener('beforeunload', e => { if (unsaved()) { e.preventDefault(); e.returnValue = true; } })")

fun openPage(url: String): Unit = js("window.open(url, '_blank', 'noopener')")

/** Where the mouse is, in CSS pixels, also while a menu keeps its movements from what lies behind. */
fun onMouseMoved(onMove: (Double, Double) -> Unit): Unit = js("window.addEventListener('pointermove', e => onMove(e.clientX, e.clientY), true)")

fun pixelRatio(): Double = js("window.devicePixelRatio || 1")

/** Title of the browser's tab. */
fun showTitle(title: String): Unit = js("{ document.title = title; }")

/** The language of the page for the browser and for screen readers. */
fun showLanguage(code: String): Unit = js("{ document.documentElement.lang = code; }")

/** The version of ERMaster2, which the build writes into the page. */
fun pageVersion(): String = js("document.querySelector('meta[name=ermaster2-version]').content")

fun browserName(): String = js("navigator.userAgent")

/** The SQL the website's text field (`site/app.js`) left for this tab; stays there, so that reloading the page shows it again. */
fun handedOverSql(): String? = js("{ try { return sessionStorage.getItem('ermaster2.sql'); } catch (e) { return null; } }")

/** Value of a parameter in the page address, e.g. `?file=…`. */
fun queryParameter(name: String): String? = js("new URLSearchParams(window.location.search).get(name)")

/** Loads a file from an address (same server or one that allows it via CORS). */
fun fetchText(url: String, onText: (String) -> Unit, onError: (String) -> Unit): Unit = js(
    "{" + READ_TEXT + """
        fetch(url)
            .then(r => { if (!r.ok) throw new Error(r.status + ' ' + r.statusText); return readText(r); })
            .then(onText)
            .catch(e => onError(String(e && e.message || e)));
    }""",
)

// not as an address with the content in it, whose length browsers limit
private fun downloadBase64(name: String, content: String, type: String): Unit = js(
    """{
        const url = URL.createObjectURL(new Blob([Uint8Array.from(atob(content), c => c.charCodeAt(0))], { type: type }));
        const a = document.createElement('a');
        a.href = url;
        a.download = name;
        document.body.appendChild(a);
        a.click();
        a.remove();
        setTimeout(() => URL.revokeObjectURL(url), 60000);
    }""",
)

/** Hands a file to the user as a download. */
fun download(name: String, bytes: ByteArray, type: String) = downloadBase64(name, Base64.encode(bytes), type)

/** The name of the file an [address] leads to, readable; empty if it names none. */
fun fileNameOf(address: String): String = js(
    """{
        const last = address.split(/[?#]/)[0].split('/').pop();
        try { return decodeURIComponent(last).split('/').pop(); } catch (e) { return last; }
    }""",
)

/** Calls [onText] with what is typed into a text field, also with what an input method still composes. Returns what ends it. */
fun onTextTyped(onText: (String) -> Unit): () -> Unit = js(
    """{
        const listener = e => { if (e.data) onText(e.data); };
        const types = ['beforeinput', 'input', 'compositionupdate'];
        types.forEach(t => window.addEventListener(t, listener, true));
        return () => types.forEach(t => window.removeEventListener(t, listener, true));
    }""",
)

/**
 * Keeps the selection of a text field within its text. When marked text is typed over, Compose 1.13 sometimes sets the selection from before
 * on the shorter text; the browser refuses that, and the exception would stop the whole user interface (seen in WebKit, #226).
 */
fun keepSelectionInText(): Unit = js(
    """{
        const set = Selection.prototype.setBaseAndExtent;
        const within = (node, offset) => node ? Math.min(offset, node.nodeType === Node.TEXT_NODE ? node.length : node.childNodes.length) : offset;
        Selection.prototype.setBaseAndExtent = function (a, from, b, to) { return set.call(this, a, within(a, from), b, within(b, to)); };
    }""",
)

/** Compose draws the page with WebGL2; a browser without a usable graphics card or with hardware acceleration switched off may lack it. */
fun hasWebGl2(): Boolean = js("!!document.createElement('canvas').getContext('webgl2')")

/** Puts [text] and a link in the place of the loading text, when the user interface cannot start. */
fun showInsteadOfPage(text: String, link: String, address: String): Unit = js(
    """{
        const e = document.getElementById('loading');
        const a = document.createElement('a');
        a.href = address;
        a.textContent = link;
        const p = document.createElement('p');
        p.textContent = text;
        e.className = 'problem';
        e.setAttribute('role', 'alert');
        e.replaceChildren(p, a);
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
