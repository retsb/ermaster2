package org.ermaster2.app

import java.awt.Toolkit
import java.awt.datatransfer.DataFlavor
import java.awt.datatransfer.StringSelection

/** Text clipboard; replaceable by an in-memory variant in tests. */
interface TextClipboard {
    var text: String?
}

/** Operating system clipboard: allows copying between two windows as well. */
object SystemClipboard : TextClipboard {
    override var text: String?
        get() = runCatching {
            val clipboard = Toolkit.getDefaultToolkit().systemClipboard
            if (clipboard.isDataFlavorAvailable(DataFlavor.stringFlavor)) clipboard.getData(DataFlavor.stringFlavor) as String else null
        }.getOrNull()
        set(value) {
            try {
                Toolkit.getDefaultToolkit().systemClipboard.setContents(StringSelection(value.orEmpty()), null)
            } catch (_: IllegalStateException) {
                // clipboard currently held by another program
            }
        }
}

class MemoryClipboard : TextClipboard {
    override var text: String? = null
}
