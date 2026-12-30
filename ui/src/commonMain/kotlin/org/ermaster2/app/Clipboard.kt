package org.ermaster2.app

/** Text clipboard; replaceable by an in-memory variant in tests. */
interface TextClipboard {
    var text: String?

    /** Whether [text] is what the clipboard holds now; a browser tells that only when asked with [refresh]. */
    val current: Boolean get() = true

    /** Calls [then] once [text] is what the clipboard holds. */
    fun refresh(then: () -> Unit) = then()

    /** Puts [text] into it; `false` if that failed, because another program holds the clipboard. */
    fun copy(text: String): Boolean {
        this.text = text
        return true
    }
}

class MemoryClipboard : TextClipboard {
    override var text: String? = null
}
