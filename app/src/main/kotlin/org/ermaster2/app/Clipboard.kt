package org.ermaster2.app

import java.awt.Toolkit
import java.awt.datatransfer.DataFlavor
import java.awt.datatransfer.StringSelection

/** Textzwischenablage; in Tests durch eine Variante im Speicher ersetzbar. */
interface TextClipboard {
    var text: String?
}

/** Zwischenablage des Betriebssystems: so lässt sich auch zwischen zwei Fenstern kopieren. */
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
                // Zwischenablage gerade von einem anderen Programm belegt
            }
        }
}

class MemoryClipboard : TextClipboard {
    override var text: String? = null
}
