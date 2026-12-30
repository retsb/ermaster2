package org.ermaster2.web

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.ermaster2.edit.CategoryEdits
import org.ermaster2.erm.ErmImporter
import org.ermaster2.format.NativeFormat
import org.ermaster2.model.Diagram
import org.ermaster2.model.Txt

/** State of the viewer: the opened diagram, the category tab, the clicked element. Nothing is ever changed or saved. */
class ViewerState {
    var diagram by mutableStateOf(Diagram())
        private set

    /** What the import of an ERMaster file left out or reinterpreted. */
    var importNotes by mutableStateOf(emptyList<String>())
        private set
    var fileName by mutableStateOf<String?>(null)
        private set
    var message by mutableStateOf<String?>(null)
    var activeCategoryId by mutableStateOf<String?>(null)
        private set

    /** The clicked table, view, note, relationship or category (by ID). */
    var selection by mutableStateOf<String?>(null)

    /** Counters the canvas reacts to: fit everything into view, back to 100 %. */
    var fitRequests by mutableIntStateOf(0)
        private set
    var actualSizeRequests by mutableIntStateOf(0)
        private set

    /** What the canvas shows: the whole diagram or the members of the active category. */
    val shown: Diagram get() = CategoryEdits.view(diagram, activeCategoryId)

    fun open(name: String, text: String) {
        try {
            // .erm is XML, .erm2 is JSON; the address of a download need not end with the file name
            if (name.endsWith(".erm", ignoreCase = true) || text.trimStart().startsWith("<")) {
                val result = ErmImporter.import(text)
                diagram = result.diagram
                importNotes = result.warnings
            } else {
                diagram = NativeFormat.read(text)
                importNotes = emptyList()
            }
        } catch (e: Exception) {
            message = Txt.viewerState.cannotOpen(name = name, message = e.message)
            return
        }
        fileName = name
        activeCategoryId = null
        selection = null
        message = if (importNotes.isEmpty()) Txt.viewerState.opened(name = name) else Txt.viewerState.openedWithNotes(name = name, count = importNotes.size)
        fitRequests++
    }

    fun showCategory(id: String?) {
        activeCategoryId = id
        selection = null
        fitRequests++
    }

    fun fitAll() {
        fitRequests++
    }

    fun actualSize() {
        actualSizeRequests++
    }

    /** File name for exports: that of the opened file without its extension. */
    val baseName: String get() = fileName?.substringBeforeLast('.')?.ifBlank { null } ?: "diagram"
}
