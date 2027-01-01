@file:OptIn(ExperimentalWasmJsInterop::class)

package org.ermaster2.web

import kotlinx.coroutines.suspendCancellableCoroutine
import org.ermaster2.app.FilePath
import org.ermaster2.app.PageDocument
import org.ermaster2.app.PageHost
import org.ermaster2.app.SaveResult
import org.ermaster2.format.NativeFormat
import org.ermaster2.model.Txt
import kotlin.coroutines.Continuation
import kotlin.coroutines.resume

/** A file of the page: the browser tells only its name, and gives a [handle] to write to it if it can. [time]: when it was changed, as far as the page knows. */
class PageFile(override val name: String, val handle: JsAny? = null, val time: Double = 0.0) : FilePath

/** The browser as the program around the page: files are written through its dialogs where it can (Chromium), else downloaded. */
class BrowserHost : PageHost {
    override val ownsFiles get() = true
    override val asksWhere = writesFiles()
    override val language = browserLanguage()

    override fun followDark(onChange: (Boolean) -> Unit) {
        onChange(browserPrefersDark())
        onBrowserThemeChanged(onChange)
    }

    override fun setting(key: String): String? = storedValue(key)
    override fun keepSetting(key: String, value: String) = storeValue(key, value)

    override suspend fun open(onlyModels: Boolean): PageDocument? {
        val result = suspendCancellableCoroutine<Result<PageDocument?>> { done ->
            chooseFile(
                onlyModels,
                { handle, name, text, time -> done.resume(Result.success(PageDocument(PageFile(name, handle, time), text))) },
                onCancel = { done.resume(Result.success(null)) },
                onError = { done.resume(Result.failure(IllegalStateException(it))) },
            )
        }
        return result.getOrThrow()
    }

    override suspend fun save(file: FilePath?, name: String, text: String, overwrite: Boolean, not: FilePath?): SaveResult {
        if (!asksWhere) {
            download(name, text.encodeToByteArray(), "application/json")
            return SaveResult.Saved(PageFile(name), downloaded = true)
        }
        val known = file as? PageFile
        if (known?.handle != null) return write(known, known.handle, text, if (overwrite) 0.0 else known.time)
        // a new place, also for a file opened by a link; the browser has asked before replacing a file there
        val excluded = not as? PageFile
        val place = suspendCancellableCoroutine<Any> { done ->
            choosePlace(
                name, excluded?.handle, { handle, chosen -> done.resume(PageFile(chosen, handle)) },
                onExcluded = { before, now ->
                    // after a change of another program the old time stays, so that saving still asks
                    done.resume(SaveResult.Excluded(if (now == 0.0) null else PageFile(excluded!!.name, excluded.handle, if (before == excluded.time) now else excluded.time)))
                },
                onCancel = { done.resume(SaveResult.Cancelled) }, onError = { done.resume(SaveResult.Failed(it)) },
            )
        }
        if (place !is PageFile) return place as SaveResult
        // the page could not open it again; an existing file of this name may be empty by now, since the browser prepares it before it answers
        if (!place.name.endsWith("." + NativeFormat.EXTENSION, ignoreCase = true)) {
            return SaveResult.Failed(Txt.editorPage.wrongExtension(name = place.name, extension = NativeFormat.EXTENSION))
        }
        return write(place, place.handle!!, text, 0.0)
    }

    private suspend fun write(file: PageFile, handle: JsAny, text: String, known: Double): SaveResult = suspendCancellableCoroutine { done: Continuation<SaveResult> ->
        writeFile(
            handle, text, known,
            onDone = { done.resume(SaveResult.Saved(PageFile(file.name, handle, it), downloaded = false)) },
            onChanged = { done.resume(SaveResult.ChangedOutside) },
            onRefused = { done.resume(SaveResult.Refused) },
            onError = { done.resume(SaveResult.Failed(it)) },
        )
    }

    override fun export(name: String, bytes: ByteArray, type: String) = download(name, bytes, type)
    override fun askBeforeLeaving(unsaved: () -> Boolean) = onLeaving(unsaved)
    override fun show(url: String) = openPage(url)
}
