package org.ermaster2.app

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.ermaster2.edit.DiagramEdits
import org.ermaster2.edit.History
import org.ermaster2.model.Diagram
import java.nio.file.Path

/** Werkzeuge der Palette. */
enum class Tool(val label: String, val hint: String) {
    SELECT("Auswahl", "Klicken wählt aus, Ziehen verschiebt, Shift-Klick erweitert die Auswahl"),
    TABLE("Tabelle", "Auf die Zeichenfläche klicken, um eine Tabelle anzulegen"),
    NOTE("Notiz", "Auf die Zeichenfläche klicken, um eine Notiz anzulegen"),
    RELATIONSHIP("1:N-Beziehung", "Von der Eltern- zur Kindtabelle ziehen"),
    SELF_RELATIONSHIP("Selbstbeziehung", "Auf eine Tabelle klicken"),
}

/**
 * Zustand eines geöffneten Dokuments: Verlauf (Undo/Redo), Auswahl, Werkzeug und Speicherort.
 * Alle Änderungen am Diagramm laufen über [edit], damit sie rückgängig gemacht werden können.
 */
class EditorState(
    diagram: Diagram = Diagram(),
    /** Speicherort im eigenen Format; `null` = noch nicht gespeichert (auch nach dem Import einer .erm-Datei). */
    path: Path? = null,
    /** Herkunft beim Import, z. B. die .erm-Datei. */
    val importedFrom: Path? = null,
    val importWarnings: List<String> = emptyList(),
) {
    var history by mutableStateOf(History(diagram))
        private set
    val diagram: Diagram get() = history.present

    var path by mutableStateOf(path)
        private set
    private var saved by mutableStateOf(if (path != null) diagram else Diagram())

    /** Ungespeicherte Änderungen; ein importiertes Diagramm gilt als ungespeichert. */
    val dirty: Boolean get() = path == null && importedFrom != null || diagram != saved

    val name: String
        get() = path?.fileName?.toString() ?: importedFrom?.fileName?.toString() ?: "Unbenannt"

    var selection by mutableStateOf(emptySet<String>())
    /** Im Eigenschaftenbereich aufgeklappte Spalte. */
    var focusedColumnId by mutableStateOf<String?>(null)
    /** Im Eigenschaftenbereich aufgeklappter Index oder Constraint. */
    var expandedItemId by mutableStateOf<String?>(null)
    var tool by mutableStateOf(Tool.SELECT)
    var message by mutableStateOf<String?>(null)

    /**
     * Wendet eine Änderung an. Änderungen mit gleichem [mergeKey] direkt hintereinander (z. B. Tippen
     * im selben Feld) werden zu einem Undo-Schritt zusammengefasst.
     */
    fun edit(mergeKey: Any? = null, change: (Diagram) -> Diagram) {
        history = history.push(change(diagram), mergeKey)
        cleanSelection()
    }

    fun undo() {
        history = history.undo()
        cleanSelection()
    }

    fun redo() {
        history = history.redo()
        cleanSelection()
    }

    fun markSaved(target: Path) {
        path = target
        saved = diagram
    }

    fun deleteSelection() {
        if (selection.isEmpty()) return
        val ids = selection
        edit { DiagramEdits.delete(it, ids) }
        selection = emptySet()
    }

    fun selectAll() {
        selection = (diagram.tables.map { it.id } + diagram.notes.map { it.id }).toSet()
    }

    /** Auswahl auf noch vorhandene Elemente beschränken (nach Undo, Löschen usw.). */
    private fun cleanSelection() {
        val d = diagram
        val existing = d.tables.map { it.id } + d.notes.map { it.id } + d.relationships.map { it.id }
        selection = selection.intersect(existing.toSet())
    }
}
