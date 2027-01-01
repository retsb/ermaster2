package org.ermaster2.app

/**
 * What the web editor needs from the program around it: files, settings, leaving the page. The browser is the only one so far;
 * another one, such as an extension of VS Code (#240), brings its own. Nothing else in the page asks the browser for these things.
 */
interface PageHost {
    /** The page has commands for new, open and save; `false` where the program around it keeps the document. */
    val ownsFiles: Boolean

    /** Saving at a new place shows a dialog that asks for it; else the page asks for the name. */
    val asksWhere: Boolean

    /** Language code of the browser, such as "de-DE". */
    val language: String

    /** Calls [onChange] with whether dark is preferred, now and whenever that changes. */
    fun followDark(onChange: (Boolean) -> Unit)

    /** A setting kept from an earlier visit; `null` if there is none. */
    fun setting(key: String): String?
    fun keepSetting(key: String, value: String)

    /** Lets the user choose a model, an ERMaster file or SQL, with [onlyModels] only a model; `null` when cancelled. */
    suspend fun open(onlyModels: Boolean = false): PageDocument?

    /** Writes the model to [file], or with `null` as [name] to a new place, which must not be the file [not]. With [overwrite] also over changes of another program. */
    suspend fun save(file: FilePath?, name: String, text: String, overwrite: Boolean = false, not: FilePath? = null): SaveResult

    /** Hands an exported file to the user. */
    fun export(name: String, bytes: ByteArray, type: String)

    /** Asks before the page is left while [unsaved] says so. */
    fun askBeforeLeaving(unsaved: () -> Boolean)

    /** Shows another page, such as the manual. */
    fun show(url: String)
}

/** A file and its content. */
class PageDocument(val file: FilePath, val text: String)

sealed interface SaveResult {
    /** The model is in [file] now; [downloaded]: as a download, which later changes do not reach. */
    class Saved(val file: FilePath, val downloaded: Boolean) : SaveResult
    data object Cancelled : SaveResult

    /** Nothing was written: another program changed the file since it was read or written here. */
    data object ChangedOutside : SaveResult

    /** The user chose the file that must not be written to. [file]: with its content as before, which the browser may have emptied; `null` if that failed. */
    class Excluded(val file: FilePath?) : SaveResult

    /** The user or the browser did not allow writing to the file. */
    data object Refused : SaveResult
    class Failed(val message: String) : SaveResult
}
